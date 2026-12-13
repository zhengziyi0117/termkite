use russh::keys::ssh_key::{LineEnding, PrivateKey};
use russh::keys::Algorithm;
use serde::Serialize;

#[derive(Debug, Serialize)]
pub struct GeneratedKeypair {
    pub private_key_pem: String,
    pub public_key_openssh: String,
    pub fingerprint: String,
}

pub fn generate_ed25519(comment: &str) -> Result<GeneratedKeypair, String> {
    let mut rng = rand::rng();
    let mut key = PrivateKey::random(&mut rng, Algorithm::Ed25519)
        .map_err(|e| format!("Failed to generate Ed25519 key: {e}"))?;
    if !comment.trim().is_empty() {
        key.set_comment(comment.trim());
    }
    let private_key_pem = key
        .to_openssh(LineEnding::LF)
        .map_err(|e| format!("Failed to encode private key: {e}"))?
        .to_string();
    let public_key = key.public_key();
    let public_key_openssh = public_key
        .to_openssh()
        .map_err(|e| format!("Failed to encode public key: {e}"))?;
    let fingerprint = public_key
        .fingerprint(russh::keys::HashAlg::Sha256)
        .to_string();
    Ok(GeneratedKeypair {
        private_key_pem,
        public_key_openssh,
        fingerprint,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn generates_valid_ed25519_keypair() {
        let kp = generate_ed25519("termkite@android").unwrap();
        assert!(kp.private_key_pem.contains("BEGIN OPENSSH PRIVATE KEY"));
        assert!(kp.public_key_openssh.starts_with("ssh-ed25519 "));
        assert!(kp.fingerprint.starts_with("SHA256:"));
    }
}
