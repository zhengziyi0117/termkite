//! Explicit, live-session routes. No general listener address, shell, SOCKS, or saved automatic listener.
mod reverse;
use super::{ActiveSession, ClientHandler, SessionRegistry};
use parking_lot::Mutex;
use russh::client::Handle;
use serde::{Deserialize, Serialize};
use std::{
    collections::HashMap,
    net::Ipv4Addr,
    sync::{
        atomic::{AtomicU64, Ordering},
        Arc,
    },
    time::Duration,
};
use tokio::{
    net::TcpListener,
    task::{JoinHandle, JoinSet},
};

#[derive(Debug, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct JumpBinding {
    pub session_id: u64,
    pub fingerprint: String,
}
pub(super) fn check_jump(
    expected: &str,
    actual: &str,
    depth: u8,
    alive: bool,
) -> Result<u8, String> {
    if !alive || expected.is_empty() || actual != expected || depth >= 3 {
        return Err("Jump session unavailable, changed, or route is too deep".into());
    }
    Ok(depth + 1)
}
#[derive(Clone, Serialize)]
pub struct Forward {
    direction: &'static str,
    id: u64,
    listen_port: u16,
    destination_port: u16,
}
struct Entry {
    route: Forward,
    task: JoinHandle<()>,
}
#[derive(Default)]
struct State {
    closed: bool,
    routes: HashMap<u64, Entry>,
}
#[derive(Default)]
pub(super) struct Forwards(Mutex<State>);
static NEXT: AtomicU64 = AtomicU64::new(1);
fn ports(listen: i32, dest: i32) -> Result<(u16, u16), String> {
    let l = u16::try_from(listen).map_err(|_| "invalid listening port")?;
    let d = u16::try_from(dest)
        .ok()
        .filter(|p| *p != 0)
        .ok_or("invalid destination port")?;
    if l != 0 && l < 1024 {
        return Err("choose an unprivileged local port or 0 for automatic".into());
    }
    Ok((l, d))
}
impl Forwards {
    pub(super) fn close(&self) {
        let mut st = self.0.lock();
        st.closed = true;
        for (_, e) in st.routes.drain() {
            e.task.abort();
        }
    }
    async fn start(
        &self,
        handle: Arc<Handle<ClientHandler>>,
        listen: i32,
        dest: i32,
    ) -> Result<Forward, String> {
        let (listen, dest) = ports(listen, dest)?;
        if handle.is_closed() {
            return Err("SSH transport is closed".into());
        }
        // Bind exactly the IPv4 loopback literal; never a wildcard or hostname.
        let server = TcpListener::bind((Ipv4Addr::LOCALHOST, listen))
            .await
            .map_err(|e| format!("cannot bind local loopback: {e}"))?;
        let port = server.local_addr().map_err(|e| e.to_string())?.port();
        let mut st = self.0.lock();
        st.routes.retain(|_, e| !e.task.is_finished());
        if st.closed || st.routes.len() >= 8 {
            return Err("SSH session closed or forward limit reached".into());
        }
        let id = NEXT.fetch_add(1, Ordering::Relaxed);
        let route = Forward {
            direction: "local",
            id,
            listen_port: port,
            destination_port: dest,
        };
        let task = tokio::spawn(async move {
            let mut peers = JoinSet::new();
            let mut health = tokio::time::interval(Duration::from_secs(1));
            loop {
                tokio::select! {
                    _=health.tick()=>if handle.is_closed(){break;},
                    _=peers.join_next(), if !peers.is_empty()=>{},
                    result=server.accept()=>{
                        let Ok((mut sock,addr))=result else{break};
                        if !addr.ip().is_loopback() || peers.len()>=8{continue;}
                        let h=handle.clone();
                        peers.spawn(async move{
                            if let Ok(Ok(ch))=tokio::time::timeout(Duration::from_secs(10),
                                h.channel_open_direct_tcpip("127.0.0.1",u32::from(dest),"127.0.0.1",u32::from(addr.port()))).await{
                                let mut remote=ch.into_stream();
                                let _=tokio::io::copy_bidirectional(&mut sock,&mut remote).await;
                            }
                        });
                    }
                }
            }
            // JoinSet drop aborts all peers including connects still waiting on the SSH server.
        });
        st.routes.insert(
            id,
            Entry {
                route: route.clone(),
                task,
            },
        );
        Ok(route)
    }
    async fn stop(&self, id: u64) -> bool {
        let entry = self.0.lock().routes.remove(&id);
        if let Some(e) = entry {
            e.task.abort();
            let _ = e.task.await;
            true
        } else {
            false
        }
    }
    fn list(&self) -> Vec<Forward> {
        let mut s = self.0.lock();
        s.routes.retain(|_, e| !e.task.is_finished());
        let mut rows: Vec<_> = s.routes.values().map(|e| e.route.clone()).collect();
        rows.sort_by_key(|r| r.id);
        rows
    }
}
impl Drop for Forwards {
    fn drop(&mut self) {
        self.close();
    }
}
impl SessionRegistry {
    pub async fn start_forward(&self, id: u64, listen: i32, dest: i32) -> Result<Forward, String> {
        let s = self.get(id)?;
        s.forwards.start(s.handle.clone(), listen, dest).await
    }
    pub async fn start_reverse(&self, id: u64, listen: i32, dest: i32) -> Result<Forward, String> {
        let s = self.get(id)?;
        s.forwards
            .start_remote(s.handle.clone(), &s.daemon_ensured, listen, dest)
            .await
    }
    pub async fn stop_forward(&self, id: u64, key: u64) -> Result<bool, String> {
        Ok(self.get(id)?.forwards.stop(key).await)
    }
    pub fn list_forwards(&self, id: u64) -> Result<Vec<Forward>, String> {
        Ok(self.get(id)?.forwards.list())
    }
    pub(super) fn jump_parent(
        &self,
        binding: Option<&JumpBinding>,
    ) -> Result<(Option<Arc<ActiveSession>>, u8), String> {
        if let Some(binding) = binding {
            let s = self.get(binding.session_id)?;
            let depth = check_jump(
                &binding.fingerprint,
                &s.verified_fingerprint,
                s.route_depth,
                !s.handle.is_closed() && s.status.lock().state == "connected",
            )?;
            Ok((Some(s), depth))
        } else {
            Ok((None, 0))
        }
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn ports_and_jump_fail_closed() {
        assert_eq!(ports(0, 22).unwrap(), (0, 22));
        assert_eq!(ports(1024, 65535).unwrap(), (1024, 65535));
        for p in [(1, 22), (-1, 22), (65536, 22), (2400, 0), (2400, 65536)] {
            assert!(ports(p.0, p.1).is_err());
        }
        assert!(check_jump("known", "different", 0, true).is_err());
        assert!(check_jump("known", "known", 3, true).is_err());
        assert!(check_jump("known", "known", 0, false).is_err());
        assert!(check_jump("", "", 0, true).is_err());
        assert_eq!(check_jump("known", "known", 2, true).unwrap(), 3);
    }
}

pub(super) async fn through_hop(
    h: &Handle<ClientHandler>,
    host: &str,
    port: u16,
    config: Arc<russh::client::Config>,
    handler: ClientHandler,
) -> Result<Handle<ClientHandler>, russh::Error> {
    let ch = h
        .channel_open_direct_tcpip(host, u32::from(port), "127.0.0.1", 0)
        .await?;
    russh::client::connect_stream(config, ch.into_stream(), handler).await
}
#[cfg(test)]
mod mock_transport;
