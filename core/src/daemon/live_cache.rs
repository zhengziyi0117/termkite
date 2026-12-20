use std::collections::{HashMap, HashSet};
use std::time::{Duration, Instant};

use crate::agents::{AiChatSnapshot, AiDashboard, AiItem};

use super::protocol::{DaemonAttachedFrame, DaemonEventFrame, DaemonTextDeltaDto};

#[derive(Debug, Default)]
pub struct DaemonLiveCache {
    pub instance_id: Option<String>,
    // Last consumed event, not the head announced before the replay.
    pub latest_seq: u64,
    attached_head_seq: u64,
    snapshot_revision: u64,
    pub snapshot_epoch: u64,
    replay_blocked: HashSet<String>,
    pub dashboard: Option<(Instant, AiDashboard)>,
    snapshots: HashMap<String, CachedChatSnapshot>,
    pub subscription_alive_at: Option<Instant>,
}

#[derive(Debug)]
struct CachedChatSnapshot {
    received: Instant,
    snapshot: AiChatSnapshot,
    from_rpc: bool,
    needs_refresh: bool,
}

impl DaemonLiveCache {
    pub fn apply_attached(&mut self, frame: DaemonAttachedFrame) {
        let now = Instant::now();
        self.subscription_alive_at = Some(now);
        if frame.reset_required
            || self
                .instance_id
                .as_ref()
                .zip(frame.instance_id.as_ref())
                .is_some_and(|(old, new)| old != new)
        {
            // Rust sent an authoritative baseline, not a replay for the old boot.
            self.latest_seq = frame.latest_seq;
            self.invalidate_all_snapshots();
            self.replay_blocked.clear();
        } else if frame.latest_seq < self.latest_seq {
            // A restarted daemon uses a new sequence space. An old --since cursor may
            // have suppressed this attachment's replay; allow its new live events.
            self.latest_seq = 0;
            self.invalidate_all_snapshots();
            self.replay_blocked.clear();
        }
        self.instance_id = frame.instance_id;
        self.attached_head_seq = frame.latest_seq;
        let items: Vec<AiItem> = frame.items.into_iter().map(AiItem::from).collect();
        self.snapshots
            .retain(|id, _| items.iter().any(|item| item.id == *id));
        self.replay_blocked
            .retain(|id| items.iter().any(|item| item.id == *id));
        let workspaces = if items.is_empty() {
            Vec::new()
        } else {
            vec!["TermKite".to_owned()]
        };
        self.dashboard = Some((
            now,
            AiDashboard {
                version: format!("daemon-{}", super::DAEMON_VERSION),
                running: true,
                workspaces,
                items,
                note: String::new(),
            },
        ));
    }

