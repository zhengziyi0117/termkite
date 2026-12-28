use crate::{
    api::{Event, Sink, SteerResult},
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
    time::{Duration, Instant},
};

pub(crate) mod consult;
mod handoff;
mod sleep;

pub const VERSION: u32 = 1; // Independent preview wire version; never impersonate Python v7.
type Reply = Result<Value, String>;

#[derive(Debug, Clone, Copy)]
pub struct LifecyclePolicy {
    pub empty_idle_ttl: Option<Duration>,
    pub quiescent_idle_ttl: Option<Duration>,
    pub drain_grace_no_subscribers: Duration,
    pub drain_grace_with_subscribers: Duration,
}
impl LifecyclePolicy {
    pub const fn none() -> Self {
        Self {
            empty_idle_ttl: None,
            quiescent_idle_ttl: None,
            drain_grace_no_subscribers: Duration::from_secs(2),
            drain_grace_with_subscribers: Duration::from_secs(30),
        }
    }
    pub const fn persistent() -> Self {
        Self {
            empty_idle_ttl: Some(Duration::from_secs(30 * 60)),
            quiescent_idle_ttl: Some(Duration::from_secs(24 * 60 * 60)),
            drain_grace_no_subscribers: Duration::from_secs(2),
            drain_grace_with_subscribers: Duration::from_secs(30),
        }
    }
}

