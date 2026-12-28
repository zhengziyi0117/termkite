//! Protect the SSH user's aisw entries on hosts without a usable Secret Service.
//! Installed only in the single-purpose worker. Never intercept the CLI's own keyring.
use crate::transport::secure_root;
use chacha20poly1305::{
    aead::{Aead, Payload},
    KeyInit, XChaCha20Poly1305, XNonce,
};
use keyring::{
    credential::{Credential, CredentialApi, CredentialBuilderApi},
    Error, Result,
};
use sha2::{Digest, Sha256};
use std::{
    any::Any,
    fs::{self, File, OpenOptions},
    io::{self, Read, Write},
    os::unix::fs::{MetadataExt, OpenOptionsExt},
    path::{Path, PathBuf},
};
use zeroize::Zeroizing;

const PROBE: &str = "__aisw_probe__";
const DIRECTORY: &str = "termkite-v1";
const MAX_BYTES: u64 = 4 * 1024 * 1024;
const KEY_FILE: &str = "aisw-v1.key";

pub(super) fn system_ready() -> bool {
    matches!(
        keyring::Entry::new("aisw", PROBE).and_then(|e| e.get_password()),
        Ok(_) | Err(Error::NoEntry)
    )
}

pub(super) fn install(home: &Path, user: &Path, new_profile: Option<String>) {
    keyring::set_default_credential_builder(Box::new(Vault {
        dir: home.join(DIRECTORY),
        keys: user.join(".local/share/termkite/keys"),
        new_profile,
    }));
}

fn filename(id: &str) -> String {
    hex::encode(Sha256::digest(id.as_bytes()))
}

pub(super) fn locked(home: &Path, tool: &str, name: &str) -> bool {
    let id = format!("profile:{tool}:{name}");
    home.join(DIRECTORY)
        .join(filename(&id))
        .try_exists()
        .unwrap_or(true)
        && keyring::Entry::new("aisw", &id)
            .and_then(|e| e.get_secret())
            .is_err()
}

struct Vault {
    dir: PathBuf,
    keys: PathBuf,
    new_profile: Option<String>,
}

fn unavailable() -> Error {
    Error::NoStorageAccess(io::Error::other("protected account unavailable").into())
}

impl Vault {
    fn path(&self, id: &str) -> PathBuf {
        self.dir.join(filename(id))
    }

    fn stored(&self, id: &str) -> Result<bool> {
        match fs::symlink_metadata(self.path(id)) {
            Ok(_) => Ok(true),
            Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(false),
            Err(_) => Err(unavailable()),
        }
    }

    fn owns(&self, id: &str) -> Result<bool> {
        if id == PROBE {
            return Ok(self.new_profile.is_some());
        }
        if self.new_profile.as_deref() == Some(id) || self.stored(id)? {
            return Ok(true);
        }
        // aisw 0.3.14 uses backup:<timestamp>:<tool>:<name> for a protected snapshot.
        if let Some((_, profile)) = id.strip_prefix("backup:").and_then(|s| s.split_once(':')) {
            return self.stored(&format!("profile:{profile}"));
        }
        Ok(false)
    }
}

impl CredentialBuilderApi for Vault {
    fn build(&self, target: Option<&str>, service: &str, id: &str) -> Result<Box<Credential>> {
        if service != "aisw" || target.is_some() || !self.owns(id)? {
            return keyring::default::default_credential_builder().build(target, service, id);
        }
        Ok(Box::new(Entry {
            keys: self.keys.clone(),
            path: self.path(id),
            id: id.to_owned(),
        }))
    }
    fn as_any(&self) -> &dyn Any {
        self
    }
}

struct Entry {
    keys: PathBuf,
    path: PathBuf,
    id: String,
}

fn open_private(path: &Path, limit: u64) -> Result<File> {
    let file = OpenOptions::new()
        .read(true)
        .custom_flags(libc::O_NOFOLLOW | libc::O_NONBLOCK)
        .open(path)
        .map_err(|e| {
            if e.kind() == io::ErrorKind::NotFound {
                Error::NoEntry
            } else {
                unavailable()
            }
        })?;
    let m = file.metadata().map_err(|_| unavailable())?;
    if !m.is_file()
        || m.uid() != unsafe { libc::geteuid() }
        || m.mode() & 0o077 != 0
        || m.nlink() != 1
        || m.len() > limit
    {
        return Err(unavailable());
    }
    Ok(file)
}

fn stage(dir: &Path, prefix: &[u8], bytes: &[u8]) -> Result<tempfile::NamedTempFile> {
    let mut tmp = tempfile::NamedTempFile::new_in(dir).map_err(|_| unavailable())?;
    tmp.write_all(prefix)
        .and_then(|_| tmp.write_all(bytes))
        .and_then(|_| tmp.as_file().sync_all())
        .map_err(|_| unavailable())?;
    Ok(tmp)
}

