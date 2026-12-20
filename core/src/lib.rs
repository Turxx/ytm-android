//! ytm-core: shared Rust core for ytm-android, a mobile port of ytm-rs.
//!
//! Milestone 2 adds the anonymous YouTube Music API (Home, search, album,
//! playlist and artist pages). Milestone 3 adds stream resolution for playback.
//! Sign-in, downloads and the rest come later.

uniffi::setup_scaffolding!();

mod api;
mod pages;
mod parse;
mod player;
mod types;

pub use pages::YtmClient;
pub use types::*;

const CORE_NAME: &str = "ytm-rs core";

/// An error from the core, shown in the app as a plain message.
#[derive(Debug, thiserror::Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum CoreError {
    #[error("{0}")]
    Failed(String),
}

impl From<anyhow::Error> for CoreError {
    fn from(e: anyhow::Error) -> Self {
        Self::Failed(format!("{e:#}"))
    }
}

/// Returns the core name, crate version and the Rust target it was built for.
#[uniffi::export]
pub fn core_info() -> CoreInfo {
    CoreInfo {
        name: CORE_NAME.to_owned(),
        version: env!("CARGO_PKG_VERSION").to_owned(),
        target: format!("{}-{}", std::env::consts::ARCH, std::env::consts::OS),
    }
}

/// Returns a short one-line version string.
#[uniffi::export]
pub fn core_version() -> String {
    format!("{} {}", CORE_NAME, env!("CARGO_PKG_VERSION"))
}

/// Prints a core message to logcat (stdout is captured by Android).
pub(crate) fn log(message: &str) {
    println!("ytm-core: {message}");
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn core_info_has_expected_fields() {
        let info = core_info();
        assert_eq!(info.name, "ytm-rs core");
        assert_eq!(info.version, env!("CARGO_PKG_VERSION"));
        assert!(!info.target.is_empty());
    }

    #[test]
    fn core_version_contains_name_and_version() {
        let version = core_version();
        assert!(version.starts_with("ytm-rs core "));
        assert!(version.contains(env!("CARGO_PKG_VERSION")));
    }
}
