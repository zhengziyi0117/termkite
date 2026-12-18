use std::sync::Arc;
use std::time::Duration;

use russh::client::Handle;
use russh_sftp::client::error::Error as SftpError;
use russh_sftp::client::{RawSftpSession, SftpSession};
use russh_sftp::protocol::{FileAttributes, OpenFlags, Packet, StatusCode};
use serde::Serialize;
use tokio::io::{AsyncReadExt, AsyncWriteExt};

use crate::ssh::ClientHandler;

const POSIX_RENAME_EXT: &str = "posix-rename@openssh.com";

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
    pub modified_sec: u64,
    pub is_symlink: bool,
    pub is_lossy_utf8: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct SftpWriteResult {
    pub path: String,
    pub size: u64,
    pub modified_sec: u64,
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
    let is_symlink = sftp
        .symlink_metadata(path)
        .await
        .map(|m| m.is_symlink())
        .unwrap_or(false);
    let meta = sftp
        .metadata(path)
        .await
        .map_err(|e| format!("Cannot stat `{path}`: {e}"))?;
    let total_size = meta.size.unwrap_or(0);
    let modified_sec = u64::from(meta.mtime.unwrap_or(0));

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

    let (content, is_binary, is_lossy_utf8) = decode_remote_text_bytes(&buf);
    let truncated = total_size > buf.len() as u64;

    Ok(SftpFileContent {
        path: path.to_owned(),
        content,
        size: total_size,
        truncated,
        is_binary,
        modified_sec,
        is_symlink,
        is_lossy_utf8,
    })
}

pub async fn write_text_safe(
    handle: &Handle<ClientHandler>,
    sftp: &SftpSession,
    path: &str,
    content: &str,
    expected_mtime: Option<u64>,
    expected_size: Option<u64>,
) -> Result<SftpWriteResult, String> {
    let target = path.trim();
    if target.is_empty() || target.ends_with('/') {
        return Err("无效的目标文件路径".to_owned());
    }

    let existed: bool;
    let mut original_permissions: Option<u32> = None;

    match sftp.symlink_metadata(target).await {
        Ok(meta) => {
            if meta.is_symlink() {
                return Err(
                    "目标路径是符号链接，为防止破坏链接关系已拒绝直接覆盖，请打开其真实目标文件后再保存"
                        .to_owned(),
                );
            }
            if meta.is_dir() {
                return Err("目标路径是目录，无法保存文本".to_owned());
            }
            let current_mtime = u64::from(meta.mtime.unwrap_or(0));
            let current_size = meta.size.unwrap_or(0);
            if let Some(exp_mtime) = expected_mtime {
                if exp_mtime > 0 && current_mtime != exp_mtime {
                    return Err(
                        "远端文件自打开后已被其他进程修改（mtime 变化），请重新加载后再保存"
                            .to_owned(),
                    );
                }
            }
            if let Some(exp_size) = expected_size {
                if current_size != exp_size {
                    return Err(
                        "远端文件自打开后已被其他进程修改（大小变化），请重新加载后再保存"
                            .to_owned(),
                    );
                }
            }
            existed = true;
            original_permissions = meta.permissions;
        }
        Err(SftpError::Status(status)) if status.status_code == StatusCode::NoSuchFile => {
            existed = false;
        }
        Err(e) => {
            return Err(format!("无法校验远端目标 `{target}` 状态：{e}"));
        }
    }

    let nonce: u32 = rand::random();
    let tmp_path = build_temp_sibling_path(target, nonce)?;
    let expected_bytes = content.as_bytes();

    let write_res: Result<(), String> = async {
        let mut file = sftp
            .open_with_flags(
                &tmp_path,
                OpenFlags::CREATE | OpenFlags::TRUNCATE | OpenFlags::WRITE,
            )
            .await
            .map_err(|e| {
                format!("无法在同目录创建临时文件 `{tmp_path}`（请检查目录写权限）：{e}")
            })?;
        file.write_all(expected_bytes)
            .await
            .map_err(|e| format!("写入临时文件失败（原文件未受影响）：{e}"))?;
        file.flush()
            .await
            .map_err(|e| format!("刷新临时文件失败（原文件未受影响）：{e}"))?;
        drop(file);

        let tmp_meta = sftp
            .metadata(&tmp_path)
            .await
            .map_err(|e| format!("无法校验已写入的临时文件：{e}"))?;
        let written_size = tmp_meta.size.unwrap_or(0);
        if written_size != expected_bytes.len() as u64 {
            return Err(format!(
                "传输完整性校验失败（预期 {} 字节，实际 {} 字节），已保留原文件",
                expected_bytes.len(),
                written_size
            ));
        }

        if let Some(perms) = original_permissions {
            let mut attrs = FileAttributes::empty();
            attrs.permissions = Some(perms);
            let _ = sftp.set_metadata(&tmp_path, attrs).await;
        }

        if existed {
            posix_rename_over_sftp(handle, &tmp_path, target).await?;
        } else {
            sftp.rename(&tmp_path, target)
                .await
                .map_err(|e| format!("无法将临时文件提交为 `{target}`：{e}"))?;
        }
        Ok(())
    }
    .await;

    if let Err(err) = write_res {
        let _ = sftp.remove_file(&tmp_path).await;
        return Err(err);
    }

    let final_meta = sftp.metadata(target).await.ok();
    Ok(SftpWriteResult {
        path: target.to_owned(),
        size: final_meta
            .as_ref()
            .and_then(|m| m.size)
            .unwrap_or(expected_bytes.len() as u64),
        modified_sec: final_meta
            .as_ref()
            .and_then(|m| m.mtime)
            .map(u64::from)
            .unwrap_or(0),
    })
}

