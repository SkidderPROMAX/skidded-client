//! Messages from the async engine to the window. The engine owns no UI type: `Reporter` carries a wake-up callback
//! (the window passes `ctx.request_repaint`).

use std::path::PathBuf;
use std::sync::Arc;
use tokio::sync::mpsc;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum InstanceState {
    /// Nothing on disk for this version.
    Absent,
    /// Something is on disk but the instance cannot launch (interrupted install, missing file, missing client jar).
    Partial,
    /// Every file is present and verified by size: Play is allowed.
    Ready,
    /// Ready, but `mods.json` lists other jars (a new release): Update installs them before Play.
    Outdated,
}

impl InstanceState {
    pub fn label(self) -> &'static str {
        match self {
            InstanceState::Absent => "Not installed",
            InstanceState::Partial => "Incomplete",
            InstanceState::Ready => "Installed",
            InstanceState::Outdated => "Update available",
        }
    }
}

#[derive(Debug)]
pub enum Event {
    Phase {
        version: String,
        text: String,
    },
    FileStart {
        id: u64,
        label: String,
        total: Option<u64>,
    },
    /// Cumulative bytes received for a file.
    FileBytes {
        id: u64,
        bytes: u64,
    },
    FileDone {
        id: u64,
    },
    Overall {
        done: u64,
        total: u64,
        files_done: u32,
        files_total: u32,
    },
    State {
        version: String,
        state: InstanceState,
    },
    /// An install job ended. `Err` carries the readable message (the dialog shows it).
    Finished {
        version: String,
        result: Result<(), String>,
    },
    Launched {
        version: String,
        pid: u32,
        log: PathBuf,
    },
    /// A game started by this launcher ended. `code` is `None` when it was killed without an exit code.
    Exited {
        version: String,
        code: Option<i32>,
        log: PathBuf,
    },
    Failed {
        title: String,
        detail: String,
    },
}

#[derive(Clone)]
pub struct Reporter {
    tx: mpsc::UnboundedSender<Event>,
    wake: Arc<dyn Fn() + Send + Sync>,
}

impl Reporter {
    pub fn new(tx: mpsc::UnboundedSender<Event>, wake: Arc<dyn Fn() + Send + Sync>) -> Self {
        Reporter { tx, wake }
    }
    /// A reporter that drops everything (tests, command-line helpers).
    pub fn silent() -> (Self, mpsc::UnboundedReceiver<Event>) {
        let (tx, rx) = mpsc::unbounded_channel();
        (Reporter { tx, wake: Arc::new(|| {}) }, rx)
    }
    pub fn send(&self, event: Event) {
        // The receiver only disappears when the window closes; nothing useful can be done then.
        let _ = self.tx.send(event);
        (self.wake)();
    }
    pub fn phase(&self, version: &str, text: impl Into<String>) {
        let text = text.into();
        tracing::info!("{text}");
        self.send(Event::Phase { version: version.to_string(), text });
    }
}
