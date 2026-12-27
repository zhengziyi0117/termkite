//! Minimal ACP v1 adapter. Fresh, text-only sessions; native Codex is deliberately not an ACP route.
mod approval;
mod history;
mod options;
mod question;
mod setup;
pub use history::list as list_history;
use setup::connect;
pub use setup::{launch, launch_with_gen, reload};
pub(crate) mod wire;
use crate::activities::{
    clip_utf8_bytes, extract_content_text, fit_tool_wire, resolve_acp_tool_name, ActivityToolEvent,
};
use crate::api::{Backend, Event, Sink};
use approval::{cancelled, Request};
use serde_json::{json, Value};
use std::{
    collections::{HashMap, VecDeque},
    path::{Path, PathBuf},
    sync::{
        atomic::{AtomicBool, Ordering},
        mpsc, Arc, Mutex,
    },
    thread,
    time::{Duration, Instant},
};
use wire::Pipe;

const MAX_PENDING: usize = 32;
const MAX_TOOL_META: usize = 256;
const HANDSHAKE: Duration = Duration::from_secs(12);
const CANCEL_TIMEOUT: Duration = Duration::from_secs(10);
type PendingCall = (u64, mpsc::SyncSender<Result<Value, String>>);
struct State {
    sid: Option<String>,
    caps: Value,
    options: options::Options,
    loading: Option<String>,
    suppress_replay: bool,
    replay: Option<Value>,
    replayed_title: Option<String>,
    agent_version: String,
    supports_yolo: bool,
    yolo: bool,
    supports_resume: bool,
    supports_close: bool,
    hello: Option<PendingCall>,
    next: u64,
    turn: Option<u64>,
    cancelling: Option<Instant>,
    pending: VecDeque<Request>,
    question: Option<question::Hint>,
    tool_inputs: HashMap<String, Value>,
    tool_names: HashMap<String, String>,
    tool_titles: HashMap<String, String>,
    usage_window_reported: bool,
    last_context_window: u64,
    closed: bool,
}
struct Inner {
    sink: Sink,
    generation: u64,
    can_reload: AtomicBool,
    harness: String,
    cwd: PathBuf,
    pipe: Pipe,
    state: Mutex<State>,
}
struct Acp(Arc<Inner>);

fn request(id: u64, method: &str, params: Value) -> Value {
    json!({"jsonrpc":"2.0","id":id,"method":method,"params":params})
}
fn rpc_id(id: &Value) -> bool {
    id.is_i64()
        || id.is_u64()
        || id
            .as_str()
            .is_some_and(|s| !s.is_empty() && s.len() <= 1024)
}
fn text_value(v: &Value, max: usize) -> Option<&str> {
    v.as_str()
        .filter(|s| !s.trim().is_empty() && s.len() <= max)
}
// Optional ACP session_info_update extensions. Never infer a recap from chat text.
pub(crate) fn session_summary_update(info: &Value) -> Option<Event> {
    let mut ctx = serde_json::Map::new();
    for key in ["recap", "summary"] {
        if let Some(text) = info[key].as_str() {
            ctx.insert(key.into(), json!(clip_utf8_bytes(text.trim(), 2048)));
        }
    }
    (!ctx.is_empty()).then_some(Event::Context(Value::Object(ctx)))
}
fn detail(v: &Value) -> String {
    match v {
        Value::Null => String::new(),
        Value::String(s) => s.clone(),
        other => other.to_string(),
    }
}
fn cap_insert<V>(map: &mut HashMap<String, V>, key: &str, value: V) {
    if !map.contains_key(key) && map.len() >= MAX_TOOL_META {
        if let Some(old) = map.keys().next().cloned() {
            map.remove(&old);
        }
    }
    map.insert(key.to_owned(), value);
}
fn is_generic_tool_name(name: &str) -> bool {
    matches!(
        name.trim().to_lowercase().as_str(),
        "" | "tool" | "other" | "execute" | "think"
    )
}
fn subagent_summary(raw_in: Option<&Value>) -> Option<String> {
    let map = raw_in.and_then(Value::as_object)?;
    let role = map.get("Role").and_then(Value::as_str)?.trim();
    if role.is_empty() {
        return None;
    }
    let role_one = role.lines().collect::<Vec<_>>().join(" ");
    let tname = map
        .get("TypeName")
        .and_then(Value::as_str)
        .map(str::trim)
        .unwrap_or("");
    if tname.is_empty() {
        Some(role_one)
    } else {
        Some(format!("{role_one} ({tname})"))
    }
}

