//! Explicit inventory of the already-authorized tailnet on ONE selected host.
//! Do not expose raw status (it contains keys, users and public endpoints), scan networks or log in.
use serde_json::{json, Value};
use std::{collections::BTreeMap, net::IpAddr, time::Duration};

const MAX: usize = 2 * 1024 * 1024;
const UNAVAILABLE: &str = "Tailscale status unavailable";
const INVALID: &str = "Invalid or oversized Tailscale status";
fn tail_addr(a: &str) -> Option<IpAddr> {
    let addr: IpAddr = a.parse().ok()?;
    match addr {
        IpAddr::V4(v) if v.octets()[0] == 100 && (64..=127).contains(&v.octets()[1]) => Some(addr),
        IpAddr::V6(v) if v.segments()[..3] == [0xfd7a, 0x115c, 0xa1e0] => Some(addr),
        _ => None,
    }
}
fn project(raw: &[u8]) -> Result<Value, String> {
    if raw.len() > MAX {
        return Err(INVALID.into());
    }
    let root: Value = serde_json::from_slice(raw).map_err(|_| INVALID)?;
    if root["BackendState"] != "Running" {
        return Err(UNAVAILABLE.into());
    }
    let mut unique = BTreeMap::<IpAddr, Option<Value>>::new();
    if !root["Peer"].is_null() {
        let peers = root["Peer"].as_object().ok_or(INVALID)?;
        if peers.len() > 512 {
            return Err(INVALID.into());
        }
        for peer in peers.values() {
            let Some(ips) = peer["TailscaleIPs"].as_array() else {
                continue;
            };
            let mut addresses = ips
                .iter()
                .filter_map(Value::as_str)
                .filter_map(tail_addr)
                .collect::<Vec<_>>();
            addresses.sort_by_key(|ip| ip.is_ipv6());
            let Some(&address) = addresses.first() else {
                continue;
            };
            let name = peer["HostName"]
                .as_str()
                .filter(|s| {
                    !s.is_empty()
                        && s.len() <= 80
                        && s.chars()
                            .all(|c| c.is_alphanumeric() || matches!(c, '-' | '_' | '.' | ' '))
                })
                .unwrap_or("Tailscale");
            let row =
                json!({"name":name,"address":address.to_string(),"online":peer["Online"]==true});
            unique
                .entry(address)
                .and_modify(|r| *r = None)
                .or_insert(Some(row));
        }
    }
    Ok(json!({"peers":unique.into_values().flatten().collect::<Vec<_>>()}))
}
pub fn discover() -> Result<Value, String> {
    let mut cmd = crate::catalog::tailscale_command()?;
    let raw = crate::capture::capture(cmd.args(["status", "--json"]), MAX, Duration::from_secs(5))
        .map_err(|e| {
            if e == crate::capture::OVERSIZED {
                INVALID
            } else {
                UNAVAILABLE
            }
        })?;
    project(&raw)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn whitelist_fields_membership_and_duplicates() {
        let status = json!({"BackendState":"Running","User":{"email":"PRIVATE"},"AuthURL":"PRIVATE","Self":{"TailscaleIPs":["100.64.0.4"]},"Peer":{
 "key:PRIVATE":{"HostName":"peer-one","Online":true,"TailscaleIPs":["8.8.8.8","fd7a:115c:a1e0::1","100.70.0.2"],"Endpoints":["PRIVATE"]},
 "key:2":{"HostName":"p","TailscaleIPs":["100.70.0.3"]},"key:3":{"TailscaleIPs":["100.70.0.3"]},
 "key:4":{"DNSName":"PRIVATE","TailscaleIPs":["127.0.0.1"]}}});
        assert_eq!(
            project(status.to_string().as_bytes()).unwrap(),
            json!({"peers":[{"name":"peer-one","online":true,"address":"100.70.0.2"}]})
        );
        assert!(project(br#"{"BackendState":"NeedsLogin","AuthURL":"PRIVATE"}"#).is_err());
    }
}
