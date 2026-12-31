mod agent_meta;
mod agents;
mod daemon;
mod keygen;
mod route_jni;
mod sftp;
mod sftp_batch;
mod ssh;
#[allow(dead_code)]
mod terminal;

use std::sync::OnceLock;

use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jint, jlong, jstring};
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
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiAccounts(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    request: JString,
) -> jstring {
    let result = get_string(&mut env, &request).and_then(|raw| {
        let params = serde_json::from_str(&raw).map_err(|_| "Invalid account request")?;
        runtime().block_on(registry().ai_accounts(session_id as u64, params))
    });
    let response = match result {
        Ok(value) => ok_json(value),
        Err(_) => err_json("AI account status unavailable"),
    };
    to_jstring(&mut env, &response)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeTailscalePeers(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
) -> jstring {
    let response = match runtime().block_on(registry().discover_tailscale_peers(session_id as u64))
    {
        Ok(v) => ok_json(v),
        Err(_) => err_json("Tailscale discovery unavailable"),
    };
    to_jstring(&mut env, &response)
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
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeDrainOutput(
    env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    max_bytes: jint,
) -> jbyteArray {
    match registry().drain_output(
        session_id as u64,
        max_bytes.clamp(1024, 512 * 1024) as usize,
    ) {
        Ok(bytes) if !bytes.is_empty() => env
            .byte_array_from_slice(&bytes)
            .map(|arr| arr.into_raw())
            .unwrap_or(std::ptr::null_mut()),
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
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeProbeAi(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
) -> jstring {
    let json = match runtime().block_on(registry().probe_ai(session_id as u64)) {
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

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiAgentCapabilities(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    agent_kind: JString,
    cwd: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &agent_kind),
        get_string(&mut env, &cwd),
    ) {
        (Ok(kind), Ok(dir)) => match runtime().block_on(registry().ai_agent_capabilities(
            session_id as u64,
            &kind,
            &dir,
        )) {
            Ok(caps) => ok_json(caps),
            Err(e) => err_json(e),
        },
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiSetAgyOrchestrator(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    planner: JString,
    executor: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &planner),
        get_string(&mut env, &executor),
    ) {
        (Ok(p), Ok(e)) => {
            match runtime().block_on(registry().ai_set_agy_orchestrator(session_id as u64, &p, &e))
            {
                Ok(cfg) => ok_json(cfg),
                Err(err) => err_json(err),
            }
        }
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiDashboard(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
) -> jstring {
    let json = match runtime().block_on(registry().ai_dashboard(session_id as u64)) {
        Ok(dash) => ok_json(dash),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiSendInput(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
    text: JString,
    images: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &target_id),
        get_string(&mut env, &text),
        get_string(&mut env, &images).and_then(|v| {
            serde_json::from_str::<Vec<String>>(&v).map_err(|_| "Invalid image list".to_owned())
        }),
    ) {
        (Ok(id), Ok(body), Ok(paths)) => {
            match runtime().block_on(registry().ai_send_input(
                session_id as u64,
                &id,
                &body,
                &paths,
            )) {
                Ok(()) => ok_json(true),
                Err(e) => err_json(e),
            }
        }
        (Err(e), _, _) | (_, Err(e), _) | (_, _, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiSendHandoff(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    request: JString,
) -> jstring {
    let result = get_string(&mut env, &request)
        .and_then(|raw| {
            serde_json::from_str(&raw).map_err(|_| "Invalid handoff request".to_owned())
        })
        .and_then(|req| runtime().block_on(registry().ai_send_handoff(session_id as u64, req)));
    let json = match result {
        Ok(()) => ok_json(true),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiSendConsult(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    request: JString,
) -> jstring {
    let result = get_string(&mut env, &request)
        .and_then(|raw| {
            serde_json::from_str(&raw).map_err(|_| "Invalid consultation request".to_owned())
        })
        .and_then(|req| runtime().block_on(registry().ai_send_consult(session_id as u64, req)));
    let json = match result {
        Ok(()) => ok_json(true),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiCancelTurn(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
) -> jstring {
    let json = match get_string(&mut env, &target_id) {
        Ok(id) => match runtime().block_on(registry().ai_cancel_turn(session_id as u64, &id)) {
            Ok(()) => ok_json(true),
            Err(e) => err_json(e),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiCancelQueuedPrompt(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
    queued_id: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &target_id),
        get_string(&mut env, &queued_id),
    ) {
        (Ok(id), Ok(qid)) => match runtime().block_on(registry().ai_cancel_queued_prompt(
            session_id as u64,
            &id,
            &qid,
        )) {
            Ok(res) => ok_json(res),
            Err(e) => err_json(e),
        },
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiReloadSession(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
    model: JString,
    permission_mode: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &target_id),
        get_string(&mut env, &model),
        get_string(&mut env, &permission_mode),
    ) {
        (Ok(id), Ok(m), Ok(pm)) => {
            match runtime().block_on(registry().ai_reload_session(session_id as u64, &id, &m, &pm))
            {
                Ok(res) => ok_json(res),
                Err(e) => err_json(e),
            }
        }
        (Err(e), _, _) | (_, Err(e), _) | (_, _, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeCreateAiSession(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    request: JString,
) -> jstring {
    let result = get_string(&mut env, &request)
        .and_then(|raw| serde_json::from_str(&raw).map_err(|e| e.to_string()))
        .and_then(|req| runtime().block_on(registry().create_ai_session(session_id as u64, req)));
    let json = match result {
        Ok(item) => ok_json(item),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiKillItem(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
) -> jstring {
    let json = match get_string(&mut env, &target_id) {
        Ok(id) => match runtime().block_on(registry().ai_kill_item(session_id as u64, &id)) {
            Ok(()) => ok_json(true),
            Err(e) => err_json(e),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeLiveApprovalReview(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
) -> jstring {
    let json = match get_string(&mut env, &target_id) {
        Ok(id) => match runtime().block_on(registry().live_approval_review(session_id as u64, &id))
        {
            Ok(chat) => ok_json(chat),
            Err(e) => err_json(e),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiChatSnapshot(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
) -> jstring {
    let json = match get_string(&mut env, &target_id) {
        Ok(id) => match runtime().block_on(registry().ai_chat_snapshot(session_id as u64, &id)) {
            Ok(chat) => ok_json(chat),
            Err(e) => err_json(e),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativePeekAiChatSnapshot(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
    after_revision: jlong,
) -> jstring {
    let Ok(id) = get_string(&mut env, &target_id) else {
        return std::ptr::null_mut();
    };
    let Some(chat) =
        registry().peek_ai_chat_snapshot(session_id as u64, &id, after_revision.max(0) as u64)
    else {
        return std::ptr::null_mut();
    };
    to_jstring(&mut env, &ok_json(chat))
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiGitDiff(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    cwd: JString,
) -> jstring {
    let json = match get_string(&mut env, &cwd) {
        Ok(c) => match runtime().block_on(registry().ai_git_diff(session_id as u64, &c)) {
            Ok(diff) => ok_json(diff),
            Err(e) => err_json(e),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiListHistory(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    agent_kind: JString,
    cwd: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &agent_kind),
        get_string(&mut env, &cwd),
    ) {
        (Ok(agent), Ok(c)) => {
            match runtime().block_on(registry().ai_list_history(session_id as u64, &agent, &c)) {
                Ok(list) => ok_json(list),
                Err(e) => err_json(e),
            }
        }
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiHarnessQuery(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    agent_kind: JString,
    query_kind: JString,
    cwd: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &agent_kind),
        get_string(&mut env, &query_kind),
        get_string(&mut env, &cwd),
    ) {
        (Ok(agent), Ok(q), Ok(c)) => {
            match runtime().block_on(registry().ai_harness_query(session_id as u64, &agent, &q, &c))
            {
                Ok(res) => ok_json(res),
                Err(e) => err_json(e),
            }
        }
        (Err(e), _, _) | (_, Err(e), _) | (_, _, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeAiRespondApproval(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    target_id: JString,
    request_id: JString,
    decision: JString,
    message: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &target_id),
        get_string(&mut env, &request_id),
        get_string(&mut env, &decision),
        get_string(&mut env, &message),
    ) {
        (Ok(target), Ok(req_id), Ok(dec), Ok(msg)) => {
            match runtime().block_on(registry().ai_respond_approval(
                session_id as u64,
                &target,
                &req_id,
                &dec,
                &msg,
            )) {
                Ok(res) => ok_json(res),
                Err(e) => err_json(e),
            }
        }
        (Err(e), _, _, _) | (_, Err(e), _, _) | (_, _, Err(e), _) | (_, _, _, Err(e)) => {
            err_json(e)
        }
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpListDir(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    path: JString,
) -> jstring {
    let json = match get_string(&mut env, &path) {
        Ok(p) => match runtime().block_on(registry().sftp_list_dir(session_id as u64, &p)) {
            Ok(listing) => ok_json(listing),
            Err(e) => err_json(e),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpReadText(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    path: JString,
    max_bytes: jint,
) -> jstring {
    let json = match get_string(&mut env, &path) {
        Ok(p) => match runtime().block_on(registry().sftp_read_text(
            session_id as u64,
            &p,
            max_bytes.max(4096) as usize,
        )) {
            Ok(content) => ok_json(content),
            Err(e) => err_json(e),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpWriteText(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    path: JString,
    content: JString,
    expected_mtime: jlong,
    expected_size: jlong,
) -> jstring {
    let exp_mtime = if expected_mtime >= 0 {
        Some(expected_mtime as u64)
    } else {
        None
    };
    let exp_size = if expected_size >= 0 {
        Some(expected_size as u64)
    } else {
        None
    };
    let json = match (get_string(&mut env, &path), get_string(&mut env, &content)) {
        (Ok(p), Ok(body)) => match runtime().block_on(registry().sftp_write_text(
            session_id as u64,
            &p,
            &body,
            exp_mtime,
            exp_size,
        )) {
            Ok(res) => ok_json(res),
            Err(e) => err_json(e),
        },
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpDownloadFile(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    remote_path: JString,
    local_path: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &remote_path),
        get_string(&mut env, &local_path),
    ) {
        (Ok(r), Ok(l)) => {
            match runtime().block_on(registry().sftp_download_file(session_id as u64, &r, &l)) {
                Ok(bytes) => ok_json(bytes),
                Err(e) => err_json(e),
            }
        }
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpDownloadPreview(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    remote_path: JString,
    local_path: JString,
    max_bytes: jlong,
) -> jstring {
    let json = match (
        get_string(&mut env, &remote_path),
        get_string(&mut env, &local_path),
    ) {
        (Ok(r), Ok(l)) => match runtime().block_on(registry().sftp_download_preview(
            session_id as u64,
            &r,
            &l,
            max_bytes.max(0) as u64,
        )) {
            Ok(preview) => ok_json(preview),
            Err(e) => err_json(e),
        },
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpUploadFile(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    local_path: JString,
    remote_path: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &local_path),
        get_string(&mut env, &remote_path),
    ) {
        (Ok(l), Ok(r)) => {
            match runtime().block_on(registry().sftp_upload_file(session_id as u64, &l, &r)) {
                Ok(bytes) => ok_json(bytes),
                Err(e) => err_json(e),
            }
        }
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpMkdir(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    path: JString,
) -> jstring {
    let json = match get_string(&mut env, &path) {
        Ok(p) => match runtime().block_on(registry().sftp_mkdir(session_id as u64, &p)) {
            Ok(()) => ok_json(true),
            Err(e) => err_json(e),
        },
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpRename(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    old_path: JString,
    new_path: JString,
) -> jstring {
    let json = match (
        get_string(&mut env, &old_path),
        get_string(&mut env, &new_path),
    ) {
        (Ok(old), Ok(new)) => {
            match runtime().block_on(registry().sftp_rename(session_id as u64, &old, &new)) {
                Ok(()) => ok_json(true),
                Err(e) => err_json(e),
            }
        }
        (Err(e), _) | (_, Err(e)) => err_json(e),
    };
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeSftpDelete(
    mut env: JNIEnv,
    _class: JClass,
    session_id: jlong,
    path: JString,
    is_dir: jboolean,
) -> jstring {
    let json = match get_string(&mut env, &path) {
        Ok(p) => {
            match runtime().block_on(registry().sftp_delete(session_id as u64, &p, is_dir != 0)) {
                Ok(()) => ok_json(true),
                Err(e) => err_json(e),
            }
        }
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}