impl Inner {
    fn emit(&self, event: Event) {
        self.sink.emit_gen(self.generation, event);
    }
    fn send_prompt(&self, st: &mut State, text: &str) -> Result<(), String> {
        if text.trim().is_empty() || text.len() > 128 * 1024 {
            return Err("empty or oversized prompt".into());
        }
        if st.closed || st.turn.is_some() || st.question.is_some() {
            return Err("ACP session closed or busy".into());
        }
        let sid = st.sid.as_ref().ok_or("ACP not ready")?;
        let id = st.next;
        let req = request(
            id,
            "session/prompt",
            json!({"sessionId":sid,"prompt":[{"type":"text","text":text}]}),
        );
        st.next += 1;
        st.turn = Some(id);
        if let Err(e) = self.pipe.send(&req) {
            st.turn = None;
            return Err(e);
        }
        Ok(())
    }
    fn call(&self, method: &str, params: Value, timeout: Duration) -> Result<Value, String> {
        let (tx, rx) = mpsc::sync_channel(1);
        {
            let mut st = self.state.lock().unwrap();
            if st.closed || st.hello.is_some() {
                return Err("ACP handshake unavailable".into());
            }
            let id = st.next;
            st.next += 1;
            st.hello = Some((id, tx));
            self.pipe.send(&request(id, method, params))?;
        }
        match rx.recv_timeout(timeout) {
            Ok(res) => res,
            Err(_) => {
                self.end();
                Err("ACP request timed out or closed".into())
            }
        }
    }
    fn end(&self) {
        self.pipe.stop();
        let mut st = self.state.lock().unwrap();
        if st.closed {
            return;
        }
        st.closed = true;
        self.clear_question(&mut st);
        st.hello.take();
        st.turn.take();
        for p in st.pending.drain(..) {
            self.emit(Event::Resolved(p.key));
        }
        self.emit(Event::Closed);
    }
    fn clear_pending(&self, st: &mut State) -> Result<(), String> {
        let mut delivered = Ok(());
        for req in st.pending.drain(..) {
            if delivered.is_ok() {
                delivered = self.pipe.send(&cancelled(&req.rpc));
            }
            self.emit(Event::Resolved(req.key));
        }
        delivered
    }
    fn incoming(&self, msg: Value) -> Result<(), String> {
        let mut st = self.state.lock().unwrap();
        if st.closed {
            return Err("closed".into());
        }
        if let Some(method) = msg.get("method") {
            let method = method.as_str().ok_or("malformed ACP method")?;
            if msg.get("result").is_some() || msg.get("error").is_some() {
                return Err("malformed ACP frame".into());
            }
            let p = &msg["params"];
            if let Some(id) = msg.get("id") {
                if !rpc_id(id) {
                    return Err("invalid callback ID".into());
                }
                if method == "session/request_permission" {
                    return self.permission(&mut st, id, p);
                }
                return self.pipe.send(&json!({"jsonrpc":"2.0","id":id,"error":{"code":-32601,"message":"Unsupported client capability"}}));
            }
            if method == "session/update" {
                let u = &p["update"];
                if st.loading.is_some() && p["sessionId"].as_str() == st.loading.as_deref() {
                    setup::replay(&mut st, &self.sink, self.generation, u);
                } else if st.sid.is_some() && p["sessionId"].as_str() == st.sid.as_deref() {
                    match u["sessionUpdate"].as_str() {
                        Some("config_option_update") if u["configOptions"].is_array() => {
                            st.options.replace_config(&u["configOptions"]);
                            self.emit(Event::Context(st.context()));
                        }
                        Some("current_mode_update") => {
                            if let Some(id) = text_value(&u["currentModeId"], 256) {
                                st.options.set_legacy(options::Kind::Mode, id);
                                self.emit(Event::Context(st.context()));
                            }
                        }
                        Some("session_info_update") => {
                            if let Some(update) = session_summary_update(u) {
                                self.emit(update);
                            }
                            if let Some(t) = text_value(&u["title"], 512) {
                                self.emit(Event::Title(t.into()));
                            }
                        }
                        Some("usage_update") => {
                            let mut ctx = json!({});
                            let used = u["used"].as_u64();
                            let size = u["size"].as_u64().filter(|n| *n > 0);
                            if let Some(n) = size {
                                st.usage_window_reported = true;
                                st.last_context_window = n;
                                ctx["context_window"] = json!(n);
                            }
                            let eff_window = size
                                .or_else(|| {
                                    (st.last_context_window > 0).then_some(st.last_context_window)
                                })
                                .or_else(|| st.options.configured_context_window());
                            if let Some(n) = used {
                                ctx["context_tokens"] = json!(n);
                                if let Some(w) = eff_window.filter(|w| *w > 0) {
                                    ctx["context_window"] = json!(w);
                                    ctx["context_percent"] = json!((100 * n / w).min(100));
                                }
                            }
                            if !ctx.as_object().is_some_and(|m| m.is_empty()) {
                                self.emit(Event::Context(ctx));
                            }
                        }
                        Some("user_message_chunk") if u["content"]["type"] == "text" => {
                            if let Some(s) = u["content"]["text"].as_str() {
                                if s.contains("[Message]") && s.contains("sender=") {
                                    self.emit(Event::ActivitySystemMessage(s.into()));
                                }
                            }
                        }
                        _ if self.active(&st, p) => {
                            self.question_update(&mut st, u);
                            self.update(&mut st, u);
                        }
                        Some(kind @ ("tool_call" | "tool_call_update"))
                            if st.turn.is_none() && st.cancelling.is_none() =>
                        {
                            if let Some((_, activity)) = build_tool_and_activity(&mut st, kind, u) {
                                self.emit(Event::ActivityTool(activity));
                            }
                        }
                        _ => {}
                    }
                }
            }
            return Ok(());
        }
        let Some(id) = msg["id"].as_u64() else {
            return Ok(());
        };
        let result = match (msg.get("result"), msg.get("error")) {
            (Some(v), None) if v.is_object() => Ok(v.clone()),
            _ => Err("ACP provider rejected or malformed request".into()),
        };
        if st.hello.as_ref().is_some_and(|h| h.0 == id) {
            let (_, done) = st.hello.take().unwrap();
            let _ = done.send(result);
            return Ok(());
        }
        if st.turn != Some(id) {
            return Ok(());
        }
        st.turn = None;
        let interrupted = st.cancelling.take().is_some();
        self.clear_pending(&mut st)?;
        match result.ok().as_ref().and_then(|v| v["stopReason"].as_str()) {
            Some("end_turn") if !interrupted => {
                self.offer_question(&mut st);
                self.emit(Event::Finished);
            }
            Some("cancelled" | "end_turn") => {
                self.clear_question(&mut st);
                self.emit(Event::Interrupted);
            }
            _ => {
                self.clear_question(&mut st);
                self.emit(Event::Failed);
            }
        }
        Ok(())
    }

