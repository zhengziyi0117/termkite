use super::options::{Kind, Options};
use super::*;

pub(super) fn connect(harness: &str, cwd: &Path, sink: Sink) -> Result<Acp, String> {
    connect_with_gen(harness, cwd, sink, 0)
}

pub(super) fn connect_with_gen(
    harness: &str,
    cwd: &Path,
    sink: Sink,
    generation: u64,
) -> Result<Acp, String> {
    let (pipe, out) = Pipe::spawn(crate::catalog::command(harness)?, cwd)?;
    let inner = Arc::new(Inner {
        sink,
        generation,
        can_reload: AtomicBool::new(false),
        harness: harness.into(),
        cwd: cwd.into(),
        pipe,
        state: Mutex::new(State {
            sid: None,
            caps: Value::Null,
            options: Options::default(),
            loading: None,
            suppress_replay: false,
            replay: None,
            replayed_title: None,
            agent_version: String::new(),
            supports_resume: false,
            supports_close: false,
            hello: None,
            next: 1,
            turn: None,
            cancelling: None,
            pending: VecDeque::new(),
            question: None,
            tool_inputs: HashMap::new(),
            tool_names: HashMap::new(),
            tool_titles: HashMap::new(),
            usage_window_reported: false,
            last_context_window: 0,
            closed: false,
        }),
    });
    let acp = Acp(inner.clone());
    thread::Builder::new()
        .name("termkite-acp".into())
        .spawn(move || {
            wire::receive_object(out, |v| v["jsonrpc"] == "2.0" && inner.incoming(v).is_ok());
            inner.end();
        })
        .map_err(|_| "could not start ACP reader")?;
    let client_caps = if harness == "cursor" {
        json!({"_meta": {"parameterizedModelPicker": true}})
    } else {
        json!({})
    };
    let hello = acp.0.call(
        "initialize",
        json!({"protocolVersion":1,"clientCapabilities":client_caps,
        "clientInfo":{"name":"termkite-daemon","version":env!("CARGO_PKG_VERSION")}}),
        HANDSHAKE,
    )?;
    if hello["protocolVersion"].as_u64() != Some(1)
        || hello
            .get("agentCapabilities")
            .is_some_and(|c| !c.is_object())
    {
        return Err("invalid ACP v1 handshake".into());
    }
    {
        let mut st = acp.0.state.lock().unwrap();
        st.caps = hello["agentCapabilities"].clone();
        st.agent_version = text_value(&hello["agentInfo"]["version"], 64)
            .unwrap_or_default()
            .to_owned();
        st.supports_resume = st.caps["sessionCapabilities"]["resume"].is_object();
        st.supports_close = st.caps["sessionCapabilities"]["close"].is_object();
        acp.0.can_reload.store(
            st.supports_resume || st.caps["loadSession"] == true,
            Ordering::Release,
        );
    }
    Ok(acp)
}

pub fn launch(
    harness: &str,
    cwd: &Path,
    sink: Sink,
    resume: Option<&str>,
    latest: bool,
    model: &str,
    mode: &str,
) -> Result<Box<dyn Backend>, String> {
    let acp = connect(harness, cwd, sink)?;
    let chosen = if resume.is_some() || latest {
        Some(history::choose(&acp, resume)?)
    } else {
        None
    };
    let meta = if let Some(sel) = &chosen {
        let cmd = {
            let mut st = acp.0.state.lock().unwrap();
            let cmd = if st.caps["loadSession"] == true {
                "session/load"
            } else if st.caps["sessionCapabilities"]["resume"].is_object() {
                "session/resume"
            } else {
                return Err("provider cannot resume".into());
            };
            st.loading = Some(sel.id.clone());
            cmd
        };
        acp.0.call(
            cmd,
            json!({"sessionId":sel.id,"cwd":cwd,"mcpServers":[]}),
            HANDSHAKE,
        )?
    } else {
        acp.0
            .call("session/new", json!({"cwd":cwd,"mcpServers":[]}), HANDSHAKE)?
    };
    let sid = match (
        meta.get("sessionId"),
        chosen.as_ref().map(|c| c.id.as_str()),
    ) {
        (None, Some(id)) => id.to_owned(),
        (Some(v), expected) => text_value(v, 1024)
            .filter(|id| expected.is_none_or(|e| e == *id))
            .ok_or("ACP session ID mismatch")?
            .into(),
        _ => return Err("invalid ACP session ID".into()),
    };
    {
        let mut st = acp.0.state.lock().unwrap();
        if st.closed {
            return Err("ACP session closed".into());
        }
        st.loading = None;
        if let Some(v) = st.replay.take() {
            acp.0.emit(Event::HistoryMessage(v));
        }
        let title = st
            .replayed_title
            .take()
            .or_else(|| text_value(&meta["title"], 512).map(str::to_owned))
            .or_else(|| chosen.as_ref().and_then(|c| c.title.clone()));
        st.options = Options::initial(&meta);
        st.sid = Some(sid.clone());
        let mut ctx = st.context();
        ctx["session_id"] = json!(sid);
        acp.0.emit(Event::Context(ctx));
        if let Some(t) = title {
            acp.0.emit(Event::Title(t));
        }
    }
    if !model.is_empty() {
        acp.set_option("/model", model)?
    }
    if !matches!(mode, "" | "default") {
        acp.set_option("/mode", mode)?
    }
    Ok(Box::new(acp))
}