pub struct Hub {
    pub instance: String,
    policy: LifecyclePolicy,
    inner: Mutex<Inner>,
    pub changed: Condvar,
    pub stop: AtomicBool,
}
struct Inner {
    sessions: HashMap<String, Session>,
    waking: HashMap<String, sleep::Wake>,
    launches: usize,
    subscribers: usize,
    draining: bool,
    last_activity: Instant,
    quiescent_since: Option<Instant>,
    seq: u64,
    bytes: usize,
    ring: VecDeque<(u64, String, Arc<str>)>,
}
pub struct SubscriberGuard(Arc<Hub>);
impl Drop for SubscriberGuard {
    fn drop(&mut self) {
        let mut i = self.0.inner.lock().unwrap();
        i.subscribers = i.subscribers.saturating_sub(1);
        i.last_activity = Instant::now();
    }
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
    fn busy_count(&self) -> usize {
        self.sessions.values().filter(|s| s.is_busy()).count()
    }
    fn is_busy(&self) -> bool {
        self.launches > 0 || self.busy_count() > 0
    }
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
            .filter(|s| (s.backend.is_some() || s.sleeping) && target.is_none_or(|t| s.id == t))
            .map(|s| s.item())
            .collect();
        items.sort_by_key(|v| std::cmp::Reverse(v["created_ms"].as_u64()));
        items
    }
}
fn uploaded_images(
    p: &Value,
    text: &str,
    harness: &str,
    handoff: bool,
) -> Result<Vec<String>, String> {
    let Some(raw) = p.get("images") else {
        return Ok(vec![]);
    };
    let paths = raw
        .as_array()
        .filter(|a| a.len() <= 8)
        .ok_or("Invalid image input")?;
    paths
        .iter()
        .map(|v| {
            let path = v.as_str().ok_or("Invalid image path")?;
            let name = path
                .strip_prefix("/tmp/termkite-uploads/img_")
                .ok_or("Unrecognized upload path")?;
            if harness != "codex"
                || handoff
                || name.is_empty()
                || name.len() > 255
                || name.contains('/')
                || name.chars().any(char::is_control)
                || !text
                    .lines()
                    .any(|l| l.strip_prefix("[图片] ") == Some(path))
            {
                return Err("Image does not match this prompt".into());
            }
            Ok(path.to_owned())
        })
        .collect()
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
        Self::with_policy(LifecyclePolicy::none())
    }
    pub fn with_policy(policy: LifecyclePolicy) -> Result<Arc<Self>, String> {
        let mut bytes = [0u8; 16];
        getrandom::fill(&mut bytes).map_err(|_| "system randomness unavailable")?;
        Ok(Arc::new(Self {
            instance: format!("{:032x}", u128::from_ne_bytes(bytes)),
            policy,
            inner: Mutex::new(Inner {
                sessions: HashMap::new(),
                waking: HashMap::new(),
                launches: 0,
                subscribers: 0,
                draining: false,
                last_activity: Instant::now(),
                quiescent_since: None,
                seq: 0,
                bytes: 0,
                ring: VecDeque::new(),
            }),
            changed: Condvar::new(),
            stop: AtomicBool::new(false),
        }))
    }
    pub fn subscribe_guard(self: &Arc<Self>) -> SubscriberGuard {
        let mut i = self.inner.lock().unwrap();
        i.subscribers += 1;
        i.last_activity = Instant::now();
        SubscriberGuard(self.clone())
    }
    pub fn receive(&self, id: &str, event: Event) {
        self.apply_event(id, None, event);
    }
    pub fn receive_for_gen(&self, id: &str, generation: u64, event: Event) {
        self.apply_event(id, Some(generation), event);
    }
    fn apply_event(&self, id: &str, expected_gen: Option<u64>, event: Event) {
        let mut i = self.inner.lock().unwrap();
        if let Some(wake) = i.waking.get_mut(id) {
            wake.stage(expected_gen, event);
            return;
        }
        let outcome = if let Some(s) = i.sessions.get_mut(id) {
            if s.sleeping || expected_gen.is_some_and(|g| s.backend_gen != g) {
                return;
            }
            let update = s.apply(event);
            Some((update, s.backend.is_some()))
        } else {
            None
        };
        if let Some((update, has_backend)) = outcome {
            if update != Update::Noop {
                i.last_activity = Instant::now();
                if i.is_busy() {
                    i.quiescent_since = None;
                }
            }
            if has_backend {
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
        self.drain_queued();
        self.sleep_idle_sessions(Instant::now());
        self.evaluate_lifecycle(Instant::now());
    }
    pub fn evaluate_lifecycle(&self, now: Instant) -> bool {
        if self.stop.load(Ordering::Acquire) {
            return true;
        }
        let should_stop = {
            let mut i = self.inner.lock().unwrap();
            if i.is_busy() {
                i.quiescent_since = None;
                false
            } else {
                let q_since = *i.quiescent_since.get_or_insert(now);
                if i.draining {
                    let grace = if i.subscribers == 0 {
                        self.policy.drain_grace_no_subscribers
                    } else {
                        self.policy.drain_grace_with_subscribers
                    };
                    now.saturating_duration_since(q_since) >= grace
                } else if i.subscribers > 0 {
                    false
                } else {
                    let idle_for = now.saturating_duration_since(i.last_activity);
                    let quiescent_for = now.saturating_duration_since(q_since);
                    let ttl = if i.sessions.is_empty() {
                        self.policy.empty_idle_ttl
                    } else {
                        self.policy.quiescent_idle_ttl
                    };
                    ttl.is_some_and(|t| idle_for >= t && quiescent_for >= t)
                }
            }
        };
        if should_stop {
            self.stop.store(true, Ordering::Release);
            self.changed.notify_all();
        }
        should_stop
    }
    pub fn drain_queued(&self) {
        loop {
            let next = {
                let mut i = self.inner.lock().unwrap();
                let target_id = i
                    .sessions
                    .iter()
                    .find(|(_, s)| {
                        s.backend.is_some()
                            && s.status == "done"
                            && !s.controlling
                            && s.approvals.is_empty()
                            && s.questions.is_empty()
                            && !s.queued_prompts.is_empty()
                    })
                    .map(|(id, _)| id.clone());
                let Some(id) = target_id else {
                    break;
                };
                let s = i.sessions.get_mut(&id).unwrap();
                let Some(q) = s.queued_prompts.pop_front() else {
                    continue;
                };
                let Some(b) = s.backend.clone() else {
                    continue;
                };
                s.begin(&q.text, "");
                i.publish_snapshot(&id, "turn_started");
                self.changed.notify_all();
                (id, b, q)
            };
            if next
                .1
                .prompt_with_images(&next.2.text, &next.2.images)
                .is_err()
            {
                self.receive(&next.0, Event::Failed);
            }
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
                    | "session_options"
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
        let mut session_options = Vec::new();
        if let Some(raw_opts) = p.get("session_options") {
            let Some(map) = raw_opts.as_object() else {
                return Err("invalid session_options".into());
            };
            if map.len() > 16 {
                return Err("too many session_options".into());
            }
            for (k, v) in map {
                let Some(val) = v.as_str() else {
                    return Err("invalid session_options value".into());
                };
                if k.is_empty()
                    || k.len() > 256
                    || k.chars().any(|c| c.is_whitespace() || c.is_control())
                    || k.eq_ignore_ascii_case("model")
                    || k.eq_ignore_ascii_case("mode")
                    || val.is_empty()
                    || val.len() > 256
                    || val != val.trim()
                    || val.chars().any(char::is_control)
                {
                    return Err("invalid session_options entry".into());
                }
                session_options.push((k.clone(), val.to_owned()));
            }
        }
        let resume = p["resume_session_id"].as_str().filter(|s| !s.is_empty());
        let latest = p["continue_last"] == true;
        let mode = p["permission_mode"].as_str().unwrap_or("default");
        let model = p["model"].as_str().unwrap_or("");
        if (latest && resume.is_some())
            || resume.is_some_and(|s| s.len() > 1024)
            || model.len() > 256
            || mode.len() > 256
            || mode.chars().any(char::is_control)
        {
            return Err("invalid session options".into());
        }
        if (harness == "claude"
            && (latest
                || !model.is_empty()
                || !matches!(mode, "" | "default")
                || !session_options.is_empty()))
            || (harness == "codex" && !session_options.is_empty())
            || (crate::catalog::is_provider(harness) && mode.eq_ignore_ascii_case("yolo"))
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
            if i.draining {
                return Err("daemon is draining".into());
            }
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
            "agy" | "cursor" => crate::provider::launch(
                harness,
                &cwd,
                sink,
                resume,
                latest,
                model,
                mode,
                &session_options,
            ),
            raw if crate::catalog::is_provider(raw) => crate::provider::launch(
                harness,
                &cwd,
                sink,
                resume,
                latest,
                model,
                mode,
                &session_options,
            ),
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
                s.last_interaction = Instant::now();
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
        if !matches!(method, "daemon/health" | "daemon/drain" | "daemon/shutdown") {
            self.inner.lock().unwrap().last_activity = Instant::now();
        }
        match method {
            "daemon/create_session" => self.create(p),
            "daemon/send_consult" => self.send_consult(p),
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

            "daemon/aisw" => crate::aisw::handle(p, |tool| {
                let i = self.inner.lock().unwrap();
                i.draining
                    || self.stop.load(Ordering::Acquire)
                    || i.sessions
                        .values()
                        .any(|s| crate::aisw::matches_harness(tool, &s.harness) && s.is_busy())
            }),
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
                    json!({"implementation":"termkite-rust-preview","version":VERSION,"instance_id":self.instance,"pid":std::process::id(),"latest_seq":i.seq,"session_count":i.sessions.len(),"pending_count":i.sessions.values().map(|s|s.approvals.len()).sum::<usize>(),"busy_count":i.busy_count(),"draining":i.draining,"subscriber_count":i.subscribers}),
                )
            }
            "daemon/list_sessions" => {
                let i = self.inner.lock().unwrap();
                let items = i.items(None);
                Ok(
                    json!({"version":"rust-preview-1","running":true,"workspaces":if items.is_empty(){vec![]}else{vec!["TermKite"]},"items":items}),
                )
            }
            "daemon/drain" => {
                let mut i = self.inner.lock().unwrap();
                i.draining = true;
                let busy_count = i.busy_count();
                let busy = i.is_busy();
                if !busy {
                    i.quiescent_since.get_or_insert_with(Instant::now);
                    Ok(json!({"draining": true, "shutting_down": true, "busy_count": 0}))
                } else {
                    i.quiescent_since = None;
                    Ok(json!({"draining": true, "shutting_down": false, "busy_count": busy_count}))
                }
            }
            "daemon/shutdown" => Ok(json!({"shutting_down":true})),
            "daemon/reload_session" => self.reload_session(p),
            "daemon/close_session" => {
                let id = required(p, "target_id")?;
                let mut i = self.inner.lock().unwrap();
                i.stop_consult(id, "cancelled");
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
            | "daemon/send_handoff"
            | "daemon/cancel_turn"
            | "daemon/cancel_queued_prompt"
            | "daemon/respond_permission" => loop {
                let id = required(p, "target_id")?;
                let mut i = self.inner.lock().unwrap();
                let is_handoff = method == "daemon/send_handoff";
                if is_handoff {
                    handoff::validate(&i, id, p)?;
                }
                let s = i.sessions.get_mut(id).ok_or("unknown target")?;
                if s.backend.is_none() && !s.sleeping {
                    return Err("session not ready".into());
                }
                return match method {
                    "daemon/get_snapshot" => Ok(s.snapshot()),
                    "daemon/cancel_queued_prompt" => {
                        let queued_id = required(p, "queued_id")?;
                        if let Some(removed) = s.remove_queued_prompt(queued_id) {
                            i.publish_snapshot(id, "session_updated");
                            self.changed.notify_all();
                            Ok(json!({"removed": true, "text": removed.text}))
                        } else {
                            Ok(json!({"removed": false, "text": ""}))
                        }
                    }
                    "daemon/send_prompt" | "daemon/send_handoff" => {
                        let text = required(p, "text")?;
                        let client = p["client_msg_id"].as_str().unwrap_or("");
                        let images = uploaded_images(p, text, &s.harness, is_handoff)?;
                        if text.trim().is_empty() || text.len() > 16_384 || client.len() > 256 {
                            return Err("invalid prompt size".into());
                        }
                        if let Some((_, delivered)) = s.seen.iter().find(|(k, _)| k == client) {
                            return match delivered {Some(true)=>Ok(json!({"accepted":true,"deduplicated":true})),_=>Err("previous submission pending or unconfirmed; inspect this session before retrying".into())};
                        }
                        if s.sleeping {
                            drop(i);
                            self.wake_if_sleeping(id)?;
                            // The lock was released during recovery. Recheck both identities,
                            // the quote, duplicate submissions and availability before begin.
                            continue;
                        }
                        let b = s.backend.clone().ok_or("session not ready")?;
                        // A replay can be acknowledged during the original turn. A new handoff
                        // must start its own turn under this same lock, never steer or enqueue.
                        if is_handoff && (s.is_busy() || !matches!(s.status, "idle" | "done")) {
                            return Err("handoff target unavailable or busy".into());
                        }
                        if s.consulting()
                            || s.controlling
                            || matches!(s.status, "starting" | "exited")
                        {
                            return Err("session unavailable or busy".into());
                        }
                        if !s.approvals.is_empty() || !s.questions.is_empty() {
                            return Err(
                                "pending approval or question must be resolved first".into()
                            );
                        }
                        let clean = text.trim();
                        let (cmd, arg) = clean
                            .split_once(char::is_whitespace)
                            .map(|(c, a)| (c, a.trim()))
                            .unwrap_or((clean, ""));
                        let is_control = matches!(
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
                        ) || (s.harness == "codex"
                            && matches!(cmd, "/compact" | "/plan"));
                        if is_control && !images.is_empty() {
                            return Err("Controls cannot carry images".into());
                        }
                        if is_control {
                            if !matches!(s.status, "idle" | "done" | "interrupted" | "error") {
                                return Err("session unavailable or busy".into());
                            }
                            let is_yolo_acp_reset = matches!(cmd, "/new" | "/clear" | "/reset")
                                && arg.is_empty()
                                && s.permission_mode().eq_ignore_ascii_case("yolo")
                                && (matches!(s.harness.as_str(), "agy" | "cursor")
                                    || crate::catalog::is_provider(&s.harness));
                            if is_yolo_acp_reset {
                                drop(i);
                                return self.reset_yolo_acp_session(id, cmd, client);
                            }
                            s.controlling = true;
                            s.remember(client);
                            drop(i);
                            let result = b.control(cmd, arg);
                            let mut i = self.inner.lock().unwrap();
                            if let Some(s) = i.sessions.get_mut(id) {
                                s.controlling = false;
                                s.mark_delivered(client, result.is_ok());
                            }
                            return result.map(
                                |()| json!({"accepted":true,"control":cmd.trim_start_matches('/')}),
                            );
                        }
                        if s.status == "working" {
                            if s.queued_prompts.is_empty()
                                && images.is_empty()
                                && b.supports_steer()
                            {
                                s.remember(client);
                                drop(i);
                                let steer_res = b.steer(text);
                                let mut i = self.inner.lock().unwrap();
                                let Some(s) = i.sessions.get_mut(id) else {
                                    return Err("unknown target".into());
                                };
                                match steer_res {
                                    Ok(SteerResult::Steered) => {
                                        s.mark_delivered(client, true);
                                        s.record_steered(text);
                                        i.publish_snapshot(id, "session_updated");
                                        self.changed.notify_all();
                                        return Ok(json!({"accepted":true,"steered":true}));
                                    }
                                    Ok(SteerResult::NotActive | SteerResult::Unsupported) => {
                                        if s.controlling
                                            || s.consulting()
                                            || matches!(s.status, "starting" | "exited")
                                        {
                                            s.mark_delivered(client, false);
                                            return Err("session unavailable or busy".into());
                                        }
                                        if !s.approvals.is_empty() || !s.questions.is_empty() {
                                            s.mark_delivered(client, false);
                                            return Err(
                                                "pending approval or question must be resolved first"
                                                    .into(),
                                            );
                                        }
                                        if matches!(
                                            s.status,
                                            "idle" | "done" | "interrupted" | "error"
                                        ) && s.queued_prompts.is_empty()
                                        {
                                            s.begin(text, "");
                                            i.publish_snapshot(id, "turn_started");
                                            self.changed.notify_all();
                                            drop(i);
                                            let sent = b.prompt_with_images(text, &images);
                                            {
                                                let mut inner = self.inner.lock().unwrap();
                                                if let Some(s) = inner.sessions.get_mut(id) {
                                                    s.mark_delivered(client, sent.is_ok());
                                                }
                                            }
                                            if let Err(e) = sent {
                                                self.receive(id, Event::Failed);
                                                return Err(e);
                                            }
                                            return Ok(json!({"accepted":true}));
                                        }
                                        let q = match s.enqueue_input(text, images) {
                                            Ok(q) => q,
                                            Err(e) => {
                                                s.mark_delivered(client, false);
                                                return Err(e);
                                            }
                                        };
                                        s.mark_delivered(client, true);
                                        let qlen = s.queued_prompts.len();
                                        i.publish_snapshot(id, "session_updated");
                                        self.changed.notify_all();
                                        return Ok(json!({
                                            "accepted": true,
                                            "queued": true,
                                            "queued_id": q.id,
                                            "queue_len": qlen
                                        }));
                                    }
                                    Err(e) => {
                                        s.mark_delivered(client, false);
                                        return Err(e);
                                    }
                                }
                            }
                            let q = s.enqueue_input(text, images)?;
                            s.remember(client);
                            s.mark_delivered(client, true);
                            let qlen = s.queued_prompts.len();
                            i.publish_snapshot(id, "session_updated");
                            self.changed.notify_all();
                            return Ok(json!({
                                "accepted": true,
                                "queued": true,
                                "queued_id": q.id,
                                "queue_len": qlen
                            }));
                        }
                        s.begin(text, client);
                        i.publish_snapshot(id, "turn_started");
                        self.changed.notify_all();
                        drop(i);
                        let sent = b.prompt_with_images(text, &images);
                        {
                            let mut inner = self.inner.lock().unwrap();
                            if let Some(s) = inner.sessions.get_mut(id) {
                                s.mark_delivered(client, sent.is_ok());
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
                        let b = s.backend.clone().ok_or("session not ready")?;
                        drop(i);
                        b.cancel()?;
                        Ok(json!({"cancelled":true}))
                    }
                    _ => {
                        let b = s.backend.clone().ok_or("session not ready")?;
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
                };
            },
            _ => Err("unsupported method".into()),
        }
    }
    fn reset_yolo_acp_session(self: &Arc<Self>, id: &str, cmd: &str, client: &str) -> Reply {
        let (old_backend, new_gen, harness, cwd, prev_model, prev_extras) = {
            let mut i = self.inner.lock().unwrap();
            if i.launches >= 8 || self.stop.load(Ordering::Acquire) {
                return Err("reload busy or shutdown".into());
            }
            let s = i.sessions.get_mut(id).ok_or("unknown target")?;
            if s.backend.is_none()
                || s.controlling
                || s.consulting()
                || !matches!(s.status, "idle" | "done" | "error")
                || !s.approvals.is_empty()
                || !s.questions.is_empty()
            {
                return Err("session unavailable or busy".into());
            }
            s.controlling = true;
            s.remember(client);
            s.backend_gen = s.backend_gen.saturating_add(1);
            let new_gen = s.backend_gen;
            let old = s.backend.take();
            let ret = (
                old,
                new_gen,
                s.harness.clone(),
                PathBuf::from(&s.cwd),
                s.model().to_owned(),
                s.extra_options(),
            );
            i.launches += 1;
            ret
        };
        let _launch_guard = LaunchGuard(self);
        if let Some(old) = old_backend {
            old.close();
        }
        let new_sink = Sink {
            hub: Arc::downgrade(self),
            target: id.to_owned(),
        };
        let launch_res = crate::provider::launch_with_gen(
            &harness,
            &cwd,
            new_sink,
            new_gen,
            true,
            None,
            false,
            &prev_model,
            "default",
            &prev_extras,
        );
        let mut i = self.inner.lock().unwrap();
        let Some(s) = i.sessions.get_mut(id) else {
            drop(i);
            if let Ok(new_b) = launch_res {
                new_b.close();
            }
            return Err("session closed during reset".into());
        };
        s.controlling = false;
        s.mark_delivered(client, launch_res.is_ok());
        match launch_res {
            Ok(new_b) => {
                if s.status == "exited" {
                    drop(i);
                    new_b.close();
                    return Err("provider exited during reset".into());
                }
                s.backend = Some(Arc::from(new_b));
                if s.status == "error" {
                    s.status = "idle";
                }
                i.publish_snapshot(id, "session_updated");
                self.changed.notify_all();
                Ok(json!({"accepted":true,"control":cmd.trim_start_matches('/')}))
            }
            Err(e) => {
                s.status = "error";
                i.publish_snapshot(id, "session_updated");
                self.changed.notify_all();
                Err(e)
            }
        }
    }
    fn reload_session(self: &Arc<Self>, p: &Value) -> Reply {
        let id = required(p, "target_id")?;
        if p.get("model").is_some_and(|v| !v.is_string()) {
            return Err("invalid model".into());
        }
        let requested_model = p["model"].as_str().unwrap_or("");
        if requested_model.len() > 256 {
            return Err("invalid model".into());
        }
        if p.get("permission_mode").is_some_and(|v| !v.is_string()) {
            return Err("invalid permission_mode".into());
        }
        let requested_mode = p["permission_mode"].as_str().unwrap_or("");
        if requested_mode.len() > 256 || requested_mode.chars().any(char::is_control) {
            return Err("invalid permission_mode".into());
        }
        let (b, is_acp, harness_name, sid) = {
            let i = self.inner.lock().unwrap();
            let s = i.sessions.get(id).ok_or("unknown target")?;
            let b = s.backend.clone().ok_or("session not ready")?;
            let is_acp = matches!(s.harness.as_str(), "agy" | "cursor")
                || crate::catalog::is_provider(&s.harness);
            (b, is_acp, s.harness.clone(), s.session_id().to_owned())
        };
        if requested_mode.eq_ignore_ascii_case("yolo")
            && !crate::catalog::supports_yolo_flag(&harness_name)
        {
            return Err("unsupported permission mode for provider".into());
        }
        if !is_acp || sid.is_empty() || !b.supports_reload() {
            return Ok(json!({"reloaded": false, "session_id": sid}));
        }
        let (
            old_backend,
            new_gen,
            harness,
            cwd,
            effective_model,
            strict_model,
            mode,
            extras,
            allow_fresh,
        ) = {
            let mut i = self.inner.lock().unwrap();
            if i.launches >= 8 || self.stop.load(Ordering::Acquire) {
                return Err("reload busy or shutdown".into());
            }
            let s = i.sessions.get_mut(id).ok_or("unknown target")?;
            if s.backend.is_none()
                || s.controlling
                || s.consulting()
                || !matches!(s.status, "idle" | "done" | "error")
                || !s.approvals.is_empty()
                || !s.questions.is_empty()
                || !s.queued_prompts.is_empty()
                || s.session_id() != sid
            {
                return Err("session unavailable or busy".into());
            }
            s.controlling = true;
            s.backend_gen = s.backend_gen.saturating_add(1);
            let new_gen = s.backend_gen;
            let old = s.backend.take();
            let (effective_model, strict_model) = if requested_model.is_empty() {
                (s.model().to_owned(), false)
            } else {
                (requested_model.to_owned(), true)
            };
            let effective_mode = if requested_mode.is_empty() {
                s.permission_mode().to_owned()
            } else {
                requested_mode.to_owned()
            };
            let ret = (
                old,
                new_gen,
                s.harness.clone(),
                PathBuf::from(&s.cwd),
                effective_model,
                strict_model,
                effective_mode,
                s.extra_options(),
                s.is_empty_messages(),
            );
            i.launches += 1;
            ret
        };
        let _launch_guard = LaunchGuard(self);
        if let Some(old) = old_backend {
            old.close();
        }
        let new_sink = Sink {
            hub: Arc::downgrade(self),
            target: id.to_owned(),
        };
        let reload_res = crate::provider::reload(
            &harness,
            &cwd,
            new_sink,
            new_gen,
            &sid,
            allow_fresh,
            &effective_model,
            strict_model,
            &mode,
            &extras,
        );
        let mut i = self.inner.lock().unwrap();
        let Some(s) = i.sessions.get_mut(id) else {
            drop(i);
            if let Ok((new_b, _)) = reload_res {
                new_b.close();
            }
            return Err("session closed during reload".into());
        };
        s.controlling = false;
        match reload_res {
            Ok((new_b, new_sid)) => {
                if s.status == "exited" {
                    drop(i);
                    new_b.close();
                    return Err("provider exited during reload".into());
                }
                if s.status == "error" {
                    s.status = "idle";
                }
                s.backend = Some(Arc::from(new_b));
                s.last_interaction = Instant::now();
                i.publish_snapshot(id, "session_updated");
                self.changed.notify_all();
                Ok(json!({"reloaded": true, "session_id": new_sid}))
            }
            Err(e) => {
                s.status = "error";
                i.publish_snapshot(id, "session_updated");
                self.changed.notify_all();
                Err(e)
            }
        }
    }
}

#[cfg(test)]
mod tests;

#[cfg(test)]
mod queue_race;