    fn active(&self, st: &State, p: &Value) -> bool {
        st.turn.is_some()
            && st.cancelling.is_none()
            && st.sid.is_some()
            && p["sessionId"].as_str() == st.sid.as_deref()
    }
    fn permission(&self, st: &mut State, id: &Value, p: &Value) -> Result<(), String> {
        // Two live calls with an identical native ID cannot be answered unambiguously.
        // Terminate the provider; do not send a choice intended for one to the other.
        if st.pending.iter().any(|r| &r.rpc == id) {
            return Err("duplicate ACP permission ID".into());
        }
        let tc = &p["toolCall"];
        let title = text_value(&tc["title"], 8192).unwrap_or_default();
        let tool = text_value(&tc["name"], 1024)
            .or_else(|| text_value(&tc["kind"], 1024))
            .unwrap_or("Tool");
        let input = tc
            .get("rawInput")
            .or_else(|| tc.get("args"))
            .map(detail)
            .unwrap_or_default();
        // A live user decision must have an identifiable action to review; do not truncate its arguments.
        if !self.active(st, p)
            || st.pending.len() >= MAX_PENDING
            || !tc.is_object()
            || text_value(&tc["toolCallId"], 1024).is_none()
            || (title.is_empty() && input.is_empty())
            || input.len() > 32768
            || tc
                .get("title")
                .is_some_and(|t| t.as_str().is_some_and(|s| s.len() > 8192))
        {
            return self.pipe.send(&cancelled(id));
        }
        let key = format!("acp:{}:{}", self.sink.target(), st.next);
        st.next += 1;
        let Some(req) = p["options"]
            .as_array()
            .and_then(|opts| approval::create(key.clone(), id.clone(), opts))
        else {
            return self.pipe.send(&cancelled(id));
        };
        let now = approval::wall_ms();
        let dto = json!({"request_id":key,"harness":self.harness,"target_id":self.sink.target(),
            "session_id":st.sid,"cwd":self.cwd,"tool_name":tool,"summary":if title.is_empty(){tool}else{title},
            "input_detail":input,"created_at_ms":now,"expires_at_ms":now+approval::TTL.as_millis() as u64});
        // Never queue a head-of-line request that cannot fit the host approval card.
        if dto.to_string().len() > 16_384 {
            return self.pipe.send(&cancelled(id));
        }
        st.pending.push_back(req);
        self.emit(Event::Approval(dto));
        Ok(())
    }
    fn update(&self, st: &mut State, u: &Value) {
        let kind = u["sessionUpdate"].as_str().unwrap_or("");
        match kind {
            "agent_message_chunk" | "agent_thought_chunk" if u["content"]["type"] == "text" => {
                if let Some(s) = u["content"]["text"].as_str().filter(|s| !s.is_empty()) {
                    self.emit(if kind == "agent_message_chunk" {
                        Event::Text(s.into())
                    } else {
                        Event::Thought(s.into())
                    });
                }
            }
            "plan" => {
                let rows: Vec<String> = u["entries"]
                    .as_array()
                    .into_iter()
                    .flatten()
                    .take(64)
                    .filter_map(|e| {
                        let t = text_value(&e["content"], 2048)
                            .or_else(|| text_value(&e["title"], 2048))?;
                        Some(match e["status"].as_str() {
                            Some("completed" | "complete" | "done") => format!("- [x] {t}"),
                            Some("in_progress" | "running") => format!("- [ ] **{t}**"),
                            _ => format!("- [ ] {t}"),
                        })
                    })
                    .collect();
                if !rows.is_empty() {
                    self.emit(Event::Plan(rows.join("\n")));
                }
            }
            "tool_call" | "tool_call_update" => {
                if let Some((out, activity)) = build_tool_and_activity(st, kind, u) {
                    self.emit(Event::Tool {
                        tool: out,
                        activity: Some(activity),
                    });
                }
            }
            _ => {}
        }
    }
}

