use crate::{
    api::{Event, Sink},
    session::{now_ms, Session, TextDelta, Update},
};
use serde_json::{json, Value};
use std::{
    collections::{HashMap, VecDeque},
    path::PathBuf,
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc, Condvar, Mutex,
    },
    time::Duration,
};

pub const VERSION: u32 = 1; // Independent preview wire version; never impersonate Python v7.
type Reply = Result<Value, String>;
pub struct Hub {
    pub instance: String,
    inner: Mutex<Inner>,
    pub changed: Condvar,
    pub stop: AtomicBool,
}
struct Inner {
    sessions: HashMap<String, Session>,
    launches: usize,
    seq: u64,
    bytes: usize,
    ring: VecDeque<(u64, String, Arc<str>)>,
}
// A host shutdown must not return while an adapter is handshaking with a child
// which hasn't yet been attached to its session.
struct LaunchGuard<'a>(&'a Hub);
impl Drop for LaunchGuard<'_> {
    fn drop(&mut self) {
        let mut i = self.0.inner.lock().unwrap();
        i.launches -= 1;
        self.0.changed.notify_all();
    }
}
impl Inner {
    fn push_frame(&mut self, id: &str, line: Arc<str>) {
        self.bytes += line.len();
        self.ring.push_back((self.seq, id.to_owned(), line));
        while self.ring.len() > 2048 || self.bytes > 8 * 1024 * 1024 {
            if let Some(e) = self.ring.pop_front() {
                self.bytes -= e.2.len();
            }
        }
    }
    fn publish_snapshot(&mut self, id: &str, kind: &str) {
        self.seq += 1;
        let mut v = json!({"type":"event","kind":kind,"seq":self.seq,"target_id":id});
        if let Some(s) = self.sessions.get_mut(id) {
            s.mark_snapshot_published(kind);
            v["item"] = s.item();
            v["snapshot"] = s.snapshot();
        }
        let line: Arc<str> = v.to_string().into();
        self.push_frame(id, line);
    }
    fn publish_delta(&mut self, id: &str, delta: &TextDelta) {
        self.seq += 1;
        let v = json!({
            "type": "event",
            "kind": "text_delta",
            "seq": self.seq,
            "target_id": id,
            "delta": {
                "msg_id": delta.msg_id,
                "field": delta.field,
                "offset": delta.offset,
                "chunk": delta.chunk,
            }
        });
        let line: Arc<str> = v.to_string().into();
        self.push_frame(id, line);
    }
    fn items(&self, target: Option<&str>) -> Vec<Value> {
        let mut items: Vec<_> = self
            .sessions
            .values()
            .filter(|s| s.backend.is_some() && target.is_none_or(|t| s.id == t))
            .map(|s| s.item())
            .collect();
        items.sort_by_key(|v| std::cmp::Reverse(v["created_ms"].as_u64()));
        items
    }
}
fn required<'a>(p: &'a Value, key: &str) -> Result<&'a str, String> {
    p[key]
        .as_str()
        .filter(|s| !s.is_empty())
        .ok_or_else(|| format!("missing {key}"))
}
fn project(cwd: Option<&str>) -> Result<PathBuf, String> {
    let value = cwd.unwrap_or("~");
    let path = if value == "~" || value.starts_with("~/") {
        let home = std::env::var_os("HOME").ok_or("HOME unavailable")?;
        let mut path = PathBuf::from(home);
        if value.len() > 2 {
            path.push(&value[2..]);
        }
        path
    } else {
        PathBuf::from(value)
    };
    if !path.is_absolute() || !path.is_dir() {
        return Err("invalid project directory".into());
    }
    path.canonicalize()
        .map_err(|_| "invalid project directory".into())
}
impl Hub {
    pub fn new() -> Result<Arc<Self>, String> {
        let mut bytes = [0u8; 16];
        getrandom::fill(&mut bytes).map_err(|_| "system randomness unavailable")?;
        Ok(Arc::new(Self {
            instance: format!("{:032x}", u128::from_ne_bytes(bytes)),
            inner: Mutex::new(Inner {
                sessions: HashMap::new(),
                launches: 0,
                seq: 0,
                bytes: 0,
                ring: VecDeque::new(),
            }),
            changed: Condvar::new(),
            stop: AtomicBool::new(false),
        }))
    }
    pub fn receive(&self, id: &str, event: Event) {
        let mut i = self.inner.lock().unwrap();
        if let Some(s) = i.sessions.get_mut(id) {
            let update = s.apply(event);
            if s.backend.is_some() {
                match update {
                    Update::Noop => return,
                    Update::Snapshot(kind) => i.publish_snapshot(id, kind),
                    Update::Delta(delta) => i.publish_delta(id, &delta),
                }
                self.changed.notify_all();
            }
        }
    }
    pub fn tick(&self) {
        let backends: Vec<_> = self
            .inner
            .lock()
            .unwrap()
            .sessions
            .values()
            .filter_map(|s| s.backend.clone())
            .collect();
        for b in backends {
            b.tick();
        }
    }
    pub fn shutdown(&self) {
        self.stop.store(true, Ordering::Release);
        self.changed.notify_all();
        let sessions = std::mem::take(&mut self.inner.lock().unwrap().sessions);
        for s in sessions.into_values() {
            if let Some(b) = s.backend {
                b.close();
            }
        }
        let guard = self.inner.lock().unwrap();
        drop(self.changed.wait_while(guard, |i| i.launches != 0).unwrap());
    }
    pub fn attached(
        &self,
        target: Option<&str>,
        since: u64,
        instance: Option<&str>,
    ) -> (Value, u64) {
        let i = self.inner.lock().unwrap();
        let oldest = i.ring.front().map_or(i.seq + 1, |e| e.0);
        let gap = instance.is_some_and(|id| id != self.instance)
            || since > i.seq
            || since.saturating_add(1) < oldest;
        (
            json!({"type":"attached","latest_seq":i.seq,"version":VERSION,"instance_id":self.instance,"items":i.items(target),"reset_required":gap}),
            if gap { i.seq } else { since },
        )
    }
    // One ordered cursor for both replay and live; don't lock the ring during socket writes.
    pub fn batch(&self, cursor: u64, target: Option<&str>) -> Result<(u64, Vec<Arc<str>>), ()> {
        let mut i = self.inner.lock().unwrap();
        if cursor == i.seq && !self.stop.load(Ordering::Acquire) {
            i = self
                .changed
                .wait_timeout(i, Duration::from_millis(400))
                .unwrap()
                .0;
        }
        if cursor.saturating_add(1) < i.ring.front().map_or(i.seq + 1, |e| e.0) {
            return Err(());
        }
        Ok((
            i.seq,
            i.ring
                .iter()
                .filter(|(seq, t, _)| *seq > cursor && target.is_none_or(|v| v == t))
                .map(|e| e.2.clone())
                .collect(),
        ))
    }
    fn create(self: &Arc<Self>, p: &Value) -> Reply {
        let harness = required(p, "harness")?;
        for k in p.as_object().into_iter().flatten().map(|v| v.0.as_str()) {
            if !matches!(
                k,
                "harness"
                    | "cwd"
                    | "permission_mode"
                    | "continue_last"
                    | "resume_session_id"
                    | "model"
                    | "title"
            ) {
                return Err("unsupported launch field".into());
            }
        }
        for key in [
            "cwd",
            "title",
            "model",
            "permission_mode",
            "resume_session_id",
        ] {
            if p.get(key).is_some_and(|v| !v.is_string()) {
                return Err(format!("invalid {key}"));
            }
        }
        if p.get("continue_last").is_some_and(|v| !v.is_boolean()) {
            return Err("invalid continue_last".into());
        }
        let resume = p["resume_session_id"].as_str().filter(|s| !s.is_empty());
        let latest = p["continue_last"] == true;
        let mode = p["permission_mode"].as_str().unwrap_or("default");
        let model = p["model"].as_str().unwrap_or("");
        if (latest && resume.is_some())
            || resume.is_some_and(|s| s.len() > 1024)
            || model.len() > 256
            || mode.len() > 256
        {
            return Err("invalid session options".into());
        }
        if (harness == "claude" && (latest || !model.is_empty() || !matches!(mode, "" | "default")))
            || (crate::catalog::is_provider(harness) && !matches!(mode, "" | "default"))
        {
            return Err("unsupported launch options for provider".into());
        }
        let cwd = project(p["cwd"].as_str())?;
        let mut title = p["title"].as_str().unwrap_or(harness).to_owned();
        if title.len() > 256 {
            return Err("title too long".into());
        }
        if title.is_empty() {
            title = harness.into();
        }
        let mut nonce = [0u8; 16];
        getrandom::fill(&mut nonce).map_err(|_| "system randomness unavailable")?;
        let id = format!("{}-{:032x}", harness, u128::from_ne_bytes(nonce));
        {
            let mut i = self.inner.lock().unwrap();
            if i.sessions.len() >= 16 || self.stop.load(Ordering::Acquire) {
                return Err("session limit or shutdown".into());
            }
            i.launches += 1;
            i.sessions.insert(
                id.clone(),
                Session::new(id.clone(), harness, cwd.to_string_lossy().into(), title),
            );
        }
        let _launch_guard = LaunchGuard(self);
        let sink = Sink {
            hub: Arc::downgrade(self),
            target: id.clone(),
        };
        let launch = match harness {
            "codex"
                if resume.is_none()
                    && !latest
                    && model.is_empty()
                    && matches!(mode, "" | "default") =>
            {
                crate::codex::launch(harness, &cwd, sink)
            }
            "codex" => {
                crate::codex::launch_configured(harness, &cwd, sink, resume, latest, model, mode)
            }
            "claude" => crate::claude::launch(harness, &cwd, sink, resume),
            "agy" | "cursor" => {
                crate::provider::launch(harness, &cwd, sink, resume, latest, model, mode)
            }
            raw if crate::catalog::is_provider(raw) => {
                crate::provider::launch(harness, &cwd, sink, resume, latest, model, mode)
            }
            _ => Err("unknown provider".into()),
        };
        let mut i = self.inner.lock().unwrap();
        match launch {
            Err(e) => {
                i.sessions.remove(&id);
                Err(e)
            }
            Ok(b) => {
                let Some(s) = i.sessions.get_mut(&id) else {
                    drop(i);
                    b.close();
                    return Err("session closed during launch".into());
                };
                if matches!(s.status, "error" | "exited") {
                    i.sessions.remove(&id);
                    drop(i);
                    b.close();
                    return Err("provider exited during launch".into());
                }
                s.backend = Some(Arc::from(b));
                if s.status == "starting" {
                    s.status = "idle";
                }
                let mut item = s.item();
                item["target_id"] = json!(id);
                i.publish_snapshot(&id, "session_created");
                self.changed.notify_all();
                Ok(item)
            }
        }
    }
    pub fn handle(self: &Arc<Self>, method: &str, p: &Value) -> Reply {
        if !p.is_object() {
            return Err("params must be an object".into());
        }
        match method {
            "daemon/create_session" => self.create(p),
            "daemon/list_history" => {
                let h = required(p, "harness")?;
                if p.get("cwd").is_some_and(|v| !v.is_string()) {
                    return Err("invalid cwd".into());
                }
                let cwd = project(p["cwd"].as_str())?;
                {
                    let mut i = self.inner.lock().unwrap();
                    if i.launches >= 8 || self.stop.load(Ordering::Acquire) {
                        return Err("history busy".into());
                    }
                    i.launches += 1;
                }
                let _guard = LaunchGuard(self);
                match h {
                    "agy" | "cursor" => crate::provider::list_history(h, &cwd),
                    id if crate::catalog::is_provider(id) => crate::provider::list_history(h, &cwd),
                    "codex" => crate::codex::history(&cwd),
                    "claude" => crate::claude::list_history(&cwd),
                    _ => Err("unknown provider".into()),
                }
            }

            "daemon/discover_tailscale_peers" if p.as_object().is_some_and(|m| m.is_empty()) => {
                crate::peers::discover()
            }
            "daemon/discover_providers" => {
                let (ids, invalid) = crate::catalog::discover();
                Ok(json!({"acp_providers":ids,"invalid_config":invalid}))
            }
            "daemon/health" => {
                let i = self.inner.lock().unwrap();
                Ok(
                    json!({"implementation":"termkite-rust-preview","version":VERSION,"instance_id":self.instance,"pid":std::process::id(),"latest_seq":i.seq,"session_count":i.sessions.len(),"pending_count":i.sessions.values().map(|s|s.approvals.len()).sum::<usize>()}),
                )
            }
            "daemon/list_sessions" => {
                let i = self.inner.lock().unwrap();
                let items = i.items(None);
                Ok(
                    json!({"version":"rust-preview-1","running":true,"workspaces":if items.is_empty(){vec![]}else{vec!["TermKite"]},"items":items}),
                )
            }
            "daemon/shutdown" => Ok(json!({"shutting_down":true})),
            "daemon/close_session" => {
                let id = required(p, "target_id")?;
                let mut i = self.inner.lock().unwrap();
                let Some(s) = i.sessions.remove(id) else {
                    return Ok(json!({"closed":false}));
                };
                i.publish_snapshot(id, "session_closed");
                self.changed.notify_all();
                drop(i);
                if let Some(b) = s.backend {
                    b.close();
                }
                Ok(json!({"closed":true}))
            }
            "daemon/get_snapshot"
            | "daemon/send_prompt"
            | "daemon/cancel_turn"
            | "daemon/respond_permission" => {
                let id = required(p, "target_id")?;
                let mut i = self.inner.lock().unwrap();
                let s = i.sessions.get_mut(id).ok_or("unknown target")?;
                let b = s.backend.clone().ok_or("session not ready")?;
                match method {
                    "daemon/get_snapshot" => Ok(s.snapshot()),
                    "daemon/send_prompt" => {
                        let text = required(p, "text")?;
                        let client = p["client_msg_id"].as_str().unwrap_or("");
                        if text.trim().is_empty() || text.len() > 16_384 || client.len() > 256 {
                            return Err("invalid prompt size".into());
                        }
                        if let Some((_, delivered)) = s.seen.iter().find(|(k, _)| k == client) {
                            return match delivered {Some(true)=>Ok(json!({"accepted":true,"deduplicated":true})),_=>Err("previous submission pending or unconfirmed; inspect this session before retrying".into())};
                        }
                        if s.controlling
                            || !matches!(s.status, "idle" | "done" | "error")
                            || !s.approvals.is_empty()
                            || !s.questions.is_empty()
                        {
                            return Err("session unavailable or busy".into());
                        }
                        let clean = text.trim();
                        let (cmd, arg) = clean
                            .split_once(char::is_whitespace)
                            .map(|(c, a)| (c, a.trim()))
                            .unwrap_or((clean, ""));
                        if matches!(
                            cmd,
                            "/new"
                                | "/clear"
                                | "/reset"
                                | "/model"
                                | "/mode"
                                | "/effort"
                                | "/option"
                                | "/fast"
                                | "/tier"
                        ) {
                            s.controlling = true;
                            s.remember(client);
                            drop(i);
                            let result = b.control(cmd, arg);
                            let mut i = self.inner.lock().unwrap();
                            if let Some(s) = i.sessions.get_mut(id) {
                                s.controlling = false;
                                if let Some(entry) = s.seen.iter_mut().find(|(k, _)| k == client) {
                                    entry.1 = Some(result.is_ok());
                                }
                            }
                            return result.map(
                                |()| json!({"accepted":true,"control":cmd.trim_start_matches('/')}),
                            );
                        }
                        s.begin(text, client);
                        i.publish_snapshot(id, "turn_started");
                        self.changed.notify_all();
                        drop(i);
                        let sent = b.prompt(text);
                        {
                            let mut inner = self.inner.lock().unwrap();
                            if let Some(entry) = inner
                                .sessions
                                .get_mut(id)
                                .and_then(|s| s.seen.iter_mut().find(|(k, _)| k == client))
                            {
                                entry.1 = Some(sent.is_ok());
                            }
                        }
                        if let Err(e) = sent {
                            self.receive(id, Event::Failed);
                            return Err(e);
                        }
                        Ok(json!({"accepted":true}))
                    }
                    "daemon/cancel_turn" => {
                        if s.status != "working" {
                            return Err("no active turn".into());
                        }
                        drop(i);
                        b.cancel()?;
                        Ok(json!({"cancelled":true}))
                    }
                    _ => {
                        let key = required(p, "request_id")?;
                        let decision = required(p, "decision")?;
                        if matches!(decision, "answer" | "cancel") {
                            let Some(q) = s.questions.front().filter(|v| v["request_id"] == key)
                            else {
                                return Ok(json!({"delivered":false,"status":"already_resolved"}));
                            };
                            let answers = if decision == "answer" {
                                let Some(ans) = crate::questions::answers(
                                    q,
                                    p["message"].as_str().unwrap_or(""),
                                ) else {
                                    return Ok(json!({"delivered":false,"status":"invalid"}));
                                };
                                Some(ans)
                            } else {
                                None
                            };
                            drop(i);
                            return match b.answer(key, answers.as_ref()) {
                                Ok(()) => Ok(json!({"delivered":true,"status":"delivered"})),
                                Err(_) => Ok(json!({"delivered":false,"status":"not_delivered"})),
                            };
                        }
                        let allow = match decision {
                            "allow" => true,
                            "deny" => false,
                            _ => return Err("expected allow or deny".into()),
                        };
                        let Some(a) = s.approvals.front().filter(|a| a["request_id"] == key) else {
                            return Ok(json!({"delivered":false,"status":"already_resolved"}));
                        };
                        let expired = now_ms() >= a["expires_at_ms"].as_u64().unwrap_or(0);
                        drop(i); // Provider claims atomically; Resolved removes the entry after claim.
                        match b.respond(key, allow && !expired) {
                            Ok(()) if !expired => {
                                Ok(json!({"delivered":true,"status":"delivered"}))
                            }
                            Ok(()) => Ok(json!({"delivered":false,"status":"expired"})),
                            Err(_) => Ok(json!({"delivered":false,"status":"not_delivered"})),
                        }
                    }
                }
            }
            _ => Err("unsupported method".into()),
        }
    }
}

#[cfg(test)]
mod tests;

#[cfg(test)]
mod queue_race;
