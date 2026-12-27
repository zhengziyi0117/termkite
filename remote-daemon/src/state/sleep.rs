//! Release a recoverable ACP process without discarding its target or transcript.
use super::{project, Hub, LaunchGuard, Session};
use crate::api::{Backend, Event, Sink};
use std::{
    path::Path,
    sync::{atomic::Ordering, Arc, OnceLock},
    time::{Duration, Instant},
};

const IDLE: Duration = Duration::from_secs(60 * 60);
type ResultCell = Arc<OnceLock<Result<(), String>>>;

fn eligible(s: &Session, now: Instant) -> bool {
    !s.sleeping
        && matches!(s.status, "idle" | "done")
        && now.saturating_duration_since(s.last_interaction) >= IDLE
        && !s.session_id().trim().is_empty()
        && (matches!(s.harness.as_str(), "agy" | "cursor")
            || crate::catalog::is_provider(&s.harness))
        && !s.is_busy()
        && s.seen.iter().all(|(_, delivered)| *delivered == Some(true))
}

// A failed handshake (including the child's Closed event) must leave the old
// session untouched. Only publish the new metadata after verifying the resume.
pub(super) struct Wake {
    generation: u64,
    result: ResultCell,
    pending: Option<Vec<Event>>,
}

impl Wake {
    fn validated_events(&mut self, request: &Resume) -> Option<Vec<Event>> {
        let events = self.pending.take()?;
        let mut mode = None;
        for event in &events {
            if let Event::Context(ctx) = event {
                if ctx
                    .get("session_id")
                    .is_some_and(|v| v != &request.native_id)
                    || ctx.get("cwd").is_some_and(|v| v != &request.cwd)
                {
                    return None;
                }
                if let Some(value) = ctx.get("permission_mode") {
                    mode = Some(value.as_str()?);
                }
            }
        }
        // The normal reload path may treat requested settings as best-effort.
        // Never automatically submit under a changed permission policy.
        if mode.is_some_and(|m| {
            m != request.mode
                && !(m.eq_ignore_ascii_case("default")
                    && request.mode.eq_ignore_ascii_case("default"))
        }) {
            return None;
        }
        Some(events)
    }

    pub(super) fn stage(&mut self, generation: Option<u64>, event: Event) {
        if generation != Some(self.generation) {
            return;
        }
        if let Some(pending) = &mut self.pending {
            // ACP suppresses history replay on reload. Reject unexpected turn
            // traffic and cap the number of early option/activity updates.
            if pending.len() >= 64
                || !matches!(
                    event,
                    Event::Context(_)
                        | Event::Title(_)
                        | Event::ActivityTool(_)
                        | Event::ActivitySystemMessage(_)
                )
            {
                self.pending = None;
            } else {
                pending.push(event);
            }
        }
    }
}

struct Resume {
    generation: u64,
    harness: String,
    cwd: String,
    native_id: String,
    model: String,
    mode: String,
    extras: Vec<(String, String)>,
}

impl Hub {
    pub(super) fn sleep_idle_sessions(&self, now: Instant) {
        let candidates: Vec<_> = self
            .inner
            .lock()
            .unwrap()
            .sessions
            .values()
            .filter(|s| eligible(s, now))
            .filter_map(|s| Some((s.id.clone(), s.backend.clone()?)))
            .collect();
        for (id, backend) in candidates {
            // No backend calls under the Hub mutex. Recheck after the capability probe.
            if !backend.supports_reload() {
                continue;
            }
            let mut inner = self.inner.lock().unwrap();
            if inner.draining || self.stop.load(Ordering::Acquire) {
                return;
            }
            let Some(s) = inner.sessions.get_mut(&id) else {
                continue;
            };
            if !eligible(s, now) || !s.backend.as_ref().is_some_and(|b| Arc::ptr_eq(b, &backend)) {
                continue;
            }
            s.backend_gen += 1;
            s.backend = None;
            s.sleeping = true;
            s.controlling = true;
            inner.launches += 1;
            inner.publish_snapshot(&id, "session_updated");
            self.changed.notify_all();
            drop(inner);
            let _guard = LaunchGuard(self);
            backend.close();
            let mut inner = self.inner.lock().unwrap();
            if let Some(s) = inner.sessions.get_mut(&id) {
                s.controlling = false;
            }
            // Release this lock before LaunchGuard wakes senders.
            drop(inner);
        }
    }