#[allow(clippy::too_many_arguments)]
pub fn reload(
    harness: &str,
    cwd: &Path,
    sink: Sink,
    generation: u64,
    session_id: &str,
    allow_fresh_fallback: bool,
    model: &str,
    mode: &str,
) -> Result<(Box<dyn Backend>, String), String> {
    let acp = connect_with_gen(harness, cwd, sink, generation)?;
    let (supports_resume, supports_load) = {
        let st = acp.0.state.lock().unwrap();
        (st.supports_resume, st.caps["loadSession"] == true)
    };
    let mut restored = if supports_resume {
        Some(acp.0.call(
            "session/resume",
            json!({"sessionId": session_id, "cwd": cwd, "mcpServers": []}),
            HANDSHAKE,
        ))
    } else {
        None
    };
    if !matches!(restored, Some(Ok(_))) && supports_load {
        {
            let mut st = acp.0.state.lock().unwrap();
            st.loading = Some(session_id.to_owned());
            st.suppress_replay = true;
        }
        let load_res = acp.0.call(
            "session/load",
            json!({"sessionId": session_id, "cwd": cwd, "mcpServers": []}),
            HANDSHAKE,
        );
        {
            let mut st = acp.0.state.lock().unwrap();
            st.loading = None;
            st.suppress_replay = false;
            st.replay = None;
        }
        restored = Some(load_res);
    }
    let meta = match restored {
        Some(Ok(v)) => v,
        Some(Err(e)) if !allow_fresh_fallback => return Err(e),
        None if !allow_fresh_fallback => return Err("provider cannot reload session".into()),
        _ => acp.0.call(
            "session/new",
            json!({"cwd": cwd, "mcpServers": []}),
            HANDSHAKE,
        )?,
    };
    let sid = match meta.get("sessionId") {
        None => session_id.to_owned(),
        Some(v) => text_value(v, 1024)
            .ok_or("invalid ACP session ID")?
            .to_owned(),
    };
    {
        let mut st = acp.0.state.lock().unwrap();
        if st.closed {
            return Err("ACP session closed".into());
        }
        st.options = Options::initial(&meta);
        st.sid = Some(sid.clone());
        let mut ctx = st.context();
        ctx["session_id"] = json!(sid);
        acp.0.emit(Event::Context(ctx));
    }
    if !model.is_empty() {
        acp.set_option("/model", model)?;
    }
    if !matches!(mode, "" | "default") {
        let should_apply = {
            let st = acp.0.state.lock().unwrap();
            st.options
                .by_category("mode")
                .is_some_and(|o| o.current != mode && o.choices.iter().any(|c| c.0 == mode))
        };
        if should_apply {
            let _ = acp.set_option("/mode", mode);
        }
    }
    Ok((Box::new(acp), sid))
}

impl Acp {
    pub(super) fn set_option(&self, cmd: &str, arg: &str) -> Result<(), String> {
        let (sid, opt, val) = {
            let st = self.0.state.lock().unwrap();
            if st.closed || st.turn.is_some() || st.hello.is_some() {
                return Err("ACP session closed or busy".into());
            }
            let sid = st.sid.clone().ok_or("no ACP session")?;
            let (opt, val) = match cmd {
                "/model" => (st.options.by_category("model"), arg),
                "/mode" => (st.options.by_category("mode"), arg),
                "/effort" => (
                    st.options
                        .by_category("thought_level")
                        .or_else(|| st.options.by_category("reasoning_effort"))
                        .or_else(|| st.options.by_id("effort")),
                    arg,
                ),
                "/option" => {
                    let (key, value) = arg
                        .split_once(char::is_whitespace)
                        .ok_or("expected option ID and value")?;
                    (st.options.by_id(key), value.trim())
                }
                "/fast" => (
                    st.options.by_id("fast"),
                    match arg {
                        "on" | "true" => "true",
                        "off" | "false" => "false",
                        _ => return Err("expected on/off".into()),
                    },
                ),
                _ => return Err("unsupported ACP control".into()),
            };
            let opt = opt.ok_or("option not advertised")?;
            if !opt.choices.iter().any(|c| c.0 == val) {
                return Err("value not advertised".into());
            }
            (sid, opt.clone(), val.to_owned())
        };
        let (method, params) = match opt.kind {
            Kind::Config => (
                "session/set_config_option",
                json!({"sessionId":sid,"configId":opt.id,"value":val}),
            ),
            Kind::Mode => ("session/set_mode", json!({"sessionId":sid,"modeId":val})),
            Kind::Model => ("session/set_model", json!({"sessionId":sid,"modelId":val})),
        };
        let res = self.0.call(method, params, HANDSHAKE)?;
        let mut st = self.0.state.lock().unwrap();
        if st.closed || st.sid.as_deref() != Some(&sid) {
            return Err("session changed".into());
        }
        if opt.kind == Kind::Config {
            let v = &res["configOptions"];
            if !v.is_array() {
                return Err("provider did not confirm change".into());
            }
            st.options.replace_config(v);
            self.0.emit(Event::Context(st.context()));
            if !st
                .options
                .by_id(&opt.id)
                .is_some_and(|o| o.kind == Kind::Config && o.current == val)
            {
                return Err("provider did not confirm selected value".into());
            }
        } else {
            st.options.set_legacy(opt.kind, &val);
            self.0.emit(Event::Context(st.context()));
        }
        Ok(())
    }
}

