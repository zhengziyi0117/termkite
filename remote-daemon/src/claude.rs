//! Native Claude Code stream-json; never routed through ACP, a PTY, or a hook.
mod history;
mod native;
use crate::activities::{clip_utf8_bytes, extract_content_text, fit_tool_wire, ActivityToolEvent};
use crate::api::{Backend, Event, Sink};
use crate::provider::wire::{receive_object, Pipe};
use serde_json::{json, Value};
use std::{
    collections::{HashMap, HashSet, VecDeque},
    path::{Path, PathBuf},
    sync::{Arc, Mutex},
    thread,
    time::{Duration, Instant},
};

const TTL: Duration = Duration::from_secs(600);
const CANCEL_TIMEOUT: Duration = Duration::from_secs(10);
const MAX_PENDING: usize = 32;
const MAX_NATIVE_IDS: usize = 4096;
const ARGS: &[&str] = &[
    "--print",
    "--input-format",
    "stream-json",
    "--output-format",
    "stream-json",
    "--verbose",
    "--include-partial-messages",
    "--permission-mode",
    "default",
    "--permission-prompt-tool",
    "stdio",
];

struct Permit {
    key: String,
    native: String,
    input: Value,
    expires: Instant,
}
#[derive(Default)]
struct Turn {
    active: bool,
    has_text: bool,
    last_context: Option<u64>,
    questions: VecDeque<(Permit, Value)>,
    cancelling: Option<Instant>,
    seen: HashSet<String>,
    pending: VecDeque<Permit>,
    // Indices in the current API message for which partial content was already delivered.
    text: HashSet<u64>,
    thought: HashSet<u64>,
    tool_meta: HashMap<String, (String, Option<Value>)>,
}
#[derive(Default)]
struct Session {
    sid: String,
    expected: Option<String>,
    verified_resume: Option<std::sync::mpsc::SyncSender<bool>>,
    claim: Option<history::Claim>,
    native: native::Native,
    turn: Turn,
    closed: bool,
}
struct Inner {
    sink: Sink,
    cwd: PathBuf,
    io: Pipe,
    state: Mutex<Session>,
}
struct Claude(Arc<Inner>);

fn symbol(v: &Value, max: usize) -> Option<&str> {
    v.as_str()
        .filter(|s| !s.trim().is_empty() && s.len() <= max && !s.chars().any(char::is_control))
}
fn unique(target: &str) -> Result<String, String> {
    let mut id = [0; 16];
    getrandom::fill(&mut id).map_err(|_| "host randomness unavailable")?;
    Ok(format!("claude:{target}:{:032x}", u128::from_ne_bytes(id)))
}
fn response(id: &str, body: Value) -> Value {
    json!({"type":"control_response","response":{"subtype":"success","request_id":id,"response":body}})
}
fn denied(id: &str) -> Value {
    response(
        id,
        json!({"behavior":"deny","message":"Not approved by TermKite"}),
    )
}
impl Permit {
    fn decide(self, allow: bool, now: Instant) -> (Value, bool) {
        let expired = now >= self.expires;
        if allow && !expired {
            // Echo only the exact request the user reviewed. No persisted rules or scope changes.
            (
                response(
                    &self.native,
                    json!({"behavior":"allow","updatedInput":self.input}),
                ),
                true,
            )
        } else {
            (denied(&self.native), !expired)
        }
    }
}
fn display(v: &Value) -> String {
    match v {
        Value::String(s) => s.clone(),
        Value::Null => String::new(),
        v => v.to_string(),
    }
}

