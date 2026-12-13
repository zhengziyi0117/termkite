mod herdr;
mod keygen;
mod ssh;
mod terminal;

use std::sync::OnceLock;

use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use serde::Serialize;
use tokio::runtime::Runtime;

use crate::ssh::{ConnectRequest, SessionRegistry};

static RUNTIME: OnceLock<Runtime> = OnceLock::new();
static REGISTRY: OnceLock<SessionRegistry> = OnceLock::new();

fn runtime() -> &'static Runtime {
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .expect("Failed to start TermKite Tokio runtime")
    })
}

fn registry() -> &'static SessionRegistry {
    REGISTRY.get_or_init(SessionRegistry::new)
}

#[derive(Serialize)]
struct ApiResponse<T: Serialize> {
    ok: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    data: Option<T>,
    #[serde(skip_serializing_if = "Option::is_none")]
    error: Option<String>,
}

fn ok_json<T: Serialize>(data: T) -> String {
    serde_json::to_string(&ApiResponse {
        ok: true,
        data: Some(data),
        error: None,
    })
    .unwrap_or_else(|e| err_json(format!("Serialization error: {e}")))
}

fn err_json(message: impl Into<String>) -> String {
    serde_json::to_string(&ApiResponse::<()> {
        ok: false,
        data: None,
        error: Some(message.into()),
    })
    .unwrap_or_else(|_| r#"{"ok":false,"error":"Internal JSON error"}"#.to_owned())
}

fn to_jstring(env: &mut JNIEnv, value: &str) -> jstring {
    env.new_string(value)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn get_string(env: &mut JNIEnv, input: &JString) -> Result<String, String> {
    env.get_string(input)
        .map(|s| s.into())
        .map_err(|e| format!("Invalid JNI string: {e}"))
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeConnect(
    mut env: JNIEnv,
    _class: JClass,
    request_json: JString,
) -> jstring {
    let result = match get_string(&mut env, &request_json) {
        Ok(raw) => match serde_json::from_str::<ConnectRequest>(&raw) {
            Ok(req) => match runtime().block_on(registry().connect(req)) {
                Ok(resp) => ok_json(resp),
                Err(e) => err_json(e),
            },
            Err(e) => err_json(format!("Invalid connect request: {e}")),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &result)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSendInput(
    env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    data: JByteArray,
) {
    if let Ok(bytes) = env.convert_byte_array(data) {
        let _ = registry().send_input(session_id as u64, bytes);
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeResize(
    _env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    rows: jint,
    cols: jint,
) {
    let _ = registry().resize(
        session_id as u64,
        rows.clamp(4, 500) as u16,
        cols.clamp(10, 500) as u16,
    );
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSetScrollback(
    _env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    offset: jint,
) {
    let _ = registry().set_scrollback(session_id as u64, offset.max(0) as usize);
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativePollSnapshot(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    last_generation: jlong,
) -> jstring {
    match registry().snapshot_if_changed(session_id as u64, last_generation as u64) {
        Ok(Some(snapshot)) => {
            if let Ok(json) = serde_json::to_string(&snapshot) {
                to_jstring(&mut env, &json)
            } else {
                std::ptr::null_mut()
            }
        }
        _ => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeGetStatus(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
) -> jstring {
    let json = match registry().status(session_id as u64) {
        Some(status) => ok_json(status),
        None => err_json("Session not found"),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeProbeHerdr(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
) -> jstring {
    let json = match runtime().block_on(registry().probe_herdr(session_id as u64)) {
        Ok(probe) => ok_json(probe),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativePing(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
) -> jstring {
    let json = match runtime().block_on(registry().ping(session_id as u64)) {
        Ok(rtt) => ok_json(rtt),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeDisconnect(
    _env: JNIEnv,
    _class: JClass,
    session_id: jlong,
) {
    runtime().block_on(registry().disconnect(session_id as u64));
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeGenerateEd25519Key(
    mut env: JNIEnv,
    _class: JClass,
    comment: JString,
) -> jstring {
    let comment_str = get_string(&mut env, &comment).unwrap_or_default();
    let json = match keygen::generate_ed25519(&comment_str) {
        Ok(kp) => ok_json(kp),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}
