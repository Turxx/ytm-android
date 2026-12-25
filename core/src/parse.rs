//! Parsing of YouTube Music InnerTube responses.
//!
//! Ported from `ytm-rs/src/ytm.rs` (home, search, album, playlist, artist).
//! Library side effects (`note_library_toggle`, `note_speed_dial`,
//! `note_album_playlist`, album video-to-song swaps) come with the signed-in
//! and playback milestones.

use serde_json::Value;

use crate::types::*;

// ------------------------------------------------------------- small helpers

pub fn arr(v: &Value) -> &[Value] {
    v.as_array().map(Vec::as_slice).unwrap_or_default()
}

pub fn runs(v: &Value) -> impl Iterator<Item = &Value> {
    arr(&v["runs"]).iter()
}

pub fn text(v: &Value) -> Option<String> {
    let s: String = runs(v).filter_map(|r| r["text"].as_str()).collect();
    (!s.is_empty()).then_some(s)
}

pub fn thumbs(r: &Value) -> Vec<Thumb> {
    arr(&r["thumbnail"]["thumbnails"])
        .iter()
        .filter_map(|t| {
            Some(Thumb {
                url: t["url"].as_str()?.to_owned(),
                width: t["width"].as_u64().unwrap_or(0) as u32,
                height: t["height"].as_u64().unwrap_or(0) as u32,
            })
        })
        .collect()
}

fn continuation(sec: &Value) -> Option<String> {
    sec["continuations"][0]["nextContinuationData"]["continuation"]
        .as_str()
        .map(str::to_owned)
}

/// The token of a trailing "load more" item: its command, or one of several.
fn item_token(items: &[Value]) -> Option<String> {
    items.iter().find_map(|i| {
        let more = &i["continuationItemRenderer"]["continuationEndpoint"];
        let commands = arr(&more["commandExecutorCommand"]["commands"]);
        std::iter::once(more)
            .chain(commands)
            .find_map(|c| c["continuationCommand"]["token"].as_str())
            .map(str::to_owned)
    })
}

fn two_rows(items: &[Value]) -> Vec<Card> {
    items
        .iter()
        .filter_map(|i| two_row(&i["musicTwoRowItemRenderer"]))
        .collect()
}

fn grid_continuation_items(v: &Value) -> Option<(&[Value], Option<String>)> {
    let items = &v["onResponseReceivedActions"][0]["appendContinuationItemsAction"]
        ["continuationItems"];
    if let Some(items) = items.as_array() {
        return Some((items, item_token(items)));
    }
    let grid = &v["continuationContents"]["gridContinuation"];
    let items = grid["items"].as_array()?;
    Some((items.as_slice(), grid_next(grid)))
}

/// A grid's next-page token: in its continuations, or as a trailing item.
fn grid_next(grid: &Value) -> Option<String> {
    continuation(grid).or_else(|| item_token(arr(&grid["items"])))
}

fn page_type(v: &Value) -> Option<&str> {
    let nav = if v["navigationEndpoint"].is_null() {
        v
    } else {
        &v["navigationEndpoint"]
    };
    nav["browseEndpoint"]["browseEndpointContextSupportedConfigs"]
        ["browseEndpointContextMusicConfig"]["pageType"]
        .as_str()
}

fn browse_id(run: &Value) -> Option<String> {
    run["navigationEndpoint"]["browseEndpoint"]["browseId"]
        .as_str()
        .map(str::to_owned)
}

const UPLOADS: &str = "FEmusic_library_privately_owned_";

fn upload_kind(id: &str) -> Option<&'static str> {
    let rest = id.strip_prefix(UPLOADS)?;
    if rest.starts_with("artist_detail") {
        Some("MUSIC_PAGE_TYPE_ARTIST")
    } else if rest.starts_with("release_detail") {
        Some("MUSIC_PAGE_TYPE_ALBUM")
    } else {
        None
    }
}

fn upload_page(run: &Value) -> Option<&'static str> {
    upload_kind(run["navigationEndpoint"]["browseEndpoint"]["browseId"].as_str()?)
}

fn is_video(item: &Value) -> bool {
    let (two, row) = (
        &item["musicTwoRowItemRenderer"],
        &item["musicResponsiveListItemRenderer"],
    );
    let own = [
        &two["navigationEndpoint"],
        &row["overlay"],
        &row["flexColumns"][0],
        &item["navigationEndpoint"],
    ];
    has_video(&own)
}

fn has_video(parts: &[&Value]) -> bool {
    matches!(
        video_type(parts),
        Some(
            "MUSIC_VIDEO_TYPE_OMV"
                | "MUSIC_VIDEO_TYPE_UGC"
                | "MUSIC_VIDEO_TYPE_OFFICIAL_SOURCE_MUSIC"
        )
    )
}

fn video_type<'a>(parts: &[&'a Value]) -> Option<&'a str> {
    fn find(v: &Value) -> Option<&str> {
        match v {
            Value::Object(m) => m
                .get("musicVideoType")
                .and_then(Value::as_str)
                .or_else(|| m.values().find_map(find)),
            Value::Array(a) => a.iter().find_map(find),
            _ => None,
        }
    }
    parts.iter().find_map(|p| find(p))
}

fn music_video(parts: &[&Value]) -> bool {
    video_type(parts) == Some("MUSIC_VIDEO_TYPE_OMV")
}

fn explicit(badges: &Value) -> bool {
    arr(badges).iter().any(|b| {
        b["musicInlineBadgeRenderer"]["icon"]["iconType"] == "MUSIC_EXPLICIT_BADGE"
    })
}

fn greyed_out(row: &Value) -> bool {
    row["musicItemRendererDisplayPolicy"].as_str()
        == Some("MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT")
}

/// The first `musicVideoType` under `parts`.
fn ends_with_plays(s: &str) -> bool {
    s.strip_suffix("plays")
        .is_some_and(|head| head.ends_with(char::is_whitespace))
}

fn looks_like_duration(s: &str) -> bool {
    s.contains(':')
        && s.split(':')
            .all(|p| !p.is_empty() && p.bytes().all(|b| b.is_ascii_digit()))
}

fn parse_duration(s: &str) -> Option<u32> {
    s.split(':').try_fold(0u32, |acc, p| {
        Some(acc * 60 + p.trim().parse::<u32>().ok()?)
    })
}

fn is_year(s: &str) -> bool {
    s.get(..4)
        .is_some_and(|y| y.bytes().all(|b| b.is_ascii_digit()))
        && matches!(&s[4..], "" | "年" | "년")
}

/// The run at `i` goes between names rather than being one, in any language.
fn joins_names(all: &[Value], i: usize) -> bool {
    let linked = |j: usize| {
        all.get(j)
            .is_some_and(|r| !r["navigationEndpoint"].is_null())
    };
    let text = all[i]["text"].as_str().unwrap_or_default();
    let italian = text.trim() == "e"
        && text.starts_with(char::is_whitespace)
        && text.ends_with(char::is_whitespace);
    !linked(i)
        && (!text.chars().any(char::is_alphanumeric)
            || i > 0
                && (linked(i - 1) && linked(i + 1) || italian && i + 1 < all.len()))
}

fn artist_links(v: &Value) -> Vec<Link> {
    runs(v)
        .filter(|run| {
            matches!(
                upload_page(run).or_else(|| page_type(run)),
                Some("MUSIC_PAGE_TYPE_ARTIST" | "MUSIC_PAGE_TYPE_USER_CHANNEL")
            )
        })
        .map(|run| Link {
            name: run["text"].as_str().unwrap_or_default().to_owned(),
            id: browse_id(run),
        })
        .collect()
}

/// Names in a header strapline, linked when they are.
fn links(v: &Value) -> Vec<Link> {
    let all = arr(&v["runs"]);
    (0..all.len())
        .filter(|&i| !joins_names(all, i))
        .filter_map(|i| {
            Some(Link {
                name: all[i]["text"].as_str()?.trim().to_owned(),
                id: browse_id(&all[i]),
            })
        })
        .collect()
}

fn show_links(v: &Value) -> Vec<Link> {
    runs(v)
        .filter(|run| page_type(run) == Some("MUSIC_PAGE_TYPE_PODCAST_SHOW_DETAIL_PAGE"))
        .map(|run| Link {
            name: run["text"].as_str().unwrap_or_default().to_owned(),
            id: browse_id(run),
        })
        .collect()
}

// --------------------------------------------------------------------- counts

/// "3.6B plays", "40.1M", "12K subscribers" -> the number.
fn count(s: &str) -> Option<u64> {
    count_and_rest(s).map(|(n, _)| n)
}

