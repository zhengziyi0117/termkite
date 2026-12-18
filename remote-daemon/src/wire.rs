use crate::state::Hub;
use serde_json::{json, Value};
use std::{
    io::{self, BufRead, Read, Write},
    sync::Arc,
};
pub const MAX_REQUEST: usize = 128 * 1024;
pub const MAX_RESPONSE: usize = 4 * 1024 * 1024;

pub fn frame(reader: &mut impl BufRead, limit: usize) -> io::Result<Option<Vec<u8>>> {
    let mut buf = Vec::new();
    let size = reader.take(limit as u64 + 1).read_until(b'\n', &mut buf)?;
    if size > limit {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "frame too large",
        ));
    }
    if size == 0 {
        return Ok(None);
    }
    // Require a complete NDJSON frame. A truncated write must never launch/approve.
    if buf.last() != Some(&b'\n') {
        return Err(io::Error::new(
            io::ErrorKind::UnexpectedEof,
            "incomplete frame",
        ));
    }
    Ok(Some(buf))
}
pub fn put(w: &mut impl Write, v: &Value) -> io::Result<()> {
    serde_json::to_writer(&mut *w, v)?;
    w.write_all(b"\n")?;
    w.flush()
}
pub fn decode(line: &[u8]) -> Result<(Value, String, Value), Value> {
    let req: Value =
        serde_json::from_slice(line).map_err(|_| error(Value::Null, -32700, "invalid JSON"))?;
    let id = req["id"].clone();
    if !(req["jsonrpc"] == "2.0" && (id.is_number() || id.is_string()) && req["method"].is_string())
    {
        return Err(error(Value::Null, -32600, "invalid JSON-RPC request"));
    }
    let p = req.get("params").cloned().unwrap_or_else(|| json!({}));
    if !p.is_object() {
        return Err(error(id, -32602, "params must be an object"));
    }
    Ok((id, req["method"].as_str().unwrap().into(), p))
}
pub fn error(id: Value, code: i32, msg: &str) -> Value {
    json!({"jsonrpc":"2.0","id":id,"error":{"code":code,"message":msg}})
}
pub fn after_reply(hub: &Hub, reply: &Value) {
    if reply["result"]["shutting_down"] == true {
        hub.stop.store(true, std::sync::atomic::Ordering::Release);
        hub.changed.notify_all();
    }
}
pub fn dispatch(hub: &Arc<Hub>, line: &[u8]) -> Value {
    match decode(line) {
        Ok((id, method, p)) => match hub.handle(&method, &p) {
            Ok(v) => json!({"jsonrpc":"2.0","id":id,"result":v}),
            Err(msg) => error(id, -32000, &msg),
        },
        Err(e) => e,
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn frame_refuses_truncated_and_oversized_input() {
        assert!(frame(&mut &b"{}"[..], 32).is_err());
        assert!(frame(&mut &b"{}\n"[..], 2).is_err());
        assert_eq!(frame(&mut &b"{}\n"[..], 3).unwrap(), Some(b"{}\n".to_vec()));
    }
    #[test]
    fn invalid_request_does_not_dispatch() {
        let h = Hub::new().unwrap();
        for raw in [
            br#"{"method":"daemon/shutdown"}"#.as_slice(),
            br#"{"id":1,"jsonrpc":"2.0","method":"daemon/shutdown","params":[]}"#,
        ] {
            assert!(dispatch(&h, raw).get("error").is_some());
            assert!(!h.stop.load(std::sync::atomic::Ordering::Acquire));
        }
    }
}