    pub fn apply_event(&mut self, ev: DaemonEventFrame) -> bool {
        if ev.seq > 0 && ev.seq <= self.latest_seq {
            return false;
        }
        let replay = ev.seq > 0 && ev.seq <= self.attached_head_seq;
        let now = Instant::now();
        self.subscription_alive_at = Some(now);
        if ev.seq > 0 {
            self.latest_seq = ev.seq;
        }

        if ev.kind == "session_closed" {
            if !replay {
                self.invalidate_snapshot(&ev.target_id);
                self.replay_blocked.remove(&ev.target_id);
                if let Some((ts, dash)) = self.dashboard.as_mut() {
                    dash.items.retain(|i| i.id != ev.target_id);
                    *ts = now;
                }
            }
            return true;
        }

        // The attached frame already contains the latest dashboard. Historical events
        // repair missing chat snapshots, but must not resurrect or roll back items.
        if let Some(item_dto) = ev.item.filter(|_| !replay) {
            let item = AiItem::from(item_dto);
            let dash_entry = self.dashboard.get_or_insert_with(|| {
                (
                    now,
                    AiDashboard {
                        version: format!("daemon-{}", super::DAEMON_VERSION),
                        running: true,
                        workspaces: vec!["TermKite".to_owned()],
                        items: Vec::new(),
                        note: String::new(),
                    },
                )
            });
            dash_entry.0 = now;
            if let Some(existing) = dash_entry.1.items.iter_mut().find(|i| i.id == item.id) {
                *existing = item;
            } else {
                dash_entry.1.items.insert(0, item);
            }
            if dash_entry.1.workspaces.is_empty() {
                dash_entry.1.workspaces.push("TermKite".to_owned());
            }
        }

        if let Some(snap_dto) = ev.snapshot {
            let tid = if snap_dto.target_id.is_empty() {
                ev.target_id.clone()
            } else {
                snap_dto.target_id.clone()
            };
            if !tid.is_empty()
                && (ev.target_id.is_empty() || tid == ev.target_id)
                && (!replay
                    || self
                        .dashboard
                        .as_ref()
                        .is_some_and(|(_, dash)| dash.items.iter().any(|item| item.id == tid)))
            {
                let mut snapshot = AiChatSnapshot::from(snap_dto);
                snapshot.target_id = tid.clone();
                if replay {
                    if self.replay_blocked.contains(&tid) {
                        return true;
                    }
                    if let Some(current) = self.snapshots.get_mut(&tid).filter(|s| s.from_rpc) {
                        // A catch-up frame may predate an already displayed direct read.
                        // Ask the recovery path for a fresh view instead of flashing it.
                        current.needs_refresh = true;
                        return true;
                    }
                } else {
                    self.replay_blocked.remove(&tid);
                }
                self.stamp_snapshot(&mut snapshot);
                self.snapshots.insert(
                    tid,
                    CachedChatSnapshot {
                        received: now,
                        snapshot,
                        from_rpc: false,
                        needs_refresh: false,
                    },
                );
            }
        } else if let Some(delta) = ev.delta {
            self.apply_text_delta(&ev.target_id, delta, replay, now);
        }

        true
    }

    fn apply_text_delta(
        &mut self,
        target_id: &str,
        delta: DaemonTextDeltaDto,
        replay: bool,
        now: Instant,
    ) {
        if target_id.is_empty() || delta.msg_id.is_empty() || delta.chunk.is_empty() {
            return;
        }
        if replay {
            if self.replay_blocked.contains(target_id) {
                return;
            }
            if let Some(current) = self.snapshots.get_mut(target_id).filter(|s| s.from_rpc) {
                current.needs_refresh = true;
                return;
            }
        } else {
            self.replay_blocked.remove(target_id);
        }

        let mut applied = false;
        if let Some(cached) = self.snapshots.get_mut(target_id) {
            if !cached.needs_refresh {
                if let Some(msg) = cached
                    .snapshot
                    .messages
                    .iter_mut()
                    .rev()
                    .find(|m| m.id == delta.msg_id)
                {
                    let field = match delta.field.as_str() {
                        "text" => Some((&mut msg.text, msg.text_truncated)),
                        "thinking" => Some((&mut msg.thinking, msg.thinking_truncated)),
                        _ => None,
                    };
                    if let Some((target, truncated)) = field {
                        if truncated {
                            cached.needs_refresh = true;
                        } else if let Some(offset) = delta.offset {
                            let cur_chars = target.chars().count();
                            if cur_chars == offset {
                                target.push_str(&delta.chunk);
                                applied = true;
                            } else if cur_chars > offset {
                                let suffix: String =
                                    delta.chunk.chars().skip(cur_chars - offset).collect();
                                if suffix.is_empty() {
                                    cached.received = now;
                                } else {
                                    target.push_str(&suffix);
                                    applied = true;
                                }
                            } else {
                                cached.needs_refresh = true;
                            }
                        } else {
                            target.push_str(&delta.chunk);
                            applied = true;
                        }
                        if applied {
                            cached.received = now;
                            cached.from_rpc = false;
                        }
                    }
                } else {
                    cached.needs_refresh = true;
                }
            }
        }
        if applied {
            self.snapshot_revision += 1;
            let rev = self.snapshot_revision;
            if let Some(cached) = self.snapshots.get_mut(target_id) {
                cached.snapshot.cache_revision = rev;
            }
        }
    }