/// `count`, when `s` holds no other number (so dates are left out).
fn lone_count(s: &str) -> Option<u64> {
    count_and_rest(s)
        .filter(|(_, rest)| !rest.contains(|c: char| c.is_ascii_digit()))
        .map(|(n, _)| n)
}

fn is_bidi(c: char) -> bool {
    matches!(c, '\u{200e}' | '\u{200f}' | '\u{202a}'..='\u{202e}' | '\u{2066}'..='\u{2069}')
}

fn count_and_rest(orig: &str) -> Option<(u64, &str)> {
    let start = orig.find(|c: char| c.is_ascii_digit())?;
    let (prefix, s) = orig.split_at(start);
    let (mut num, mut fraction, mut i) = (String::new(), false, 0);
    while let Some(c) = s[i..].chars().next() {
        let next = i + c.len_utf8();
        let digits_after = s[next..].bytes().take_while(|d| d.is_ascii_digit()).count();
        match c {
            '0'..='9' => num.push(c),
            ',' | '.' | '\u{a0}' | '\u{202f}' if !fraction && digits_after == 3 => {}
            ',' | '.' if !fraction && digits_after > 0 => {
                fraction = true;
                num.push('.');
            }
            _ => break,
        }
        i = next;
    }
    let unit = s[i..].trim_start_matches(|c: char| c.is_whitespace() || is_bidi(c));
    let mut words = unit
        .split(|c: char| c.is_whitespace() || is_bidi(c))
        .filter(|w| !w.is_empty());
    let raw_word = words.next().unwrap_or_default();
    let next_word = words.next();
    let word = raw_word.trim_end_matches(['.', '॰']);
    let mult = match unit.chars().next() {
        Some('万' | '萬' | '만') => 1e4,
        Some('億' | '亿' | '억') => 1e8,
        _ if raw_word == "mil." => 1e6,
        _ if raw_word == "t." => 1e3,
        _ => match word {
            "mil" if next_word == Some("M") => 1e9,
            "শঃ" if next_word == Some("কোঃ") => 1e9,
            "M"
                if matches!(
                    next_word,
                    Some(
                        "pemutaran"
                            | "ditonton"
                            | "kali"
                            | "x"
                            | "pendengar"
                            | "subscriber"
                            | "audiens"
                    )
                ) =>
            {
                1e9
            }
            "B"
                if matches!(
                    next_word,
                    Some("dinlenme" | "görüntüleme" | "abone" | "izleyici")
                ) || prefix.contains("kitle")
                    || s[..i].contains(',') =>
            {
                1e3
            }
            "K" | "k" | "Tsd" | "mil" | "mila" | "tys" | "тыс" | "тис" | "rb" | "Rb" | "tis"
            | "hilj" | "хил" | "хиљ" | "илј" | "tuh" | "χιλ" | "E" | "հզր" | "þ" | "ათ"
            | "м" | "миң" | "tūkst" | "мян" | "mijë" | "ming" | "N" | "ሺ" | "ألف" | "هزار"
            | "ہزار" | "हज़ार" | "हजार" | "ह" | "হাজাৰ" | "হা" | "હજાર" | "ਹਜ਼ਾਰ" | "ពាន់"
            | "ພັນ" | "พัน" | "ହ" => 1e3,
            "หมื่น" | "သောင်း" => 1e4,
            "lakh" | "लाख" | "লাখ" | "লা" | "લાખ" | "ಲಕ್ಷ" | "ലക്ഷം" | "ਲੱਖ" | "லட்சம்"
            | "లక్షలు" | "لاکھ" | "แสน" | "သိန်း" => 1e5,
            "M" | "m" | "Mio" | "mio" | "mi" | "Mln" | "mln" | "млн" | "jt" | "Jt" | "milj"
            | "mill" | "mn" | "Mn" | "мил" | "εκ" | "մլն" | "მლნ" | "сая" | "J" | "Tr" | "ሚ"
            | "مليون" | "میلیون" | "নিযুত" | "លាន" | "ລ້ານ" | "ล้าน" | "ନି" => 1e6,
            "crore" | "क" | "करोड" | "कोटी" | "কো" | "કરોડ" | "ಕೋಟಿ" | "കോടി" | "ਕਰੋੜ"
            | "கோடி" | "కోట్లు" | "کروڑ" | "ကုဋေ" | "ဋေ" => 1e7,
            "B" | "bn" | "Mrd" | "mrd" | "Md" | "md" | "bi" | "Mld" | "mld" | "млрд"
            | "mlr" | "Mlr" | "mjd" | "mlrd" | "mia" | "δισ" | "G" | "մլրդ" | "ma" | "მლრდ"
            | "млд" | "mljrd" | "милј" | "тэрбум" | "mM" | "Mr" | "T" | "ቢ" | "مليار"
            | "میلیارد" | "अ" | "અબજ" | "अब्ज" | "अरब" | "ਅਰਬ" | "ارب" | "ប៊ីលាន" | "ຕື້"
            | "พันล้าน" | "ବି" => 1e9,
            _ => {
                let pre = prefix.trim_end_matches(|c: char| c.is_whitespace() || is_bidi(c));
                if pre.ends_with("elfu") || pre.ends_with('ද') {
                    1e3
                } else if pre.ends_with("මි") {
                    1e6
                } else if pre.ends_with("බි") {
                    1e9
                } else if fraction {
                    return None;
                } else {
                    1.0
                }
            }
        },
    };
    Some(((num.parse::<f64>().ok()? * mult).round() as u64, &s[i..]))
}

/// How many songs a playlist header's second subtitle says it has.
fn song_count(subtitle: &Value) -> Option<u64> {
    let parts: Vec<&str> = runs(subtitle)
        .filter_map(|r| r["text"].as_str())
        .filter(|t| t.trim() != "•")
        .collect();
    let part = parts
        .iter()
        .find(|t| {
            ["song", "track", "episode", "video"]
                .iter()
                .any(|w| t.contains(w))
        })
        .or_else(|| parts.get(if parts.len() == 3 { 1 } else { 0 }))?;
    leading_int(&part[part.find(|c: char| c.is_ascii_digit())?..])
}

fn leading_int(s: &str) -> Option<u64> {
    let mut digits = String::new();
    let mut chars = s.trim_start().chars().peekable();
    while let Some(c) = chars.next() {
        if c.is_ascii_digit() {
            digits.push(c);
        } else if digits.is_empty()
            || !matches!(c, ',' | '.' | ' ' | '\u{a0}' | '\u{202f}')
            || !chars.peek().is_some_and(char::is_ascii_digit)
        {
            break;
        }
    }
    digits.parse().ok()
}

fn spoken_duration(s: &str) -> Option<u32> {
    let mut words = s.split_whitespace();
    let (mut total, mut any) = (0u32, false);
    while let (Some(n), Some(unit)) = (words.next(), words.next()) {
        let n: u32 = n.parse().ok()?;
        total += n
            * match unit.trim_end_matches('.') {
                "hr" | "hrs" | "hour" | "hours" | "h" | "Std" | "時間" | "시간" | "ч" => 3600,
                "min" | "mins" | "Min" | "分" | "분" | "мин" => 60,
                "sec" | "secs" | "s" | "Sek" | "秒" | "초" | "сек" => 1,
                _ => return None,
            };
        any = true;
    }
    any.then_some(total)
}

// ---------------------------------------------------------------------- items

/// The album a menu's "Go to album" opens.
fn menu_album(menu: &Value) -> Option<String> {
    arr(&menu["menuRenderer"]["items"])
        .iter()
        .map(|i| &i["menuNavigationItemRenderer"])
        .filter(|i| page_type(i) == Some("MUSIC_PAGE_TYPE_ALBUM"))
        .find_map(|i| browse_id(i).filter(|id| !id.is_empty()))
}

/// A square/round card (album, playlist, artist, or a song shown as a card).
fn two_row(r: &Value) -> Option<Card> {
    let title = text(&r["title"])?;
    let subtitle = text(&r["subtitle"]).unwrap_or_default();
    let thumbs = thumbs(&r["thumbnailRenderer"]["musicThumbnailRenderer"]);
    let nav = &r["navigationEndpoint"];
    let target = if let Some(video_id) = nav["watchEndpoint"]["videoId"].as_str() {
        Target::Song(Track {
            id: video_id.to_owned(),
            title: title.clone(),
            artists: artist_links(&r["subtitle"]),
            thumbs: thumbs.clone(),
            music_video: music_video(&[nav]),
            video: has_video(&[nav]),
            explicit: explicit(&r["subtitleBadges"]),
            ..Track::default()
        })
    } else if let Some(playlist) = nav["watchPlaylistEndpoint"]["playlistId"].as_str() {
        Target::Playlist(playlist.to_owned())
    } else {
        target(nav)?
    };
    let round = matches!(target, Target::Artist(_));
    let album = matches!(target, Target::Song(_))
        .then(|| menu_album(&r["menu"]))
        .flatten();
    Some(Card {
        title,
        subtitle,
        thumbs,
        target,
        round,
        links: artist_links(&r["subtitle"]),
        album,
    })
}

