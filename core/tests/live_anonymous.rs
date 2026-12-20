//! Live checks against music.youtube.com. Ignored by default; run with:
//! `cargo test --test live_anonymous -- --ignored --nocapture`

use ytm_core::{SearchFilter, ShelfKind, Target, YtmClient};

#[tokio::test]
#[ignore]
async fn live_home_search_and_browse() {
    let dir = std::env::temp_dir().join(format!("ytm-core-live-{}", std::process::id()));
    let client = YtmClient::new(dir.to_string_lossy().into_owned());

    let home = client.home(None).await.expect("home");
    println!(
        "home: {} chips, {} shelves, continuation {}",
        home.chips.len(),
        home.shelves.len(),
        home.continuation.is_some()
    );
    assert!(!home.chips.is_empty(), "home should have mood chips");
    assert!(!home.shelves.is_empty(), "home should have shelves");
    for s in &home.shelves {
        let count = match &s.kind {
            ShelfKind::Cards { cards } => format!("{} cards", cards.len()),
            ShelfKind::Songs { tracks, .. } => format!("{} songs", tracks.len()),
        };
        println!("  shelf: {} ({count})", s.title);
    }

    let lead = client
        .search_lead("Kandha Shashti Kavacham".into())
        .await
        .expect("search lead");
    println!(
        "lead: top {:?}, {} artists, {} albums, {} playlists, spelling {:?}",
        lead.top.as_ref().map(|c| &c.title),
        lead.artists.len(),
        lead.albums.len(),
        lead.playlists.len(),
        lead.spelling
    );
    assert!(lead.top.is_some(), "search should have a top result");

    let songs = client
        .search("Kandha Shashti Kavacham".into(), SearchFilter::Songs)
        .await
        .expect("song search");
    println!(
        "songs: {}, continuation {}",
        songs.tracks.len(),
        songs.continuation.is_some()
    );
    assert!(!songs.tracks.is_empty(), "search should find songs");
    let first = &songs.tracks[0];
    println!(
        "  first: {} - {} ({:?}s)",
        first.title,
        first.artists
            .iter()
            .map(|a| a.name.as_str())
            .collect::<Vec<_>>()
            .join(", "),
        first.duration
    );
    assert!(!first.id.is_empty());

    let albums = client
        .search("Kandha Shashti Kavacham".into(), SearchFilter::Albums)
        .await
        .expect("album search");
    println!("albums: {}", albums.cards.len());
    assert!(!albums.cards.is_empty(), "search should find albums");
    let mut album_id = None;
    for card in albums.cards.iter().chain(lead.albums.iter()) {
        if let Target::Album(id) = &card.target {
            album_id = Some(id.clone());
            break;
        }
    }
    let album_id = album_id.expect("an album card");
    let album = client.album(album_id.clone()).await.expect("album page");
    println!(
        "album {} by {:?}: {} tracks, subtitle {}",
        album.title,
        album.artists.iter().map(|a| a.name.as_str()).collect::<Vec<_>>(),
        album.tracks.len(),
        album.subtitle
    );
    assert!(!album.tracks.is_empty(), "album should list songs");

    let suggest = client
        .suggestions("Kandha".into())
        .await
        .expect("suggestions");
    println!(
        "suggestions: {} terms, {} hits",
        suggest.terms.len(),
        suggest.hits.len()
    );
    assert!(!suggest.terms.is_empty(), "suggestions should return terms");

    // A playlist from the home feed (or from search playlists).
    let mut playlist_id = None;
    for s in &home.shelves {
        if let ShelfKind::Cards { cards } = &s.kind {
            for c in cards {
                if let Target::Playlist(id) = &c.target {
                    playlist_id = Some(id.clone());
                    break;
                }
            }
        }
        if playlist_id.is_some() {
            break;
        }
    }
    if let Some(id) = playlist_id {
        let pl = client.playlist(id.clone()).await.expect("playlist page");
        println!("playlist {id} {}: {} tracks, count {:?}", pl.title, pl.tracks.len(), pl.count);
        assert!(!pl.tracks.is_empty(), "playlist should list songs");
    }

    // An artist from the search lead or cards.
    let mut artist_id = None;
    for card in lead.artists.iter().chain(lead.top.iter()) {
        if let Target::Artist(id) = &card.target {
            artist_id = Some(id.clone());
            break;
        }
    }
    if let Some(id) = artist_id {
        let artist = client.artist(id).await.expect("artist page");
        println!(
            "artist {}: {} top songs, {} release shelves, {} videos, {} playlists, {} similar",
            artist.name,
            artist.top.len(),
            artist.releases.len(),
            artist.videos.len(),
            artist.playlists.len(),
            artist.similar.len()
        );
        assert!(!artist.top.is_empty(), "artist should have top songs");
    }

    let _ = std::fs::remove_dir_all(&dir);
}
