//! Opt-in batch file actions: per-item lstat checks, bounded temp download and no recursive deletes.
use crate::{get_string, registry, runtime, to_jstring};
use jni::{
    objects::{JClass, JString},
    sys::{jint, jlong, jstring},
    JNIEnv,
};
use russh_sftp::{client::SftpSession, protocol::FileAttributes};
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};

fn matches(meta: &FileAttributes, kind: i32, size: u64, mtime: u64) -> bool {
    let t = meta.file_type();
    (match kind {
        0 => t.is_file(),
        1 => t.is_dir(),
        2 => t.is_symlink(),
        _ => false,
    }) && meta.size == Some(size)
        && meta.mtime.map(u64::from) == Some(mtime)
}
async fn verified(
    client: &SftpSession,
    path: &str,
    kind: i32,
    size: u64,
    mtime: u64,
) -> Result<(), String> {
    let m = client
        .symlink_metadata(path)
        .await
        .map_err(|_| "source unavailable")?;
    if !matches(&m, kind, size, mtime) {
        return Err("source changed since selection".into());
    }
    Ok(())
}
async fn download(
    client: &SftpSession,
    path: &str,
    local: &str,
    size: u64,
    mtime: u64,
) -> Result<(), String> {
    verified(client, path, 0, size, mtime).await?;
    let mut remote = client
        .open(path)
        .await
        .map_err(|_| "cannot open remote file")?;
    if !matches(
        &remote
            .metadata()
            .await
            .map_err(|_| "cannot verify open file")?,
        0,
        size,
        mtime,
    ) {
        return Err("source changed".into());
    }
    let mut out = tokio::fs::OpenOptions::new()
        .write(true)
        .truncate(true)
        .open(local)
        .await
        .map_err(|_| "cannot open private temporary file")?;
    let n = tokio::io::copy(&mut (&mut remote).take(size.saturating_add(1)), &mut out)
        .await
        .map_err(|_| "download interrupted")?;
    if n != size {
        return Err("source size changed".into());
    }
    out.flush().await.map_err(|_| "temporary write failed")?;
    verified(client, path, 0, size, mtime).await
}
async fn delete_checked(
    client: &SftpSession,
    path: &str,
    kind: i32,
    size: u64,
    mtime: u64,
) -> Result<(), String> {
    verified(client, path, kind, size, mtime).await?;
    // Unlink a link itself even if it targets a directory; never recurse or replay a mutation.
    crate::sftp::delete(client, path, kind == 1)
        .await
        .map_err(|_| "delete not confirmed; refresh before retrying".into())
}
/// The marker lives in this app's private cache and is unique per item.
async fn leased<F>(marker: &str, future: F) -> Result<(), String>
where
    F: std::future::Future<Output = Result<(), String>>,
{
    tokio::pin!(future);
    loop {
        if !std::path::Path::new(marker).is_file() {
            return Err("cancelled".into());
        }
        tokio::select! {
            result=&mut future => return result,
            _=tokio::time::sleep(Duration::from_millis(150))=>{}
        }
    }
}
#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_BatchSftpBridge_checkedItem(
    mut env: JNIEnv,
    _class: JClass,
    sid: jlong,
    remote: JString,
    kind: jint,
    size: jlong,
    mtime: jlong,
    local: JString,
    lease: JString,
) -> jstring {
    let result = (|| {
        let path = get_string(&mut env, &remote)?;
        let local = get_string(&mut env, &local)?;
        let lease = get_string(&mut env, &lease)?;
        if size < 0
            || mtime < 0
            || !path.starts_with('/')
            || path
                .split('/')
                .skip(1)
                .any(|v| v.is_empty() || v == "." || v == "..")
        {
            return Err("invalid source".into());
        }
        runtime().block_on(async {
            if !local.is_empty() {
                if kind != 0 || lease.is_empty() {
                    return Err("only regular files can be downloaded".into());
                }
                // Include connection acquisition under the lease: cancellation should not wait for a
                // reconnect or an SFTP handshake to finish before the queue can stop.
                leased(&lease, async {
                    let client = registry().batch_sftp(sid as u64).await?;
                    download(&client, &path, &local, size as u64, mtime as u64).await
                })
                .await
            } else {
                let client = registry().batch_sftp(sid as u64).await?;
                delete_checked(&client, &path, kind, size as u64, mtime as u64).await
            }
        })
    })();
    to_jstring(&mut env, &result.err().unwrap_or_default())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn changed_type_size_or_mtime_refuses_batch_mutation() {
        let a = FileAttributes {
            size: Some(3),
            mtime: Some(23),
            permissions: Some(0o100644),
            ..FileAttributes::empty()
        };
        assert!(matches(&a, 0, 3, 23));
        assert!(!matches(&a, 1, 3, 23));
        assert!(!matches(&a, 2, 3, 23));
        assert!(!matches(&a, 0, 4, 23));
        assert!(!matches(&a, 0, 3, 24));
        let link = FileAttributes {
            permissions: Some(0o120777),
            ..a
        };
        assert!(matches(&link, 2, 3, 23));
        assert!(!matches(&link, 0, 3, 23));
    }
}

#[cfg(test)]
#[path = "sftp_batch_fixture.rs"]
mod fixture;