    pub fn fresh_snapshot(&self, target_id: &str, max_age: Duration) -> Option<AiChatSnapshot> {
        self.fresh_snapshot_after(target_id, max_age, 0)
    }

    pub fn fresh_snapshot_after(
        &self,
        target_id: &str,
        max_age: Duration,
        after_revision: u64,
    ) -> Option<AiChatSnapshot> {
        let alive = self
            .subscription_alive_at
            .is_some_and(|ts| ts.elapsed() <= max_age);
        if !alive {
            return None;
        }
        self.snapshots
            .get(target_id)
            .filter(|cached| {
                !cached.needs_refresh
                    && cached.received.elapsed() <= max_age
                    && cached.snapshot.cache_revision > after_revision
            })
            .map(|cached| cached.snapshot.clone())
    }

    fn stamp_snapshot(&mut self, snapshot: &mut AiChatSnapshot) {
        self.snapshot_revision += 1;
        snapshot.cache_revision = self.snapshot_revision;
    }

    pub fn invalidate_snapshot(&mut self, target_id: &str) {
        self.snapshot_epoch += 1;
        self.snapshots.remove(target_id);
        self.replay_blocked.insert(target_id.to_owned());
    }

    pub fn invalidate_all_snapshots(&mut self) {
        self.snapshot_epoch += 1;
        self.replay_blocked.extend(self.snapshots.keys().cloned());
        self.snapshots.clear();
    }

    pub fn complete_snapshot_rpc(
        &mut self,
        target_id: &str,
        started: Instant,
        started_epoch: u64,
        mut snapshot: AiChatSnapshot,
    ) -> Option<AiChatSnapshot> {
        // Don't roll back a live snapshot while the fallback SSH RPC is in flight.
        if let Some(fresh) = self
            .snapshots
            .get(target_id)
            .filter(|cached| cached.received >= started)
        {
            return (!fresh.needs_refresh).then(|| fresh.snapshot.clone());
        }
        if self.snapshot_epoch != started_epoch {
            return None;
        }
        self.stamp_snapshot(&mut snapshot);
        self.snapshots.insert(
            target_id.to_owned(),
            CachedChatSnapshot {
                received: Instant::now(),
                snapshot: snapshot.clone(),
                from_rpc: true,
                needs_refresh: false,
            },
        );
        Some(snapshot)
    }

