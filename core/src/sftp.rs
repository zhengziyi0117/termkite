use std::sync::Arc;
use std::time::Duration;

use russh::client::Handle;
use russh_sftp::client::SftpSession;
use russh_sftp::protocol::OpenFlags;
use serde::Serialize;
use tokio::io::{AsyncReadExt, AsyncWriteExt};

use crate::ssh::ClientHandler;

#[derive(Debug, Clone, Serialize)]
pub struct SftpEntry {
    pub name: String,
    pub path: String,
    pub is_dir: bool,
    pub is_symlink: bool,
    pub size: u64,
    pub permissions: String,
    pub modified_sec: u64,
}

#[derive(Debug, Clone, Serialize)]
pub struct SftpDirListing {
    pub path: String,
    pub entries: Vec<SftpEntry>,
}

#[derive(Debug, Clone, Serialize)]
pub struct SftpFileContent {
    pub path: String,
    pub content: String,
    pub size: u64,
    pub truncated: bool,
    pub is_binary: bool,
}

pub async fn open_sftp(handle: &Handle<ClientHandler>) -> Result<Arc<SftpSession>, String> {
    tokio::time::timeout(Duration::from_secs(12), async {
        let channel = handle
            .channel_open_session()
            .await
            .map_err(|e| format!("Failed to open SFTP channel: {e}"))?;
        channel
            .request_subsystem(true, "sftp")
            .await
            .map_err(|e| format!("Failed to start SFTP subsystem: {e}"))?;
        let sftp = SftpSession::new(channel.into_stream())
            .await
            .map_err(|e| format!("SFTP handshake failed: {e}"))?;
        Ok(Arc::new(sftp))
    })
    .await
    .map_err(|_| "SFTP initialization timed out".to_owned())?
}

pub async fn list_dir(sftp: &SftpSession, raw_path: &str) -> Result<SftpDirListing, String> {
    let trimmed = raw_path.trim();
    let target = if trimmed.is_empty() || trimmed == "~" {
        sftp.canonicalize(".")
            .await
            .unwrap_or_else(|_| "/".to_owned())
    } else if let Some(rest) = trimmed.strip_prefix("~/") {
        let home = sftp
            .canonicalize(".")
            .await
            .unwrap_or_else(|_| "/".to_owned());
        join_remote(&home, rest)
    } else {
        sftp.canonicalize(trimmed)
            .await
            .unwrap_or_else(|_| trimmed.to_owned())
    };

    let read_dir = sftp
        .read_dir(&target)
        .await
        .map_err(|e| format!("Cannot list `{target}`: {e}"))?;

    let mut entries = Vec::new();
    for entry in read_dir {
        let name = entry.file_name();
        if name == "." || name == ".." {
            continue;
        }
        let meta = entry.metadata();
        let file_type = entry.file_type();
        let is_symlink = file_type.is_symlink();
        let mut is_dir = file_type.is_dir();
        let full_path = join_remote(&target, &name);
        if is_symlink {
            if let Ok(stat) = sftp.metadata(&full_path).await {
                if stat.is_dir() {
                    is_dir = true;
                }
            }
        }
        entries.push(SftpEntry {
            name,
            path: full_path,
            is_dir,
            is_symlink,
            size: meta.size.unwrap_or(0),
            permissions: format_mode(meta.permissions.unwrap_or(0)),
            modified_sec: u64::from(meta.mtime.unwrap_or(0)),
        });
    }

    entries.sort_by(|a, b| {
        b.is_dir
            .cmp(&a.is_dir)
            .then_with(|| a.name.to_lowercase().cmp(&b.name.to_lowercase()))
    });

    Ok(SftpDirListing {
        path: target,
        entries,
    })
}

pub async fn read_text(
    sftp: &SftpSession,
    path: &str,
    max_bytes: usize,
) -> Result<SftpFileContent, String> {
    let limit = max_bytes.clamp(4 * 1024, 1024 * 1024);
    let meta = sftp
        .metadata(path)
        .await
        .map_err(|e| format!("Cannot stat `{path}`: {e}"))?;
    let total_size = meta.size.unwrap_or(0);

    let mut file = sftp
        .open(path)
        .await
        .map_err(|e| format!("Cannot open `{path}`: {e}"))?;

    let mut buf = Vec::with_capacity(limit.min(total_size as usize + 1));
    let mut chunk = [0u8; 16 * 1024];
    while buf.len() < limit {
        let to_read = (limit - buf.len()).min(chunk.len());
        let n = file
            .read(&mut chunk[..to_read])
            .await
            .map_err(|e| format!("Read failed: {e}"))?;
        if n == 0 {
            break;
        }
        buf.extend_from_slice(&chunk[..n]);
    }

    let sample_len = buf.len().min(8192);
    let is_binary = buf[..sample_len].contains(&0u8);
    let truncated = total_size > buf.len() as u64;

    Ok(SftpFileContent {
        path: path.to_owned(),
        content: if is_binary {
            String::new()
        } else {
            String::from_utf8_lossy(&buf).into_owned()
        },
        size: total_size,
        truncated,
        is_binary,
    })
}