/// What a browse endpoint opens.
fn target(nav: &Value) -> Option<Target> {
    let id = nav["browseEndpoint"]["browseId"].as_str()?.to_owned();
    if id.starts_with(UPLOADS) {
        return match upload_kind(&id)? {
            "MUSIC_PAGE_TYPE_ALBUM" => Some(Target::Album(id)),
            _ => Some(Target::Artist(id)),
        };
    }
    Some(match page_type(nav)? {
        "MUSIC_PAGE_TYPE_ALBUM" | "MUSIC_PAGE_TYPE_AUDIOBOOK" => Target::Album(id),
        "MUSIC_PAGE_TYPE_ARTIST" | "MUSIC_PAGE_TYPE_USER_CHANNEL" => Target::Artist(id),
        "MUSIC_PAGE_TYPE_LIBRARY_ARTIST" => {
            Target::Artist(id.strip_prefix("MPLA").unwrap_or(&id).to_owned())
        }
        "MUSIC_PAGE_TYPE_PLAYLIST" => {
            Target::Playlist(id.strip_prefix("VL").unwrap_or(&id).to_owned())
        }
        _ => return None,
    })
}

/// A list row that opens a page rather than playing (search results, chart artists).
fn list_card(r: &Value) -> Option<Card> {
    let target = target(&r["navigationEndpoint"])?;
    let col = |i: usize| {
        &r["flexColumns"][i]["musicResponsiveListItemFlexColumnRenderer"]["text"]
    };
    let title = text(col(0))?;
    let detail = col(1);
    let line: String = runs(detail).filter_map(|r| r["text"].as_str()).collect();
    let mut parts: Vec<&str> = line.split(" • ").filter(|p| !p.is_empty()).collect();
    let unlinked_first = runs(detail)
        .next()
        .is_some_and(|r| r["navigationEndpoint"].is_null());
    if matches!(target, Target::Artist(_)) && parts.len() >= 2 && unlinked_first {
        parts.remove(0);
    }
    let subtitle = match &target {
        Target::Playlist(_) => std::iter::once("Playlist")
            .chain(parts.iter().copied().filter(|p| *p != "Playlist"))
            .collect::<Vec<_>>()
            .join(" • "),
        Target::Artist(_) if parts.is_empty() => "Artist".into(),
        _ => parts.join(" • "),
    };
    let round = matches!(target, Target::Artist(_));
    Some(Card {
        title,
        subtitle,
        thumbs: thumbs(&r["thumbnail"]["musicThumbnailRenderer"]),
        target,
        round,
        links: artist_links(detail),
        album: None,
    })
}

/// A song row (playlists, search, history, album tracks, Quick picks).
fn list_item(r: &Value) -> Option<Track> {
    let cols = arr(&r["flexColumns"]);
    let col = |i: usize| {
        cols.get(i)
            .map(|c| &c["musicResponsiveListItemFlexColumnRenderer"]["text"])
    };
    let title = text(col(0)?)?;
    let id = r["playlistItemData"]["videoId"]
        .as_str()
        .or_else(|| {
            runs(col(0)?).find_map(|run| {
                run["navigationEndpoint"]["watchEndpoint"]["videoId"].as_str()
            })
        })?
        .to_owned();
    let mut artists: Vec<Link> = Vec::new();
    let mut album = None;
    let mut duration = None;
    let mut plays = None;
    let mut in_artists = true;
    let parts = [&r["overlay"], &r["flexColumns"][0]];
    let is_mv = music_video(&parts);
    let is_vid = has_video(&parts);
    for c in 1..cols.len() {
        let column = arr(&col(c)?["runs"]);
        for (i, run) in column.iter().enumerate() {
            let name = run["text"].as_str().unwrap_or_default();
            let (kind, bid) = (upload_page(run).or_else(|| page_type(run)), browse_id(run));
            if c == 1 && in_artists {
                match name.trim() {
                    "•" => in_artists = false,
                    n if joins_names(column, i) => {
                        let _ = n;
                    }
                    "Song" | "Video" | "Episode" if i == 0 => {}
                    n if kind.is_none_or(|k| {
                        k == "MUSIC_PAGE_TYPE_ARTIST" || k == "MUSIC_PAGE_TYPE_USER_CHANNEL"
                    }) && !looks_like_duration(n)
                        && !ends_with_plays(n) =>
                    {
                        artists.push(Link {
                            name: n.to_owned(),
                            id: bid.clone(),
                        })
                    }
                    _ => {}
                }
                if in_artists {
                    continue;
                }
            }
            match kind {
                Some("MUSIC_PAGE_TYPE_ARTIST" | "MUSIC_PAGE_TYPE_USER_CHANNEL") => {
                    if let Some(known) = artists
                        .iter_mut()
                        .find(|artist| artist.name == name && artist.id.is_none())
                    {
                        known.id = bid;
                    } else if !artists
                        .iter()
                        .any(|artist| artist.name == name && artist.id == bid)
                    {
                        artists.push(Link {
                            name: name.to_owned(),
                            id: bid,
                        });
                    }
                }
                Some("MUSIC_PAGE_TYPE_ALBUM") => {
                    album = Some(Link {
                        name: name.to_owned(),
                        id: bid,
                    })
                }
                _ if duration.is_none() && looks_like_duration(name) => {
                    duration = parse_duration(name)
                }
                _ if ends_with_plays(name) => plays = count(name),
                None if plays.is_none() && bid.is_none() && (c >= 2 || !is_vid) => {
                    plays = lone_count(name)
                }
                _ => {}
            }
        }
        in_artists = false;
    }
    if let Some(d) = r["fixedColumns"][0]["musicResponsiveListItemFixedColumnRenderer"]
        ["text"]["runs"][0]["text"]
        .as_str()
        .and_then(parse_duration)
    {
        duration = Some(d);
    }
    let track_nr = text(&r["index"]).and_then(|n| n.parse().ok());
    Some(Track {
        id,
        title,
        artists,
        album,
        duration,
        thumbs: thumbs(&r["thumbnail"]["musicThumbnailRenderer"]),
        track_nr,
        plays,
        music_video: is_mv,
        video: is_vid,
        explicit: explicit(&r["badges"]),
        ..Track::default()
    })
}

/// A podcast episode as Home's Podcasts feed lists it.
fn episode(r: &Value) -> Option<Track> {
    let id = r["onTap"]["watchEndpoint"]["videoId"].as_str()?.to_owned();
    let length = runs(&r["playbackProgress"]["musicPlaybackProgressRenderer"]["durationText"])
        .filter_map(|run| run["text"].as_str())
        .find_map(spoken_duration);
    Some(Track {
        id,
        title: text(&r["title"])?,
        artists: show_links(&r["secondTitle"]),
        duration: length,
        thumbs: thumbs(&r["thumbnail"]["musicThumbnailRenderer"]),
        ..Track::default()
    })
}

/// An episode in search results.
fn episode_row(r: &Value) -> Option<Track> {
    let mut t = list_item(r)?;
    t.artists =
        show_links(&r["flexColumns"][1]["musicResponsiveListItemFlexColumnRenderer"]["text"]);
    t.album = None;
    t.plays = None;
    Some(t)
}

// ----------------------------------------------------------------------- home

