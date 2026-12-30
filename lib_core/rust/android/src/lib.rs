use jni::{
    objects::{JByteArray, JClass},
    sys::{jbyteArray, jlong},
    JNIEnv,
};
use std::{panic::catch_unwind, ptr};

#[no_mangle]
pub extern "system" fn Java_io_github_kerynex_android_core_KerynexNative_invoke(
    mut env: JNIEnv,
    _class: JClass,
    ticket: jlong,
    data: JByteArray,
) -> jbyteArray {
    let result = env
        .convert_byte_array(&data)
        .ok()
        .and_then(|input| catch_unwind(|| kerynex_core::execute(ticket, &input)).ok());
    let bytes = result.as_deref().unwrap_or(br#"{"error":"internal"}"#);
    match env.byte_array_from_slice(bytes) {
        Ok(output) => output.into_raw(),
        Err(_) => {
            let _ = env.throw_new("java/lang/IllegalStateException", "native_result");
            ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_io_github_kerynex_android_core_KerynexNative_cancel(
    _env: JNIEnv,
    _class: JClass,
    ticket: jlong,
) {
    let _ = catch_unwind(|| kerynex_core::cancel(ticket));
}