// A dedicated child pipe supplies provenance for control requests (which need not have
// a session_id). Pin the native ID from system/init, not from arbitrary event content.
fn local(session: &mut Session, ev: &Value) -> bool {
    if ev["type"] == "system" && ev["subtype"] == "init" {
        if let Some(sid) = symbol(&ev["session_id"], 512) {
            if session.sid.is_empty() {
                session.sid = sid.to_owned();
            }
        }
    }
    !session.sid.is_empty() && (ev.get("session_id").is_none() || ev["session_id"] == session.sid)
}
fn blocked_turn(t: &Turn) -> bool {
    !t.active || t.cancelling.is_some()
}
fn render(t: &mut Turn, ev: &Value, mut emit: impl FnMut(Event)) {
    match ev["type"].as_str() {
        Some("stream_event") => {
            let event = &ev["event"];
            match event["type"].as_str() {
                Some("message_start") => {
                    t.text.clear();
                    t.thought.clear();
                }
                Some("content_block_delta") => {
                    let index = event["index"].as_u64().unwrap_or(0);
                    if index >= 1024 {
                        return;
                    }
                    let delta = &event["delta"];
                    match delta["type"].as_str() {
                        Some("text_delta") => {
                            if let Some(s) = delta["text"].as_str().filter(|s| !s.is_empty()) {
                                t.has_text = true;
                                t.text.insert(index);
                                emit(Event::Text(s.into()));
                            }
                        }
                        Some("thinking_delta") => {
                            if let Some(s) = delta["thinking"].as_str().filter(|s| !s.is_empty()) {
                                t.thought.insert(index);
                                emit(Event::Thought(s.into()));
                            }
                        }
                        _ => {}
                    }
                }
                _ => {}
            }
        }
        Some("assistant") => {
            if let Some(blocks) = ev["message"]["content"].as_array() {
                for (i, b) in blocks.iter().enumerate().take(1024) {
                    match b["type"].as_str() {
                        Some("text") if !t.text.contains(&(i as u64)) => {
                            if let Some(s) = b["text"].as_str().filter(|s| !s.is_empty()) {
                                t.has_text = true;
                                emit(Event::Text(s.into()))
                            }
                        }
                        Some("thinking") if !t.thought.contains(&(i as u64)) => {
                            if let Some(s) = b["thinking"].as_str() {
                                emit(Event::Thought(s.into()))
                            }
                        }
                        Some("tool_use") => {
                            if let (Some(id), Some(name)) =
                                (symbol(&b["id"], 512), symbol(&b["name"], 256))
                            {
                                let raw_in = b.get("input").filter(|v| v.is_object()).cloned();
                                if !t.tool_meta.contains_key(id) && t.tool_meta.len() >= 256 {
                                    if let Some(old) = t.tool_meta.keys().next().cloned() {
                                        t.tool_meta.remove(&old);
                                    }
                                }
                                t.tool_meta
                                    .insert(id.to_owned(), (name.to_owned(), raw_in.clone()));
                                let mut tool = json!({
                                    "id": id,
                                    "name": name,
                                    "summary": name,
                                    "input_detail": clip_utf8_bytes(&display(&b["input"]), 1500),
                                    "status": "running",
                                });
                                fit_tool_wire(&mut tool);
                                emit(Event::Tool {
                                    tool,
                                    activity: Some(ActivityToolEvent {
                                        call_id: id.to_owned(),
                                        name: name.to_owned(),
                                        title: name.to_owned(),
                                        raw_input: raw_in,
                                        output_text: String::new(),
                                        status: "running".to_owned(),
                                    }),
                                });
                            }
                        }
                        _ => {}
                    }
                }
            }
            t.text.clear();
            t.thought.clear();
        }
        Some("user") => {
            if let Some(blocks) = ev["message"]["content"].as_array() {
                for b in blocks
                    .iter()
                    .take(1024)
                    .filter(|b| b["type"] == "tool_result")
                {
                    if let Some(id) = symbol(&b["tool_use_id"], 512) {
                        let status = if b["is_error"] == true {
                            "error"
                        } else {
                            "done"
                        };
                        let out_text = extract_content_text(&b["content"]);
                        let wire_out = if out_text.is_empty() {
                            display(&b["content"])
                        } else {
                            out_text.clone()
                        };
                        let mut tool = json!({
                            "id": id,
                            "output_detail": clip_utf8_bytes(&wire_out, 4096),
                            "status": status,
                        });
                        fit_tool_wire(&mut tool);
                        let activity =
                            t.tool_meta.get(id).map(|(name, raw_in)| ActivityToolEvent {
                                call_id: id.to_owned(),
                                name: name.clone(),
                                title: String::new(),
                                raw_input: raw_in.clone(),
                                output_text: out_text,
                                status: status.to_owned(),
                            });
                        emit(Event::Tool { tool, activity });
                    }
                }
            }
        }
        _ => {}
    }
}

