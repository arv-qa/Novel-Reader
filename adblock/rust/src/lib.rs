//! JNI binding to adblock-rust for `com.arvqa.novelreader.adblock.AdblockRustEngine`.
//! Moved from the week 1 spike (spike/adblock-jni), plus `nativeCompile`.

use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::Engine;
use jni::objects::{JByteArray, JClass, JObjectArray, JString};
use jni::sys::{jboolean, jbyteArray, jlong, jstring};
use jni::JNIEnv;

/// Compiles raw filter lists and returns the serialized engine.
fn compile(lists: &[String]) -> Vec<u8> {
    let mut set = FilterSet::new(false);
    for list in lists {
        set.add_filter_list(list.clone(), ParseOptions::default());
    }
    Engine::new_with_filter_set(set).serialize()
}

fn load(bytes: &[u8]) -> Option<Engine> {
    let mut engine = Engine::default();
    engine.deserialize(bytes).ok()?;
    Some(engine)
}

fn should_block(engine: &Engine, url: &str, source_url: &str, request_type: &str) -> bool {
    match Request::new(url, source_url, request_type, "GET") {
        Ok(req) => engine.check_network_request(&req).should_block(),
        Err(_) => false,
    }
}

/// Element-hiding CSS for the page's own hide rules, or "" if it has none.
fn cosmetic_css(engine: &Engine, url: &str) -> String {
    let res = engine.url_cosmetic_resources(url);
    if res.hide_selectors.is_empty() {
        return String::new();
    }
    let selectors: Vec<&str> = res.hide_selectors.iter().map(|s| s.as_str()).collect();
    format!("{}{{display:none!important}}", selectors.join(","))
}

/// CSS hiding the elements that EasyList's generic `##.class` and `##.id` rules match,
/// given class and id names seen on the page. "" when the page turns generic hiding off.
fn generic_css(engine: &Engine, url: &str, classes: &[String], ids: &[String]) -> String {
    let res = engine.url_cosmetic_resources(url);
    if res.generichide {
        return String::new();
    }
    let selectors = engine.hidden_class_id_selectors(classes, ids, &res.exceptions);
    if selectors.is_empty() {
        return String::new();
    }
    format!("{}{{display:none!important}}", selectors.join(","))
}

fn strings(env: &mut JNIEnv, array: &JObjectArray) -> Vec<String> {
    let count = env.get_array_length(array).unwrap();
    (0..count)
        .map(|i| {
            let s = JString::from(env.get_object_array_element(array, i).unwrap());
            env.get_string(&s).unwrap().into()
        })
        .collect()
}

#[no_mangle]
pub extern "system" fn Java_com_arvqa_novelreader_adblock_AdblockRustEngine_nativeCompile(
    mut env: JNIEnv, _: JClass, lists: JObjectArray,
) -> jbyteArray {
    let texts = strings(&mut env, &lists);
    env.byte_array_from_slice(&compile(&texts)).unwrap().into_raw()
}

/// Returns a pointer to the engine, or 0 if the bytes are not a serialized engine.
/// The engine is never freed: the app keeps one for its whole run.
#[no_mangle]
pub extern "system" fn Java_com_arvqa_novelreader_adblock_AdblockRustEngine_nativeLoad(
    env: JNIEnv, _: JClass, data: JByteArray,
) -> jlong {
    let bytes = env.convert_byte_array(&data).unwrap();
    match load(&bytes) {
        Some(engine) => Box::into_raw(Box::new(engine)) as jlong,
        None => 0,
    }
}

