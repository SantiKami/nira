//! Thin JNI layer. Everything that decides what to block lives in Brave's `adblock` crate.
use adblock::{
    Engine,
    lists::{FilterSet, ParseOptions},
    request::Request,
    resources::Resource,
};
use jni::{
    JNIEnv,
    objects::{JByteBuffer, JClass, JObjectArray, JString},
    sys::{jboolean, jlong, jstring},
};
use std::{collections::HashSet, panic::AssertUnwindSafe, ptr::null_mut};

pub fn compile(lists: impl IntoIterator<Item = String>) -> Engine {
    let mut set = FilterSet::new(false);
    for list in lists {
        set.add_filter_list(list, ParseOptions::default());
    }
    Engine::new_with_filter_set(set)
}

/// What to do with one request. `None` = let it through, `Some("")` = block,
/// `Some("data:…")` = answer with this harmless stand-in.
pub fn check(engine: &Engine, url: &str, source: &str, kind: &str) -> Option<String> {
    let request = Request::new(url, source, kind, "get").ok()?;
    let result = engine.check_network_request(&request);
    if let Some(redirect) = result.redirect.clone() {
        return Some(redirect);
    }
    result.should_block().then(String::new)
}

pub fn cosmetic(engine: &Engine, url: &str) -> String {
    let r = engine.url_cosmetic_resources(url);
    serde_json::json!({
        "hide": r.hide_selectors,
        "exceptions": r.exceptions,
        "script": r.injected_script,
        "generichide": r.generichide,
    })
    .to_string()
}

/// A panic must never unwind into the JVM, so every entry point falls back to "do nothing".
fn guard<T>(fallback: T, f: impl FnOnce() -> Option<T>) -> T {
    std::panic::catch_unwind(AssertUnwindSafe(f)).ok().flatten().unwrap_or(fallback)
}

fn text(env: &mut JNIEnv, s: &JString) -> Option<String> {
    env.get_string(s).ok().map(Into::into)
}

fn engine<'a>(ptr: jlong) -> Option<&'a Engine> {
    // SAFETY: Kotlin only passes pointers made by `load` and holds a read lock until we return.
    unsafe { (ptr as *const Engine).as_ref() }
}

/// Reads the list files, writes the ready-made engine to `out`. Files, not strings: a phone's
/// Java heap can be smaller than the lists.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_nira_browser_shields_NativeShields_compile(
    mut env: JNIEnv, _: JClass, lists: JObjectArray, out: JString,
) -> jboolean {
    guard(0, || {
        let n = env.get_array_length(&lists).ok()?;
        let mut all = Vec::with_capacity(n as usize);
        for i in 0..n {
            let item: JString = env.get_object_array_element(&lists, i).ok()?.into();
            all.push(std::fs::read_to_string(text(&mut env, &item)?).ok()?);
        }
        std::fs::write(text(&mut env, &out)?, compile(all).serialize()).ok()?;
        Some(1)
    })
}

fn bytes<'a>(env: &JNIEnv, buffer: &JByteBuffer) -> Option<&'a [u8]> {
    let (at, len) = (env.get_direct_buffer_address(buffer).ok()?, env.get_direct_buffer_capacity(buffer).ok()?);
    // SAFETY: a mapped file that Kotlin keeps referenced for the whole call.
    Some(unsafe { std::slice::from_raw_parts(at, len) })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_nira_browser_shields_NativeShields_load(
    env: JNIEnv, _: JClass, data: JByteBuffer, resources: JByteBuffer,
) -> jlong {
    guard(0, || {
        let mut engine = Engine::default();
        engine.deserialize(bytes(&env, &data)?).ok()?;
        let resources: Vec<Resource> = serde_json::from_slice(bytes(&env, &resources)?).ok()?;
        engine.use_resources(resources);
        Some(Box::into_raw(Box::new(engine)) as jlong)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_nira_browser_shields_NativeShields_free(_: JNIEnv, _: JClass, ptr: jlong) {
    if ptr != 0 {
        // SAFETY: Kotlin calls this once, under the write lock, and then forgets the pointer.
        drop(unsafe { Box::from_raw(ptr as *mut Engine) });
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_nira_browser_shields_NativeShields_check(
    mut env: JNIEnv, _: JClass, ptr: jlong, url: JString, source: JString, kind: JString,
) -> jstring {
    guard(null_mut(), || {
        let (url, source, kind) =
            (text(&mut env, &url)?, text(&mut env, &source)?, text(&mut env, &kind)?);
        let verdict = check(engine(ptr)?, &url, &source, &kind)?;
        Some(env.new_string(verdict).ok()?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_nira_browser_shields_NativeShields_cosmetic(
    mut env: JNIEnv, _: JClass, ptr: jlong, url: JString,
) -> jstring {
    guard(null_mut(), || {
        let url = text(&mut env, &url)?;
        Some(env.new_string(cosmetic(engine(ptr)?, &url)).ok()?.into_raw())
    })
}

/// `query` is JSON: `{"classes":[…],"ids":[…],"exceptions":[…]}`. Returns a JSON array of selectors.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_nira_browser_shields_NativeShields_generic(
    mut env: JNIEnv, _: JClass, ptr: jlong, query: JString,
) -> jstring {
    #[derive(serde::Deserialize)]
    struct Query {
        classes: Vec<String>,
        ids: Vec<String>,
        exceptions: HashSet<String>,
    }
    guard(null_mut(), || {
        let q: Query = serde_json::from_str(&text(&mut env, &query)?).ok()?;
        let found = engine(ptr)?.hidden_class_id_selectors(&q.classes, &q.ids, &q.exceptions);
        Some(env.new_string(serde_json::to_string(&found).ok()?).ok()?.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn survives_serialize_and_blocks_only_ads() {
        let built = compile(["||ads.example^\n@@||ads.example/ok.js\n##.banner-ad\nnews.example###promo".to_string()]);
        let mut e = Engine::default();
        e.deserialize(&built.serialize()).unwrap();
        let page = "https://news.example/";
        assert_eq!(check(&e, "https://ads.example/a.js", page, "script").as_deref(), Some(""));
        assert_eq!(check(&e, "https://ads.example/ok.js", page, "script"), None);
        assert_eq!(check(&e, "https://news.example/a.js", page, "script"), None);
        assert_eq!(check(&e, "not a url", page, "script"), None);
        assert!(cosmetic(&e, page).contains("#promo"));
        assert_eq!(e.hidden_class_id_selectors(["banner-ad"], [""; 0], &HashSet::new()), [".banner-ad"]);
    }
}