enum Gate {
    Offer(Permit, Value),
    Ask(Permit, Value),
    Write(Value),
}
fn gate(
    s: &mut Session,
    target: &str,
    cwd: &Path,
    ev: &Value,
    now: Instant,
) -> Result<Gate, String> {
    let id = symbol(&ev["request_id"], 512).ok_or("missing control request identity")?;
    let req = &ev["request"];
    // Ambiguous native IDs cannot safely be answered, even with a denial.
    if s.turn.seen.contains(id) {
        return Err("ambiguous native control request".into());
    }
    if s.turn.seen.len() >= MAX_NATIVE_IDS {
        return Err("native control limit exceeded".into());
    }
    s.turn.seen.insert(id.into());
    if req["subtype"] != "can_use_tool" {
        return Ok(Gate::Write(
            json!({"type":"control_response","response":{"subtype":"error","request_id":id,"error":"Unsupported control request"}}),
        ));
    }
    let input = &req["input"];
    let tool = symbol(&req["tool_name"], 256);
    if blocked_turn(&s.turn)
        || s.sid.is_empty()
        || tool.is_none()
        || !input.is_object()
        || s.turn.pending.len() >= MAX_PENDING
    {
        return Ok(Gate::Write(denied(id)));
    }
    let name = tool.unwrap();
    if name == "AskUserQuestion" {
        return Ok(match native::question(id, target, s, input, now) {
            Some((p, dto)) => Gate::Ask(p, dto),
            None => Gate::Write(denied(id)),
        });
    }
    let detail = input.to_string();
    let key = unique(target)?;
    let wall = crate::session::now_ms();
    let dto = json!({"request_id":key,"target_id":target,"session_id":s.sid,"harness":"claude","cwd":cwd,
        "tool_name":name,"summary":name,"input_detail":detail,"created_at_ms":wall,"expires_at_ms":wall.saturating_add(TTL.as_millis() as u64)});
    // The host has a 16 KiB per-approval budget. Never truncate an action for approval.
    if serde_json::to_vec(&dto)
        .map_err(|_| "invalid approval")?
        .len()
        > 16384
    {
        return Ok(Gate::Write(denied(id)));
    }
    Ok(Gate::Offer(
        Permit {
            key,
            native: id.into(),
            input: input.clone(),
            expires: now + TTL,
        },
        dto,
    ))
}

