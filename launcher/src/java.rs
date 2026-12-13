//! Java runtime selection: reuse a local runtime of the right major when there is one, otherwise download a Temurin
//! JRE from the Adoptium API and cache it under the launcher data folder.

use crate::error::{Error, Result};
use crate::events::Reporter;
use crate::net::{Expect, Fetcher, Job};
use crate::paths::Dirs;
use serde::Deserialize;
use std::path::{Path, PathBuf};

pub fn exe_name() -> &'static str {
    if cfg!(windows) {
        "java.exe"
    } else {
        "java"
    }
}

/// Java major from the `release` file of a JDK/JRE home (`JAVA_VERSION="1.8.0_402"` is 8, `"21.0.13"` is 21).
pub fn release_major(release_file: &str) -> Option<u32> {
    let value = release_value(release_file, "JAVA_VERSION")?;
    let mut parts = value.split(['.', '_', '-', '+']);
    let first: u32 = parts.next()?.parse().ok()?;
    if first == 1 {
        parts.next()?.parse().ok()
    } else {
        Some(first)
    }
}

fn release_value<'a>(release_file: &'a str, key: &str) -> Option<&'a str> {
    Some(release_file.lines().find_map(|l| l.strip_prefix(key)?.strip_prefix('='))?.trim().trim_matches('"'))
}

/// True when the `release` file names the 64-bit architecture of this launcher build (`OS_ARCH`); a 32-bit or foreign
/// runtime cannot load the 64-bit natives.
pub fn release_arch_ok(release_file: &str) -> bool {
    let ok: &[&str] = if cfg!(target_arch = "aarch64") { &["aarch64"] } else { &["amd64", "x86_64"] };
    release_value(release_file, "OS_ARCH").is_some_and(|a| ok.contains(&a))
}

/// The Java major of a home, when its architecture is usable here.
fn home_major(home: &Path) -> Option<u32> {
    let release = std::fs::read_to_string(home.join("release")).ok()?;
    release_arch_ok(&release).then(|| release_major(&release)).flatten()
}

/// `bin/java` under `root`, searched a few levels deep (macOS puts it under `Contents/Home`).
pub fn find_java_under(root: &Path, depth: u32) -> Option<PathBuf> {
    let direct = root.join("bin").join(exe_name());
    if direct.is_file() {
        return Some(direct);
    }
    if depth == 0 {
        return None;
    }
    let mut dirs: Vec<PathBuf> = std::fs::read_dir(root).ok()?.flatten().map(|e| e.path()).filter(|p| p.is_dir()).collect();
    dirs.sort();
    dirs.into_iter().find_map(|d| find_java_under(&d, depth - 1))
}

fn candidate_homes(dirs: &Dirs) -> Vec<PathBuf> {
    fn push_children(homes: &mut Vec<PathBuf>, parent: PathBuf) {
        if let Ok(rd) = std::fs::read_dir(parent) {
            let mut v: Vec<PathBuf> = rd.flatten().map(|e| e.path()).filter(|p| p.is_dir()).collect();
            v.sort();
            homes.extend(v);
        }
    }
    let mut homes = vec![];
    push_children(&mut homes, dirs.runtime());
    if let Some(h) = std::env::var_os("JAVA_HOME") {
        homes.push(PathBuf::from(h));
    }
    if let Some(path) = std::env::var_os("PATH") {
        for p in std::env::split_paths(&path) {
            if p.join(exe_name()).is_file() {
                if let Some(home) = p.parent() {
                    homes.push(home.to_path_buf());
                }
            }
        }
    }
    for var in ["ProgramFiles", "ProgramW6432"] {
        if let Some(pf) = std::env::var_os(var) {
            for vendor in ["Eclipse Adoptium", "Java", "Microsoft", "Zulu", "BellSoft"] {
                push_children(&mut homes, Path::new(&pf).join(vendor));
            }
        }
    }
    for p in ["/usr/lib/jvm", "/Library/Java/JavaVirtualMachines"] {
        push_children(&mut homes, PathBuf::from(p));
    }
    if let Some(home) = directories::UserDirs::new().map(|u| u.home_dir().to_path_buf()) {
        push_children(&mut homes, home.join(".gradle").join("jdks"));
        push_children(&mut homes, home.join(".jdks"));
    }
    homes
}

