//! Live video stream resolution check. Ignored by default; run with:
//! `cargo test --test live_video -- --ignored --nocapture`

use ytm_core::{SearchFilter, YtmClient};

#[tokio::test]
#[ignore]
async fn live_video_resolves_and_serves_video() {
    let dir = std::env::temp_dir().join(format!("ytm-core-video-{}", std::process::id()));
    let client = YtmClient::new(dir.to_string_lossy().into_owned());

    let songs = client
        .search("Shape of You Ed Sheeran".into(), SearchFilter::Songs)
        .await
        .expect("song search");
    let track = songs.tracks.first().expect("a song");
    println!("video for {} ({})", track.title, track.id);

    let video = client
        .video_stream(track.id.clone(), 720)
        .await
        .expect("video stream");
    println!(
        "video: itag {}, {}p, {} ms, audio {}",
        video.itag,
        video.height,
        video.duration_ms,
        if video.audio_url.is_some() { "separate" } else { "muxed" }
    );
    assert!(video.url.starts_with("https://"), "video URL is https");
    assert!(video.height > 0 && video.height <= 720, "height under cap");

    let http = reqwest::Client::new();
    for (kind, url) in [("video", Some(&video.url)), ("audio", video.audio_url.as_ref())] {
        let Some(url) = url else { continue };
        let resp = http
            .get(url)
            .header("User-Agent", &video.user_agent)
            .header("Range", "bytes=0-1023")
            .send()
            .await
            .expect("fetch head");
        let status = resp.status();
        let bytes = resp.bytes().await.expect("head bytes");
        println!("  {kind} Range fetch: HTTP {status}, {} bytes", bytes.len());
        assert!(status.is_success(), "{kind} head status {status}");
        assert!(!bytes.is_empty(), "{kind} head has bytes");
    }

    let _ = std::fs::remove_dir_all(&dir);
}