impl Entry {
    fn cipher(&self, create: bool) -> Result<XChaCha20Poly1305> {
        let root = secure_root(&self.keys, create).map_err(|_| unavailable())?;
        let path = self.keys.join(KEY_FILE);
        let mut key = Zeroizing::new([0u8; 32]);
        if create && !path.try_exists().map_err(|_| unavailable())? {
            getrandom::fill(&mut key[..]).map_err(|_| unavailable())?;
            let tmp = stage(&self.keys, &key[..], &[])?;
            match tmp.persist_noclobber(&path) {
                Ok(_) => root.sync_all().map_err(|_| unavailable())?,
                Err(e) if e.error.kind() == io::ErrorKind::AlreadyExists => (),
                Err(_) => return Err(unavailable()),
            }
        }
        open_private(&path, 32)
            .map_err(|_| unavailable())?
            .read_exact(&mut key[..])
            .map_err(|_| unavailable())?;
        Ok(XChaCha20Poly1305::new((&*key).into()))
    }

    fn payload<'a>(&'a self, msg: &'a [u8]) -> Payload<'a, 'a> {
        Payload {
            msg,
            aad: self.id.as_bytes(),
        }
    }
}

impl CredentialApi for Entry {
    fn set_secret(&self, secret: &[u8]) -> Result<()> {
        if self.id == PROBE || secret.len() as u64 > MAX_BYTES {
            return Err(unavailable());
        }
        let dir = self.path.parent().ok_or_else(unavailable)?;
        // A missing key for existing entries is a recovery error, never a request to rotate it.
        let cipher = self.cipher(!dir.try_exists().map_err(|_| unavailable())?)?;
        let root = secure_root(dir, true).map_err(|_| unavailable())?;
        // Never replace a copy we cannot authenticate, even during rollback.
        match self.get_secret() {
            Ok(_) | Err(Error::NoEntry) => (),
            Err(e) => return Err(e),
        }
        let mut nonce = XNonce::default();
        getrandom::fill(&mut nonce).map_err(|_| unavailable())?;
        let sealed = cipher
            .encrypt(&nonce, self.payload(secret))
            .map_err(|_| unavailable())?;
        stage(dir, &nonce, &sealed)?
            .persist(&self.path)
            .map_err(|_| unavailable())?;
        root.sync_all().map_err(|_| unavailable())
    }

    fn get_secret(&self) -> Result<Vec<u8>> {
        if self.id == PROBE {
            return Err(Error::NoEntry);
        }
        secure_root(self.path.parent().ok_or_else(unavailable)?, false)
            .map_err(|_| unavailable())?;
        let mut file = open_private(&self.path, MAX_BYTES + 40)?;
        let mut nonce = XNonce::default();
        file.read_exact(&mut nonce).map_err(|_| unavailable())?;
        let mut sealed = Vec::new();
        file.take(MAX_BYTES + 17)
            .read_to_end(&mut sealed)
            .map_err(|_| unavailable())?;
        self.cipher(false)?
            .decrypt(&nonce, self.payload(&sealed))
            .map_err(|_| unavailable())
    }

    fn delete_credential(&self) -> Result<()> {
        self.get_secret()?;
        fs::remove_file(&self.path).map_err(|_| unavailable())
    }

    fn as_any(&self) -> &dyn Any {
        self
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn authenticated_entries_protect_backups_and_refuse_missing_keys() {
        let tmp = tempfile::tempdir().unwrap();
        let vault = Vault {
            dir: tmp.path().join("private"),
            keys: tmp.path().join("keys"),
            new_profile: Some("profile:codex:a".into()),
        };
        let id = "profile:codex:a";
        let get = |v: &Vault, name: &str| v.build(None, "aisw", name).unwrap();
        assert!(matches!(
            get(&vault, PROBE).get_password(),
            Err(Error::NoEntry)
        ));
        assert!(!vault.dir.exists());
        let entry = get(&vault, id);
        let marker = b"test-fixture";
        entry.set_secret(marker).unwrap();
        assert_eq!(entry.get_secret().unwrap(), marker);
        let path = vault.path(id);
        let original = fs::read(&path).unwrap();
        assert!(!original.windows(marker.len()).any(|w| w == marker));
        let key = vault.keys.join(KEY_FILE);
        let saved = tmp.path().join("saved");
        fs::rename(&key, &saved).unwrap();
        let other = get(&vault, id);
        assert!(other.get_secret().is_err());
        assert!(other.set_secret(marker).is_err());
        assert!(other.delete_credential().is_err());
        assert!(!key.exists());
        assert_eq!(fs::read(&path).unwrap(), original);
        fs::rename(saved, &key).unwrap();
        assert_eq!(get(&vault, id).get_secret().unwrap(), marker);
        let backup = "backup:time:codex:a";
        assert!(vault.owns(backup).unwrap());
        assert!(!vault.owns("profile:claude:a").unwrap());
        get(&vault, backup).set_secret(marker).unwrap();
        fs::copy(&path, vault.path(backup)).unwrap();
        assert!(get(&vault, backup).get_secret().is_err());
        fs::write(&path, &original[..original.len() - 1]).unwrap();
        assert!(entry.get_secret().is_err());
        fs::remove_file(&path).unwrap();
        std::os::unix::fs::symlink(vault.path(backup), &path).unwrap();
        assert!(entry.set_secret(marker).is_err());
    }
}