impl Inner {
    fn event(&self, ev: Value) -> Result<(), String> {
        let mut s = self.state.lock().unwrap();
        if s.closed {
            return Err("Claude session closed".into());
        }
        if ev["type"] == "control_response" {
            let r = &ev["response"];
            let for_init = !s.native.init.is_empty() && r["request_id"] == s.native.init;
            if for_init && s.sid.is_empty() {
                if let Some(sid) = symbol(&ev["session_id"], 512) {
                    if s.expected.as_ref().is_some_and(|id| id != sid) {
                        return Err("Claude resume identity mismatch".into());
                    }
                    // The SDK ACK may identify the session but does not attest its project
                    // or permission mode. Only the native system/init may unlock resume.
                    if s.expected.is_none() {
                        s.sid = sid.to_owned();
                        self.sink.emit(Event::Context(json!({"session_id": s.sid})));
                    }
                }
            }
            if ev.get("session_id").is_none() || (!s.sid.is_empty() && ev["session_id"] == s.sid) {
                s.native.receive(&ev, |event| self.sink.emit(event));
            }
            return Ok(());
        }
        if ev["type"] == "system"
            && ev["subtype"] == "init"
            && s.expected.as_ref().is_some_and(|id| {
                ev["session_id"].as_str() != Some(id) || ev["cwd"].as_str() != self.cwd.to_str()
            })
        {
            return Err("Claude resumed a different identity or project".into());
        }
        if !local(&mut s, &ev) {
            // Never let a wrong-session request use a local grant. A request with no known
            // session or an explicit conflicting session has ambiguous routing: close the pipe.
            if ev["type"] == "control_request" {
                return Err("unbound Claude control request".into());
            }
            return Ok(());
        }
        if ev["type"] == "system"
            && ev["subtype"] == "init"
            && ev.get("permissionMode").is_some_and(|v| v != "default")
        {
            return Err("Claude did not enter the requested permission mode".into());
        }
        match ev["type"].as_str() {
            Some("system") if ev["subtype"] == "init" => {
                if let Some(tx) = s.verified_resume.take() {
                    let _ = tx.send(true);
                }
                let mut ctx =
                    json!({"session_id":s.sid,"cwd":self.cwd,"permission_mode":"default"});
                if let Some(m) = symbol(&ev["model"], 256) {
                    ctx["model"] = json!(m)
                }
                self.sink.emit(Event::Context(ctx));
            }
            Some("assistant") if !blocked_turn(&s.turn) => {
                let msg = &ev["message"];
                let mut ctx = json!({});
                if let Some(m) = symbol(&msg["model"], 256) {
                    ctx["model"] = json!(m)
                }
                if let Some(n) = native::context_tokens(&msg["usage"]) {
                    s.turn.last_context = Some(n);
                    ctx["context_tokens"] = json!(n)
                }
                if ctx.as_object().is_some_and(|o| !o.is_empty()) {
                    self.sink.emit(Event::Context(ctx))
                }
                render(&mut s.turn, &ev, |e| self.sink.emit(e));
            }
            Some("control_request") => {
                match gate(&mut s, self.sink.target(), &self.cwd, &ev, Instant::now())? {
                    Gate::Offer(p, dto) => {
                        s.turn.pending.push_back(p);
                        self.sink.emit(Event::Approval(dto));
                    }
                    Gate::Ask(p, dto) => {
                        s.turn.questions.push_back((p, dto.clone()));
                        self.sink.emit(Event::Question(dto));
                    }
                    Gate::Write(v) => self.io.send(&v)?,
                }
            }
            Some("control_cancel_request") => {
                if let Some(id) = symbol(&ev["request_id"], 512) {
                    if let Some(i) = s.turn.questions.iter().position(|(p, _)| p.native == id) {
                        let (p, _) = s.turn.questions.remove(i).unwrap();
                        self.sink.emit(Event::Resolved(p.key));
                    }
                    if let Some(i) = s.turn.pending.iter().position(|p| p.native == id) {
                        let p = s.turn.pending.remove(i).unwrap();
                        self.sink.emit(Event::Resolved(p.key));
                    }
                }
            }
            Some("result") if s.turn.active => {
                let last = s.turn.last_context;
                self.sink.emit(Event::Context(s.native.usage(&ev, last)));
                let ok = ev["subtype"] == "success" && ev["is_error"] != true;
                let interrupted = s.turn.cancelling.is_some();
                if ok && !interrupted && !s.turn.has_text {
                    if let Some(text) = ev["result"].as_str().filter(|v| !v.is_empty()) {
                        self.sink.emit(Event::Text(text.into()));
                    }
                }
                s.turn = Turn::default();
                self.sink.emit(if interrupted {
                    Event::Interrupted
                } else if ok {
                    if let Some(text) = ev["result"].as_str() {
                        self.sink.emit(Event::FinalAnswer(text.into()));
                    }
                    Event::Finished
                } else {
                    Event::Failed
                });
            }
            _ if !blocked_turn(&s.turn) => render(&mut s.turn, &ev, |e| self.sink.emit(e)),
            _ => {}
        }
        Ok(())
    }
    fn finish(&self) {
        let mut s = self.state.lock().unwrap();
        if s.closed {
            return;
        }
        s.closed = true;
        s.native.change = None;
        s.verified_resume.take();
        s.turn = Turn::default();
        self.io.stop();
        s.claim.take();
        self.sink.emit(Event::Closed);
    }
}
impl Backend for Claude {
    fn prompt(&self, text: &str) -> Result<(), String> {
        let inner = &self.0;
        let mut s = inner.state.lock().unwrap();
        if s.closed || s.turn.active || s.native.change.is_some() {
            return Err("Claude unavailable or busy".into());
        }
        s.turn = Turn {
            active: true,
            ..Turn::default()
        };
        inner
            .io
            .send(&json!({"type":"user","message":{"role":"user","content":text}}))
    }
    fn cancel(&self) -> Result<(), String> {
        let inner = &self.0;
        let mut s = inner.state.lock().unwrap();
        if s.closed || blocked_turn(&s.turn) {
            return Err("no active Claude turn".into());
        }
        let id = unique(inner.sink.target())?;
        s.turn.cancelling = Some(Instant::now() + CANCEL_TIMEOUT);
        // Do not accept a new turn until the native result confirms the boundary.
        // The interrupt cancels pending requests; no prior grant survives.
        for p in s.turn.pending.drain(..) {
            inner.sink.emit(Event::Resolved(p.key));
        }
        for (p, _) in s.turn.questions.drain(..) {
            inner.sink.emit(Event::Resolved(p.key));
        }
        inner.io.send(
            &json!({"type":"control_request","request_id":id,"request":{"subtype":"interrupt"}}),
        )
    }
    fn control(&self, command: &str, arg: &str) -> Result<(), String> {
        if command != "model" && command != "/model" {
            return Err("unsupported Claude control".into());
        }
        let inner = &self.0;
        let id = unique(inner.sink.target())?;
        let (tx, rx) = std::sync::mpsc::sync_channel(1);
        {
            let mut s = inner.state.lock().unwrap();
            if s.closed
                || s.turn.active
                || s.native.change.is_some()
                || !s.native.models.iter().any(|m| m["id"] == arg)
            {
                return Err("model unavailable or session busy".into());
            }
            s.native.change = Some((id.clone(), arg.into(), tx));
        }
        if inner.io.send(&json!({"type":"control_request","request_id":id,"request":{"subtype":"set_model","model":arg}})).is_err(){
            inner.finish();return Err("Claude model request not confirmed".into())
        }
        match rx.recv_timeout(Duration::from_secs(8)) {
            Ok(true) => Ok(()),
            Ok(false) => Err("Claude rejected the model".into()),
            Err(_) => {
                inner.finish();
                Err("ambiguous Claude model change; session closed".into())
            }
        }
    }
    fn answer(&self, key: &str, answers: Option<&Value>) -> Result<(), String> {
        let inner = &self.0;
        let mut s = inner.state.lock().unwrap();
        if s.closed || blocked_turn(&s.turn) {
            return Err("inactive Claude turn".into());
        }
        let (p, q) = s
            .turn
            .questions
            .front()
            .filter(|(p, _)| p.key == key)
            .ok_or("question no longer active")?;
        let fresh = Instant::now() < p.expires;
        let reply =
            native::answer(p, q, if fresh { answers } else { None }).ok_or("invalid answer")?;
        s.turn.questions.pop_front();
        inner.sink.emit(Event::Resolved(key.into()));
        inner.io.send(&reply)?;
        if fresh {
            Ok(())
        } else {
            Err("question expired".into())
        }
    }
    fn respond(&self, key: &str, allow: bool) -> Result<(), String> {
        let inner = &self.0;
        let mut s = inner.state.lock().unwrap();
        if s.closed || blocked_turn(&s.turn) {
            return Err("inactive Claude turn".into());
        }
        if s.turn.pending.front().is_none_or(|p| p.key != key) {
            return Err("inactive approval".into());
        }
        let (reply, fresh) = s
            .turn
            .pending
            .pop_front()
            .unwrap()
            .decide(allow, Instant::now());
        inner.sink.emit(Event::Resolved(key.into()));
        inner.io.send(&reply)?;
        if fresh {
            Ok(())
        } else {
            Err("expired approval".into())
        }
    }
    fn tick(&self) {
        let inner = &self.0;
        let mut s = inner.state.lock().unwrap();
        if s.closed {
            return;
        }
        let now = Instant::now();
        if s.turn.cancelling.is_some_and(|deadline| now >= deadline) {
            drop(s);
            inner.finish();
            return;
        }
        while s
            .turn
            .questions
            .front()
            .is_some_and(|(p, _)| now >= p.expires)
        {
            let (p, _) = s.turn.questions.pop_front().unwrap();
            inner.sink.emit(Event::Resolved(p.key));
            if inner.io.send(&denied(&p.native)).is_err() {
                drop(s);
                inner.finish();
                return;
            }
        }
        while s.turn.pending.front().is_some_and(|p| now >= p.expires) {
            let p = s.turn.pending.pop_front().unwrap();
            inner.sink.emit(Event::Resolved(p.key));
            if inner.io.send(&denied(&p.native)).is_err() {
                drop(s);
                inner.finish();
                return;
            }
        }
    }
    fn close(&self) {
        self.0.finish()
    }
}
impl Drop for Claude {
    fn drop(&mut self) {
        self.0.finish()
    }
}