/// Called from shouldInterceptRequest on WebView's IO threads.
#[no_mangle]
pub extern "system" fn Java_com_arvqa_novelreader_adblock_AdblockRustEngine_nativeShouldBlock(
    mut env: JNIEnv, _: JClass, ptr: jlong, url: JString, source_url: JString, request_type: JString,
) -> jboolean {
    let engine = unsafe { &*(ptr as *const Engine) };
    let url: String = env.get_string(&url).unwrap().into();
    let source_url: String = env.get_string(&source_url).unwrap().into();
    let request_type: String = env.get_string(&request_type).unwrap().into();
    should_block(engine, &url, &source_url, &request_type) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_arvqa_novelreader_adblock_AdblockRustEngine_nativeCosmeticCss(
    mut env: JNIEnv, _: JClass, ptr: jlong, url: JString,
) -> jstring {
    let engine = unsafe { &*(ptr as *const Engine) };
    let url: String = env.get_string(&url).unwrap().into();
    env.new_string(cosmetic_css(engine, &url)).unwrap().into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_arvqa_novelreader_adblock_AdblockRustEngine_nativeGenericCss(
    mut env: JNIEnv, _: JClass, ptr: jlong, url: JString, classes: JObjectArray, ids: JObjectArray,
) -> jstring {
    let engine = unsafe { &*(ptr as *const Engine) };
    let url: String = env.get_string(&url).unwrap().into();
    let classes = strings(&mut env, &classes);
    let ids = strings(&mut env, &ids);
    env.new_string(generic_css(engine, &url, &classes, &ids)).unwrap().into_raw()
}

#[cfg(test)]
mod tests {
    use super::*;

    const PAGE: &str = "https://example-novel.blogspot.com/2026/11/chapter-120.html";

    fn engine() -> Engine {
        let list = "||pagead2.googlesyndication.com^\n\
                    ||cdn.taboola.com^$script,third-party\n\
                    example-novel.blogspot.com##.sidebar-ad\n\
                    ##.adsbygoogle\n\
                    ###banner-ad\n\
                    quiet-blog.blogspot.com#@#.adsbygoogle\n\
                    @@||generichide-blog.blogspot.com^$generichide\n";
        load(&compile(&[list.to_string()])).unwrap()
    }

    #[test]
    fn blocks_listed_ad_request() {
        let url = "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js";
        assert!(should_block(&engine(), url, PAGE, "script"));
    }

    #[test]
    fn allows_first_party_request() {
        let url = "https://example-novel.blogspot.com/2026/11/chapter-121.html";
        assert!(!should_block(&engine(), url, PAGE, "xmlhttprequest"));
    }

    #[test]
    fn respects_request_type_option() {
        let url = "https://cdn.taboola.com/libtrc/novel/loader.js";
        assert!(should_block(&engine(), url, PAGE, "script"));
        assert!(!should_block(&engine(), url, PAGE, "image"));
    }

    #[test]
    fn allows_unparsable_url() {
        assert!(!should_block(&engine(), "not a url", PAGE, "script"));
    }

    #[test]
    fn cosmetic_css_hides_page_selectors_only_on_that_site() {
        assert_eq!(cosmetic_css(&engine(), PAGE), ".sidebar-ad{display:none!important}");
        assert_eq!(cosmetic_css(&engine(), "https://other.blogspot.com/"), "");
    }

    #[test]
    fn generic_css_hides_seen_classes_and_ids() {
        let classes = vec!["adsbygoogle".to_string(), "post-body".to_string()];
        let ids = vec!["banner-ad".to_string()];
        let css = generic_css(&engine(), PAGE, &classes, &ids);
        assert!(css.contains(".adsbygoogle"), "{css}");
        assert!(css.contains("#banner-ad"), "{css}");
        assert!(!css.contains("post-body"), "{css}");
    }

    #[test]
    fn generic_css_respects_exceptions_and_generichide() {
        let classes = vec!["adsbygoogle".to_string()];
        assert_eq!(generic_css(&engine(), "https://quiet-blog.blogspot.com/", &classes, &[]), "");
        assert_eq!(generic_css(&engine(), "https://generichide-blog.blogspot.com/", &classes, &[]), "");
    }

    #[test]
    fn rejects_bytes_that_are_not_an_engine() {
        assert!(load(b"not an engine").is_none());
    }
}
