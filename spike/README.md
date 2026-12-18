# Week 1 engine spike (throwaway, never merge)

Desk-side measurements of adblock-rust for the WebView option. Findings and
the recommendation are in the project thread, not here.

- `adblock-bench/`: compiles EasyList + EasyPrivacy, then times matching over
  10,000 requests and checks a Blogspot page's first-party and ad requests.
  `cargo run --release -- easylist.txt easyprivacy.txt`
- `adblock-jni/`: the three JNI calls the WebView client needs (load, match,
  cosmetic CSS). Built for arm64 to measure the native library size:
  `cargo zigbuild --release --target aarch64-unknown-linux-gnu`

Filter lists are not checked in. The run used EasyList and EasyPrivacy dated
14 Dec 2026 from the `@eyeo/filterlists` npm package.