    pub fn fresh_dashboard(&self, max_age: Duration) -> Option<AiDashboard> {
        let alive = self
            .subscription_alive_at
            .is_some_and(|ts| ts.elapsed() <= max_age);
        if !alive {
            return None;
        }
        self.dashboard
            .as_ref()
            .filter(|(ts, _)| ts.elapsed() <= max_age)
            .map(|(_, d)| d.clone())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::daemon::protocol::{DaemonItemDto, DaemonMessageDto, DaemonSnapshotDto};

    fn thought_event(seq: u64, id: &str, status: &str, thinking: &str) -> DaemonEventFrame {
        DaemonEventFrame {
            seq,
            kind: "session_update".to_owned(),
            target_id: id.to_owned(),
            item: Some(DaemonItemDto {
                id: id.to_owned(),
                is_agent: true,
                status: status.to_owned(),
                ..Default::default()
            }),
            snapshot: Some(DaemonSnapshotDto {
                target_id: id.to_owned(),
                status: status.to_owned(),
                messages: vec![DaemonMessageDto {
                    id: "assistant-fixture".to_owned(),
                    role: "assistant".to_owned(),
                    thinking: thinking.to_owned(),
                    ..Default::default()
                }],
                ..Default::default()
            }),
            delta: None,
        }
    }

    #[test]
    fn live_cache_enforces_monotonic_seq_and_close_eviction() {
        let mut cache = DaemonLiveCache {
            latest_seq: 5,
            ..Default::default()
        };
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 5,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                is_agent: true,
                status: "working".to_owned(),
                ..Default::default()
            }],
        });
        assert_eq!(cache.latest_seq, 5);
        assert_eq!(
            cache
                .fresh_dashboard(Duration::from_secs(5))
                .unwrap()
                .items
                .len(),
            1
        );

        // Stale seq <= 5 must be ignored
        assert!(!cache.apply_event(DaemonEventFrame {
            seq: 5,
            kind: "session_update".to_owned(),
            target_id: "agy-1".to_owned(),
            ..Default::default()
        }));

        // Newer seq = 6 updates snapshot & item
        assert!(cache.apply_event(DaemonEventFrame {
            seq: 6,
            kind: "turn_completed".to_owned(),
            target_id: "agy-1".to_owned(),
            item: Some(DaemonItemDto {
                id: "agy-1".to_owned(),
                is_agent: true,
                status: "done".to_owned(),
                ..Default::default()
            }),
            snapshot: Some(DaemonSnapshotDto {
                target_id: "agy-1".to_owned(),
                status: "done".to_owned(),
                ..Default::default()
            }),
            delta: None,
        }));
        assert_eq!(cache.latest_seq, 6);
        assert_eq!(
            cache
                .fresh_snapshot("agy-1", Duration::from_secs(5))
                .unwrap()
                .status,
            "done"
        );

        // Close removes snapshot & item
        assert!(cache.apply_event(DaemonEventFrame {
            seq: 7,
            kind: "session_closed".to_owned(),
            target_id: "agy-1".to_owned(),
            ..Default::default()
        }));
        assert!(cache
            .fresh_snapshot("agy-1", Duration::from_secs(5))
            .is_none());
        assert!(cache
            .fresh_dashboard(Duration::from_secs(5))
            .unwrap()
            .items
            .is_empty());
    }

    #[test]
    fn attachment_replays_new_thought_without_rolling_back_dashboard() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(5, "agy-1", "working", "A"));
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 8,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                status: "done".to_owned(),
                ..Default::default()
            }],
        });

        assert_eq!(cache.latest_seq, 5);
        assert!(cache.apply_event(thought_event(6, "agy-1", "working", "AB")));
        assert!(cache.apply_event(thought_event(7, "closed-target", "working", "old")));
        assert!(cache.fresh_snapshot("closed-target", age).is_none());
        assert_eq!(cache.fresh_dashboard(age).unwrap().items[0].status, "done");
        assert!(cache.apply_event(thought_event(8, "agy-1", "done", "ABC")));
        assert!(!cache.apply_event(thought_event(8, "agy-1", "working", "stale")));
        assert_eq!(
            cache.fresh_snapshot("agy-1", age).unwrap().messages[0].thinking,
            "ABC"
        );
        assert_eq!(cache.latest_seq, 8);
        assert!(cache.apply_event(thought_event(9, "agy-1", "working", "next")));
        assert_eq!(
            cache.fresh_dashboard(age).unwrap().items[0].status,
            "working"
        );
    }

    #[test]
    fn attachment_discards_old_cache_if_daemon_sequence_restarts() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(123, "agy-1", "working", "old"));
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 1,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                ..Default::default()
            }],
        });

        assert_eq!(cache.latest_seq, 0);
        assert!(cache.fresh_snapshot("agy-1", age).is_none());
        assert!(cache.apply_event(thought_event(2, "agy-1", "working", "new")));
        assert_eq!(
            cache.fresh_snapshot("agy-1", age).unwrap().messages[0].thinking,
            "new"
        );
    }

    #[test]
    fn local_peek_delivers_only_new_versions_of_the_requested_chat() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(1, "agy-1", "working", "A"));
        let first = cache.fresh_snapshot_after("agy-1", age, 0).unwrap();
        assert_eq!(first.messages[0].thinking, "A");
        cache.apply_event(thought_event(2, "other-conversation", "working", "other"));
        assert!(cache
            .fresh_snapshot_after("agy-1", age, first.cache_revision)
            .is_none());

        let fallback_started = Instant::now();
        cache.apply_event(thought_event(3, "agy-1", "working", "AB"));
        let latest = cache
            .fresh_snapshot_after("agy-1", age, first.cache_revision)
            .unwrap();
        let recovered = cache
            .complete_snapshot_rpc("agy-1", fallback_started, cache.snapshot_epoch, first)
            .unwrap();
        assert_eq!(recovered.cache_revision, latest.cache_revision);
        assert_eq!(recovered.messages[0].thinking, "AB");
        assert!(cache
            .fresh_snapshot_after("agy-1", age, latest.cache_revision)
            .is_none());
    }

    #[test]
    fn replay_never_replaces_an_already_visible_direct_read() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(1, "agy-1", "working", "A"));
        let old_request_started = Instant::now();
        let newer =
            AiChatSnapshot::from(thought_event(4, "agy-1", "done", "ABC").snapshot.unwrap());
        let actual = cache
            .complete_snapshot_rpc("agy-1", Instant::now(), cache.snapshot_epoch, newer.clone())
            .unwrap();
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 3,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                status: "done".to_owned(),
                ..Default::default()
            }],
        });
        cache.apply_event(thought_event(2, "agy-1", "working", "AB"));
        assert!(cache
            .fresh_snapshot_after("agy-1", age, actual.cache_revision)
            .is_none());
        assert!(cache.fresh_snapshot("agy-1", age).is_none());
        let older =
            AiChatSnapshot::from(thought_event(2, "agy-1", "working", "AB").snapshot.unwrap());
        assert!(cache
            .complete_snapshot_rpc("agy-1", old_request_started, cache.snapshot_epoch, older)
            .is_none());
        let rechecked = cache
            .complete_snapshot_rpc("agy-1", Instant::now(), cache.snapshot_epoch, newer)
            .unwrap();
        assert_eq!(rechecked.messages[0].thinking, "ABC");
    }

    #[test]
    fn invalidation_rejects_in_flight_rpc_and_replay_until_new_live_state() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(thought_event(1, "agy-1", "working", "old"));
        let started = Instant::now();
        let epoch = cache.snapshot_epoch;
        let old = cache.fresh_snapshot("agy-1", age).unwrap();
        cache.invalidate_snapshot("agy-1");
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: None,
            reset_required: false,
            latest_seq: 2,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                ..Default::default()
            }],
        });
        cache.apply_event(thought_event(2, "agy-1", "working", "old replay"));
        assert!(cache.fresh_snapshot("agy-1", age).is_none());
        assert!(cache
            .complete_snapshot_rpc("agy-1", started, epoch, old)
            .is_none());
        cache.apply_event(thought_event(3, "agy-1", "working", "new"));
        assert_eq!(
            cache.fresh_snapshot("agy-1", age).unwrap().messages[0].thinking,
            "new"
        );
    }

    #[test]
    fn incremental_text_delta_merges_handles_overlap_and_flags_gaps() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        let seed = DaemonEventFrame {
            seq: 1,
            kind: "session_update".to_owned(),
            target_id: "agy-1".to_owned(),
            item: None,
            snapshot: Some(DaemonSnapshotDto {
                target_id: "agy-1".to_owned(),
                status: "working".to_owned(),
                messages: vec![DaemonMessageDto {
                    id: "a-1".to_owned(),
                    role: "assistant".to_owned(),
                    thinking: "思".to_owned(),
                    text: "Hi".to_owned(),
                    ..Default::default()
                }],
                ..Default::default()
            }),
            delta: None,
        };
        assert!(cache.apply_event(seed));
        let rev1 = cache.fresh_snapshot("agy-1", age).unwrap().cache_revision;

        assert!(cache.apply_event(DaemonEventFrame {
            seq: 2,
            kind: "text_delta".to_owned(),
            target_id: "agy-1".to_owned(),
            delta: Some(DaemonTextDeltaDto {
                msg_id: "a-1".to_owned(),
                field: "text".to_owned(),
                offset: Some(2),
                chunk: "!".to_owned(),
            }),
            ..Default::default()
        }));
        assert!(cache.apply_event(DaemonEventFrame {
            seq: 3,
            kind: "text_delta".to_owned(),
            target_id: "agy-1".to_owned(),
            delta: Some(DaemonTextDeltaDto {
                msg_id: "a-1".to_owned(),
                field: "thinking".to_owned(),
                offset: Some(1),
                chunk: "考".to_owned(),
            }),
            ..Default::default()
        }));
        let snap2 = cache.fresh_snapshot_after("agy-1", age, rev1).unwrap();
        assert_eq!(snap2.messages[0].text, "Hi!");
        assert_eq!(snap2.messages[0].thinking, "思考");

        // Overlapping delta appends unseen suffix; exact duplicate does not bump revision.
        assert!(cache.apply_event(DaemonEventFrame {
            seq: 4,
            kind: "text_delta".to_owned(),
            target_id: "agy-1".to_owned(),
            delta: Some(DaemonTextDeltaDto {
                msg_id: "a-1".to_owned(),
                field: "text".to_owned(),
                offset: Some(2),
                chunk: "!Go".to_owned(),
            }),
            ..Default::default()
        }));
        let snap3 = cache
            .fresh_snapshot_after("agy-1", age, snap2.cache_revision)
            .unwrap();
        assert_eq!(snap3.messages[0].text, "Hi!Go");

        assert!(cache.apply_event(DaemonEventFrame {
            seq: 5,
            kind: "text_delta".to_owned(),
            target_id: "agy-1".to_owned(),
            delta: Some(DaemonTextDeltaDto {
                msg_id: "a-1".to_owned(),
                field: "text".to_owned(),
                offset: Some(3),
                chunk: "Go".to_owned(),
            }),
            ..Default::default()
        }));
        assert!(cache
            .fresh_snapshot_after("agy-1", age, snap3.cache_revision)
            .is_none());

        // Forward gap marks cached snapshot stale for recovery RPC.
        assert!(cache.apply_event(DaemonEventFrame {
            seq: 6,
            kind: "text_delta".to_owned(),
            target_id: "agy-1".to_owned(),
            delta: Some(DaemonTextDeltaDto {
                msg_id: "a-1".to_owned(),
                field: "text".to_owned(),
                offset: Some(99),
                chunk: "skip".to_owned(),
            }),
            ..Default::default()
        }));
        assert!(cache.fresh_snapshot("agy-1", age).is_none());
    }

    #[test]
    fn text_delta_respects_reset_required_and_truncated_fields() {
        let age = Duration::from_secs(5);
        let mut cache = DaemonLiveCache::default();
        cache.apply_event(DaemonEventFrame {
            seq: 1,
            kind: "session_update".to_owned(),
            target_id: "agy-1".to_owned(),
            snapshot: Some(DaemonSnapshotDto {
                target_id: "agy-1".to_owned(),
                messages: vec![DaemonMessageDto {
                    id: "a-1".to_owned(),
                    text: "cut".to_owned(),
                    text_truncated: true,
                    ..Default::default()
                }],
                ..Default::default()
            }),
            ..Default::default()
        });
        cache.apply_event(DaemonEventFrame {
            seq: 2,
            kind: "text_delta".to_owned(),
            target_id: "agy-1".to_owned(),
            delta: Some(DaemonTextDeltaDto {
                msg_id: "a-1".to_owned(),
                field: "text".to_owned(),
                offset: Some(3),
                chunk: "more".to_owned(),
            }),
            ..Default::default()
        });
        assert!(cache.fresh_snapshot("agy-1", age).is_none());

        // reset_required clears cache and ignores subsequent orphan delta without base snapshot.
        cache.apply_attached(DaemonAttachedFrame {
            instance_id: Some("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa".to_owned()),
            reset_required: true,
            latest_seq: 10,
            items: vec![DaemonItemDto {
                id: "agy-1".to_owned(),
                ..Default::default()
            }],
        });
        cache.apply_event(DaemonEventFrame {
            seq: 11,
            kind: "text_delta".to_owned(),
            target_id: "agy-1".to_owned(),
            delta: Some(DaemonTextDeltaDto {
                msg_id: "a-1".to_owned(),
                field: "text".to_owned(),
                offset: Some(0),
                chunk: "orphan".to_owned(),
            }),
            ..Default::default()
        });
        assert!(cache.fresh_snapshot("agy-1", age).is_none());
    }
}
