//! Native setup, scoped reattachment and metadata-only history connections.
use super::*;
#[cfg(test)]
pub(super) fn connected(
    cmd: std::process::Command,
    cwd: &Path,
    sink: Sink,
) -> Result<Codex, String> {
    let (pipe, out) = Pipe::spawn(cmd, cwd)?;
    attach(daemon::Link::Fixture(pipe), cwd, sink, move |core| {
        receive_object(out, |msg| core.receive(msg).is_ok())
    })
}
fn connect_daemon(cwd: &Path, sink: Sink) -> Result<Codex, String> {
    attach(daemon::Link::connect()?, cwd, sink, |core| {
        core.pipe.read(|msg| core.receive(msg).is_ok())
    })
}
fn attach(
    pipe: daemon::Link,
    cwd: &Path,
    sink: Sink,
    read: impl FnOnce(&Core) + Send + 'static,
) -> Result<Codex, String> {
    let core = Arc::new(Core {
        sink,
        cwd: cwd.to_string_lossy().into_owned(),
        pipe,
        st: Mutex::new(State::default()),
    });
    let r = Arc::clone(&core);
    thread::Builder::new()
        .name("termkite-codex".into())
        .spawn(move || {
            read(&r);
            r.stop();
        })
        .map_err(|_| "cannot start Codex reader")?;
    let client = Codex(core);
    let init=client.0.call("initialize",json!({"clientInfo":{"name":"termkite-daemon","title":"TermKite","version":env!("CARGO_PKG_VERSION")},"capabilities":{"experimentalApi":true}}))?;
    if !init.is_object() {
        return Err("invalid Codex initialization".into());
    }
    client.0.send(json!({"method":"initialized","params":{}}))?;
    Ok(client)
}

pub fn history(cwd: &Path) -> Result<Value, String> {
    // A metadata-only connection must never create a thread or register a target.
    let sink = Sink {
        hub: std::sync::Weak::new(),
        target: String::new(),
    };
    let c = connect_daemon(cwd, sink)?;
    history::list(&c.0)
}

pub fn launch(harness: &str, cwd: &Path, sink: Sink) -> Result<Box<dyn Backend>, String> {
    launch_configured(harness, cwd, sink, None, false, "", "default")
}

pub fn launch_configured(
    harness: &str,
    cwd: &Path,
    sink: Sink,
    resume: Option<&str>,
    continue_last: bool,
    model: &str,
    mode: &str,
) -> Result<Box<dyn Backend>, String> {
    if harness != "codex" {
        return Err("not the native Codex harness".into());
    }
    let settings = Settings::new(model, mode)?;
    let c = connect_daemon(cwd, sink)?;
    configure(&c, settings, resume, continue_last)?;
    refresh_access(&c.0);
    let peer = Arc::clone(&c.0);
    let _ = thread::Builder::new()
        .name("termkite-codex-models".into())
        .spawn(move || {
            let Ok(v) = peer.call("model/list", json!({"includeHidden":false,"limit":32})) else {
                return;
            };
            let models = settings::catalog(&v);
            let mut s = peer.st.lock().unwrap();
            if !s.closed {
                s.catalog = models;
                peer.sink.emit(Event::Context(settings::view(&s)));
            }
            drop(s);
            if let Ok(v) = peer.call("collaborationMode/list", json!({})) {
                let mut s = peer.st.lock().unwrap();
                if !s.closed
                    && v["data"]
                        .as_array()
                        .is_some_and(|modes| modes.iter().any(|m| m["mode"] == "plan"))
                {
                    s.plan_available = true;
                    peer.sink.emit(Event::Context(settings::view(&s)));
                }
            }
        });
    Ok(Box::new(c))
}
pub(super) fn configure(
    c: &Codex,
    mut settings: Settings,
    resume: Option<&str>,
    continue_last: bool,
) -> Result<(), String> {
    let core = &c.0;
    let chosen = history::choose(core, resume.filter(|s| !s.is_empty()), continue_last)?;
    let reserve = chosen
        .as_deref()
        .map(history::Reservation::acquire)
        .transpose()?;
    let mut params = settings.startup();
    let v = if let Some(id) = &chosen {
        // Do not substitute the new cwd into a resume: both the existing native
        // record and the resumed thread must independently confirm its ownership.
        params["threadId"] = json!(id);
        params["excludeTurns"] = json!(true);
        core.call("thread/resume", params)?
    } else {
        params["cwd"] = json!(core.cwd);
        params["dynamicTools"] = super::consult::tools();
        core.call("thread/start", params)?
    };
    let access = access::Access::startup(&v, &mut settings)?;
    if v["cwd"].as_str().is_some_and(|actual| actual != core.cwd)
        || v.pointer("/thread/cwd")
            .and_then(Value::as_str)
            .is_some_and(|actual| actual != core.cwd)
    {
        return Err("Codex returned incompatible project or approval settings".into());
    }
    let id = v
        .pointer("/thread/id")
        .and_then(Value::as_str)
        .filter(|v| !v.is_empty() && v.len() <= 256)
        .ok_or("missing Codex thread ID")?;
    let mut history_messages = vec![];
    let resumed = chosen.is_some();
    if let Some(expected) = chosen {
        history::verify_resume(&v, &core.cwd, &expected)?;
        history_messages = history::load_messages(core, &v, id)?;
    }
    let reserve = match reserve {
        Some(r) => r,
        None => history::Reservation::acquire(id)?,
    };
    let mut s = core.st.lock().unwrap();
    if s.closed {
        return Err("Codex closed during startup".into());
    }
    if !s.thread.is_empty() {
        // The WebSocket outlives a reset. Drop the old subscription only
        // after the replacement has passed identity and permission checks.
        core.send(
            json!({"id":next(),"method":"thread/unsubscribe","params":{"threadId":s.thread}}),
        )?;
        core.sink.emit(Event::Reset);
    }
    s.access = access;
    s.thread = id.into();
    s.reservation = Some(reserve);
    s.settings = settings;
    s.plan = None;
    s.compact_threshold = None;
    s.turn_usage = None;
    let mut context = s.settings.context();
    context["session_id"] = json!(id);
    context["can_consult"] = json!(!resumed);
    context["cwd"] = json!(core.cwd);
    for (from, to) in [
        ("model", "model"),
        ("reasoningEffort", "reasoning_effort"),
        ("serviceTier", "service_tier"),
    ] {
        if let Some(val) = v[from].as_str().filter(|v| v.len() <= 160) {
            context[to] = json!(match (to, val) {
                ("service_tier", "priority") => "fast",
                ("service_tier", "default") => "standard",
                _ => val,
            });
        }
    }
    s.reported = context;
    core.sink.emit(Event::Context(settings::view(&s)));
    let thread_title = v
        .pointer("/thread/name")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|t| !t.is_empty() && t.len() <= 512)
        .or_else(|| {
            resumed
                .then(|| {
                    v.pointer("/thread/preview")
                        .and_then(Value::as_str)
                        .map(str::trim)
                        .filter(|t| !t.is_empty() && t.len() <= 512)
                })
                .flatten()
        });
    if let Some(title) = thread_title {
        core.sink.emit(Event::Title(title.into()));
    }
    for msg in history_messages {
        core.sink.emit(Event::HistoryMessage(msg));
    }
    Ok(())
}

