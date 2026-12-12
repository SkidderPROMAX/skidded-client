//! Where everything lives. One root (resolved by the `directories` crate), one folder per instance.

use crate::error::{Error, Result};
use directories::ProjectDirs;
use std::path::{Path, PathBuf};

#[derive(Debug, Clone)]
pub struct Dirs {
    root: PathBuf,
}

impl Dirs {
    /// The launcher data folder of the current user (`%APPDATA%\SkidderPROMAX\Skidded Launcher\data` on Windows).
    pub fn discover() -> Result<Self> {
        let pd =
            ProjectDirs::from("io.github", "SkidderPROMAX", "Skidded Launcher").ok_or_else(|| Error::msg("cannot resolve a data directory for this user"))?;
        Ok(Dirs { root: pd.data_dir().to_path_buf() })
    }
    pub fn at(root: impl Into<PathBuf>) -> Self {
        Dirs { root: root.into() }
    }
    pub fn root(&self) -> &Path {
        &self.root
    }
    pub fn accounts_file(&self) -> PathBuf {
        self.root.join("accounts.json")
    }
    pub fn settings_file(&self) -> PathBuf {
        self.root.join("settings.json")
    }
    /// Optional override of the embedded `compat/mods.json`.
    pub fn mods_override(&self) -> PathBuf {
        self.root.join("mods.json")
    }
    pub fn logs(&self) -> PathBuf {
        self.root.join("logs")
    }
    /// Cached JREs, one folder per Java major.
    pub fn runtime(&self) -> PathBuf {
        self.root.join("runtime")
    }
    /// Drop-in folder for client jars: `client-jars/<minecraft version>/*.jar`.
    pub fn client_jars(&self) -> PathBuf {
        self.root.join("client-jars")
    }
    pub fn instance(&self, version: &str) -> Instance {
        Instance { root: self.root.join("instances").join(version) }
    }
}

#[derive(Debug, Clone)]
pub struct Instance {
    root: PathBuf,
}

impl Instance {
    pub fn root(&self) -> &Path {
        &self.root
    }
    pub fn marker(&self) -> PathBuf {
        self.root.join("instance.json")
    }
    /// Working directory of the game (saves, options, mods).
    pub fn game(&self) -> PathBuf {
        self.root.join("game")
    }
    pub fn mods(&self) -> PathBuf {
        self.game().join("mods")
    }
    pub fn libraries(&self) -> PathBuf {
        self.root.join("libraries")
    }
    pub fn assets(&self) -> PathBuf {
        self.root.join("assets")
    }
    pub fn natives(&self) -> PathBuf {
        self.root.join("natives")
    }
    pub fn version_dir(&self, id: &str) -> PathBuf {
        self.root.join("versions").join(id)
    }
    pub fn version_json(&self, id: &str) -> PathBuf {
        self.version_dir(id).join(format!("{id}.json"))
    }
    pub fn version_jar(&self, id: &str) -> PathBuf {
        self.version_dir(id).join(format!("{id}.jar"))
    }
    pub fn logs(&self) -> PathBuf {
        self.root.join("logs")
    }
    pub fn game_log(&self) -> PathBuf {
        self.logs().join("game.log")
    }
}

/// Atomic text write: temp file in the same folder, then rename. A crash never leaves a half-written JSON file.
pub fn write_atomic(path: &Path, bytes: &[u8]) -> Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| Error::io(parent, e))?;
    }
    let mut tmp = path.as_os_str().to_owned();
    tmp.push(".tmp");
    let tmp = PathBuf::from(tmp);
    std::fs::write(&tmp, bytes).map_err(|e| Error::io(&tmp, e))?;
    std::fs::rename(&tmp, path).map_err(|e| {
        let _ = std::fs::remove_file(&tmp);
        Error::io(path, e)
    })
}
