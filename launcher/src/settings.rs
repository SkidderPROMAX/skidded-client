//! Launcher settings (JSON via serde, in the launcher data folder).

use crate::error::{Error, Result};
use crate::paths::{write_atomic, Dirs};
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(default)]
pub struct Settings {
    pub version: String,
    pub ram_gb: u32,
    /// Install the optimization mods listed in `compat/mods.json` for the selected version.
    pub optimization_mods: bool,
    /// Parallel downloads.
    pub concurrency: usize,
}

impl Default for Settings {
    fn default() -> Self {
        Settings { version: crate::matrix::MATRIX[0].id.to_string(), ram_gb: 4, optimization_mods: true, concurrency: 8 }
    }
}

impl Settings {
    /// Missing or unreadable file gives the defaults: settings are never a reason to refuse to start.
    pub fn load(dirs: &Dirs) -> Settings {
        let mut s: Settings = std::fs::read_to_string(dirs.settings_file()).ok().and_then(|t| serde_json::from_str(&t).ok()).unwrap_or_default();
        s.ram_gb = s.ram_gb.clamp(1, 64);
        s.concurrency = s.concurrency.clamp(1, 32);
        if crate::matrix::find(&s.version).is_none() {
            s.version = Settings::default().version;
        }
        s
    }
    pub fn save(&self, dirs: &Dirs) -> Result<()> {
        let json = serde_json::to_vec_pretty(self).map_err(|e| Error::json("settings", e))?;
        write_atomic(&dirs.settings_file(), &json)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn garbage_and_unknown_versions_fall_back_to_defaults() {
        let tmp = tempfile::tempdir().unwrap();
        let dirs = Dirs::at(tmp.path());
        assert_eq!(Settings::load(&dirs), Settings::default());
        std::fs::write(dirs.settings_file(), r#"{"version":"1.12.2","ram_gb":999}"#).unwrap();
        let s = Settings::load(&dirs);
        assert_eq!(s.version, "26.2");
        assert_eq!(s.ram_gb, 64);
        let t = Settings { version: "1.8.9".into(), ..Settings::default() };
        t.save(&dirs).unwrap();
        assert_eq!(Settings::load(&dirs).version, "1.8.9");
    }
}
