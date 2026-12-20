//! Live stream resolution checks. Ignored by default; run with:
//! `cargo test --test live_stream -- --ignored --nocapture`

use ytm_core::{SearchFilter, YtmClient};

fn host(url: &str) -> String {
    url.split('/').nth(2).unwrap_or("?").to_owned()
}

#[tokio::test]
#[ignore]
async fn live_stream_resolves_and_serves_audio() {
    let dir = std::env::temp_dir().join(format!("ytm-core-stream-{}", std::process::id()));
    let client = YtmClient::new(dir.to_string_lossy().into_owned());

    let songs = client
        .search("Kandha Shashti Kavacham".into(), SearchFilter::Songs)
        .await
        .expect("song search");
    let track = songs.tracks.first().expect("a song");
    assert!(!track.id.is_empty());

    let stream = client
        .stream(track.id.clone())
        .await
        .expect("audio stream");
    println!(
        "stream for {}: host {}, itag {}, opus {}, {} ms, {} bytes, loudness {:?}",
        track.title,
        host(&stream.url),
        stream.itag,
        stream.opus,
        stream.duration_ms,
        stream.size,
        stream.loudness_db
    );
    assert!(stream.url.starts_with("https://"), "stream URL is https");
    assert!(stream.duration_ms > 0, "stream has a duration");
    assert!(!stream.user_agent.is_empty());

    // The googlevideo URL serves the first bytes with the client's UA.
    let resp = reqwest::Client::new()
        .get(&stream.url)
        .header("User-Agent", &stream.user_agent)
        .header("Range", "bytes=0-1023")
        .send()
        .await
        .expect("fetch stream head");
    let status = resp.status();
    let bytes = resp.bytes().await.expect("stream head bytes");
    println!("  Range fetch: HTTP {status}, {} bytes", bytes.len());
    assert!(status.is_success(), "stream head status {status}");
    assert!(!bytes.is_empty(), "stream head has bytes");

    let hls = client
        .stream_hls(track.id.clone())
        .await
        .expect("HLS stream");
    println!(
        "HLS for {}: host {}, itag {}, {} ms, hls {}",
        track.title,
        host(&hls.url),
        hls.itag,
        hls.duration_ms,
        hls.hls
    );
    assert!(hls.hls && hls.url.contains(".m3u8"), "HLS playlist URL");
    let playlist = reqwest::Client::new()
        .get(&hls.url)
        .header("User-Agent", &hls.user_agent)
        .send()
        .await
        .expect("fetch HLS playlist")
        .error_for_status()
        .expect("HLS playlist status")
        .text()
        .await
        .expect("HLS playlist text");
    assert!(playlist.contains("#EXTM3U"), "HLS playlist starts with #EXTM3U");

    let _ = std::fs::remove_dir_all(&dir);
}
