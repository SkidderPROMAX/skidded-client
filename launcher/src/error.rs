//! The single error type of the engine. Every variant renders as a message a user can act on.

use std::path::Path;

pub type Result<T> = std::result::Result<T, Error>;

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("HTTP {status} for {url}")]
    Http { status: u16, url: String },
    #[error("network error for {url}: {source}")]
    Net {
        url: String,
        #[source]
        source: reqwest::Error,
    },
    #[error("I/O error on {path}: {source}")]
    Io {
        path: String,
        #[source]
        source: std::io::Error,
    },
    #[error("checksum mismatch for {file}: expected {expected}, got {actual}")]
    Checksum { file: String, expected: String, actual: String },
    #[error("invalid JSON in {what}: {source}")]
    Json {
        what: String,
        #[source]
        source: serde_json::Error,
    },
    #[error("archive error in {what}: {message}")]
    Archive { what: String, message: String },
    #[error("cancelled")]
    Cancelled,
    #[error("{0}")]
    Msg(String),
}

impl Error {
    pub fn io(path: impl AsRef<Path>, source: std::io::Error) -> Self {
        Error::Io { path: path.as_ref().display().to_string(), source }
    }
    pub fn json(what: impl Into<String>, source: serde_json::Error) -> Self {
        Error::Json { what: what.into(), source }
    }
    pub fn msg(text: impl Into<String>) -> Self {
        Error::Msg(text.into())
    }
    /// True when a retry has a chance to succeed (timeouts, 5xx, 408, 429, dropped connections).
    pub fn transient(&self) -> bool {
        match self {
            Error::Net { .. } => true,
            Error::Http { status, .. } => *status >= 500 || *status == 408 || *status == 429,
            Error::Checksum { .. } => true,
            _ => false,
        }
    }
}