pub(super) fn replay(st: &mut State, sink: &Sink, generation: u64, u: &Value) {
    if st.suppress_replay {
        return;
    }
    if u["sessionUpdate"].as_str() == Some("session_info_update") {
        if let Some(t) = text_value(&u["title"], 512) {
            st.replayed_title = Some(t.to_owned());
        }
        return;
    }
    if let Some(kind @ ("tool_call" | "tool_call_update")) = u["sessionUpdate"].as_str() {
        if let Some((_, activity)) = build_tool_and_activity(st, kind, u) {
            sink.emit_gen(generation, Event::ActivityTool(activity));
        }
        return;
    }
    let (role, key) = match u["sessionUpdate"].as_str() {
        Some("user_message_chunk") => ("user", "text"),
        Some("agent_message_chunk") => ("assistant", "text"),
        Some("agent_thought_chunk") => ("assistant", "thinking"),
        _ => return,
    };
    if u["content"]["type"] != "text" {
        return;
    }
    let Some(delta) = u["content"]["text"].as_str() else {
        return;
    };
    if st.replay.as_ref().is_some_and(|v| v["role"] != role) {
        sink.emit_gen(generation, Event::HistoryMessage(st.replay.take().unwrap()));
    }
    let msg = st
        .replay
        .get_or_insert_with(|| json!({"role":role,"text":"","thinking":""}));
    let mut s = msg[key].take().as_str().unwrap_or_default().to_owned();
    let mut n = delta.len().min(16_384usize.saturating_sub(s.len()));
    while !delta.is_char_boundary(n) {
        n -= 1;
    }
    s.push_str(&delta[..n]);
    msg[key] = json!(s);
    if n < delta.len() {
        msg[format!("{key}_truncated")] = json!(true);
    }
}

impl State {
    pub(super) fn context(&self) -> Value {
        let mut c = self.options.context();
        if self.usage_window_reported {
            if let Some(obj) = c.as_object_mut() {
                obj.remove("context_window");
            }
        }
        let mut supported = vec!["reset"];
        if self.caps["sessionCapabilities"]["list"].is_object()
            && (self.caps["loadSession"] == true
                || self.caps["sessionCapabilities"]["resume"].is_object())
        {
            supported.push("history");
        }
        for k in ["model", "mode"] {
            if self.options.by_category(k).is_some() {
                supported.push(k);
            }
        }
        if self
            .options
            .by_category("thought_level")
            .or_else(|| self.options.by_category("reasoning_effort"))
            .or_else(|| self.options.by_id("effort"))
            .is_some()
        {
            supported.push("effort");
        }
        if self.options.by_id("fast").is_some() {
            supported.push("fast");
        }
        if c["session_options"]
            .as_array()
            .is_some_and(|v| !v.is_empty())
        {
            supported.push("option");
        }
        if !self.agent_version.is_empty() {
            c["agent_version"] = json!(self.agent_version);
        }
        c["supported_controls"] = json!(supported);
        c
    }
}
impl Acp {
    pub(super) fn reset(&self) -> Result<(), String> {
        let old = {
            let st = self.0.state.lock().unwrap();
            if st.closed || st.turn.is_some() || st.hello.is_some() {
                return Err("session busy".into());
            }
            st.sid.clone().ok_or("no session")?
        };
        let m = self.0.call(
            "session/new",
            json!({"cwd":self.0.cwd,"mcpServers":[]}),
            HANDSHAKE,
        )?;
        let id = text_value(&m["sessionId"], 1024)
            .filter(|id| *id != old)
            .ok_or("provider did not confirm a new session")?;
        let mut st = self.0.state.lock().unwrap();
        if st.closed || st.sid.as_deref() != Some(&old) {
            return Err("session changed".into());
        }
        st.sid = Some(id.into());
        st.options = Options::initial(&m);
        st.replayed_title = None;
        st.tool_inputs.clear();
        st.tool_names.clear();
        st.tool_titles.clear();
        st.usage_window_reported = false;
        st.last_context_window = 0;
        self.0.emit(Event::Reset);
        let mut c = st.context();
        c["session_id"] = json!(id);
        self.0.emit(Event::Context(c));
        if let Some(t) = text_value(&m["title"], 512) {
            self.0.emit(Event::Title(t.into()));
        }
        Ok(())
    }
}