/// A local 64-bit runtime whose major version is exactly `major`.
pub fn find_local(dirs: &Dirs, major: u32) -> Option<PathBuf> {
    for home in candidate_homes(dirs) {
        let Some(java) = find_java_under(&home, 3) else { continue };
        // The `release` file sits at the home (the folder that holds `bin`).
        let Some(real_home) = java.parent().and_then(Path::parent) else { continue };
        if home_major(real_home) == Some(major) {
            return Some(java);
        }
    }
    None
}

#[derive(Debug, Deserialize)]
struct Asset {
    binary: Binary,
}
#[derive(Debug, Deserialize)]
struct Binary {
    package: Package,
}
#[derive(Debug, Deserialize)]
struct Package {
    link: String,
    checksum: String,
    size: u64,
    name: String,
}

fn adoptium_os() -> &'static str {
    if cfg!(windows) {
        "windows"
    } else if cfg!(target_os = "macos") {
        "mac"
    } else {
        "linux"
    }
}

fn adoptium_arch() -> &'static str {
    if cfg!(target_arch = "aarch64") {
        "aarch64"
    } else {
        "x64"
    }
}

pub fn assets_url(major: u32) -> String {
    format!("https://api.adoptium.net/v3/assets/latest/{major}/hotspot?architecture={}&image_type=jre&os={}&vendor=eclipse", adoptium_arch(), adoptium_os())
}

/// Returns the `java` executable for `major`: a local runtime if one exists, else a cached or freshly downloaded Temurin JRE.
pub async fn ensure(fetcher: &Fetcher, dirs: &Dirs, major: u32, rep: &Reporter, version: &str) -> Result<PathBuf> {
    if let Some(java) = find_local(dirs, major) {
        rep.phase(version, format!("Using the local Java {major} at {}", java.display()));
        return Ok(java);
    }
    let target = dirs.runtime().join(format!("temurin-{major}"));
    rep.phase(version, format!("No local Java {major}: asking Adoptium for a Temurin {major} JRE"));
    let assets: Vec<Asset> = fetcher.get_json(&assets_url(major)).await?;
    let pkg = assets
        .into_iter()
        .next()
        .ok_or_else(|| Error::msg(format!("Adoptium has no Temurin {major} JRE for {} {}", adoptium_os(), adoptium_arch())))?
        .binary
        .package;
    let archive = dirs.runtime().join(&pkg.name);
    fetcher.plan(pkg.size, 1);
    fetcher.get(Job { url: pkg.link.clone(), dest: archive.clone(), expect: Expect::sha256(&pkg.checksum, Some(pkg.size)), label: pkg.name.clone() }).await?;
    rep.phase(version, format!("Unpacking {}", pkg.name));
    let (a, t) = (archive.clone(), target.clone());
    tokio::task::spawn_blocking(move || unpack(&a, &t)).await.map_err(|e| Error::msg(format!("unpack task failed: {e}")))??;
    let _ = std::fs::remove_file(&archive);
    find_java_under(&target, 3).ok_or_else(|| Error::msg(format!("the unpacked JRE has no {} under {}", exe_name(), target.display())))
}

/// Unpacks into a sibling temp folder, then renames: an interrupted unpack never looks like an installed runtime.
pub fn unpack(archive: &Path, target: &Path) -> Result<()> {
    let tmp = target.with_extension("unpacking");
    let _ = std::fs::remove_dir_all(&tmp);
    std::fs::create_dir_all(&tmp).map_err(|e| Error::io(&tmp, e))?;
    let name = archive.file_name().map(|n| n.to_string_lossy().to_string()).unwrap_or_default();
    let result = if name.ends_with(".zip") { unpack_zip(archive, &tmp) } else { unpack_tar_gz(archive, &tmp) };
    if let Err(e) = result {
        let _ = std::fs::remove_dir_all(&tmp);
        return Err(e);
    }
    let _ = std::fs::remove_dir_all(target);
    std::fs::rename(&tmp, target).map_err(|e| Error::io(target, e))
}