pub fn list_history(cwd: &Path) -> Result<Value, String> {
    history::list(cwd)
}
pub fn launch(
    harness: &str,
    cwd: &Path,
    sink: Sink,
    resume: Option<&str>,
) -> Result<Box<dyn Backend>, String> {
    if harness != "claude" {
        return Err("not a Claude Code session".into());
    }
    let (claim, resumed_title) = match resume.map(|id| history::claim(cwd, id)).transpose()? {
        Some((claim, title)) => (Some(claim), title),
        None => (None, None),
    };
    let mut cmd = crate::catalog::native_command("claude")?;
    cmd.args(ARGS);
    if let Some(id) = resume {
        cmd.args(["--resume", id]);
    }
    let (io, out) = Pipe::spawn(cmd, cwd)?;
    let (tx, rx) = std::sync::mpsc::sync_channel(1);
    let inner = Arc::new(Inner {
        sink,
        cwd: cwd.into(),
        io,
        state: Mutex::new(Session {
            expected: resume.map(str::to_owned),
            verified_resume: resume.map(|_| tx),
            claim,
            ..Default::default()
        }),
    });
    let init = unique(inner.sink.target())?;
    inner.state.lock().unwrap().native.init = init.clone();
    inner.io.send(&json!({"type":"control_request","request_id":init,"request":{"subtype":"initialize","hooks":null}}))?;
    let reader = inner.clone();
    thread::Builder::new()
        .name("tk-claude-stream".into())
        .spawn(move || {
            receive_object(out, |event| reader.event(event).is_ok());
            reader.finish();
        })
        .map_err(|_| "could not start Claude stream reader")?;
    if resume.is_some() && rx.recv_timeout(Duration::from_secs(4)) != Ok(true) {
        inner.finish();
        return Err("Claude did not confirm the selected session before input".into());
    }
    if let Some(title) = resumed_title {
        inner.sink.emit(Event::Title(title));
    }
    // Older CLI builds need not implement the background index; don't surface an
    // unavailable history button and don't block a fresh stream on optional discovery.
    let weak = Arc::downgrade(&inner);
    let dir = cwd.to_owned();
    let _ = thread::Builder::new()
        .name("tk-claude-discover".into())
        .spawn(move || {
            if history::supported(&dir) {
                if let Some(inner) = weak.upgrade() {
                    let mut s = inner.state.lock().unwrap();
                    if !s.closed {
                        s.native.history = true;
                        inner.sink.emit(Event::Context(s.native.controls()));
                    }
                }
            }
        });
    Ok(Box::new(Claude(inner)))
}

