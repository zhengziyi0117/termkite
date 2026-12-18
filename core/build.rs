//! Android builds must carry first-party host artifacts from the same source revision.
//! Do not silently ship a JNI library without a working host deployer.
use sha2::{Digest, Sha256};
use std::{env, fmt::Write, fs, path::PathBuf};
fn main() {
    println!("cargo:rerun-if-env-changed=TERMKITE_HOST_BUNDLE_DIR");
    let out = PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("host_assets.rs");
    let mut src = String::from("pub const ASSETS: &[Asset] = &[\n");
    let dir = env::var_os("TERMKITE_HOST_BUNDLE_DIR");
    if env::var("CARGO_CFG_TARGET_OS").unwrap() == "android" && dir.is_none() {
        panic!("Android requires TERMKITE_HOST_BUNDLE_DIR with 4 verified binaries; see remote-daemon packaging docs")
    }
    if let Some(dir) = dir {
        let dir = fs::canonicalize(dir).expect("host bundle directory");
        for name in [
            "linux-x86_64",
            "linux-aarch64",
            "darwin-x86_64",
            "darwin-aarch64",
        ] {
            let path = dir.join(name);
            let sum = dir.join(format!("{name}.sha256"));
            println!("cargo:rerun-if-changed={}", path.display());
            println!("cargo:rerun-if-changed={}", sum.display());
            let bytes =
                fs::read(&path).unwrap_or_else(|_| panic!("missing host binary for {name}"));
            let expect = fs::read_to_string(sum).unwrap();
            let digest: String = Sha256::digest(&bytes)
                .iter()
                .map(|b| format!("{b:02x}"))
                .collect();
            assert_eq!(
                expect.strip_suffix('\n').unwrap_or(&expect),
                digest,
                "host payload hash mismatch: {name}"
            );
            assert!(
                (4096..=32 * 1024 * 1024).contains(&bytes.len()),
                "invalid payload size: {name}"
            );
            // Recheck executable architecture (CI also validates actual target/artifact provenance).
            let matches = if name.starts_with("linux") {
                bytes.starts_with(b"\x7fELF\x02\x01")
                    && u16::from_le_bytes([bytes[18], bytes[19]])
                        == if name.ends_with("x86_64") { 62 } else { 183 }
            } else {
                bytes[..4] == [0xcf, 0xfa, 0xed, 0xfe]
                    && u32::from_le_bytes(bytes[4..8].try_into().unwrap())
                        == if name.ends_with("x86_64") {
                            0x01000007
                        } else {
                            0x0100000c
                        }
            };
            assert!(matches, "payload architecture mismatch: {name}");
            writeln!(
                src,
                "Asset {{ platform: {name:?}, sha: {digest:?}, bytes: include_bytes!({path:?}) }},"
            )
            .unwrap();
        }
    }
    src.push_str("];\n");
    fs::write(out, src).unwrap();
}
