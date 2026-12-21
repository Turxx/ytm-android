//! Data types shared with the Android app over UniFFI.
//!
//! The shapes follow `ytm-rs/src/model.rs` and the page types in
//! `ytm-rs/src/backend.rs`, with only the fields the app needs so far.

/// Basic build information about the core, returned to the Android app.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CoreInfo {
    pub name: String,
    pub version: String,
    pub target: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Thumb {
    pub url: String,
    pub width: u32,
    pub height: u32,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Link {
    pub name: String,
    /// Browse id (artist channel / album) when the name is clickable.
    pub id: Option<String>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Track {
    pub id: String,
    pub title: String,
    pub artists: Vec<Link>,
    pub album: Option<Link>,
    /// Seconds; unknown for some home-feed items.
    pub duration: Option<u32>,
    pub thumbs: Vec<Thumb>,
    pub track_nr: Option<u32>,
    /// Play count, as YouTube Music shows it on artist pages and in search.
    pub plays: Option<u64>,
    /// An official music video (not the song).
    pub music_video: bool,
    /// A video to show, not a song.
    pub video: bool,
    /// Marked explicit (the "E" badge).
    pub explicit: bool,
}

impl Default for Track {
    fn default() -> Self {
        Self {
            id: String::new(),
            title: String::new(),
            artists: Vec::new(),
            album: None,
            duration: None,
            thumbs: Vec::new(),
            track_nr: None,
            plays: None,
            music_video: false,
            video: false,
            explicit: false,
        }
    }
}

/// What a card or shelf item opens.
#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum Target {
    Song(Track),
    Album(String),
    Playlist(String),
    Artist(String),
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Card {
    pub title: String,
    pub subtitle: String,
    pub thumbs: Vec<Thumb>,
    pub target: Target,
    /// Artists are shown as circles.
    pub round: bool,
    /// Artists named in the subtitle.
    pub links: Vec<Link>,
    /// A song card's album, from its menu.
    pub album: Option<String>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum ShelfKind {
    /// Square/round cards in one horizontal row.
    Cards { cards: Vec<Card> },
    /// Song rows.
    Songs {
        tracks: Vec<Track>,
        rows: u32,
        episodes: bool,
    },
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Shelf {
    pub title: String,
    pub strapline: Option<String>,
    pub strap_thumb: Option<String>,
    /// The speed dial shelf ("Listen again"): drawn as a grid of cards.
    pub speed_dial: bool,
    pub kind: ShelfKind,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Chip {
    pub title: String,
    /// Browse params selecting this mood; `None` clears the filter.
    pub params: Option<String>,
    pub selected: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct HomePage {
    pub chips: Vec<Chip>,
    pub shelves: Vec<Shelf>,
    pub continuation: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SearchFilter {
    Songs,
    Albums,
    Artists,
    Playlists,
    /// Playlists made by YouTube Music's listeners.
    Community,
    Videos,
    Podcasts,
    Episodes,
}

impl SearchFilter {
    pub fn params(self) -> &'static str {
        match self {
            SearchFilter::Songs => "EgWKAQIIAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
            SearchFilter::Albums => "EgWKAQIYAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
            SearchFilter::Artists => "EgWKAQIgAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
            SearchFilter::Playlists => "EgeKAQQoADgBahIQAxAEEAkQDhAKEAUQERAQEBU%3D",
            SearchFilter::Community => "EgeKAQQoAEABahIQAxAEEAkQDhAKEAUQERAQEBU%3D",
            SearchFilter::Videos => "EgWKAQIQAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
            SearchFilter::Podcasts => "EgWKAQJQAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
            SearchFilter::Episodes => "EgWKAQJIAWoQEAMQBBAJEAoQBRAREBAQFQ%3D%3D",
        }
    }

    pub fn returns_tracks(self) -> bool {
        matches!(
            self,
            SearchFilter::Songs | SearchFilter::Videos | SearchFilter::Episodes
        )
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct SearchPage {
    pub tracks: Vec<Track>,
    pub cards: Vec<Card>,
    pub continuation: Option<String>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum Spelling {
    /// The results are for these words instead.
    ShowingFor(String),
    /// The results are for the words typed; these may have been meant.
    DidYouMean(String),
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct SearchLead {
    pub top: Option<Card>,
    pub spelling: Option<Spelling>,
    pub artists: Vec<Card>,
    pub albums: Vec<Card>,
    pub playlists: Vec<Card>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Suggestion {
    pub text: String,
    /// Token that removes a past search (signed in only).
    pub forget: Option<String>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Suggestions {
    pub terms: Vec<Suggestion>,
    pub hits: Vec<Card>,
}

/// An album or playlist page.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Collection {
    pub id: String,
    pub is_album: bool,
    /// Album's playlist ID for saving it to the library (later milestone).
    pub save_id: Option<String>,
    /// The list's own mix.
    pub mix: Option<String>,
    pub title: String,
    pub subtitle: String,
    /// Album artists / playlist owner named in the subtitle.
    pub artists: Vec<Link>,
    pub description: Option<String>,
    pub thumbs: Vec<Thumb>,
    pub tracks: Vec<Track>,
    /// How many songs the playlist header counts.
    pub count: Option<u64>,
    /// The account's own playlist (always false signed out).
    pub owned: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ReleaseShelf {
    pub title: String,
    pub cards: Vec<Card>,
    /// Where "Show more" loads the rest of the shelf from.
    pub browse_id: Option<String>,
    pub params: Option<String>,
    pub continuation: Option<String>,
    pub single: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ArtistPage {
    pub id: String,
    pub name: String,
    pub banner: Vec<Thumb>,
    pub subscribers: Option<u64>,
    /// How many people listened in the last month.
    pub monthly_audience: Option<u64>,
    pub description: Option<String>,
    pub top: Vec<Track>,
    /// "Top songs" playlist behind the shelf's Show all button.
    pub top_playlist: Option<String>,
    pub releases: Vec<ReleaseShelf>,
    pub videos: Vec<Card>,
    pub playlists: Vec<Card>,
    pub similar: Vec<Card>,
    pub mix: Option<String>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ReleasePage {
    pub cards: Vec<Card>,
    pub continuation: Option<String>,
}

/// The signed-in account's name and photo (unknown when YouTube omits them).
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Account {
    pub name: Option<String>,
    pub photo: Option<String>,
}

/// The account's rating of a song.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum Rating {
    Like,
    Dislike,
    Indifferent,
}

/// A resolved audio stream for one song.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct StreamInfo {
    /// A googlevideo file URL, or an HLS playlist URL when `hls` is true.
    pub url: String,
    /// The User-Agent the request must send.
    pub user_agent: String,
    pub duration_ms: u64,
    /// File size in bytes; 0 for HLS.
    pub size: u64,
    /// Opus in WebM; otherwise AAC in MP4 (or HLS AAC).
    pub opus: bool,
    pub itag: u32,
    /// Format bitrate in bps, when known.
    pub bitrate: Option<u64>,
    /// dB above YouTube's -14 LUFS loudness target.
    pub loudness_db: Option<f32>,
    /// True when `url` is an HLS audio playlist.
    pub hls: bool,
}

/// The HLS manifest for a song's video (video and audio), used where the
/// visionOS file URLs are cut off at 1 MiB.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct VideoHls {
    /// The HLS master playlist URL.
    pub url: String,
    /// The User-Agent the requests must send.
    pub user_agent: String,
    pub duration_ms: u64,
}

/// A resolved video stream for one song.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct VideoStream {
    /// A googlevideo video URL (MP4).
    pub url: String,
    /// Separate audio URL when the video has no sound; play both together.
    pub audio_url: Option<String>,
    /// The User-Agent the requests must send.
    pub user_agent: String,
    pub duration_ms: u64,
    pub itag: u32,
    /// Video height in pixels (360, 720 and so on).
    pub height: u32,
}
