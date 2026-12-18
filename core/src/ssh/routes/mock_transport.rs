//! No remote machines/credentials: an in-process SSH peer can echo fixed bytes or serve
//! one nested in-memory fixture. It never opens a socket to a requested SSH destination.
use super::*;
use crate::ssh::{ClientHandler, HostKeyCheckState};
use russh::{
    client,
    keys::{Algorithm, HashAlg, PrivateKey},
    server, Channel,
};
use std::sync::atomic::AtomicUsize;
use tokio::io::{AsyncReadExt, AsyncWriteExt};

#[derive(Clone)]
struct Fixture {
    nested: Option<Arc<server::Config>>,
    auth_count: Arc<AtomicUsize>,
}
impl server::Handler for Fixture {
    type Error = russh::Error;
    async fn auth_none(&mut self, _: &str) -> Result<server::Auth, Self::Error> {
        self.auth_count.fetch_add(1, Ordering::SeqCst);
        Ok(server::Auth::Accept)
    }
    async fn channel_open_direct_tcpip(
        &mut self,
        ch: Channel<server::Msg>,
        dest: &str,
        port: u32,
        origin: &str,
        _: u32,
        reply: server::ChannelOpenHandle,
        _: &mut server::Session,
    ) -> Result<(), Self::Error> {
        if origin != "127.0.0.1" {
            return Ok(());
        }
        if dest == "127.0.0.1" && port == 32123 {
            reply.accept().await;
            let (mut r, mut w) = tokio::io::split(ch.into_stream());
            tokio::spawn(async move {
                let _ = tokio::io::copy(&mut r, &mut w).await;
                let _ = w.shutdown().await;
            });
        } else if dest == "inner.fixture.invalid" && port == 2222 {
            let Some(config) = self.nested.clone() else {
                return Ok(());
            };
            reply.accept().await;
            let inner = Fixture {
                nested: None,
                auth_count: self.auth_count.clone(),
            };
            tokio::spawn(async move {
                if let Ok(s) = server::run_stream(config, ch.into_stream(), inner).await {
                    let _ = s.await;
                }
            });
        }
        Ok(())
    }
}
fn key() -> (Arc<server::Config>, String) {
    let k = PrivateKey::random(&mut rand::rng(), Algorithm::Ed25519).unwrap();
    let fp = k.public_key().fingerprint(HashAlg::Sha256).to_string();
    (
        Arc::new(server::Config {
            keys: vec![k],
            auth_rejection_time: Duration::ZERO,
            ..Default::default()
        }),
        fp,
    )
}
fn client_handler(fp: &str) -> ClientHandler {
    ClientHandler {
        host_key_state: Arc::new(Mutex::new(HostKeyCheckState {
            expected_fingerprint: Some(fp.into()),
            ..Default::default()
        })),
    }
}
async fn fixture(
    nested: Option<Arc<server::Config>>,
    count: Arc<AtomicUsize>,
) -> Handle<ClientHandler> {
    let (cfg, fp) = key();
    let (a, b) = tokio::io::duplex(128 * 1024);
    tokio::spawn(async move {
        if let Ok(s) = server::run_stream(
            cfg,
            b,
            Fixture {
                nested,
                auth_count: count,
            },
        )
        .await
        {
            let _ = s.await;
        }
    });
    let mut h = client::connect_stream(Default::default(), a, client_handler(&fp))
        .await
        .unwrap();
    assert!(h.authenticate_none("synthetic").await.unwrap().success());
    h
}

#[tokio::test]
async fn verified_nested_hop_rejects_changed_inner_key_before_auth() {
    tokio::time::timeout(Duration::from_secs(6), async {
        let (server, fp) = key();
        let auth = Arc::new(AtomicUsize::new(0));
        let outer = fixture(Some(server), auth.clone()).await;
        assert!(through_hop(
            &outer,
            "inner.fixture.invalid",
            2222,
            Default::default(),
            client_handler("stale")
        )
        .await
        .is_err());
        assert_eq!(auth.load(Ordering::SeqCst), 1);
        let mut inner = through_hop(
            &outer,
            "inner.fixture.invalid",
            2222,
            Default::default(),
            client_handler(&fp),
        )
        .await
        .unwrap();
        assert!(inner
            .authenticate_none("synthetic")
            .await
            .unwrap()
            .success());
        assert_eq!(auth.load(Ordering::SeqCst), 2);
    })
    .await
    .unwrap()
}
#[tokio::test]
async fn loopback_bytes_are_forwarded_and_stop_closes_listener_and_peer() {
    tokio::time::timeout(Duration::from_secs(6), async {
        let h = Arc::new(fixture(None, Default::default()).await);
        let book = Forwards::default();
        let r = book.start(h, 0, 32123).await.unwrap();
        let dest = (Ipv4Addr::LOCALHOST, r.listen_port);
        let mut sock = tokio::net::TcpStream::connect(dest).await.unwrap();
        sock.write_all(b"fixture").await.unwrap();
        let mut out = [0; 7];
        sock.read_exact(&mut out).await.unwrap();
        assert_eq!(&out, b"fixture");
        assert!(book.stop(r.id).await);
        assert!(!book.stop(r.id).await);
        assert!(tokio::net::TcpStream::connect(dest).await.is_err());
        assert!(matches!(sock.read(&mut out).await, Ok(0) | Err(_)));
    })
    .await
    .unwrap()
}
