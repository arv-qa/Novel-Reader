//! Spike JNI binding: the three calls the WebView client needs.
//! Kotlin side: com.arvqa.novelreader.adblock.AdblockRustEngine (spike only).

use adblock::request::Request;
use adblock::Engine;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jlong, jstring};
use jni::JNIEnv;

/// Loads a serialized engine (built off-device or by the list-update worker).
#[no_mangle]
pub extern "system" fn Java_com_arvqa_novelreader_adblock_AdblockRustEngine_nativeLoad(
    env: JNIEnv, _: JClass, data: JByteArray,
) -> jlong {
    let bytes = env.convert_byte_array(&data).unwrap();
    let mut engine = Engine::default();
    if engine.deserialize(&bytes).is_err() {
        return 0;
    }
    Box::into_raw(Box::new(engine)) as jlong
}

/// Called from shouldInterceptRequest on WebView's IO threads.
#[no_mangle]
pub extern "system" fn Java_com_arvqa_novelreader_adblock_AdblockRustEngine_nativeShouldBlock(
    mut env: JNIEnv, _: JClass, ptr: jlong, url: JString, source: JString, kind: JString,
) -> jboolean {
    let engine = unsafe { &*(ptr as *const Engine) };
    let url: String = env.get_string(&url).unwrap().into();
    let source: String = env.get_string(&source).unwrap().into();
    let kind: String = env.get_string(&kind).unwrap().into();
    match Request::new(&url, &source, &kind, "GET") {
        Ok(req) => engine.check_network_request(&req).should_block() as jboolean,
        Err(_) => 0,
    }
}

/// Element-hiding CSS for a page, injected at document start.
#[no_mangle]
pub extern "system" fn Java_com_arvqa_novelreader_adblock_AdblockRustEngine_nativeCosmeticCss(
    env: JNIEnv, _: JClass, ptr: jlong, url: JString,
) -> jstring {
    let engine = unsafe { &*(ptr as *const Engine) };
    let mut env = env;
    let url: String = env.get_string(&url).unwrap().into();
    let res = engine.url_cosmetic_resources(&url);
    let css = if res.hide_selectors.is_empty() {
        String::new()
    } else {
        let sel: Vec<&str> = res.hide_selectors.iter().map(|s| s.as_str()).collect();
        format!("{}{{display:none!important}}", sel.join(","))
    };
    env.new_string(css).unwrap().into_raw()
}
