use super::options::{Kind, Options};
use super::*;

pub(super) fn connect(harness: &str, cwd: &Path, sink: Sink) -> Result<Acp, String> {
    connect_with_gen(harness, cwd, sink, 0, false)
}

pub(super) fn connect_with_gen(
    harness: &str,
    cwd: &Path,
    sink: Sink,
    generation: u64,
    yolo: bool,
) -> Result<Acp, String> {
    let (pipe, out) = Pipe::spawn(crate::catalog::command_with_yolo(harness, yolo)?, cwd)?;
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
            supports_yolo: crate::catalog::supports_yolo_flag(harness),
            yolo,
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

#[allow(clippy::too_many_arguments)]
pub fn launch(
    harness: &str,
    cwd: &Path,
    sink: Sink,
    resume: Option<&str>,
    latest: bool,
    model: &str,
    mode: &str,
    extras: &[(String, String)],
) -> Result<Box<dyn Backend>, String> {
    launch_with_gen(
        harness, cwd, sink, 0, false, resume, latest, model, mode, extras,
    )
}

#[allow(clippy::too_many_arguments)]
pub fn launch_with_gen(
    harness: &str,
    cwd: &Path,
    sink: Sink,
    generation: u64,
    emit_reset: bool,
    resume: Option<&str>,
    latest: bool,
    model: &str,
    mode: &str,
    extras: &[(String, String)],
) -> Result<Box<dyn Backend>, String> {
    let yolo = mode.eq_ignore_ascii_case("yolo") && crate::catalog::supports_yolo_flag(harness);
    if mode.eq_ignore_ascii_case("yolo") && !yolo {
        return Err("unsupported launch options for provider".into());
    }
    let acp = connect_with_gen(harness, cwd, sink, generation, yolo)?;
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
        if emit_reset {
            acp.0.emit(Event::Reset);
        }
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
    acp.apply_desired_options(model, if yolo { "" } else { mode }, extras, false)?;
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
    strict_model: bool,
    mode: &str,
    extras: &[(String, String)],
) -> Result<(Box<dyn Backend>, String), String> {
    let yolo = mode.eq_ignore_ascii_case("yolo") && crate::catalog::supports_yolo_flag(harness);
    if mode.eq_ignore_ascii_case("yolo") && !yolo {
        return Err("unsupported permission mode for provider".into());
    }
    let acp = connect_with_gen(harness, cwd, sink, generation, yolo)?;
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
    // A strict resume must not apply options to an unexpected session or directory.
    if !allow_fresh_fallback
        && (sid != session_id || meta.get("cwd").is_some_and(|v| v.as_str() != cwd.to_str()))
    {
        return Err("ACP resume identity mismatch".into());
    }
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
    acp.apply_desired_options(model, if yolo { "" } else { mode }, extras, strict_model)?;
    Ok((Box::new(acp), sid))
}

impl Acp {
    fn apply_desired_options(
        &self,
        model: &str,
        mode: &str,
        extras: &[(String, String)],
        strict_model: bool,
    ) -> Result<(), String> {
        if !model.is_empty() {
            let (already_current, advertised) = {
                let st = self.0.state.lock().unwrap();
                match st.options.by_category("model") {
                    Some(opt) => (
                        opt.current == model,
                        opt.choices.iter().any(|c| c.0 == model),
                    ),
                    None => (false, false),
                }
            };
            if !already_current {
                if strict_model {
                    self.set_option("/model", model)?;
                } else if advertised {
                    let _ = self.set_option("/model", model);
                }
            }
        }
        let is_yolo = self.0.state.lock().unwrap().yolo;
        if !is_yolo && !mode.is_empty() {
            let should_apply = {
                let st = self.0.state.lock().unwrap();
                st.options
                    .by_category("mode")
                    .is_some_and(|o| o.current != mode && o.choices.iter().any(|c| c.0 == mode))
            };
            if should_apply {
                let _ = self.set_option("/mode", mode);
            }
        }
        for (key, val) in extras {
            if key.is_empty()
                || val.is_empty()
                || key.eq_ignore_ascii_case("model")
                || key.eq_ignore_ascii_case("mode")
            {
                continue;
            }
            let should_apply = {
                let st = self.0.state.lock().unwrap();
                st.options.by_id(key).is_some_and(|o| {
                    !o.category.eq_ignore_ascii_case("model")
                        && !o.category.eq_ignore_ascii_case("mode")
                        && o.current != *val
                        && o.choices.iter().any(|c| c.0 == *val)
                })
            };
            if should_apply {
                let _ = self.set_option("/option", &format!("{key} {val}"));
            }
        }
        if self.0.state.lock().unwrap().closed {
            return Err("ACP session closed".into());
        }
        Ok(())
    }
    pub(super) fn set_option(&self, cmd: &str, arg: &str) -> Result<(), String> {
        let (sid, opt, val) = {
            let st = self.0.state.lock().unwrap();
            if st.closed || st.turn.is_some() || st.hello.is_some() {
                return Err("ACP session closed or busy".into());
            }
            if cmd == "/mode" && st.yolo {
                return Err("reload session to leave YOLO mode".into());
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
        if let Some(update) = session_summary_update(u) {
            sink.emit_gen(generation, update);
        }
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
        let can_reload = self.supports_resume || self.caps["loadSession"] == true;
        let supports_yolo = self.supports_yolo;
        if can_reload {
            supported.push("reload");
        }
        if supports_yolo {
            supported.push("yolo");
        }
        if self.yolo {
            c["permission_mode"] = json!("yolo");
            if !supported.contains(&"mode") {
                supported.push("mode");
            }
            if !c["session_options"].is_array() {
                c["session_options"] = json!([]);
            }
            let arr = c["session_options"].as_array_mut().unwrap();
            if let Some(opt) = arr
                .iter_mut()
                .find(|o| o["category"] == "mode" || o["id"] == "mode")
            {
                opt["current_value"] = json!("yolo");
                if !opt["choices"].is_array() {
                    opt["choices"] = json!([]);
                }
                let choices = opt["choices"].as_array_mut().unwrap();
                if !choices.iter().any(|ch| ch["value"] == "yolo") {
                    choices.push(json!({"value": "yolo", "name": "YOLO"}));
                }
            } else {
                arr.push(json!({
                    "id": "mode",
                    "name": "mode",
                    "category": "mode",
                    "current_value": "yolo",
                    "choices": [
                        {"value": "default", "name": "Default"},
                        {"value": "yolo", "name": "YOLO"}
                    ]
                }));
            }
        } else if supports_yolo && can_reload {
            if !c["session_options"].is_array() {
                c["session_options"] = json!([]);
            }
            let arr = c["session_options"].as_array_mut().unwrap();
            if let Some(opt) = arr
                .iter_mut()
                .find(|o| o["category"] == "mode" || o["id"] == "mode")
            {
                if !opt["choices"].is_array() {
                    opt["choices"] = json!([]);
                }
                let choices = opt["choices"].as_array_mut().unwrap();
                if !choices.iter().any(|ch| ch["value"] == "yolo") {
                    choices.push(json!({"value": "yolo", "name": "YOLO"}));
                }
            } else {
                if !supported.contains(&"mode") {
                    supported.push("mode");
                }
                arr.push(json!({
                    "id": "mode",
                    "name": "mode",
                    "category": "mode",
                    "current_value": "default",
                    "choices": [
                        {"value": "default", "name": "Default"},
                        {"value": "yolo", "name": "YOLO"}
                    ]
                }));
            }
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
        let (old, prev_model, prev_mode, prev_extras) = {
            let st = self.0.state.lock().unwrap();
            if st.closed || st.turn.is_some() || st.hello.is_some() {
                return Err("session busy".into());
            }
            let old = st.sid.clone().ok_or("no session")?;
            let prev_model = st
                .options
                .by_category("model")
                .map(|o| o.current.clone())
                .unwrap_or_default();
            let prev_mode = st
                .options
                .by_category("mode")
                .map(|o| o.current.clone())
                .unwrap_or_default();
            let prev_extras: Vec<(String, String)> = st.options.context()["session_options"]
                .as_array()
                .into_iter()
                .flatten()
                .filter_map(|o| {
                    let id = o["id"].as_str().filter(|s| !s.is_empty())?;
                    let cat = o["category"].as_str().unwrap_or("");
                    if id.eq_ignore_ascii_case("model")
                        || id.eq_ignore_ascii_case("mode")
                        || cat.eq_ignore_ascii_case("model")
                        || cat.eq_ignore_ascii_case("mode")
                    {
                        return None;
                    }
                    let val = o["current_value"].as_str().filter(|s| !s.is_empty())?;
                    Some((id.to_owned(), val.to_owned()))
                })
                .collect();
            (old, prev_model, prev_mode, prev_extras)
        };
        let m = self.0.call(
            "session/new",
            json!({"cwd":self.0.cwd,"mcpServers":[]}),
            HANDSHAKE,
        )?;
        let id = text_value(&m["sessionId"], 1024)
            .filter(|id| *id != old)
            .ok_or("provider did not confirm a new session")?;
        {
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
        }
        self.apply_desired_options(&prev_model, &prev_mode, &prev_extras, false)?;
        Ok(())
    }
}
