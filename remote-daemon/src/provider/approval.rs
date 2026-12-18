//! Retain opaque option IDs; only an explicit, unique once-kind with an unambiguous ID is actionable.
use serde_json::{json, Value};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};
pub(super) const TTL: Duration = Duration::from_secs(600);

pub(super) struct Request {
    pub key: String,
    pub rpc: Value,
    yes: Option<String>,
    no: Option<String>,
    deadline: Instant,
}

fn choice(options: &[Value], kind: &str) -> Option<String> {
    let mut found = options.iter().filter(|opt| opt["kind"] == kind);
    let id = found.next()?["optionId"].as_str()?;
    if found.next().is_some()
        || id.trim().is_empty()
        || id.len() > 1024
        || options.iter().filter(|opt| opt["optionId"] == id).count() != 1
    {
        return None;
    }
    Some(id.into())
}

pub(super) fn create(key: String, rpc: Value, options: &[Value]) -> Option<Request> {
    if options.len() > 64 {
        return None;
    }
    let yes = choice(options, "allow_once");
    let no = choice(options, "reject_once");
    if yes.is_none() && no.is_none() {
        return None;
    }
    Some(Request {
        key,
        rpc,
        yes,
        no,
        deadline: Instant::now() + TTL,
    })
}

pub(super) fn wall_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as u64
}
pub(super) fn cancelled(rpc: &Value) -> Value {
    json!({"jsonrpc":"2.0","id":rpc,"result":{"outcome":{"outcome":"cancelled"}}})
}
impl Request {
    pub fn expired(&self) -> bool {
        Instant::now() >= self.deadline
    }
    pub fn resolve(&self, allow: bool) -> (Value, bool) {
        let expired = self.expired();
        let id = if allow && !expired {
            &self.yes
        } else {
            &self.no
        };
        match id {
            Some(id) => (
                json!({"jsonrpc":"2.0","id":self.rpc,"result":{"outcome":{"outcome":"selected","optionId":id}}}),
                !expired,
            ),
            None => (cancelled(&self.rpc), false),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn duplicate_or_permanent_never_selectable() {
        let options = [
            json!({"kind":"allow_once","optionId":"same"}),
            json!({"kind":"allow_always","optionId":"same"}),
            json!({"kind":"reject_once","optionId":"deny"}),
        ];
        let req = create("key".into(), json!(3), &options).unwrap();
        assert!(!req.resolve(true).1);
        assert_eq!(
            req.resolve(false).0["result"]["outcome"]["optionId"],
            "deny"
        );
        assert!(choice(
            &[
                json!({"kind":"allow_once","optionId":"x"}),
                json!({"kind":"allow_once","optionId":"y"})
            ],
            "allow_once"
        )
        .is_none());
    }
    #[test]
    fn expiry_can_never_grant() {
        let mut req = create(
            "key".into(),
            json!(4),
            &[json!({"kind":"allow_once","optionId":"yes"})],
        )
        .unwrap();
        req.deadline = Instant::now();
        assert_eq!(req.resolve(true), (cancelled(&json!(4)), false));
    }
}