pub(super) fn refresh_access(peer: &Arc<Core>) {
    let peer = Arc::clone(peer);
    let thread_id = peer.st.lock().unwrap().thread.clone();
    let _ = thread::Builder::new()
        .name("termkite-codex-permissions".into())
        .spawn(move || discover_access(&peer, &thread_id));
}

// Only retain enabled entries from the native catalogs, never their descriptions.
fn enabled_ids(
    peer: &Core,
    method: &str,
    mut params: Value,
    key: &str,
    flag: &str,
) -> Option<Vec<String>> {
    let mut ids = Vec::new();
    for _ in 0..10 {
        let page = peer.call(method, params.clone()).ok()?;
        for entry in page["data"].as_array()? {
            if entry[flag].as_bool()? {
                ids.push(entry[key].as_str()?.to_owned());
            }
        }
        if page["nextCursor"].is_null() {
            return Some(ids);
        }
        let cursor = page["nextCursor"].as_str()?;
        if cursor.is_empty() || params["cursor"] == cursor {
            return None;
        }
        params["cursor"] = json!(cursor);
    }
    None
}

pub(super) fn discover_access(peer: &Core, thread_id: &str) {
    let Ok(v) = peer.call("configRequirements/read", Value::Null) else {
        return;
    };
    let Some(req) = v
        .get("requirements")
        .filter(|r| r.is_object() || r.is_null())
    else {
        return;
    };
    let profiles = enabled_ids(
        peer,
        "permissionProfile/list",
        json!({"cwd":peer.cwd}),
        "id",
        "allowed",
    );
    let auto_review = profiles
        .as_ref()
        .is_some_and(|ids| ids.iter().any(|id| id == ":workspace"))
        && enabled_ids(
            peer,
            "experimentalFeature/list",
            json!({"threadId":thread_id,"limit":256}),
            "name",
            "enabled",
        )
        .is_some_and(|ids| ids.iter().any(|id| id == "guardian_approval"));
    let mut s = peer.st.lock().unwrap();
    if !s.closed && s.thread == thread_id {
        s.access.requirements = Some(req.clone());
        s.access.profiles = profiles;
        s.access.auto_review = auto_review;
        peer.sink.emit(Event::Context(settings::view(&s)));
    }
}