#[cfg(test)]
mod tests {
    use super::*;
    fn session() -> Session {
        Session {
            native: native::Native::default(),
            expected: None,
            verified_resume: None,
            claim: None,
            sid: "native-1".into(),
            turn: Turn {
                active: true,
                ..Turn::default()
            },
            closed: false,
        }
    }
    fn request(id: &str) -> Value {
        json!({"type":"control_request","request_id":id,"request":{"subtype":"can_use_tool","tool_name":"Demo","input":{"sample":"示例"}}})
    }
    #[test]
    fn scoped_grant_is_one_time_and_expires() {
        let mut s = session();
        let now = Instant::now();
        let ev = request("reused");
        let Gate::Offer(a, d) = gate(&mut s, "a", Path::new("/sample"), &ev, now).unwrap() else {
            panic!()
        };
        assert_eq!(d["target_id"], "a");
        assert_eq!(d["session_id"], "native-1");
        assert_eq!(d["input_detail"], ev["request"]["input"].to_string());
        assert!(gate(&mut s, "a", Path::new("/sample"), &ev, now).is_err());
        let Gate::Offer(b, _) = gate(&mut session(), "b", Path::new("/other"), &ev, now).unwrap()
        else {
            panic!()
        };
        assert_ne!(a.key, b.key);
        assert_eq!(
            a.decide(true, now).0["response"]["response"],
            json!({"behavior":"allow","updatedInput":{"sample":"示例"}})
        );
        let (expired, fresh) = b.decide(true, now + TTL);
        assert!(!fresh);
        assert_eq!(expired, denied("reused"));
    }
    #[test]
    fn fail_closed_on_questions_oversize_or_unrepresentable_requests() {
        for (key, value) in [
            ("tool_name", json!("AskUserQuestion")),
            ("input", Value::Null),
            ("tool_name", json!("")),
            ("input", json!({"data":"x".repeat(16384)})),
        ] {
            let mut req = request("r");
            req["request"][key] = value;
            assert!(
                matches!(gate(&mut session(),"a",Path::new("/sample"),&req,Instant::now()),Ok(Gate::Write(v)) if v==denied("r"))
            );
        }
        let mut s = session();
        s.turn.active = false;
        assert!(
            matches!(gate(&mut s,"a",Path::new("/sample"),&request("r"),Instant::now()),Ok(Gate::Write(v)) if v==denied("r"))
        );
    }
    #[test]
    fn binds_id_only_at_init() {
        let mut s = Session::default();
        assert!(!local(
            &mut s,
            &json!({"type":"stream_event","session_id":"other"})
        ));
        assert!(local(
            &mut s,
            &json!({"type":"system","subtype":"init","session_id":"mine"})
        ));
        assert!(!local(
            &mut s,
            &json!({"type":"system","subtype":"init","session_id":"other"})
        ));
        assert!(local(&mut s, &request("r")));
        let mut wrong = request("r");
        wrong["session_id"] = json!("other");
        assert!(!local(&mut s, &wrong));
    }
    #[test]
    fn stream_chunks_then_full_message_do_not_duplicate() {
        let mut t = Turn::default();
        let mut out = String::new();
        let mut thought = String::new();
        let mut collect = |e| match e {
            Event::Text(s) => out.push_str(&s),
            Event::Thought(s) => thought.push_str(&s),
            _ => {}
        };
        for (i, delta) in [
            (0, json!({"type":"thinking_delta","thinking":"进度"})),
            (1, json!({"type":"text_delta","text":"hello"})),
        ] {
            render(
                &mut t,
                &json!({"type":"stream_event","event":{"type":"content_block_delta","index":i,"delta":delta}}),
                &mut collect,
            );
        }
        render(
            &mut t,
            &json!({"type":"assistant","message":{"content":[{"type":"thinking","thinking":"进度"},{"type":"text","text":"hello"},{"type":"text","text":" world"}]}}),
            &mut collect,
        );
        assert_eq!(out, "hello world");
        assert_eq!(thought, "进度");
    }
}