    /// Call without the Hub lock, after checking the sender's authority. Recheck
    /// the binding and delivery prerequisites under the lock before sending.
    pub(super) fn wake_if_sleeping(self: &Arc<Self>, id: &str) -> Result<(), String> {
        self.wake_with(id, |r| {
            let cwd = project(Some(&r.cwd))?;
            if cwd != Path::new(&r.cwd) {
                return Err("session project changed".into());
            }
            crate::provider::reload(
                &r.harness,
                &cwd,
                Sink {
                    hub: Arc::downgrade(self),
                    target: id.into(),
                },
                r.generation,
                &r.native_id,
                false, // Never start a fresh session, even for an empty transcript.
                &r.model,
                false,
                &r.mode,
                &r.extras,
            )
        })
    }

    fn wake_with(
        &self,
        id: &str,
        resume: impl FnOnce(&Resume) -> Result<(Box<dyn Backend>, String), String>,
    ) -> Result<(), String> {
        let mut inner = self
            .changed
            .wait_while(self.inner.lock().unwrap(), |i| {
                i.sessions
                    .get(id)
                    .is_some_and(|s| s.sleeping && s.controlling)
                    && !i.waking.contains_key(id)
            })
            .unwrap();
        if let Some(wake) = inner.waking.get(id) {
            let result = wake.result.clone();
            drop(inner);
            return result.wait().clone();
        }
        let s = inner.sessions.get(id).ok_or("unknown target")?;
        if !s.sleeping {
            return s
                .backend
                .as_ref()
                .map(|_| ())
                .ok_or_else(|| "session not ready".into());
        }
        if inner.draining || self.stop.load(Ordering::Acquire) || inner.launches >= 8 {
            return Err("resume busy or shutdown".into());
        }
        let s = inner.sessions.get_mut(id).unwrap();
        s.controlling = true;
        s.backend_gen += 1;
        let request = Resume {
            generation: s.backend_gen,
            harness: s.harness.clone(),
            cwd: s.cwd.clone(),
            native_id: s.session_id().to_owned(),
            model: s.model().to_owned(),
            mode: s.permission_mode().to_owned(),
            extras: s.extra_options(),
        };
        inner.waking.insert(
            id.into(),
            Wake {
                generation: request.generation,
                result: Arc::new(OnceLock::new()),
                pending: Some(Vec::new()),
            },
        );
        inner.launches += 1;
        drop(inner);

        let _guard = LaunchGuard(self);
        let launched = resume(&request);
        let mut inner = self.inner.lock().unwrap();
        let mut wake = inner.waking.remove(id).unwrap();
        let events = wake.validated_events(&request);
        let stopping = inner.draining || self.stop.load(Ordering::Acquire);
        let mut cleanup = None;
        let result = if let Some(s) = inner.sessions.get_mut(id) {
            s.controlling = false;
            match (launched, events) {
                (Ok((backend, sid)), Some(events))
                    if !stopping
                        && s.sleeping
                        && s.backend_gen == request.generation
                        && s.session_id() == request.native_id
                        && sid == request.native_id =>
                {
                    for event in events {
                        s.apply(event);
                    }
                    s.backend = Some(Arc::from(backend));
                    s.sleeping = false;
                    s.last_interaction = Instant::now();
                    inner.publish_snapshot(id, "session_updated");
                    Ok(())
                }
                (Ok((backend, _)), _) => {
                    cleanup = Some(backend);
                    Err("session changed or provider exited during resume".into())
                }
                (Err(e), _) => Err(e),
            }
        } else {
            cleanup = launched.ok().map(|(backend, _)| backend);
            Err("session closed during resume".into())
        };
        drop(inner);
        if let Some(backend) = cleanup {
            backend.close();
        }
        let _ = wake.result.set(result.clone());
        result
    }
}

#[cfg(test)]
mod tests;
