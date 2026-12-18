//! Deterministic regression for two simultaneous approval RPCs. No sleeps, sockets, or provider credentials.
use super::*;
use crate::api::Backend;
use std::sync::{mpsc, Weak};

struct PausedProvider {
    hub: Weak<Hub>,
    entered: mpsc::Sender<()>,
    resume: Mutex<mpsc::Receiver<()>>,
    decisions: Mutex<Vec<(String, bool)>>,
}
impl Backend for PausedProvider {
    fn prompt(&self, _: &str) -> Result<(), String> {
        Ok(())
    }
    fn cancel(&self) -> Result<(), String> {
        Ok(())
    }
    fn close(&self) {}
    fn respond(&self, key: &str, allow: bool) -> Result<(), String> {
        if key == "first" {
            self.entered.send(()).unwrap();
            self.resume
                .lock()
                .unwrap()
                .recv_timeout(Duration::from_secs(3))
                .unwrap();
        }
        self.decisions.lock().unwrap().push((key.to_owned(), allow));
        self.hub
            .upgrade()
            .unwrap()
            .receive("fixture", Event::Resolved(key.to_owned()));
        Ok(())
    }
}
#[test]
fn next_approval_is_not_exposed_while_first_provider_ack_is_in_flight() {
    let hub = Hub::new().unwrap();
    let (entered_tx, entered_rx) = mpsc::channel();
    let (resume_tx, resume_rx) = mpsc::channel();
    let backend = Arc::new(PausedProvider {
        hub: Arc::downgrade(&hub),
        entered: entered_tx,
        resume: Mutex::new(resume_rx),
        decisions: Mutex::new(vec![]),
    });
    let mut session = Session::new("fixture".into(), "agy", "/fixture".into(), "fixture".into());
    session.backend = Some(backend.clone());
    hub.inner
        .lock()
        .unwrap()
        .sessions
        .insert("fixture".into(), session);
    for key in ["first", "second"] {
        hub.receive(
            "fixture",
            Event::Approval(json!({"request_id":key,"expires_at_ms":u64::MAX})),
        );
    }
    let first = json!({"request_id":"first","target_id":"fixture","decision":"deny"});
    let second = json!({"request_id":"second","target_id":"fixture","decision":"allow"});
    let h = hub.clone();
    let a = std::thread::spawn(move || h.handle("daemon/respond_permission", &first).unwrap());
    entered_rx.recv_timeout(Duration::from_secs(3)).unwrap();
    let premature = hub.handle("daemon/respond_permission", &second).unwrap();
    let front = hub
        .handle("daemon/get_snapshot", &json!({"target_id":"fixture"}))
        .unwrap()["pending_approval"]["request_id"]
        .clone();
    resume_tx.send(()).unwrap();
    let completed = a.join().unwrap();
    assert_eq!(premature["delivered"], false);
    assert_eq!(front, "first");
    assert_eq!(completed["delivered"], true);
    assert_eq!(
        hub.handle("daemon/respond_permission", &second).unwrap()["delivered"],
        true
    );
    assert_eq!(
        *backend.decisions.lock().unwrap(),
        vec![("first".to_string(), false), ("second".to_string(), true)]
    );
}
