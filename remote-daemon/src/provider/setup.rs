use super::options::{Kind, Options};
use super::*;

pub(super) fn connect(harness: &str, cwd: &Path, sink: Sink) -> Result<Acp, String> {
    let (pipe, out) = Pipe::spawn(crate::catalog::command(harness)?, cwd)?;
    let inner = Arc::new(Inner {
        sink,
        harness: harness.into(),
        cwd: cwd.into(),
        pipe,
        state: Mutex::new(State {
            sid: None,
            caps: Value::Null,
            options: Options::default(),
            loading: None,
            replay: None,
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
    let hello = acp.0.call(
        "initialize",
        json!({"protocolVersion":1,"clientCapabilities":{},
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
        st.supports_close = st.caps["sessionCapabilities"]["close"].is_object();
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
    let meta = if let Some(id) = &chosen {
        let cmd = {
            let mut st = acp.0.state.lock().unwrap();
            let cmd = if st.caps["loadSession"] == true {
                "session/load"
            } else if st.caps["sessionCapabilities"]["resume"].is_object() {
                "session/resume"
            } else {
                return Err("provider cannot resume".into());
            };
            st.loading = Some(id.clone());
            cmd
        };
        acp.0.call(
            cmd,
            json!({"sessionId":id,"cwd":cwd,"mcpServers":[]}),
            HANDSHAKE,
        )?
    } else {
        acp.0
            .call("session/new", json!({"cwd":cwd,"mcpServers":[]}), HANDSHAKE)?
    };
    let sid = match (meta.get("sessionId"), chosen.as_deref()) {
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
            acp.0.sink.emit(Event::HistoryMessage(v));
        }
        st.options = Options::initial(&meta);
        st.sid = Some(sid.clone());
        let mut ctx = st.context();
        ctx["session_id"] = json!(sid);
        acp.0.sink.emit(Event::Context(ctx));
    }
    if !model.is_empty() {
        acp.set_option("/model", model)?
    }
    if !matches!(mode, "" | "default") {
        acp.set_option("/mode", mode)?
    }
    Ok(Box::new(acp))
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
                        .or_else(|| st.options.by_category("reasoning_effort")),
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
            self.0.sink.emit(Event::Context(st.context()));
            if !st
                .options
                .by_id(&opt.id)
                .is_some_and(|o| o.kind == Kind::Config && o.current == val)
            {
                return Err("provider did not confirm selected value".into());
            }
        } else {
            st.options.set_legacy(opt.kind, &val);
            self.0.sink.emit(Event::Context(st.context()));
        }
        Ok(())
    }
}

pub(super) fn replay(st: &mut State, sink: &Sink, u: &Value) {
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
        sink.emit(Event::HistoryMessage(st.replay.take().unwrap()));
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
        st.tool_inputs.clear();
        st.tool_names.clear();
        st.tool_titles.clear();
        self.0.sink.emit(Event::Reset);
        let mut c = st.context();
        c["session_id"] = json!(id);
        self.0.sink.emit(Event::Context(c));
        Ok(())
    }
}