pub fn parse_home(v: &Value, include_videos: bool) -> HomePage {
    let sec = &v["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]["tabRenderer"]
        ["content"]["sectionListRenderer"];
    let chips = arr(&sec["header"]["chipCloudRenderer"]["chips"])
        .iter()
        .map(|c| &c["chipCloudChipRenderer"])
        .filter(|c| !podcasts_chip(c))
        .filter_map(|c| {
            let selected = c["isSelected"].as_bool().unwrap_or(false);
            let ep = if selected && !c["deselectCommand"].is_null() {
                &c["deselectCommand"]
            } else {
                &c["navigationEndpoint"]
            };
            Some(Chip {
                title: text(&c["text"])?,
                params: ep["browseEndpoint"]["params"].as_str().map(str::to_owned),
                selected,
            })
        })
        .collect();
    HomePage {
        chips,
        shelves: shelves(&sec["contents"], include_videos),
        continuation: continuation(sec),
    }
}

/// Home's Podcasts chip: by its title in English, and in any language by what
/// it selects. Podcasts are off by default, as in ytm-rs.
fn podcasts_chip(c: &Value) -> bool {
    let params = c["navigationEndpoint"]["browseEndpoint"]["params"]
        .as_str()
        .unwrap_or_default();
    text(&c["text"]).as_deref() == Some("Podcasts")
        || params
            .strip_prefix("ggNC")
            .is_some_and(|p| p.as_bytes().chunks(8).any(|e| e == b"SgQIDBAD"))
}

pub fn parse_home_more(v: &Value, include_videos: bool) -> HomePage {
    let sec = &v["continuationContents"]["sectionListContinuation"];
    HomePage {
        chips: Vec::new(),
        shelves: shelves(&sec["contents"], include_videos),
        continuation: continuation(sec),
    }
}

fn shelves(contents: &Value, include_videos: bool) -> Vec<Shelf> {
    arr(contents)
        .iter()
        .filter_map(|s| shelf(s, include_videos))
        .collect()
}

fn shelf(s: &Value, include_videos: bool) -> Option<Shelf> {
    let r = &s["musicCarouselShelfRenderer"];
    if r.is_null() {
        return None;
    }
    let h = &r["header"]["musicCarouselShelfBasicHeaderRenderer"];
    let title = text(&h["title"])?;
    let strapline = text(&h["strapline"]);
    let strap_thumb = thumbs(&h["thumbnail"]["musicThumbnailRenderer"])
        .into_iter()
        .next()
        .map(|t| t.url);
    let own = page_type(&h["thumbnail"]["musicThumbnailRenderer"]["onTap"])
        == Some("MUSIC_PAGE_TYPE_USER_CHANNEL");
    let listen_again = |ep: &Value| {
        ep["browseEndpoint"]["browseId"].as_str() == Some("FEmusic_listen_again")
    };
    let speed_dial = own
        || listen_again(
            &h["moreContentButton"]["buttonRenderer"]["navigationEndpoint"],
        )
        || listen_again(&h["title"]["runs"][0]["navigationEndpoint"]);
    let raw = arr(&r["contents"]);
    let mut items: Vec<&Value> = raw
        .iter()
        .filter(|i| {
            include_videos
                || !is_video(i)
                || !i["musicResponsiveListItemRenderer"].is_null()
        })
        .collect();
    if items.is_empty() && speed_dial {
        items = raw.iter().collect();
    }
    let kind = if items
        .iter()
        .any(|i| !i["musicMultiRowListItemRenderer"].is_null())
    {
        let tracks = items
            .iter()
            .filter_map(|i| episode(&i["musicMultiRowListItemRenderer"]))
            .collect();
        let rows = r["numItemsPerColumn"]
            .as_str()
            .and_then(|n| n.parse().ok())
            .unwrap_or(3);
        ShelfKind::Songs {
            tracks,
            rows,
            episodes: true,
        }
    } else if items
        .iter()
        .any(|i| !i["musicResponsiveListItemRenderer"].is_null())
    {
        let tracks = items
            .iter()
            .filter_map(|i| list_item(&i["musicResponsiveListItemRenderer"]))
            .collect();
        let rows = r["numItemsPerColumn"]
            .as_str()
            .and_then(|n| n.parse().ok())
            .unwrap_or(4);
        ShelfKind::Songs {
            tracks,
            rows,
            episodes: false,
        }
    } else {
        ShelfKind::Cards {
            cards: items
                .iter()
                .filter_map(|i| two_row(&i["musicTwoRowItemRenderer"]))
                .collect(),
        }
    };
    let empty = match &kind {
        ShelfKind::Cards { cards } => cards.is_empty(),
        ShelfKind::Songs { tracks, .. } => tracks.is_empty(),
    };
    let speed_dial = speed_dial && matches!(&kind, ShelfKind::Cards { .. });
    (!empty).then_some(Shelf {
        title,
        strapline,
        strap_thumb,
        speed_dial,
        kind,
    })
}

// --------------------------------------------------------------------- search

/// A search answer's rows and next-page token.
fn search_page_rows(v: &Value) -> (Vec<Value>, Option<String>) {
    let mut rows = Vec::new();
    let mut token = None;
    let sections = arr(&v["contents"]["tabbedSearchResultsRenderer"]["tabs"][0]
        ["tabRenderer"]["content"]["sectionListRenderer"]["contents"]);
    if !sections.is_empty() {
        for s in sections {
            let shelf = &s["musicShelfRenderer"];
            if shelf.is_null() {
                continue;
            }
            let items = arr(&shelf["contents"]);
            rows.extend(items.iter().cloned());
            token = token
                .or_else(|| continuation(shelf))
                .or_else(|| item_token(items));
        }
        return (rows, token);
    }
    let appended =
        arr(&v["onResponseReceivedActions"][0]["appendContinuationItemsAction"]
            ["continuationItems"]);
    if !appended.is_empty() {
        rows.extend(appended.iter().cloned());
        return (rows, item_token(appended));
    }
    let shelf = &v["continuationContents"]["musicShelfContinuation"];
    if !shelf.is_null() {
        let items = arr(&shelf["contents"]);
        rows.extend(items.iter().cloned());
        return (rows, continuation(shelf).or_else(|| item_token(items)));
    }
    let sec = &v["continuationContents"]["sectionListContinuation"];
    for s in arr(&sec["contents"]) {
        let shelf = &s["musicShelfRenderer"];
        let items = arr(&shelf["contents"]);
        rows.extend(items.iter().cloned());
        token = token
            .or_else(|| continuation(shelf))
            .or_else(|| item_token(items));
    }
    (rows, token.or_else(|| continuation(sec)))
}

pub fn parse_search(v: &Value, filter: SearchFilter) -> SearchPage {
    let (rows, continuation) = search_page_rows(v);
    let mut tracks = Vec::new();
    let mut cards = Vec::new();
    for i in &rows {
        let r = &i["musicResponsiveListItemRenderer"];
        if r.is_null() {
            continue;
        }
        if filter.returns_tracks() {
            let track = if matches!(filter, SearchFilter::Episodes) {
                episode_row(r)
            } else {
                list_item(r)
            };
            if let Some(t) = track {
                tracks.push(t);
            }
        } else if let Some(c) = list_card(r) {
            cards.push(c);
        }
    }
    SearchPage {
        tracks,
        cards,
        continuation,
    }
}

pub fn parse_lead(v: &Value) -> SearchLead {
    let mut out = SearchLead {
        top: None,
        spelling: None,
        artists: Vec::new(),
        albums: Vec::new(),
        playlists: Vec::new(),
    };
    let tabs = arr(&v["contents"]["tabbedSearchResultsRenderer"]["tabs"]);
    let picked = tabs
        .iter()
        .map(|t| &t["tabRenderer"])
        .find(|t| t["selected"] == true);
    let Some(tab) = picked.or_else(|| tabs.first().map(|t| &t["tabRenderer"])) else {
        return out;
    };
    for s in arr(&tab["content"]["sectionListRenderer"]["contents"]) {
        if out.top.is_none() {
            out.top = top_card(&s["musicCardShelfRenderer"]);
        }
        for i in arr(&s["itemSectionRenderer"]["contents"]) {
            if let Some(q) = text(&i["showingResultsForRenderer"]["correctedQuery"]) {
                out.spelling = Some(Spelling::ShowingFor(q));
            } else if let Some(q) = text(&i["didYouMeanRenderer"]["correctedQuery"]) {
                out.spelling = Some(Spelling::DidYouMean(q));
            }
            let row = &i["musicResponsiveListItemRenderer"];
            let shelf = match page_type(row) {
                Some("MUSIC_PAGE_TYPE_ARTIST") => &mut out.artists,
                Some("MUSIC_PAGE_TYPE_ALBUM" | "MUSIC_PAGE_TYPE_AUDIOBOOK") => &mut out.albums,
                Some("MUSIC_PAGE_TYPE_PLAYLIST") => &mut out.playlists,
                _ => continue,
            };
            shelf.extend(list_card(row));
        }
    }
    out
}

/// The Top result card.
fn top_card(r: &Value) -> Option<Card> {
    let title = text(&r["title"])?;
    let nav = match &r["title"]["runs"][0]["navigationEndpoint"] {
        Value::Null => &r["onTap"],
        nav => nav,
    };
    let sub = &r["subtitle"];
    let thumbs = thumbs(&r["thumbnail"]["musicThumbnailRenderer"]);
    let target = match nav["watchEndpoint"]["videoId"].as_str() {
        Some(id) => Target::Song(Track {
            id: id.to_owned(),
            title: title.clone(),
            artists: artist_links(sub),
            duration: runs(sub)
                .filter_map(|run| run["text"].as_str())
                .filter(|s| looks_like_duration(s))
                .find_map(parse_duration),
            thumbs: thumbs.clone(),
            music_video: music_video(&[nav]),
            video: has_video(&[nav]),
            explicit: explicit(&r["subtitleBadges"]),
            ..Track::default()
        }),
        None => target(nav)?,
    };
    let album = matches!(target, Target::Song(_))
        .then(|| menu_album(&r["menu"]))
        .flatten();
    let round = matches!(target, Target::Artist(_));
    Some(Card {
        title,
        subtitle: text(sub).unwrap_or_default(),
        thumbs,
        target,
        round,
        links: artist_links(sub),
        album,
    })
}

fn suggestion_items(v: &Value) -> Vec<&Value> {
    let mut items = Vec::new();
    for section in arr(&v["contents"]) {
        items.extend(arr(
            &section["searchSuggestionsSectionRenderer"]["contents"],
        ));
        for child in arr(&section["sectionListRenderer"]["contents"]) {
            items.extend(arr(&child["musicShelfRenderer"]["contents"]));
        }
    }
    items
}

fn parse_suggestions(v: &Value) -> Vec<Suggestion> {
    suggestion_items(v)
        .into_iter()
        .filter_map(|i| {
            let past = &i["historySuggestionRenderer"];
            let r = if past.is_null() {
                &i["searchSuggestionRenderer"]
            } else {
                past
            };
            Some(Suggestion {
                text: text(&r["suggestion"])?,
                forget: past["serviceEndpoint"]["feedbackEndpoint"]["feedbackToken"]
                    .as_str()
                    .map(str::to_owned),
            })
        })
        .collect()
}

/// An artist or album opens its page; a song or video plays.
fn suggested_hit(r: &Value) -> Option<Card> {
    if let Some(c) = list_card(r) {
        return Some(c);
    }
    let detail = &r["flexColumns"][1]["musicResponsiveListItemFlexColumnRenderer"]["text"];
    let subtitle = || {
        runs(detail)
            .filter_map(|r| r["text"].as_str())
            .collect::<String>()
    };
    if !show_links(detail).is_empty() {
        return None;
    }
    let mut t = list_item(r)?;
    let mut lead = runs(detail);
    if let (Some(kind), Some(dot)) = (lead.next(), lead.next()) {
        if kind["navigationEndpoint"].is_null()
            && dot["text"].as_str().is_some_and(|s| s.trim() == "•")
        {
            let kind = kind["text"].as_str().unwrap_or_default();
            if t.artists
                .first()
                .is_some_and(|a| a.id.is_none() && a.name == kind)
            {
                t.artists.remove(0);
            }
        }
    }
    Some(Card {
        title: t.title.clone(),
        subtitle: subtitle(),
        thumbs: t.thumbs.clone(),
        round: false,
        links: t.artists.clone(),
        target: Target::Song(t),
        album: None,
    })
}

pub fn parse_suggestions_page(v: &Value) -> Suggestions {
    Suggestions {
        terms: parse_suggestions(v),
        hits: suggestion_items(v)
            .into_iter()
            .filter_map(|i| suggested_hit(&i["musicResponsiveListItemRenderer"]))
            .collect(),
    }
}

// ------------------------------------------------------------- albums, playlists

/// The header of an album or playlist page.
fn header(two: &Value) -> Option<&Value> {
    let c = &two["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]["contents"][0];
    [
        &c["musicResponsiveHeaderRenderer"],
        &c["musicEditablePlaylistDetailHeaderRenderer"]["header"]
            ["musicResponsiveHeaderRenderer"],
    ]
    .into_iter()
    .find(|h| !h.is_null())
}

/// The list's own mix from its header's menu ("RDAMPL" and the list's id).
fn mix(h: &Value) -> Option<String> {
    arr(&h["buttons"])
        .iter()
        .flat_map(|b| arr(&b["menuRenderer"]["items"]))
        .find_map(|i| {
            let id = i["menuNavigationItemRenderer"]["navigationEndpoint"]
                ["watchPlaylistEndpoint"]["playlistId"]
                .as_str()?;
            id.starts_with("RDAMPL").then(|| id.to_owned())
        })
}

fn owned(two: &Value) -> bool {
    !two["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]["contents"][0]
        ["musicEditablePlaylistDetailHeaderRenderer"]
        .is_null()
}

pub fn parse_album(v: &Value, id: &str) -> Option<Collection> {
    let two = &v["contents"]["twoColumnBrowseResultsRenderer"];
    let h = header(two)?;
    let title = text(&h["title"])?;
    let words: Vec<String> = runs(&h["subtitle"])
        .filter_map(|r| r["text"].as_str())
        .filter(|t| t.trim() != "•")
        .map(str::to_owned)
        .collect();
    let kind = words.first().cloned().unwrap_or_else(|| "Album".into());
    let year = words.iter().rev().find(|w| is_year(w)).cloned();
    let artists = links(&h["straplineTextOne"]);
    let names = artists
        .iter()
        .map(|a| a.name.as_str())
        .collect::<Vec<_>>()
        .join(", ");
    let subtitle = [Some(kind), (!names.is_empty()).then_some(names), year]
        .into_iter()
        .flatten()
        .collect::<Vec<_>>()
        .join(" • ");
    let thumbs = thumbs(&h["thumbnail"]["musicThumbnailRenderer"]);
    let link = Link {
        name: title.clone(),
        id: Some(id.to_owned()),
    };
    let rows = arr(&two["secondaryContents"]["sectionListRenderer"]["contents"])
        .iter()
        .flat_map(|s| arr(&s["musicShelfRenderer"]["contents"]));
    let tracks: Vec<Track> = rows
        .filter_map(|i| list_item(&i["musicResponsiveListItemRenderer"]))
        .map(|t| album_song(t, &thumbs, &artists, &link))
        .collect();
    let save_id = arr(&h["buttons"]).iter().find_map(|b| {
        let play = &b["musicPlayButtonRenderer"]["playNavigationEndpoint"];
        [
            &play["watchPlaylistEndpoint"],
            &play["watchEndpoint"],
            &b["downloadButtonRenderer"]["command"]["offlinePlaylistEndpoint"],
        ]
        .iter()
        .find_map(|e| e["playlistId"].as_str())
        .map(str::to_owned)
    });
    Some(Collection {
        id: id.to_owned(),
        is_album: true,
        save_id,
        mix: mix(h),
        title,
        subtitle,
        artists,
        description: text(&h["description"]["musicDescriptionShelfRenderer"]["description"]),
        thumbs,
        count: None,
        tracks,
        owned: false,
    })
}

/// An album's row, with what it leaves out because the header already says it.
fn album_song(mut t: Track, thumbs: &[Thumb], artists: &[Link], album: &Link) -> Track {
    if t.thumbs.is_empty() {
        t.thumbs = thumbs.to_vec();
    }
    if t.artists.is_empty() {
        t.artists = artists.to_vec();
    } else {
        fill_artist_profiles(&mut t.artists, artists);
    }
    t.album.get_or_insert_with(|| album.clone());
    t
}

fn fill_artist_profiles(artists: &mut [Link], profiles: &[Link]) {
    let linked: Vec<String> = artists
        .iter()
        .filter(|a| a.id.is_some())
        .map(|a| credit_name(&a.name))
        .collect();
    for artist in artists.iter_mut().filter(|artist| artist.id.is_none()) {
        if !linked.contains(&credit_name(&artist.name)) {
            artist.id = artist_profile(&artist.name, profiles).map(str::to_owned);
        }
    }
}

fn artist_profile<'a>(name: &str, profiles: &'a [Link]) -> Option<&'a str> {
    let name = credit_name(name);
    let mut ids = profiles
        .iter()
        .filter(|profile| credit_name(&profile.name) == name)
        .map(|profile| profile.id.as_deref());
    let first = ids.next()??;
    ids.all(|id| id == Some(first)).then_some(first)
}

fn credit_name(name: &str) -> String {
    name.split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .to_lowercase()
}

/// A page of a list's songs: the songs, their entry ids, and the next token.
type ListPage = (Vec<Track>, Vec<Option<String>>, Option<String>);

fn list_page(items: &[Value]) -> ListPage {
    let (tracks, ids) = items
        .iter()
        .filter_map(|i| {
            let r = &i["musicResponsiveListItemRenderer"];
            if r.is_null() {
                return Some((episode(&i["musicMultiRowListItemRenderer"])?, None));
            }
            if greyed_out(r) {
                return None;
            }
            Some((
                list_item(r)?,
                r["playlistItemData"]["playlistSetVideoId"]
                    .as_str()
                    .map(str::to_owned),
            ))
        })
        .unzip();
    (tracks, ids, item_token(items))
}

/// A next page's songs; none when it isn't a page of songs.
fn playlist_continuation(v: &Value) -> Option<ListPage> {
    let items =
        &v["onResponseReceivedActions"][0]["appendContinuationItemsAction"]
            ["continuationItems"];
    if !items.is_null() {
        return Some(list_page(arr(items)));
    }
    let cont = &v["continuationContents"];
    let shelf = if cont["musicPlaylistShelfContinuation"].is_null() {
        &cont["musicShelfContinuation"]
    } else {
        &cont["musicPlaylistShelfContinuation"]
    };
    if shelf.is_null() {
        return None;
    }
    let (tracks, ids, token) = list_page(arr(&shelf["contents"]));
    Some((tracks, ids, token.or_else(|| continuation(shelf))))
}

pub fn parse_playlist(v: &Value, id: &str) -> Option<(Collection, Option<String>)> {
    let two = &v["contents"]["twoColumnBrowseResultsRenderer"];
    let h = header(two)?;
    let shelf = &two["secondaryContents"]["sectionListRenderer"]["contents"][0];
    let shelf = if shelf["musicPlaylistShelfRenderer"].is_null() {
        &shelf["musicShelfRenderer"]
    } else {
        &shelf["musicPlaylistShelfRenderer"]
    };
    let (tracks, _set_ids, token) = list_page(arr(&shelf["contents"]));
    let token = token.or_else(|| continuation(shelf));
    let face = &h["facepile"]["avatarStackViewModel"];
    let owner = face["text"]["content"].as_str().map(|name| Link {
        name: name.to_owned(),
        id: face["rendererContext"]["commandContext"]["onTap"]["innertubeCommand"]
            ["browseEndpoint"]["browseId"]
            .as_str()
            .map(str::to_owned),
    });
    let owners: Vec<Link> = owner.into_iter().chain(links(&h["straplineTextOne"])).collect();
    let count = song_count(&h["secondSubtitle"]);
    let sub: Vec<String> = owners
        .first()
        .map(|o| o.name.clone())
        .into_iter()
        .collect();
    let count = count.or(Some(tracks.len() as u64));
    let thumb = &h["thumbnail"];
    let thumb = if thumb["musicThumbnailRenderer"].is_null() {
        &thumb["croppedSquareThumbnailRenderer"]
    } else {
        &thumb["musicThumbnailRenderer"]
    };
    Some((
        Collection {
            id: id.to_owned(),
            is_album: false,
            save_id: None,
            mix: mix(h),
            title: text(&h["title"])?,
            subtitle: sub.join(" • "),
            count,
            artists: owners.into_iter().filter(|o| o.id.is_some()).collect(),
            description: text(
                &h["description"]["musicDescriptionShelfRenderer"]["description"],
            ),
            thumbs: thumbs(thumb),
            tracks,
            owned: owned(two),
        },
        token,
    ))
}

/// The songs of the playlist page after `token`, and its own next token.
pub fn parse_playlist_more(v: &Value) -> Option<(Vec<Track>, Option<String>)> {
    playlist_continuation(v).map(|(tracks, _, token)| (tracks, token))
}

// --------------------------------------------------------------------- artists

pub fn parse_artist(v: &Value, id: &str) -> Option<ArtistPage> {
    let h = ["musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer"]
        .iter()
        .map(|k| &v["header"][*k])
        .find(|h| !h.is_null())?;
    let name = text(&h["title"])?;
    let sub = &h["subscriptionButton"]["subscribeButtonRenderer"];
    let subscribers = text(&sub["subscriberCountText"])
        .or_else(|| text(&sub["shortSubscriberCountText"]))
        .and_then(|t| count(&t));
    let sections = arr(&v["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]
        ["tabRenderer"]["content"]["sectionListRenderer"]["contents"]);
    let me = Link {
        name: name.clone(),
        id: Some(id.to_owned()),
    };
    let mut page = ArtistPage {
        id: id.to_owned(),
        banner: thumbs(&h["thumbnail"]["musicThumbnailRenderer"]),
        subscribers,
        monthly_audience: text(&h["monthlyListenerCount"]).and_then(|t| count(&t)),
        description: text(&h["description"]),
        top: Vec::new(),
        top_playlist: None,
        releases: Vec::new(),
        videos: Vec::new(),
        playlists: Vec::new(),
        similar: Vec::new(),
        mix: h["startRadioButton"]["buttonRenderer"]["navigationEndpoint"]
            ["watchEndpoint"]["playlistId"]
            .as_str()
            .map(str::to_owned),
        name,
    };
    for s in sections {
        let shelf = &s["musicShelfRenderer"];
        if !shelf.is_null() && page.top.is_empty() {
            page.top = arr(&shelf["contents"])
                .iter()
                .filter_map(|i| list_item(&i["musicResponsiveListItemRenderer"]))
                .collect();
            let ep = if shelf["bottomEndpoint"].is_null() {
                &shelf["title"]["runs"][0]["navigationEndpoint"]
            } else {
                &shelf["bottomEndpoint"]
            };
            page.top_playlist = ep["browseEndpoint"]["browseId"]
                .as_str()
                .map(|b| b.strip_prefix("VL").unwrap_or(b).to_owned());
            continue;
        }
        if page.description.is_none() {
            page.description = text(&s["musicDescriptionShelfRenderer"]["description"]);
        }
        let carousel = &s["musicCarouselShelfRenderer"];
        let header = &carousel["header"]["musicCarouselShelfBasicHeaderRenderer"];
        let title = text(&header["title"]).unwrap_or_default();
        let cards = two_rows(arr(&carousel["contents"]));
        let single = title.starts_with("Single");
        let source = artist_release_source(header);
        let mut releases = Vec::new();
        for card in cards {
            match card.target.clone() {
                Target::Album(_) => {
                    releases.push(artist_release_card(card, &me, single));
                }
                Target::Playlist(_) => page.playlists.push(card),
                Target::Artist(_) => page.similar.push(card),
                Target::Song(_) => page.videos.push(card),
            }
        }
        if !releases.is_empty() {
            let (browse_id, params) = match source {
                Some((b, p)) => (Some(b), Some(p)),
                None => (None, None),
            };
            page.releases.push(ReleaseShelf {
                title,
                cards: releases,
                browse_id,
                params,
                continuation: None,
                single,
            });
        }
    }
    Some(page)
}

fn artist_release_source(header: &Value) -> Option<(String, String)> {
    let endpoints = [
        &header["moreContentButton"]["buttonRenderer"]["navigationEndpoint"],
        &header["title"]["runs"][0]["navigationEndpoint"],
    ];
    endpoints.iter().find_map(|ep| {
        let ep = &ep["browseEndpoint"];
        Some((
            ep["browseId"].as_str()?.to_owned(),
            ep["params"].as_str()?.to_owned(),
        ))
    })
}

pub fn artist_release_card(mut card: Card, artist: &Link, single: bool) -> Card {
    let fallback = if single { "Single" } else { "Album" };
    let (kind, rest) = card
        .subtitle
        .split_once(" • ")
        .unwrap_or((fallback, &card.subtitle));
    card.subtitle = [kind, rest]
        .into_iter()
        .filter(|s| !s.is_empty())
        .collect::<Vec<_>>()
        .join(" • ");
    if card.links.is_empty() {
        card.links = vec![artist.clone()];
    }
    card
}

pub fn parse_artist_releases(
    v: &Value,
    current: Option<&str>,
) -> anyhow::Result<ReleasePage> {
    let sections = arr(&v["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]
        ["tabRenderer"]["content"]["sectionListRenderer"]["contents"]);
    let mut pages: Vec<(&[Value], Option<String>)> = if current.is_some() {
        grid_continuation_items(v).into_iter().collect()
    } else {
        sections
            .iter()
            .filter_map(|s| {
                let grid = &s["gridRenderer"];
                Some((grid["items"].as_array()?.as_slice(), grid_next(grid)))
            })
            .collect()
    };
    let mut cards: Vec<Card> = pages
        .iter()
        .flat_map(|(items, _)| two_rows(items))
        .collect();
    if current.is_none() && cards.is_empty() {
        for items in sections
            .iter()
            .filter_map(|s| s["musicCarouselShelfRenderer"]["contents"].as_array())
        {
            cards.extend(two_rows(items));
            pages.push((items.as_slice(), item_token(items)));
        }
    }
    let next = pages.iter_mut().find_map(|(_, next)| next.take());
    cards.retain(|c| matches!(c.target, Target::Album(_)));
    let empty = !pages.is_empty() && pages.iter().all(|(items, _)| items.is_empty());
    anyhow::ensure!(
        empty || !cards.is_empty() || next.is_some(),
        "unrecognised artist releases page"
    );
    anyhow::ensure!(
        !next
            .as_deref()
            .is_some_and(|token| token.is_empty() || Some(token) == current),
        "invalid artist releases continuation"
    );
    Ok(ReleasePage {
        cards,
        continuation: next,
    })
}

// --------------------------------------------------------------------- library

/// The songs saved to the library, as Library › Songs lists them: liked ones,
/// and the songs of albums and playlists saved there too.
pub const LIBRARY_SONGS: &str = "FEmusic_liked_videos";

fn grid_cards(sections: &[Value]) -> Vec<Card> {
    sections
        .iter()
        .flat_map(|s| arr(&s["gridRenderer"]["items"]))
        .filter_map(|i| two_row(&i["musicTwoRowItemRenderer"]))
        .collect()
}

fn list_cards(items: &[Value]) -> Vec<Card> {
    items
        .iter()
        .filter_map(|i| list_card(&i["musicResponsiveListItemRenderer"]))
        .collect()
}

/// The first page of saved playlists or albums (a section list continuation).
pub fn parse_saved_page(v: &Value) -> (Vec<Card>, Option<String>) {
    let sections = arr(&v["continuationContents"]["sectionListContinuation"]["contents"]);
    let cards = grid_cards(sections);
    let token = sections.iter().find_map(|s| grid_next(&s["gridRenderer"]));
    (cards, token)
}

/// A later page of saved playlists or albums.
pub fn parse_saved_more(v: &Value) -> (Vec<Card>, Option<String>) {
    grid_continuation_items(v)
        .map(|(items, next)| (two_rows(items), next))
        .unwrap_or_default()
}

/// The first page of the artists the account subscribes to.
pub fn parse_subscribed_artists(v: &Value) -> (Vec<Card>, Option<String>) {
    let sections = arr(&v["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]
        ["tabRenderer"]["content"]["sectionListRenderer"]["contents"]);
    // None subscribed: a message stands where the list would.
    let Some(shelf) = sections
        .iter()
        .map(|s| &s["musicShelfRenderer"])
        .find(|s| !s.is_null())
    else {
        return (Vec::new(), None);
    };
    let items = arr(&shelf["contents"]);
    (
        list_cards(items),
        continuation(shelf).or_else(|| item_token(items)),
    )
}

/// A later page of subscribed artists.
pub fn parse_subscribed_artists_more(v: &Value) -> (Vec<Card>, Option<String>) {
    let appended = arr(&v["onResponseReceivedActions"][0]
        ["appendContinuationItemsAction"]["continuationItems"]);
    if !appended.is_empty() {
        return (list_cards(appended), item_token(appended));
    }
    let more = &v["continuationContents"]["musicShelfContinuation"];
    (list_cards(arr(&more["contents"])), continuation(more))
}

/// Library › Songs: a "Shuffle all" row, then the songs, and the next token.
pub fn parse_library_songs(v: &Value) -> (Collection, Option<String>) {
    let sections = arr(&v["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]
        ["tabRenderer"]["content"]["sectionListRenderer"]["contents"]);
    let shelf = sections
        .iter()
        .map(|s| &s["musicShelfRenderer"])
        .find(|s| !s.is_null());
    let (tracks, _set_ids, token) = shelf.map(|s| list_page(arr(&s["contents"]))).unwrap_or_default();
    let token = token.or_else(|| shelf.and_then(continuation));
    (
        Collection {
            id: LIBRARY_SONGS.to_owned(),
            is_album: false,
            save_id: None,
            mix: None,
            title: String::new(),
            subtitle: String::new(),
            artists: Vec::new(),
            description: None,
            thumbs: Vec::new(),
            tracks,
            count: None,
            owned: false,
        },
        token,
    )
}

/// Recently played, newest first, each song once.
pub fn parse_history(v: &Value) -> Vec<Track> {
    let sections = &v["contents"]["singleColumnBrowseResultsRenderer"]["tabs"][0]
        ["tabRenderer"]["content"]["sectionListRenderer"]["contents"];
    let mut seen = std::collections::HashSet::new();
    arr(sections)
        .iter()
        .flat_map(|s| arr(&s["musicShelfRenderer"]["contents"]))
        .filter_map(|i| list_item(&i["musicResponsiveListItemRenderer"]))
        .filter(|t| seen.insert(t.id.clone()))
        .collect()
}

/// The account name and photo from `account/account_menu`.
pub fn parse_account_menu(v: &Value) -> Option<Account> {
    fn find<'a>(v: &'a Value, key: &str) -> Option<&'a Value> {
        match v {
            Value::Object(m) => m.get(key).or_else(|| m.values().find_map(|x| find(x, key))),
            Value::Array(a) => a.iter().find_map(|x| find(x, key)),
            _ => None,
        }
    }
    let h = find(v, "activeAccountHeaderRenderer")?;
    let name = text(&h["accountName"]);
    let photo = arr(&h["accountPhoto"]["thumbnails"])
        .last()
        .and_then(|t| t["url"].as_str())
        .map(str::to_owned);
    Some(Account { name, photo })
}

/// The account's rating from a signed-in `next` (player) answer.
pub fn parse_song_rating(v: &Value, video_id: &str) -> Option<Rating> {
    fn from_status(status: &Value) -> Option<Rating> {
        match status.as_str()? {
            "DISLIKE" => Some(Rating::Dislike),
            "LIKE" => Some(Rating::Like),
            "INDIFFERENT" => Some(Rating::Indifferent),
            _ => None,
        }
    }
    let overlay = &v["playerOverlays"]["playerOverlayRenderer"];
    // The segmented player buttons use the current upload's rating entity.
    if v["currentVideoEndpoint"]["watchEndpoint"]["videoId"].as_str() == Some(video_id) {
        if let Some(rating) = arr(&overlay["videoActionBar"]["videoActionBarViewModel"]["buttons"])
            .iter()
            .find_map(|button| {
                let button = button.get("buttonViewModel").unwrap_or(button);
                let like = &button["segmentedLikeDislikeButtonViewModel"]["likeButtonViewModel"];
                let like = like.get("likeButtonViewModel").unwrap_or(like);
                let entity = &like["likeStatusEntity"];
                let updated = like["likeStatusEntityKey"]
                    .as_str()
                    .or_else(|| entity["key"].as_str())
                    .and_then(|key| {
                        arr(&v["frameworkUpdates"]["entityBatchUpdate"]["mutations"])
                            .iter()
                            .rev()
                            .find_map(|mutation| {
                                let rating = &mutation["payload"]["likeStatusEntity"];
                                (rating["key"].as_str() == Some(key))
                                    .then(|| from_status(&rating["likeStatus"]))
                                    .flatten()
                            })
                    });
                updated.or_else(|| from_status(&entity["likeStatus"]))
            })
        {
            return Some(rating);
        }
    }
    // Older player overlays carry the target and rating directly.
    arr(&overlay["actions"]).iter().find_map(|a| {
        let button = &a["likeButtonRenderer"];
        (button["target"]["videoId"].as_str() == Some(video_id))
            .then(|| from_status(&button["likeStatus"]))
            .flatten()
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn durations_and_counts_parse() {
        assert_eq!(parse_duration("3:45"), Some(225));
        assert_eq!(parse_duration("1:02:03"), Some(3723));
        assert!(!looks_like_duration("2025/12/28"));
        assert_eq!(count("3.6B plays"), Some(3_600_000_000));
        assert_eq!(count("40.1M"), Some(40_100_000));
        assert_eq!(count("12K subscribers"), Some(12_000));
        assert_eq!(count("1,234"), Some(1234));
        assert_eq!(lone_count("Dec 28, 2025"), None);
        assert_eq!(lone_count("966 plays"), Some(966));
    }

    #[test]
    fn years_and_song_counts() {
        assert!(is_year("2020"));
        assert!(is_year("2020年"));
        assert!(!is_year("20201"));
        let sub = serde_json::json!({"runs": [{"text": "39 songs"}, {"text": " • "}, {"text": "2 hours"}]});
        assert_eq!(song_count(&sub), Some(39));
        let sub = serde_json::json!({"runs": [{"text": "1,046 songs"}]});
        assert_eq!(song_count(&sub), Some(1046));
    }

    #[test]
    fn home_page_parses_shelves_and_chips() {
        let v = serde_json::json!({
            "contents": {"singleColumnBrowseResultsRenderer": {"tabs": [{"tabRenderer": {"content": {"sectionListRenderer": {
                "header": {"chipCloudRenderer": {"chips": [
                    {"chipCloudChipRenderer": {"text": {"runs": [{"text": "Feel good"}]}, "navigationEndpoint": {"browseEndpoint": {"params": "abc"}}, "isSelected": false}}
                ]}},
                "contents": [
                    {"musicCarouselShelfRenderer": {
                        "header": {"musicCarouselShelfBasicHeaderRenderer": {"title": {"runs": [{"text": "Listen again"}]}}},
                        "contents": [{"musicTwoRowItemRenderer": {
                            "title": {"runs": [{"text": "Album X"}]},
                            "subtitle": {"runs": [{"text": "Song • Artist"}]},
                            "thumbnailRenderer": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": [{"url": "https://example.com/a.jpg", "width": 544, "height": 544}]}}},
                            "navigationEndpoint": {"browseEndpoint": {"browseId": "MPREb_123", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_ALBUM"}}}}
                        }}]
                    }}
                ],
                "continuations": [{"nextContinuationData": {"continuation": "TOKEN"}}]
            }}}}]}}
        });
        let page = parse_home(&v, false);
        assert_eq!(page.chips.len(), 1);
        assert_eq!(page.chips[0].title, "Feel good");
        assert_eq!(page.continuation.as_deref(), Some("TOKEN"));
        assert_eq!(page.shelves.len(), 1);
        match &page.shelves[0].kind {
            ShelfKind::Cards { cards } => {
                assert_eq!(cards.len(), 1);
                assert_eq!(cards[0].title, "Album X");
                assert!(matches!(&cards[0].target, Target::Album(id) if id == "MPREb_123"));
            }
            _ => panic!("expected cards"),
        }
    }

    #[test]
    fn search_rows_become_tracks_or_cards() {
        let row = serde_json::json!({
            "musicResponsiveListItemRenderer": {
                "flexColumns": [
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Song A", "navigationEndpoint": {"watchEndpoint": {"videoId": "abc"}}}]}}},
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Artist"}, {"text": " • "}, {"text": "Album"}, {"text": " • "}, {"text": "3:45"}]}}}
                ],
                "thumbnail": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": []}}}
            }
        });
        let v = serde_json::json!({"contents": {"tabbedSearchResultsRenderer": {"tabs": [{"tabRenderer": {"content": {"sectionListRenderer": {"contents": [{"musicShelfRenderer": {"contents": [row]}}]}}}}]}}});
        let page = parse_search(&v, SearchFilter::Songs);
        assert_eq!(page.tracks.len(), 1);
        assert_eq!(page.tracks[0].id, "abc");
        assert_eq!(page.tracks[0].duration, Some(225));
        let cards = parse_search(&v, SearchFilter::Albums);
        assert!(cards.tracks.is_empty());
    }

    fn track_row(id: &str, title: &str) -> Value {
        serde_json::json!({
            "musicResponsiveListItemRenderer": {
                "playlistItemData": {"videoId": id},
                "flexColumns": [
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": title}]}}},
                    {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Artist"}, {"text": " • "}, {"text": "3:45"}]}}}
                ],
                "thumbnail": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": [{"url": "https://img/1", "width": 60, "height": 60}]}}}
            }
        })
    }

    #[test]
    fn history_lists_each_song_once() {
        let v = serde_json::json!({"contents": {"singleColumnBrowseResultsRenderer": {"tabs": [{"tabRenderer": {"content": {"sectionListRenderer": {"contents": [
            {"musicShelfRenderer": {"contents": [track_row("a", "One"), track_row("b", "Two")]}},
            {"musicShelfRenderer": {"contents": [track_row("b", "Two again"), track_row("c", "Three")]}}
        ]}}}}]}}});
        let tracks = parse_history(&v);
        let ids: Vec<&str> = tracks.iter().map(|t| t.id.as_str()).collect();
        assert_eq!(ids, ["a", "b", "c"]);
    }

    #[test]
    fn library_songs_read_shuffle_row_then_songs() {
        let v = serde_json::json!({"contents": {"singleColumnBrowseResultsRenderer": {"tabs": [{"tabRenderer": {"content": {"sectionListRenderer": {"contents": [
            {"musicShelfRenderer": {"contents": [
                track_row("lib1", "Liked one"),
                {"continuationItemRenderer": {"continuationEndpoint": {"continuationCommand": {"token": "NEXT"}}}}
            ]}}
        ]}}}}]}}});
        let (c, token) = parse_library_songs(&v);
        assert_eq!(c.id, LIBRARY_SONGS);
        assert_eq!(c.tracks.len(), 1);
        assert_eq!(c.tracks[0].id, "lib1");
        assert_eq!(token.as_deref(), Some("NEXT"));
    }

    #[test]
    fn saved_page_lists_cards_and_token() {
        let card = serde_json::json!({
            "musicTwoRowItemRenderer": {
                "title": {"runs": [{"text": "My playlist"}]},
                "subtitle": {"runs": [{"text": "Playlist"}]},
                "thumbnailRenderer": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": []}}},
                "navigationEndpoint": {"browseEndpoint": {"browseId": "VLPL1", "browseEndpointContextSupportedConfigs": {"browseEndpointContextMusicConfig": {"pageType": "MUSIC_PAGE_TYPE_PLAYLIST"}}}}
            }
        });
        let v = serde_json::json!({"continuationContents": {"sectionListContinuation": {"contents": [
            {"gridRenderer": {"items": [card], "continuations": [{"nextContinuationData": {"continuation": "MORE"}}]}}
        ]}}});
        let (cards, token) = parse_saved_page(&v);
        assert_eq!(cards.len(), 1);
        assert_eq!(cards[0].title, "My playlist");
        assert!(matches!(&cards[0].target, Target::Playlist(id) if id == "PL1"));
        assert_eq!(token.as_deref(), Some("MORE"));
    }

    #[test]
    fn account_menu_reads_name_and_photo() {
        let v = serde_json::json!({"header": {"activeAccountHeaderRenderer": {
            "accountName": {"runs": [{"text": "Test Name"}]},
            "accountPhoto": {"thumbnails": [{"url": "https://small"}, {"url": "https://big"}]}
        }}});
        let a = parse_account_menu(&v).expect("account");
        assert_eq!(a.name.as_deref(), Some("Test Name"));
        assert_eq!(a.photo.as_deref(), Some("https://big"));
    }

    #[test]
    fn song_rating_reads_legacy_overlay_and_entity() {
        let legacy = serde_json::json!({"playerOverlays": {"playerOverlayRenderer": {"actions": [
            {"likeButtonRenderer": {"target": {"videoId": "vid"}, "likeStatus": "LIKE"}}
        ]}}});
        assert_eq!(parse_song_rating(&legacy, "vid"), Some(Rating::Like));
        assert_eq!(parse_song_rating(&legacy, "other"), None);

        let current = serde_json::json!({
            "currentVideoEndpoint": {"watchEndpoint": {"videoId": "vid"}},
            "playerOverlays": {"playerOverlayRenderer": {"videoActionBar": {"videoActionBarViewModel": {"buttons": [
                {"buttonViewModel": {"segmentedLikeDislikeButtonViewModel": {"likeButtonViewModel": {"likeButtonViewModel": {
                    "likeStatusEntity": {"key": "k1", "likeStatus": "INDIFFERENT"}
                }}}}}
            ]}}}},
            "frameworkUpdates": {"entityBatchUpdate": {"mutations": [
                {"payload": {"likeStatusEntity": {"key": "k1", "likeStatus": "DISLIKE"}}}
            ]}}
        });
        assert_eq!(parse_song_rating(&current, "vid"), Some(Rating::Dislike));
    }

    #[test]
    fn monthly_audience_counts_parse() {
        assert_eq!(count("269M monthly audience"), Some(269_000_000));
        assert_eq!(count("1.2K monthly audience"), Some(1_200));
        assert_eq!(count("12,345"), Some(12_345));
        assert_eq!(count("1.5B"), Some(1_500_000_000));
    }

    #[test]
    fn artist_monthly_audience_missing_is_none() {
        let base = |header: Value| {
            serde_json::json!({
                "header": header,
                "contents": {"singleColumnBrowseResultsRenderer": {"tabs": [{"tabRenderer": {"content": {"sectionListRenderer": {"contents": []}}}}]}}
            })
        };
        let page = parse_artist(
            &base(serde_json::json!({"musicImmersiveHeaderRenderer": {"title": {"runs": [{"text": "Artist"}]}}})),
            "UC1",
        )
        .expect("artist");
        assert_eq!(page.monthly_audience, None);

        let page = parse_artist(
            &base(serde_json::json!({"musicImmersiveHeaderRenderer": {
                "title": {"runs": [{"text": "Artist"}]},
                "monthlyListenerCount": {"runs": [{"text": "269M monthly audience"}]}
            }})),
            "UC1",
        )
        .expect("artist");
        assert_eq!(page.monthly_audience, Some(269_000_000));
    }
}