fn build_tool_and_activity(
    st: &mut State,
    kind: &str,
    u: &Value,
) -> Option<(Value, ActivityToolEvent)> {
    let id = text_value(&u["toolCallId"], 1024)?;
    let raw_in = u
        .get("rawInput")
        .filter(|v| !v.is_null() && **v != json!(false))
        .or_else(|| u.get("args"));
    if let Some(v) = raw_in.filter(|v| v.is_object()) {
        cap_insert(&mut st.tool_inputs, id, v.clone());
    }
    let raw_in_eff = raw_in.or_else(|| st.tool_inputs.get(id));
    let resolved = resolve_acp_tool_name(u, raw_in_eff);
    let prev_name = st.tool_names.get(id).cloned().unwrap_or_default();
    let effective_name = if !is_generic_tool_name(&prev_name) && is_generic_tool_name(&resolved) {
        prev_name
    } else {
        if !resolved.is_empty() {
            cap_insert(&mut st.tool_names, id, resolved.clone());
        }
        resolved
    };
    if let Some(t) = u["title"].as_str().map(str::trim).filter(|s| !s.is_empty()) {
        cap_insert(&mut st.tool_titles, id, t.to_owned());
    }
    let effective_title = st.tool_titles.get(id).cloned().unwrap_or_default();
    let summary = if effective_name.eq_ignore_ascii_case("invoke_subagent")
        && matches!(
            effective_title.to_lowercase().as_str(),
            "" | "invoke_subagent" | "subagent" | "other"
        ) {
        subagent_summary(raw_in_eff).unwrap_or_else(|| effective_title.clone())
    } else {
        effective_title.clone()
    };
    let raw_out = u.get("rawOutput").or_else(|| u.get("content"));
    let out_text = raw_out.map(extract_content_text).unwrap_or_default();

    let mut out = json!({"id":id});
    if !effective_name.is_empty() {
        out["name"] = json!(clip_utf8_bytes(&effective_name, 256));
    }
    if !summary.is_empty() {
        out["summary"] = json!(clip_utf8_bytes(&summary, 256));
    }
    if let Some(v) = raw_in {
        out["input_detail"] = json!(clip_utf8_bytes(&detail(v), 1500));
    }
    if let Some(v) = raw_out {
        let wire_out = if out_text.is_empty() {
            detail(v)
        } else {
            out_text.clone()
        };
        out["output_detail"] = json!(clip_utf8_bytes(&wire_out, 4096));
    }
    let eff_status = if let Some(v) = u["status"].as_str() {
        match v {
            "pending" | "in_progress" | "running" => "running",
            "completed" | "done" => "done",
            "failed" | "error" | "cancelled" => "error",
            _ => "unknown",
        }
    } else if kind == "tool_call" {
        "running"
    } else {
        ""
    };
    if !eff_status.is_empty() {
        out["status"] = json!(eff_status);
    }
    fit_tool_wire(&mut out);
    let activity = ActivityToolEvent {
        call_id: id.to_owned(),
        name: effective_name,
        title: effective_title,
        raw_input: raw_in_eff.cloned(),
        output_text: out_text,
        status: eff_status.to_owned(),
    };
    Some((out, activity))
}

