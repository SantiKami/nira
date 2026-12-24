//! Build-time helper: turns the text filter lists into one ready-to-load engine file.
use std::{env, fs, time::Instant};

fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    let (out, lists) = args.split_first().expect("usage: compile-lists <out> <list>…");
    let start = Instant::now();
    let engine = nirashields::compile(lists.iter().map(|p| fs::read_to_string(p).expect(p)));
    let data = engine.serialize();
    fs::write(out, &data).unwrap();
    println!("{} lists -> {} bytes in {:?}", lists.len(), data.len(), start.elapsed());
    for (url, kind) in [
        ("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", "script"),
        ("https://www.google-analytics.com/analytics.js", "script"),
        ("https://upload.wikimedia.org/wikipedia/commons/a/a9/Example.jpg", "image"),
    ] {
        println!("{:?}  {url}", nirashields::check(&engine, url, "https://example.org/", kind).map(|r| r.len()));
    }
}
