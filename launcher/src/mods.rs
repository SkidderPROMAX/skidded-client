//! The single source of truth for the mods the launcher installs next to the client: `compat/mods.json`.
//!
//! The file is embedded at build time and can be overridden at run time by `mods.json` in the launcher data folder.
//! Gradle reads the same file to pin and hash the jars it uses (see `docs/compat-matrix.md`).

use crate::error::{Error, Result};
use crate::net::{Expect, Job};
use crate::paths::{Dirs, Instance};
use serde::Deserialize;
use std::collections::BTreeMap;

const EMBEDDED: &str = include_str!("../../compat/mods.json");

#[derive(Debug, Clone, Deserialize)]
pub struct ModEntry {
    pub id: String,
    /// `required` (always installed), `optimization` (installed when the setting is on) or `client` (the Skidded Client jar itself,
    /// downloaded only when no local jar is found).
    pub role: String,
    pub file: String,
    pub url: String,
    pub sha512: String,
    pub size: u64,
    pub license: String,
}

#[derive(Debug, Deserialize)]
pub struct ModsFile {
    pub schema: u32,
    pub versions: BTreeMap<String, Vec<ModEntry>>,
}

pub fn parse(text: &str) -> Result<ModsFile> {
    let f: ModsFile = serde_json::from_str(text).map_err(|e| Error::json("mods.json", e))?;
    if f.schema != 1 {
        return Err(Error::msg(format!("mods.json: unsupported schema {}", f.schema)));
    }
    for (v, mods) in &f.versions {
        let mut files = std::collections::HashSet::new();
        for m in mods {
            let safe = !m.file.starts_with('.') && !m.file.contains(['/', '\\', ':']) && m.file.ends_with(".jar") && m.url.starts_with("https://");
            let hash = m.sha512.len() == 128 && m.sha512.bytes().all(|b| b.is_ascii_hexdigit());
            let role = match m.role.as_str() {
                "required" | "optimization" => true,
                // install() writes the client jar under this exact name and never treats it as a stale mod.
                "client" => m.file == format!("skidded-client-{v}.jar"),
                _ => false,
            };
            if !safe || !hash || !role || !files.insert(m.file.as_str()) {
                return Err(Error::msg(format!("mods.json: invalid entry {} for {v}", m.id)));
            }
        }
    }
    Ok(f)
}

/// The data-folder override if present, else the embedded copy.
pub fn load(dirs: &Dirs) -> Result<ModsFile> {
    match std::fs::read_to_string(dirs.mods_override()) {
        Ok(text) => parse(&text),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => parse(EMBEDDED),
        Err(e) => Err(Error::io(dirs.mods_override(), e)),
    }
}

/// Mods to install for `version`. `required` entries are always present; `optimization` ones only when `optimization` is true.
pub fn for_version(file: &ModsFile, version: &str, optimization: bool) -> Vec<ModEntry> {
    file.versions
        .get(version)
        .map(|v| v.iter().filter(|m| m.role == "required" || (m.role == "optimization" && optimization)).cloned().collect())
        .unwrap_or_default()
}

/// The published client jar of `version`, used when neither `client-jars/` nor a checkout build holds one.
pub fn client_entry(file: &ModsFile, version: &str) -> Option<ModEntry> {
    file.versions.get(version)?.iter().find(|m| m.role == "client").cloned()
}

pub fn job(inst: &Instance, m: &ModEntry) -> Job {
    Job { url: m.url.clone(), dest: inst.mods().join(&m.file), expect: Expect::sha512(&m.sha512, Some(m.size)), label: m.file.clone() }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn embedded_file_is_valid_and_covers_the_matrix() {
        let f = parse(EMBEDDED).expect("compat/mods.json must parse");
        for t in crate::matrix::MATRIX {
            assert!(f.versions.contains_key(t.id), "mods.json has no entry for {}", t.id);
        }
        assert!(for_version(&f, "1.8.9", true).is_empty(), "no Fabric API and no optimization mod exist for 1.8.9");
        for t in crate::matrix::MATRIX {
            let c = client_entry(&f, t.id).unwrap_or_else(|| panic!("mods.json has no client jar for {}", t.id));
            assert_eq!(c.file, format!("skidded-client-{}.jar", t.id));
            assert!(for_version(&f, t.id, true).iter().all(|m| m.role != "client"), "the client jar is not a mod to install with the others");
        }
    }

    #[test]
    fn rejects_path_traversal_and_bad_hashes() {
        let bad = r#"{"schema":1,"versions":{"1.8.9":[{"id":"x","role":"required","file":"../x.jar","url":"https://a/b.jar","sha512":"","size":1,"license":"MIT"}]}}"#;
        assert!(parse(bad).is_err());
    }

    #[test]
    fn rejects_bad_roles_names_hashes_and_duplicates() {
        let h = "a".repeat(128);
        let entry = |role: &str, file: &str, sha: &str| {
            format!(r#"{{"id":"x","role":"{role}","file":"{file}","url":"https://a/b.jar","sha512":"{sha}","size":1,"license":"MIT"}}"#)
        };
        let doc = |entries: &[String]| format!(r#"{{"schema":1,"versions":{{"1.8.9":[{}]}}}}"#, entries.join(","));
        assert!(parse(&doc(&[entry("required", "a.jar", &h), entry("client", "skidded-client-1.8.9.jar", &h)])).is_ok());
        assert!(parse(&doc(&[entry("extra", "a.jar", &h)])).is_err(), "unknown role");
        assert!(parse(&doc(&[entry("required", ".a.jar", &h)])).is_err(), "hidden file");
        assert!(parse(&doc(&[entry("required", "C:a.jar", &h)])).is_err(), "drive prefix");
        assert!(parse(&doc(&[entry("required", "a.jar", &"g".repeat(128))])).is_err(), "not hex");
        assert!(parse(&doc(&[entry("required", "a.jar", &h), entry("optimization", "a.jar", &h)])).is_err(), "duplicate file");
        assert!(parse(&doc(&[entry("client", "skidded-client-1.20.4.jar", &h)])).is_err(), "client jar of another version");
    }
}
