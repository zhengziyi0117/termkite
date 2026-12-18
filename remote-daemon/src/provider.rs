//! Minimal ACP v1 adapter. Fresh, text-only sessions; native Codex is deliberately not an ACP route.
mod approval;
mod history;
mod options;
mod question;
mod setup;
pub use history::list as list_history;
use setup::connect;
pub use setup::launch;
pub(crate) mod wire;
use crate::api::{Backend, Event, Sink};
use approval::{cancelled, Request};
use serde_json::{json, Value};
use std::{
    collections::VecDeque,
    path::{Path, PathBuf},
    sync::{mpsc, Arc, Mutex},
    thread,
    time::{Duration, Instant},
};
use wire::Pipe;

const MAX_PENDING: usize = 32;
const HANDSHAKE: Duration = Duration::from_secs(12);
const CANCEL_TIMEOUT: Duration = Duration::from_secs(10);
type PendingCall = (u64, mpsc::SyncSender<Result<Value, String>>);
struct State {
    sid: Option<String>,
    caps: Value,
    options: options::Options,
    loading: Option<String>,
    replay: Option<Value>,
    supports_close: bool,
    hello: Option<PendingCall>,
    next: u64,
    turn: Option<u64>,
    cancelling: Option<Instant>,
    pending: VecDeque<Request>,
    question: Option<question::Hint>,
    closed: bool,
}
struct Inner {
    sink: Sink,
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
fn detail(v: &Value) -> String {
    match v {
        Value::Null => String::new(),
        Value::String(s) => s.clone(),
        other => other.to_string(),
    }
}

impl Inner {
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
            self.sink.emit(Event::Resolved(p.key));
        }
        self.sink.emit(Event::Closed);
    }
    fn clear_pending(&self, st: &mut State) -> Result<(), String> {
        let mut delivered = Ok(());
        for req in st.pending.drain(..) {
            if delivered.is_ok() {
                delivered = self.pipe.send(&cancelled(&req.rpc));
            }
            self.sink.emit(Event::Resolved(req.key));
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
                    setup::replay(&mut st, &self.sink, u);
                } else if st.sid.is_some() && p["sessionId"].as_str() == st.sid.as_deref() {
                    match u["sessionUpdate"].as_str() {
                        Some("config_option_update") if u["configOptions"].is_array() => {
                            st.options.replace_config(&u["configOptions"]);
                            self.sink.emit(Event::Context(st.context()));
                        }
                        Some("current_mode_update") => {
                            if let Some(id) = text_value(&u["currentModeId"], 256) {
                                st.options.set_legacy(options::Kind::Mode, id);
                                self.sink.emit(Event::Context(st.context()));
                            }
                        }
                        Some("usage_update") if self.active(&st, p) => {
                            let mut ctx = json!({});
                            if let Some(n) = u["used"].as_u64() {
                                ctx["context_tokens"] = json!(n);
                            }
                            if let Some(n) = u["size"].as_u64().filter(|n| *n > 0) {
                                ctx["context_window"] = json!(n);
                            }
                            self.sink.emit(Event::Context(ctx));
                        }
                        _ if self.active(&st, p) => {
                            self.question_update(&mut st, u);
                            self.update(u);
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
        st.cancelling = None;
        self.clear_pending(&mut st)?;
        match result.ok().as_ref().and_then(|v| v["stopReason"].as_str()) {
            Some("end_turn") => {
                self.offer_question(&mut st);
                self.sink.emit(Event::Finished);
            }
            Some("cancelled") => {
                self.clear_question(&mut st);
                self.sink.emit(Event::Finished);
            }
            _ => {
                self.clear_question(&mut st);
                self.sink.emit(Event::Failed);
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
        self.sink.emit(Event::Approval(dto));
        Ok(())
    }
    fn update(&self, u: &Value) {
        let kind = u["sessionUpdate"].as_str().unwrap_or("");
        match kind {
            "agent_message_chunk" | "agent_thought_chunk" if u["content"]["type"] == "text" => {
                if let Some(s) = u["content"]["text"].as_str().filter(|s| !s.is_empty()) {
                    self.sink.emit(if kind == "agent_message_chunk" {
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
                    self.sink.emit(Event::Plan(rows.join("\n")));
                }
            }
            "tool_call" | "tool_call_update" => {
                if let Some(id) = text_value(&u["toolCallId"], 1024) {
                    let mut out = json!({"id":id});
                    if let Some(v) = u["name"]
                        .as_str()
                        .or_else(|| u["kind"].as_str())
                        .or_else(|| u["title"].as_str())
                    {
                        out["name"] = json!(v);
                    }
                    if let Some(v) = u["title"].as_str() {
                        out["summary"] = json!(v);
                    }
                    if let Some(v) = u.get("rawInput").or_else(|| u.get("args")) {
                        out["input_detail"] = json!(detail(v));
                    }
                    if let Some(v) = u.get("rawOutput").or_else(|| u.get("content")) {
                        out["output_detail"] = json!(detail(v));
                    }
                    if let Some(v) = u["status"].as_str() {
                        out["status"] = json!(match v {
                            "pending" | "in_progress" | "running" => "running",
                            "completed" | "done" => "done",
                            "failed" | "error" | "cancelled" => "error",
                            _ => "unknown",
                        });
                    } else if kind == "tool_call" {
                        out["status"] = json!("running");
                    }
                    self.sink.emit(Event::Tool(out));
                }
            }
            _ => {}
        }
    }
}

impl Backend for Acp {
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
        self.0.sink.emit(Event::Resolved(req.key));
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
            self.0.sink.emit(Event::Resolved(req.key));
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