pub async fn write_text(sftp: &SftpSession, path: &str, content: &str) -> Result<(), String> {
    let mut file = sftp
        .open_with_flags(
            path,
            OpenFlags::CREATE | OpenFlags::TRUNCATE | OpenFlags::WRITE,
        )
        .await
        .map_err(|e| format!("Cannot open `{path}` for writing: {e}"))?;
    file.write_all(content.as_bytes())
        .await
        .map_err(|e| format!("Failed to write `{path}`: {e}"))?;
    file.flush()
        .await
        .map_err(|e| format!("Failed to flush `{path}`: {e}"))?;
    Ok(())
}

pub async fn download_file(
    sftp: &SftpSession,
    remote_path: &str,
    local_path: &str,
) -> Result<u64, String> {
    let mut remote = sftp
        .open(remote_path)
        .await
        .map_err(|e| format!("Cannot open remote `{remote_path}`: {e}"))?;
    let mut local = tokio::fs::File::create(local_path)
        .await
        .map_err(|e| format!("Cannot create local `{local_path}`: {e}"))?;
    let bytes = tokio::io::copy(&mut remote, &mut local)
        .await
        .map_err(|e| format!("Download failed: {e}"))?;
    local
        .flush()
        .await
        .map_err(|e| format!("Flush failed: {e}"))?;
    Ok(bytes)
}

pub async fn upload_file(
    sftp: &SftpSession,
    local_path: &str,
    remote_path: &str,
) -> Result<u64, String> {
    let mut local = tokio::fs::File::open(local_path)
        .await
        .map_err(|e| format!("Cannot open local `{local_path}`: {e}"))?;
    let mut remote = sftp
        .open_with_flags(
            remote_path,
            OpenFlags::CREATE | OpenFlags::TRUNCATE | OpenFlags::WRITE,
        )
        .await
        .map_err(|e| format!("Cannot create remote `{remote_path}`: {e}"))?;
    let bytes = tokio::io::copy(&mut local, &mut remote)
        .await
        .map_err(|e| format!("Upload failed: {e}"))?;
    remote
        .flush()
        .await
        .map_err(|e| format!("Flush failed: {e}"))?;
    Ok(bytes)
}

pub async fn mkdir(sftp: &SftpSession, path: &str) -> Result<(), String> {
    sftp.create_dir(path)
        .await
        .map_err(|e| format!("Failed to create folder `{path}`: {e}"))
}

pub async fn rename(sftp: &SftpSession, old_path: &str, new_path: &str) -> Result<(), String> {
    sftp.rename(old_path, new_path)
        .await
        .map_err(|e| format!("Failed to rename: {e}"))
}

pub async fn delete(sftp: &SftpSession, path: &str, is_dir: bool) -> Result<(), String> {
    if is_dir {
        sftp.remove_dir(path)
            .await
            .map_err(|e| format!("Failed to remove directory `{path}` (must be empty): {e}"))
    } else {
        sftp.remove_file(path)
            .await
            .map_err(|e| format!("Failed to delete file `{path}`: {e}"))
    }
}

fn join_remote(dir: &str, child: &str) -> String {
    if dir == "/" {
        format!("/{child}")
    } else {
        format!("{}/{}", dir.trim_end_matches('/'), child)
    }
}

fn format_mode(mode: u32) -> String {
    let bits = [
        (0o400, 'r'),
        (0o200, 'w'),
        (0o100, 'x'),
        (0o040, 'r'),
        (0o020, 'w'),
        (0o010, 'x'),
        (0o004, 'r'),
        (0o002, 'w'),
        (0o001, 'x'),
    ];
    bits.iter()
        .map(|(mask, ch)| if (mode & mask) != 0 { *ch } else { '-' })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn formats_unix_permissions() {
        assert_eq!(format_mode(0o755), "rwxr-xr-x");
        assert_eq!(format_mode(0o644), "rw-r--r--");
    }
}