async fn posix_rename_over_sftp(
    handle: &Handle<ClientHandler>,
    old_path: &str,
    new_path: &str,
) -> Result<(), String> {
    tokio::time::timeout(Duration::from_secs(12), async {
        let channel = handle
            .channel_open_session()
            .await
            .map_err(|e| format!("无法打开原子替换 SFTP 通道：{e}"))?;
        channel
            .request_subsystem(true, "sftp")
            .await
            .map_err(|e| format!("无法启动 SFTP 子系统：{e}"))?;
        let raw = RawSftpSession::new(channel.into_stream());
        let version = raw
            .init()
            .await
            .map_err(|e| format!("SFTP 协议协商失败：{e}"))?;
        if !version.extensions.contains_key(POSIX_RENAME_EXT) {
            return Err(
                "远端 SFTP 服务端不支持原子替换扩展（posix-rename@openssh.com），为避免截断破坏原文件已取消保存"
                    .to_owned(),
            );
        }
        let payload = encode_posix_rename_payload(old_path, new_path);
        match raw.extended(POSIX_RENAME_EXT, payload).await {
            Ok(Packet::Status(st)) if st.status_code == StatusCode::Ok => Ok(()),
            Ok(Packet::Status(st)) => Err(format!("原子替换失败：{}", st.error_message)),
            Ok(_) => Err("原子替换返回了非预期响应".to_owned()),
            Err(e) => Err(format!("原子替换失败：{e}")),
        }
    })
    .await
    .map_err(|_| "原子替换操作超时，已保留原文件".to_owned())?
}

fn decode_remote_text_bytes(buf: &[u8]) -> (String, bool, bool) {
    let sample_len = buf.len().min(8192);
    if buf[..sample_len].contains(&0u8) {
        return (String::new(), true, false);
    }
    match std::str::from_utf8(buf) {
        Ok(valid) => (valid.to_owned(), false, false),
        Err(_) => (String::from_utf8_lossy(buf).into_owned(), false, true),
    }
}

fn build_temp_sibling_path(target: &str, nonce: u32) -> Result<String, String> {
    let (dir, name) = match target.rsplit_once('/') {
        Some(("", file)) if !file.is_empty() => ("/", file),
        Some((parent, file)) if !file.is_empty() => (parent, file),
        None if !target.is_empty() => (".", target),
        _ => return Err("无效的目标文件路径".to_owned()),
    };
    let tmp_name = format!(".{name}.termkite.tmp.{nonce:08x}");
    Ok(if dir == "/" {
        format!("/{tmp_name}")
    } else if dir == "." {
        tmp_name
    } else {
        format!("{dir}/{tmp_name}")
    })
}

fn encode_posix_rename_payload(old_path: &str, new_path: &str) -> Vec<u8> {
    let old_b = old_path.as_bytes();
    let new_b = new_path.as_bytes();
    let mut out = Vec::with_capacity(8 + old_b.len() + new_b.len());
    out.extend_from_slice(&(old_b.len() as u32).to_be_bytes());
    out.extend_from_slice(old_b);
    out.extend_from_slice(&(new_b.len() as u32).to_be_bytes());
    out.extend_from_slice(new_b);
    out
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

    #[test]
    fn detects_invalid_utf8_and_binary() {
        let (text, bin, lossy) = decode_remote_text_bytes("你好 Rust".as_bytes());
        assert_eq!(text, "你好 Rust");
        assert!(!bin);
        assert!(!lossy);

        let (text, bin, lossy) = decode_remote_text_bytes(&[0xC4, 0xE3, 0xBA, 0xC3]); // GBK bytes
        assert!(!bin);
        assert!(lossy);
        assert!(!text.is_empty());

        let (text, bin, lossy) = decode_remote_text_bytes(&[0x89, 0x50, 0x4E, 0x47, 0x00, 0x01]);
        assert!(bin);
        assert!(!lossy);
        assert!(text.is_empty());
    }

    #[test]
    fn builds_sibling_temp_paths_and_posix_rename_payload() {
        assert_eq!(
            build_temp_sibling_path("/home/dev/app.rs", 0x12ab34cd).unwrap(),
            "/home/dev/.app.rs.termkite.tmp.12ab34cd"
        );
        assert_eq!(
            build_temp_sibling_path("/hosts", 0x00000001).unwrap(),
            "/.hosts.termkite.tmp.00000001"
        );
        assert!(build_temp_sibling_path("/home/dev/", 1).is_err());

        let payload = encode_posix_rename_payload("/a", "/bc");
        assert_eq!(
            payload,
            vec![0, 0, 0, 2, b'/', b'a', 0, 0, 0, 3, b'/', b'b', b'c']
        );
    }
}
