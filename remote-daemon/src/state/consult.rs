//! A one-turn grant belongs to the initiating session. Only its native tool
//! callback may spend it. Neither message text nor a mobile RPC can return a result.
use super::{handoff::matches_session, required, Event, Hub, Inner, Reply, Session};
use serde_json::{json, Value};
use std::{
    sync::Arc,
    time::{Duration, Instant},
};

pub(crate) struct Consult {
    id: String,
    source_sid: String,
    peer: String,
    sid: String,
    agent: String,
    cwd: String,
    role: String,
    status: &'static str,
    dispatched: bool,
}

impl Consult {
    fn matches(&self, s: &Session) -> bool {
        s.id == self.peer && matches_session(s, &self.sid, &self.agent, &self.cwd)
    }
    fn active(&self) -> bool {
        self.status == "available" || self.waiting()
    }
    fn waiting(&self) -> bool {
        matches!(self.status, "working" | "approval" | "question")
    }
    pub fn view(&self) -> Value {
        json!({"id": self.id, "peer_id": self.peer, "status": self.status})
    }
}

// Bound to the peer's Session::begin, never found by searching retained messages.
pub(crate) struct Incoming {
    id: String,
    answer: String,
    incomplete: bool,
    cancelled: bool,
}

impl Session {
    pub fn consulting(&self) -> bool {
        self.incoming.is_some() || self.consult.as_ref().is_some_and(Consult::active)
    }
    pub fn observe_consult(&mut self, event: &Event) {
        if let Some(c) = self.consult.as_mut() {
            match event {
                Event::Finished | Event::CompactStarted if c.status == "available" => {
                    c.status = "unused"
                }
                Event::Failed
                | Event::TurnError(_)
                | Event::Closed
                | Event::Finished
                | Event::Interrupted
                    if c.active() =>
                {
                    c.status = if matches!(event, Event::Failed | Event::TurnError(_)) {
                        "failed"
                    } else {
                        "cancelled"
                    }
                }
                Event::Reset => self.consult = None,
                _ => {}
            }
        }
        let Some(r) = &mut self.incoming else { return };
        let acp = !matches!(self.harness.as_str(), "codex" | "claude");
        let text = match event {
            Event::FinalAnswer(text) if !acp => {
                r.answer.clear();
                text
            }
            Event::Text(text) if acp => text,
            Event::Tool { .. } if acp => {
                r.answer.clear();
                return;
            }
            Event::Question(_) if acp => {
                r.incomplete = true;
                return;
            }
            Event::Interrupted => {
                r.cancelled = true;
                return;
            }
            _ => return,
        };
        if r.answer.len() + text.len() <= 16_384 {
            r.answer.push_str(text);
        } else {
            r.incomplete = true;
        }
    }
}

fn ready(s: &Session) -> bool {
    matches!(s.status, "idle" | "done")
        && !s.is_busy()
        && s.seen.iter().all(|(_, sent)| *sent == Some(true))
}

impl Inner {
    fn set_consult_status(&mut self, id: &str, status: &'static str) {
        let Some(c) = self.sessions.get_mut(id).and_then(|s| s.consult.as_mut()) else {
            return;
        };
        if c.status == status {
            return;
        }
        c.status = status;
        self.publish_snapshot(id, "session_updated");
    }

    pub(super) fn stop_consult(&mut self, id: &str, status: &'static str) {
        let Some(c) = self.sessions.get(id).and_then(|s| s.consult.as_ref()) else {
            return;
        };
        let active = c.active();
        let (peer, grant) = (c.peer.clone(), c.id.clone());
        if let Some(s) = self.sessions.get_mut(&peer) {
            if s.incoming.as_ref().is_some_and(|r| r.id == grant) {
                s.incoming = None;
            }
        }
        if active {
            self.set_consult_status(id, status);
        }
    }
}

