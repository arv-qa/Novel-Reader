//! Week 1 spike: does adblock-rust meet NFR-010 (p99 match < 1 ms) and
//! NFR-011 (engine memory < 40 MB) with EasyList + EasyPrivacy?
//!
//! Usage: adblock-bench <easylist.txt> <easyprivacy.txt>
//! Built without the `single-thread` feature, as the app needs it
//! (WebView calls shouldInterceptRequest from several threads).

use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::Engine;
use std::time::Instant;

fn rss_kb() -> u64 {
    let s = std::fs::read_to_string("/proc/self/status").unwrap();
    let line = s.lines().find(|l| l.starts_with("VmRSS:")).unwrap();
    line.split_whitespace().nth(1).unwrap().parse().unwrap()
}

/// Blogspot chapter page requests: first-party and Google infrastructure
/// a Blogger template loads, plus the ad and tracker calls these blogs carry.
const PAGE: &str = "https://example-novel.blogspot.com/2026/11/chapter-120.html";
const FIRST_PARTY: &[(&str, &str)] = &[
    ("https://example-novel.blogspot.com/2026/11/chapter-121.html", "document"),
    ("https://www.blogger.com/static/v1/widgets/2146431209-widgets.js", "script"),
    ("https://www.blogger.com/static/v1/widgets/3566091532-css_bundle_v2.css", "stylesheet"),
    ("https://resources.blogblog.com/img/icon18_wrench_allbkg.png", "image"),
    ("https://blogger.googleusercontent.com/img/b/R29vZ2xl/AVvXsEh/s1600/cover.jpg", "image"),
    ("https://1.bp.blogspot.com/-abc/XYZ/s320/cover.png", "image"),
    ("https://fonts.googleapis.com/css?family=Noto+Serif", "stylesheet"),
    ("https://fonts.gstatic.com/s/notoserif/v21/font.woff2", "font"),
    ("https://example-novel.blogspot.com/feeds/posts/default?alt=json", "xmlhttprequest"),
    ("https://www.blogger.com/dyn-css/authorization.css?targetBlogID=1", "stylesheet"),
];
const ADS: &[(&str, &str)] = &[
    ("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js?client=ca-pub-1", "script"),
    ("https://googleads.g.doubleclick.net/pagead/ads?client=ca-pub-1", "sub_frame"),
    ("https://tpc.googlesyndication.com/sodar/sodar2.js", "script"),
    ("https://www.googletagmanager.com/gtag/js?id=G-XXXX", "script"),
    ("https://www.google-analytics.com/analytics.js", "script"),
    ("https://securepubads.g.doubleclick.net/tag/js/gpt.js", "script"),
    ("https://c.amazon-adsystem.com/aax2/apstag.js", "script"),
    ("https://cdn.taboola.com/libtrc/novel/loader.js", "script"),
    ("https://s.yimg.com/rq/darla/boot.js", "script"),
    ("https://www.statcounter.com/counter/counter.js", "script"),
    ("https://histats.com/js15_as.js", "script"),
    ("https://ad.a-ads.com/123456?size=728x90", "sub_frame"),
    ("https://static.addtoany.com/menu/page.js", "script"),
    ("https://cdn.onesignal.com/sdks/OneSignalSDK.js", "script"),
];

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    assert!(!args.is_empty(), "usage: adblock-bench <list.txt>...");
    let texts: Vec<String> = args.iter().map(|p| std::fs::read_to_string(p).unwrap()).collect();

    // 1. Parse and compile from raw lists (done once per list update, in WorkManager).
    let rss0 = rss_kb();
    let t = Instant::now();
    let mut set = FilterSet::new(false);
    for text in &texts {
        set.add_filter_list(text.clone(), ParseOptions::default());
    }
    let engine = Engine::new_with_filter_set(set);
    let build_ms = t.elapsed().as_millis();
    let rss_built = rss_kb();
    let bytes = engine.serialize();
    drop(engine);
    drop(texts);

    // 2. Cold start path: load the serialized engine only.
    let rss1 = rss_kb();
    let t = Instant::now();
    let mut engine = Engine::default();
    engine.deserialize(&bytes).unwrap();
    let load_ms = t.elapsed().as_millis();
    let rss_loaded = rss_kb();

    // 3. Request corpus: the Blogspot page set plus every `||host^` rule in the lists
    //    turned into a third-party script URL, to stress the engine with real hosts.
    let mut reqs: Vec<(String, &str, bool)> = Vec::new();
    for (u, t) in FIRST_PARTY { reqs.push((u.to_string(), t, false)); }
    for (u, t) in ADS { reqs.push((u.to_string(), t, true)); }
    for p in &args {
        for line in std::fs::read_to_string(p).unwrap().lines() {
            if let Some(h) = line.strip_prefix("||").and_then(|r| r.strip_suffix('^')) {
                if h.chars().all(|c| c.is_ascii_alphanumeric() || c == '.' || c == '-') {
                    reqs.push((format!("https://{h}/js/x.js"), "script", true));
                }
            }
        }
    }
    reqs.truncate(10_000);

    // 4. Match: per-call latency over the corpus, 3 passes, first pass is warm-up.
    let mut lat_ns: Vec<u128> = Vec::new();
    let mut blocked = vec![false; reqs.len()];
    for pass in 0..3 {
        for (i, (u, ty, _)) in reqs.iter().enumerate() {
            let t = Instant::now();
            let r = Request::new(u, PAGE, ty, "GET").unwrap();
            let res = engine.check_network_request(&r);
            let ns = t.elapsed().as_nanos();
            if pass > 0 { lat_ns.push(ns); }
            blocked[i] = res.should_block();
        }
    }
    lat_ns.sort_unstable();
    let pct = |p: f64| lat_ns[((lat_ns.len() as f64 - 1.0) * p) as usize] as f64 / 1000.0;

    // 5. Cosmetic: resources for a Blogspot page.
    let t = Instant::now();
    let cos = engine.url_cosmetic_resources(PAGE);
    let generic = engine.hidden_class_id_selectors(
        ["adsbygoogle", "post-body", "sidebar", "ad-container", "banner-ad"],
        ["HTML1", "AdSense1", "ads", "sidebar-right-1"],
        &cos.exceptions,
    );
    let cos_us = t.elapsed().as_micros();

    println!("lists: {}", args.join(", "));
    println!("compile from text: {build_ms} ms, RSS +{} MB", (rss_built - rss0) / 1024);
    println!("serialized engine: {:.1} MB", bytes.len() as f64 / 1_048_576.0);
    println!("load serialized: {load_ms} ms, RSS +{} MB", rss_loaded.saturating_sub(rss1) / 1024);
    println!("requests: {} ({} calls timed)", reqs.len(), lat_ns.len());
    println!("match latency us: p50 {:.1}, p99 {:.1}, max {:.1}", pct(0.5), pct(0.99), pct(1.0));
    for (i, (u, _, ad)) in reqs.iter().enumerate().take(FIRST_PARTY.len() + ADS.len()) {
        println!("  {} {} {}", if blocked[i] { "BLOCK" } else { "allow" }, if *ad { "ad " } else { "1st" }, u);
    }
    let fp_blocked = reqs.iter().zip(&blocked).filter(|((_, _, ad), b)| !*ad && **b).count();
    let bulk = &blocked[FIRST_PARTY.len() + ADS.len()..];
    println!("bulk ||host^ corpus blocked: {}/{}", bulk.iter().filter(|b| **b).count(), bulk.len());
    println!("first-party wrongly blocked: {fp_blocked}/{}", FIRST_PARTY.len());
    println!("cosmetic for page: {} host selectors, {} generic selectors, scriptlet {} bytes, {cos_us} us",
        cos.hide_selectors.len(), generic.len(), cos.injected_script.len());
    println!("  generic: {:?}", generic);
}