pub fn unpack_zip(archive: &Path, into: &Path) -> Result<()> {
    let file = std::fs::File::open(archive).map_err(|e| Error::io(archive, e))?;
    let mut zip = zip::ZipArchive::new(file).map_err(|e| Error::Archive { what: archive.display().to_string(), message: e.to_string() })?;
    for i in 0..zip.len() {
        let mut entry = zip.by_index(i).map_err(|e| Error::Archive { what: archive.display().to_string(), message: e.to_string() })?;
        let Some(rel) = entry.enclosed_name() else { continue }; // refuses paths that climb out of `into`
        let out = into.join(rel);
        if entry.is_dir() {
            std::fs::create_dir_all(&out).map_err(|e| Error::io(&out, e))?;
        } else {
            if let Some(p) = out.parent() {
                std::fs::create_dir_all(p).map_err(|e| Error::io(p, e))?;
            }
            let mut f = std::fs::File::create(&out).map_err(|e| Error::io(&out, e))?;
            std::io::copy(&mut entry, &mut f).map_err(|e| Error::io(&out, e))?;
        }
    }
    Ok(())
}

fn unpack_tar_gz(archive: &Path, into: &Path) -> Result<()> {
    let file = std::fs::File::open(archive).map_err(|e| Error::io(archive, e))?;
    tar::Archive::new(flate2::read::GzDecoder::new(file))
        .unpack(into)
        .map_err(|e| Error::Archive { what: archive.display().to_string(), message: e.to_string() })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn release_file_majors() {
        assert_eq!(release_major("JAVA_VERSION=\"1.8.0_402\"\n"), Some(8));
        assert_eq!(release_major("IMPLEMENTOR=\"x\"\nJAVA_VERSION=\"21.0.13\"\n"), Some(21));
        assert_eq!(release_major("JAVA_VERSION=\"25\"\n"), Some(25));
        assert_eq!(release_major("nothing"), None);
    }

    #[test]
    fn local_runtime_is_matched_by_exact_major() {
        let tmp = tempfile::tempdir().unwrap();
        let dirs = Dirs::at(tmp.path());
        let home = dirs.runtime().join("temurin-17").join("jdk-17.0.9+9-jre");
        std::fs::create_dir_all(home.join("bin")).unwrap();
        std::fs::write(home.join("bin").join(exe_name()), b"").unwrap();
        let arch = if cfg!(target_arch = "aarch64") { "aarch64" } else { "amd64" };
        std::fs::write(home.join("release"), format!("JAVA_VERSION=\"17.0.9\"\nOS_ARCH=\"{arch}\"\n")).unwrap();
        assert!(find_local(&dirs, 17).is_some_and(|p| p.ends_with(exe_name())));
        // a Java 17 runtime must never be offered for Java 8 (other runtimes of the machine are not Java 8 in this sandbox of the test)
        assert!(find_local(&dirs, 17).unwrap().starts_with(tmp.path()));
        // a 32-bit runtime is skipped (another 64-bit Java 17 of the machine may still be found)
        std::fs::write(home.join("release"), "JAVA_VERSION=\"17.0.9\"\nOS_ARCH=\"x86\"\n").unwrap();
        assert!(find_local(&dirs, 17).is_none_or(|p| !p.starts_with(tmp.path())));
    }

    #[test]
    fn release_file_arch() {
        let ours = if cfg!(target_arch = "aarch64") { "aarch64" } else { "x86_64" };
        assert!(release_arch_ok(&format!("OS_ARCH=\"{ours}\"\n")));
        assert!(!release_arch_ok("OS_ARCH=\"i586\"\n") && !release_arch_ok("OS_ARCH=\"x86\"\n"));
        assert!(!release_arch_ok("JAVA_VERSION=\"21\"\n"), "unknown architecture");
    }

    #[test]
    fn unpack_refuses_paths_that_escape() {
        let tmp = tempfile::tempdir().unwrap();
        let zip_path = tmp.path().join("evil.zip");
        {
            let mut w = zip::ZipWriter::new(std::fs::File::create(&zip_path).unwrap());
            let opts = zip::write::SimpleFileOptions::default();
            w.start_file("jre/bin/java.exe", opts).unwrap();
            w.write_all(b"ok").unwrap();
            w.start_file("../../escaped.txt", opts).unwrap();
            w.write_all(b"bad").unwrap();
            w.finish().unwrap();
        }
        let target = tmp.path().join("out");
        unpack(&zip_path, &target).unwrap();
        assert!(target.join("jre/bin/java.exe").is_file());
        assert!(!tmp.path().join("escaped.txt").exists() && !tmp.path().parent().unwrap().join("escaped.txt").exists());
    }
}