impl Hub {
    pub(super) fn send_consult(self: &Arc<Self>, p: &Value) -> Reply {
        let id = required(p, "target_id")?;
        let peer = required(p, "peer_id")?;
        let client = required(p, "client_msg_id")?;
        let text = required(p, "text")?;
        let role = p["role"].as_str().ok_or("missing role")?;
        if p.as_object().is_none_or(|v| v.len() != 11)
            || id == peer
            || client.trim().is_empty()
            || client.len() > 256
            || role.len() > 256
            || role
                .chars()
                .any(|c| c.is_control() || matches!(c, '\u{2028}' | '\u{2029}'))
            || text.trim().is_empty()
            || text.trim_start().starts_with('/')
            || text.len() > 16_384
        {
            return Err("invalid consult request".into());
        }
        let mut i = self.inner.lock().unwrap();
        let from = i.sessions.get(id).ok_or("unknown source")?;
        let to = i.sessions.get(peer).ok_or("unknown peer")?;
        if i.draining
            || !from.can_consult()
            || !matches_session(
                from,
                required(p, "target_session_id")?,
                required(p, "target_agent")?,
                required(p, "target_cwd")?,
            )
            || !matches_session(
                to,
                required(p, "peer_session_id")?,
                required(p, "peer_agent")?,
                required(p, "peer_cwd")?,
            )
            || (from.harness == to.harness && from.session_id() == to.session_id())
        {
            return Err("consult session changed or unavailable".into());
        }
        if let Some((_, sent)) = from.seen.iter().find(|(key, _)| key == client) {
            return match sent {
                Some(true) => Ok(json!({"accepted":true,"deduplicated":true})),
                _ => Err("consult submission unconfirmed".into()),
            };
        }
        if !ready(from) || !ready(to) {
            return Err("consult session busy".into());
        }
        let b = from.backend.clone().ok_or("source unavailable")?;
        let grant = Consult {
            id: format!("{}-{}", self.instance, i.seq),
            source_sid: from.session_id().into(),
            peer: peer.into(),
            sid: to.session_id().into(),
            agent: to.harness.clone(),
            cwd: to.cwd.clone(),
            role: role.into(),
            status: "available",
            dispatched: false,
        };
        let s = i.sessions.get_mut(id).unwrap();
        s.begin(text, client);
        s.consult = Some(grant);
        i.publish_snapshot(id, "turn_started");
        self.changed.notify_all();
        drop(i);
        let sent = b.prompt(text);
        if let Some(s) = self.inner.lock().unwrap().sessions.get_mut(id) {
            s.mark_delivered(client, sent.is_ok());
        }
        if let Err(e) = sent {
            self.receive(id, Event::Failed);
            return Err(e);
        }
        Ok(json!({"accepted":true}))
    }

    pub fn authorized_peer(&self, id: &str, sid: &str) -> Option<Value> {
        let i = self.inner.lock().unwrap();
        let s = i.sessions.get(id)?;
        let c = s.consult.as_ref()?;
        let peer = i.sessions.get(&c.peer)?;
        if i.draining
            || s.status != "working"
            || c.source_sid != sid
            || s.session_id() != sid
            || c.status != "available"
            || !c.matches(peer)
        {
            return None;
        }
        Some(
            json!({"name": peer.peer_name(), "harness": c.agent, "cwd": c.cwd, "role": c.role,
            "short_id": c.sid.chars().take(8).collect::<String>(), "status":if peer.sleeping {"sleeping"} else if ready(peer) {"idle"} else {"busy"}}),
        )
    }

    pub fn ask_peer(self: &Arc<Self>, id: &str, sid: &str, task: &str) -> Option<String> {
        if task.trim().is_empty() || task.len() > 16_000 {
            return None;
        }
        let mut i = self.inner.lock().unwrap();
        let s = i.sessions.get(id)?;
        let c = s.consult.as_ref()?;
        if i.draining
            || s.status != "working"
            || c.source_sid != sid
            || s.session_id() != sid
            || c.status != "available"
        {
            return None;
        }
        let grant = c.id.clone();
        let peer = c.peer.clone();
        let hub = self.clone();
        let source = id.to_owned();
        let key = grant.clone();
        let text = format!("[TermKite] Codex · {grant}\n{task}");
        i.set_consult_status(id, "working");
        self.changed.notify_all();
        // Waking a sleeping session must not block Codex's event reader or the Hub lock.
        if std::thread::Builder::new()
            .name("termkite-consult".into())
            .spawn(move || {
                if hub.dispatch_peer(&source, &key, &peer, &text).is_err() {
                    hub.finish_consult(&source, &key, "failed");
                }
            })
            .is_err()
        {
            i.stop_consult(id, "failed");
            return None;
        }
        Some(grant)
    }