impl Backend for Acp {
    fn supports_reload(&self) -> bool {
        self.0.can_reload.load(Ordering::Acquire)
    }
    fn control(&self, command: &str, arg: &str) -> Result<(), String> {
        if matches!(command, "/new" | "/clear" | "/reset") && arg.is_empty() {
            return self.reset();
        }
        self.set_option(command, arg)
    }
    fn prompt(&self, text: &str) -> Result<(), String> {
        let mut st = self.0.state.lock().unwrap();
        self.0.send_prompt(&mut st, text)
    }
    fn answer(&self, key: &str, answers: Option<&Value>) -> Result<(), String> {
        self.answer_question(key, answers)
    }
    fn respond(&self, key: &str, allow: bool) -> Result<(), String> {
        let mut st = self.0.state.lock().unwrap();
        if st.closed
            || st.cancelling.is_some()
            || st.turn.is_none()
            || !st.pending.front().is_some_and(|r| r.key == key)
        {
            return Err("stale ACP permission request".into());
        }
        let req = st.pending.pop_front().unwrap();
        let (msg, delivered) = req.resolve(allow);
        let write = self.0.pipe.send(&msg);
        self.0.emit(Event::Resolved(req.key));
        write?;
        if delivered {
            Ok(())
        } else {
            Err("expired or no matching one-time permission".into())
        }
    }
    fn cancel(&self) -> Result<(), String> {
        let mut st = self.0.state.lock().unwrap();
        if st.closed || st.turn.is_none() || st.cancelling.is_some() {
            return Err("no active ACP turn".into());
        }
        self.0.clear_question(&mut st);
        st.cancelling = Some(Instant::now());
        self.0.pipe.send(
            &json!({"jsonrpc":"2.0","method":"session/cancel","params":{"sessionId":st.sid}}),
        )?;
        self.0.clear_pending(&mut st)
    }
    fn close(&self) {
        let close = {
            let mut st = self.0.state.lock().unwrap();
            if st.closed {
                return;
            }
            // Taking the native session and its turn stops new prompts/approvals even while
            // an optional graceful close is in flight. For active turns tear down directly.
            let sid = st.sid.take();
            let idle = st.turn.take().is_none() && st.pending.is_empty();
            if idle && st.supports_close {
                sid
            } else {
                None
            }
        };
        if let Some(sid) = close {
            let _ = self.0.call(
                "session/close",
                json!({"sessionId":sid}),
                Duration::from_millis(500),
            );
        }
        self.0.end();
    }
    fn tick(&self) {
        let mut st = self.0.state.lock().unwrap();
        if st.closed {
            return;
        }
        if st.cancelling.is_some_and(|t| t.elapsed() >= CANCEL_TIMEOUT) {
            drop(st);
            self.close();
            return;
        }
        self.0.expire_question(&mut st);
        while st.pending.front().is_some_and(|r| r.expired()) {
            let req = st.pending.pop_front().unwrap();
            let sent = self.0.pipe.send(&req.resolve(false).0);
            self.0.emit(Event::Resolved(req.key));
            if sent.is_err() {
                break;
            }
        }
    }
}
impl Drop for Acp {
    fn drop(&mut self) {
        self.close();
    }
}
