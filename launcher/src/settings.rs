//! Launcher settings (JSON via serde, in the launcher data folder).

use crate::error::{Error, Result};
use crate::paths::{read_json_or_set_aside, write_atomic, Dirs};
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

/// Memory range offered for the game heap, in GB. The window's slider uses the same bounds.
pub const RAM_MIN_GB: u32 = 1;
pub const RAM_MAX_GB: u32 = 32;

impl Settings {
    /// A missing file gives the defaults; a corrupt one is set aside first. Settings are never a reason to refuse to start.
    pub fn load(dirs: &Dirs) -> Settings {
        let mut s: Settings = read_json_or_set_aside(&dirs.settings_file());
        s.ram_gb = s.ram_gb.clamp(RAM_MIN_GB, RAM_MAX_GB);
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
        assert_eq!(s.ram_gb, RAM_MAX_GB);
        let t = Settings { version: "1.8.9".into(), ..Settings::default() };
        t.save(&dirs).unwrap();
        assert_eq!(Settings::load(&dirs).version, "1.8.9");
    }

    #[test]
    fn a_corrupt_file_is_kept_aside_not_overwritten() {
        let tmp = tempfile::tempdir().unwrap();
        let dirs = Dirs::at(tmp.path());
        std::fs::create_dir_all(dirs.settings_file().parent().unwrap()).unwrap();
        std::fs::write(dirs.settings_file(), "{\"version\": \"1.8.9\",").unwrap();
        assert_eq!(Settings::load(&dirs), Settings::default());
        Settings::default().save(&dirs).unwrap();
        let aside = dirs.settings_file().with_extension("json.corrupt");
        assert_eq!(std::fs::read_to_string(aside).unwrap(), "{\"version\": \"1.8.9\",");
    }

    #[test]
    fn a_bom_is_accepted_and_an_unreadable_file_is_kept_aside() {
        let tmp = tempfile::tempdir().unwrap();
        let dirs = Dirs::at(tmp.path());
        std::fs::write(dirs.settings_file(), "\u{feff}{\"version\": \"1.8.9\"}").unwrap();
        assert_eq!(Settings::load(&dirs).version, "1.8.9");
        std::fs::write(dirs.settings_file(), b"{\"version\": \"\xff\"}").unwrap(); // not UTF-8: a read error, not a parse error
        assert_eq!(Settings::load(&dirs), Settings::default());
        Settings::default().save(&dirs).unwrap();
        assert_eq!(std::fs::read(dirs.settings_file().with_extension("json.corrupt")).unwrap(), b"{\"version\": \"\xff\"}");
    }
}