    fn dispatch_peer(
        self: &Arc<Self>,
        id: &str,
        grant: &str,
        peer: &str,
        text: &str,
    ) -> Result<(), String> {
        let backend = loop {
            let mut i = self.inner.lock().unwrap();
            let s = i.sessions.get(id).ok_or("source closed")?;
            let c = s.consult.as_ref().ok_or("grant expired")?;
            let to = i.sessions.get(peer).ok_or("peer closed")?;
            if i.draining
                || s.status != "working"
                || s.session_id() != c.source_sid
                || c.id != grant
                || c.status != "working"
                || !c.matches(to)
                || !ready(to)
            {
                return Err("peer unavailable".into());
            }
            if to.sleeping {
                drop(i);
                self.wake_if_sleeping(peer)?;
                continue;
            }
            let backend = to.backend.clone().ok_or("peer unavailable")?;
            let to = i.sessions.get_mut(peer).unwrap();
            to.begin(text, grant);
            to.incoming = Some(Incoming {
                id: grant.into(),
                answer: String::new(),
                incomplete: false,
                cancelled: false,
            });
            i.publish_snapshot(peer, "turn_started");
            self.changed.notify_all();
            break backend;
        };
        let sent = backend.prompt(text);
        let mut i = self.inner.lock().unwrap();
        if let Some(to) = i.sessions.get_mut(peer) {
            to.mark_delivered(grant, sent.is_ok());
            if sent.is_err()
                && to.status == "working"
                && to.seen.back().is_some_and(|(key, _)| key == grant)
            {
                to.apply(Event::Failed);
                i.publish_snapshot(peer, "session_updated");
            }
        }
        if let Some(c) = i
            .sessions
            .get_mut(id)
            .and_then(|s| s.consult.as_mut())
            .filter(|c| c.id == grant)
        {
            c.dispatched = sent.is_ok();
        }
        self.changed.notify_all();
        sent
    }

    pub fn finish_consult(&self, id: &str, grant: &str, status: &'static str) {
        let mut i = self.inner.lock().unwrap();
        if i.sessions
            .get(id)
            .and_then(|s| s.consult.as_ref())
            .is_some_and(|c| c.id == grant)
        {
            i.stop_consult(id, status);
            self.changed.notify_all();
        }
    }

    // Called by the existing Codex tick only while this native tool call is pending.
    pub fn poll_consult(
        &self,
        id: &str,
        grant: &str,
        since: Instant,
    ) -> Option<Result<String, &'static str>> {
        let mut i = self.inner.lock().unwrap();
        let Some(s) = i.sessions.get(id) else {
            return Some(Err("cancelled"));
        };
        let Some(c) = s.consult.as_ref().filter(|c| c.id == grant && c.waiting()) else {
            return Some(Err("failed"));
        };
        if s.status != "working" || c.source_sid != s.session_id() {
            return Some(Err("cancelled"));
        }
        if since.elapsed() >= Duration::from_secs(600) {
            return Some(Err("timeout"));
        }
        if !c.dispatched {
            return None;
        }
        let Some(peer) = i.sessions.get(&c.peer).filter(|p| c.matches(p)) else {
            return Some(Err("failed"));
        };
        let Some(r) = peer.incoming.as_ref().filter(|r| r.id == grant) else {
            return Some(Err("incomplete"));
        };
        if r.cancelled {
            return Some(Err("cancelled"));
        }
        if peer.status == "done" && peer.questions.is_empty() {
            if r.incomplete
                || r.answer.trim().is_empty()
                || !peer.approvals.is_empty()
                || peer.running_activities() > 0
            {
                return Some(Err("incomplete"));
            }
            return Some(Ok(r.answer.clone()));
        }
        if !matches!(peer.status, "working" | "done") {
            return Some(Err("failed"));
        }
        let status = if !peer.approvals.is_empty() {
            "approval"
        } else if !peer.questions.is_empty() {
            "question"
        } else {
            "working"
        };
        if c.status != status {
            i.set_consult_status(id, status);
            self.changed.notify_all();
        }
        None
    }
}
