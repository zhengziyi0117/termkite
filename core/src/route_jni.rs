//! Narrow typed JNI: neither bind IP, target IP nor a command are accepted.
use super::*;
#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeStartLocalForward(
    mut env: JNIEnv,
    _class: JClass,
    session: jlong,
    listen: jint,
    destination: jint,
) -> jstring {
    let json =
        match runtime().block_on(registry().start_forward(session as u64, listen, destination)) {
            Ok(v) => ok_json(v),
            Err(e) => err_json(e),
        };
    to_jstring(&mut env, &json)
}
#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeStopLocalForward(
    mut env: JNIEnv,
    _class: JClass,
    session: jlong,
    forward: jlong,
) -> jstring {
    let json = match runtime().block_on(registry().stop_forward(session as u64, forward as u64)) {
        Ok(v) => ok_json(v),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}
#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeListLocalForwards(
    mut env: JNIEnv,
    _class: JClass,
    session: jlong,
) -> jstring {
    let json = match registry().list_forwards(session as u64) {
        Ok(v) => ok_json(v),
        Err(e) => err_json(e),
    };
    to_jstring(&mut env, &json)
}
#[no_mangle]
pub extern "system" fn Java_io_github_zhengziyi0117_termkite_nativecore_RustBridge_nativeStartRemoteForward(
    mut env: JNIEnv,
    _class: JClass,
    session: jlong,
    listen: jint,
    destination: jint,
) -> jstring {
    let json =
        match runtime().block_on(registry().start_reverse(session as u64, listen, destination)) {
            Ok(v) => ok_json(v),
            Err(e) => err_json(e),
        };
    to_jstring(&mut env, &json)
}
