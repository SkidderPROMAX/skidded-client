//! One isolated instance per Minecraft version: install pipeline, state detection, client jar lookup.
//!
//! Layout under `instances/<version>/`: `versions/` (vanilla and loader profiles, vanilla client jar), `libraries/`,
//! `assets/`, `natives/`, `game/` (working directory, `mods/`), `logs/`, and `instance.json` (written last: its presence
//! plus a passing verification is what "ready" means). Game jars are downloaded and verified, never modified.

use crate::error::{Error, Result};
use crate::events::{InstanceState, Reporter};
use crate::java;
use crate::loader;
use crate::matrix::Target;
use crate::mods;
use crate::mojang::{AssetIndex, Env, Manifest, Profile, Resolved, ASSET_BASE, MANIFEST_URL};
use crate::net::{Expect, Fetcher, Job};
use crate::paths::{write_atomic, Dirs, Instance};
use crate::settings::Settings;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Marker {
    pub schema: u32,
    pub version: String,
    pub vanilla_id: String,
    pub loader_id: String,
    pub java_major: u32,
    pub java_exe: String,
    /// Files this launcher placed in `game/mods`: only these are ever removed or replaced.
    pub managed_mods: Vec<String>,
}

pub fn read_marker(inst: &Instance) -> Option<Marker> {
    read_marker_at(&inst.marker())
}

fn read_marker_at(path: &Path) -> Option<Marker> {
    serde_json::from_str(&std::fs::read_to_string(path).ok()?).ok()
}

/// Where the marker is kept while an install changes the files it describes.
fn prev_marker_path(inst: &Instance) -> PathBuf {
    inst.marker().with_extension("json.prev")
}

/// The marker of the last complete install: `instance.json`, or the copy a later failed install set aside.
fn previous_marker(inst: &Instance) -> Option<Marker> {
    read_marker(inst).or_else(|| read_marker_at(&prev_marker_path(inst)))
}

/// Stops calling the instance ready before its files change. The marker is kept as `.prev` so that a failed install
/// still knows which mods it placed.
fn retire_marker(inst: &Instance) -> Result<()> {
    match std::fs::rename(inst.marker(), prev_marker_path(inst)) {
        Err(e) if e.kind() != std::io::ErrorKind::NotFound => Err(Error::io(inst.marker(), e)),
        _ => Ok(()),
    }
}

/// Reads the vanilla and loader profiles saved in the instance and merges them (loader on top).
pub fn load_profile(inst: &Instance, marker: &Marker) -> Result<Profile> {
    let read = |id: &str| -> Result<Profile> {
        let p = inst.version_json(id);
        let bytes = std::fs::read(&p).map_err(|e| Error::io(&p, e))?;
        Profile::parse(&bytes, &p.display().to_string())
    };
    Ok(read(&marker.vanilla_id)?.merged_with(&read(&marker.loader_id)?))
}

fn asset_index_path(inst: &Instance, id: &str) -> PathBuf {
    inst.assets().join("indexes").join(format!("{id}.json"))
}

/// Quick, offline verification of an installed instance: presence and size of every file the profile needs.
pub fn state(dirs: &Dirs, version: &str) -> InstanceState {
    let inst = dirs.instance(version);
    if !inst.root().exists() {
        return InstanceState::Absent;
    }
    match verify(&inst) {
        Ok(()) => match stale_mod(dirs, version, &inst) {
            Some(why) => {
                tracing::info!("instance {version} is outdated: {why}");
                InstanceState::Outdated
            }
            None => InstanceState::Ready,
        },
        Err(reason) => {
            tracing::debug!("instance {version} is partial: {reason}");
            InstanceState::Partial
        }
    }
}

/// Why a ready instance needs an install again: `mods.json` changed since (a new release), so Play would start old jars.
fn stale_mod(dirs: &Dirs, version: &str, inst: &Instance) -> Option<String> {
    let marker = read_marker(inst)?;
    let file = mods::load(dirs).ok()?;
    let listed = file.versions.get(version)?;
    // A local client jar wins at install (see `install`): mods.json says nothing about it.
    let local = crate::matrix::find(version).and_then(|t| find_client_jar(dirs, t)).map(|_| format!("skidded-client-{version}.jar"));
    first_stale(&inst.mods(), &marker.managed_mods, listed, local.as_deref())
}

fn first_stale(mods_dir: &Path, managed: &[String], listed: &[mods::ModEntry], skip: Option<&str>) -> Option<String> {
    use sha2::{Digest, Sha512};
    for m in managed.iter().filter(|m| Some(m.as_str()) != skip) {
        let Some(e) = listed.iter().find(|e| e.file == *m) else { return Some(format!("{m} is no longer listed")) };
        let same = std::fs::read(mods_dir.join(m)).is_ok_and(|b| b.len() as u64 == e.size && format!("{:x}", Sha512::digest(&b)) == e.sha512.to_ascii_lowercase());
        if !same {
            return Some(format!("{m} differs from the listed release"));
        }
    }
    None
}

fn verify(inst: &Instance) -> std::result::Result<(), String> {
    let marker = read_marker(inst).ok_or("no instance.json")?;
    let profile = load_profile(inst, &marker).map_err(|e| e.to_string())?;
    let file_ok = |p: &Path, size: Option<u64>| std::fs::metadata(p).is_ok_and(|m| m.is_file() && size.is_none_or(|s| m.len() == s));
    for r in profile.resolved_libraries(Env::current()).map_err(|e| e.to_string())? {
        if !file_ok(&inst.libraries().join(&r.path), r.size) {
            return Err(format!("missing library {}", r.path));
        }
    }
    let client = profile.downloads.as_ref().and_then(|d| d.client.as_ref()).ok_or("profile has no client download")?;
    if !file_ok(&inst.version_jar(&marker.vanilla_id), Some(client.size)) {
        return Err("missing client jar".into());
    }
    let index_ref = profile.asset_index.as_ref().ok_or("profile has no asset index")?;
    let index_text = std::fs::read(asset_index_path(inst, &index_ref.id)).map_err(|_| "missing asset index".to_string())?;
    let index: AssetIndex = serde_json::from_slice(&index_text).map_err(|e| e.to_string())?;
    for o in index.objects.values() {
        let rel = o.rel_path().ok_or_else(|| format!("invalid asset hash {:?}", o.hash))?;
        if !file_ok(&inst.assets().join("objects").join(rel), Some(o.size)) {
            return Err(format!("missing asset {}", o.hash));
        }
    }
    if !std::fs::read_dir(inst.natives()).is_ok_and(|mut d| d.next().is_some())
        && profile.resolved_libraries(Env::current()).map_err(|e| e.to_string())?.iter().any(|r| r.native)
    {
        return Err("natives not extracted".into());
    }
    for m in &marker.managed_mods {
        if !inst.mods().join(m).is_file() {
            return Err(format!("missing mod {m}"));
        }
    }
    if !Path::new(&marker.java_exe).is_file() {
        return Err("Java runtime is gone".into());
    }
    Ok(())
}

// ---------------------------------------------------------------- client jar lookup

fn is_client_jar_name(name: &str) -> bool {
    let n = name.to_ascii_lowercase();
    n.ends_with(".jar") && ["-sources", "-dev", "-javadoc", "-all", "-shadow", "-slim"].iter().all(|s| !n.contains(s))
}

fn newest_jar(dir: &Path) -> Option<PathBuf> {
    std::fs::read_dir(dir)
        .ok()?
        .flatten()
        .filter(|e| e.file_name().to_str().is_some_and(is_client_jar_name))
        .filter_map(|e| Some((e.metadata().ok()?.modified().ok()?, e.path())))
        .max()
        .map(|(_, p)| p)
}

/// Finds the client jar of `target`: `client-jars/<version>/` in the launcher data folder first, then the build output of a
/// repository checkout when the launcher runs from inside one (`launcher/target/release/...`).
pub fn find_client_jar(dirs: &Dirs, target: &Target) -> Option<PathBuf> {
    if let Some(j) = newest_jar(&dirs.client_jars().join(target.id)) {
        return Some(j);
    }
    let exe = std::env::current_exe().ok()?;
    exe.ancestors()
        .skip(1)
        .find(|a| a.join("settings.gradle.kts").is_file() && a.join("launcher").join("Cargo.toml").is_file())
        .and_then(|root| newest_jar(&root.join(target.build_dir)))
}

// ---------------------------------------------------------------- install

pub struct InstallCtx {
    pub dirs: Dirs,
    pub target: &'static Target,
    pub settings: Settings,
    pub fetcher: Fetcher,
    pub rep: Reporter,
}

/// One download per asset object and its total size. Several names can share one object (same hash): a job per name would make
/// two downloads race on the same `.part` file (1.16.1 failed that way).
fn asset_jobs(objects: &Path, index: &AssetIndex) -> Result<(Vec<Job>, u64)> {
    let mut seen = std::collections::HashSet::new();
    let (mut jobs, mut bytes) = (vec![], 0u64);
    for (name, o) in &index.objects {
        let rel = o.rel_path().ok_or_else(|| Error::msg(format!("the asset index gives {name} an invalid hash {:?}", o.hash)))?;
        if seen.insert(rel.clone()) {
            bytes += o.size;
            jobs.push(job(format!("{ASSET_BASE}{rel}"), objects.join(&rel), Expect::sha1(&o.hash, Some(o.size)), format!("asset {name}")));
        }
    }
    Ok((jobs, bytes))
}

fn job(url: String, dest: PathBuf, expect: Expect, label: impl Into<String>) -> Job {
    Job { url, dest, expect, label: label.into() }
}

pub async fn install(ctx: &InstallCtx) -> Result<()> {
    let (t, f, rep) = (ctx.target, &ctx.fetcher, &ctx.rep);
    let inst = ctx.dirs.instance(t.id);
    let env = Env::current();
    tokio::fs::create_dir_all(inst.root()).await.map_err(|e| Error::io(inst.root(), e))?;
    for d in [inst.game(), inst.mods(), inst.logs()] {
        tokio::fs::create_dir_all(&d).await.map_err(|e| Error::io(&d, e))?;
    }
    // Read now, retired just before the downloads: an install that fails offline leaves a ready instance ready.
    let old_marker = previous_marker(&inst);

    rep.phase(t.id, "Reading the Mojang version manifest");
    let manifest: Manifest = f.get_json(MANIFEST_URL).await?;
    let entry = manifest.entry(t.id)?;
    let vanilla_id = t.id.to_string();
    f.plan(0, 1);
    f.get(job(entry.url.clone(), inst.version_json(&vanilla_id), Expect::sha1(&entry.sha1, None), format!("{vanilla_id}.json"))).await?;
    let vanilla =
        Profile::parse(&tokio::fs::read(inst.version_json(&vanilla_id)).await.map_err(|e| Error::io(inst.version_json(&vanilla_id), e))?, "vanilla profile")?;

    rep.phase(t.id, format!("Fetching the {} profile", loader::label(t.loader)));
    let url = loader::profile_url(t);
    let loader_bytes = f.get_bytes(&url).await?;
    let loader_profile = Profile::parse(&loader_bytes, &url)?;
    if !crate::mojang::safe_name(&loader_profile.id) {
        return Err(Error::msg(format!("the loader service returned an unusable profile id {:?}", loader_profile.id)));
    }
    // The loader profile names its parent; Ornithe writes "<game>-vanilla", which is not a Mojang id. The parent is always `vanilla_id` here.
    let loader_id = loader_profile.id.clone();
    write_atomic(&inst.version_json(&loader_id), &loader_bytes)?;
    let profile = vanilla.merged_with(&loader_profile);

    let java_major = match profile.java_version.as_ref().map(|j| j.major) {
        Some(m) if m != t.java => {
            tracing::warn!("Mojang asks for Java {m} but the matrix expects Java {}: using {m}", t.java);
            m
        }
        Some(m) => m,
        None => t.java,
    };

    let libs = profile.resolved_libraries(env)?;
    let client = profile.downloads.as_ref().and_then(|d| d.client.clone()).ok_or_else(|| Error::msg("the Mojang profile has no client download"))?;
    let index_ref = profile.asset_index.clone().ok_or_else(|| Error::msg("the Mojang profile has no asset index"))?;
    // The loader profile can override these ids and is not hashed: they become file names.
    for id in std::iter::once(&index_ref.id).chain(profile.logging.as_ref().and_then(|l| l.client.as_ref()).map(|c| &c.file.id)) {
        if !crate::mojang::safe_name(id) {
            return Err(Error::msg(format!("the profile names an unusable file id {id:?}")));
        }
    }

    rep.phase(t.id, "Reading the asset index");
    f.plan(index_ref.size, 1);
    f.get(job(
        index_ref.url.clone(),
        asset_index_path(&inst, &index_ref.id),
        Expect::sha1(&index_ref.sha1, Some(index_ref.size)),
        format!("{}.json", index_ref.id),
    ))
    .await?;
    let index_path = asset_index_path(&inst, &index_ref.id);
    let index: AssetIndex =
        serde_json::from_slice(&tokio::fs::read(&index_path).await.map_err(|e| Error::io(&index_path, e))?).map_err(|e| Error::json("asset index", e))?;

    let libs = resolve_sidecars(f, libs).await;
    let mut jobs: Vec<Job> = vec![];
    let mut bytes = client.size;
    jobs.push(job(client.url.clone(), inst.version_jar(&vanilla_id), Expect::sha1(&client.sha1, Some(client.size)), format!("minecraft {vanilla_id}.jar")));
    for r in &libs {
        bytes += r.size.unwrap_or(0);
        jobs.push(job(r.url.clone(), inst.libraries().join(&r.path), r.expect(), r.path.rsplit('/').next().unwrap_or(&r.path).to_string()));
    }
    if let Some(log) = profile.logging.as_ref().and_then(|l| l.client.as_ref()) {
        bytes += log.file.size;
        jobs.push(job(
            log.file.url.clone(),
            inst.assets().join("log_configs").join(&log.file.id),
            Expect::sha1(&log.file.sha1, Some(log.file.size)),
            log.file.id.clone(),
        ));
    }
    let (assets, asset_bytes) = asset_jobs(&inst.assets().join("objects"), &index)?;
    let asset_count = assets.len();
    bytes += asset_bytes;
    jobs.extend(assets);
    rep.phase(t.id, format!("Downloading {} files (libraries, client, {} assets)", jobs.len(), asset_count));
    f.plan(bytes, jobs.len() as u32);
    retire_marker(&inst)?;
    f.run_all(jobs).await?;
    check_unhashed_jars(&inst, &libs).await?;

    rep.phase(t.id, "Extracting natives");
    let natives: Vec<Resolved> = libs.iter().filter(|r| r.native).cloned().collect();
    let (nroot, lroot) = (inst.natives(), inst.libraries());
    tokio::task::spawn_blocking(move || extract_natives(&lroot, &nroot, &natives)).await.map_err(|e| Error::msg(format!("natives task failed: {e}")))??;

    let java_exe = java::ensure(f, &ctx.dirs, java_major, rep, t.id).await?;

    rep.phase(t.id, "Installing the client and its mods");
    let mods_file = mods::load(&ctx.dirs)?;
    let wanted = mods::for_version(&mods_file, t.id, ctx.settings.optimization_mods);
    let mut managed: Vec<String> = wanted.iter().map(|m| m.file.clone()).collect();
    let mod_bytes: u64 = wanted.iter().map(|m| m.size).sum();
    f.plan(mod_bytes, wanted.len() as u32);
    f.run_all(wanted.iter().map(|m| mods::job(&inst, m)).collect()).await?;
    // Remove only what an earlier install of this launcher placed and the current list no longer wants.
    let jar_name = format!("skidded-client-{}.jar", t.id);
    for stale in old_marker.iter().flat_map(|m| m.managed_mods.iter()).filter(|n| !managed.contains(n) && **n != jar_name) {
        remove_managed(&inst.mods(), stale).await?;
    }
    let dest = inst.mods().join(&jar_name);
    if let Some(jar) = find_client_jar(&ctx.dirs, t) {
        // A local jar (data folder or checkout build) wins over the published one: it is what a developer wants to run.
        let tmp = dest.with_extension("jar.part");
        let copied = match tokio::fs::copy(&jar, &tmp).await {
            Ok(_) => tokio::fs::rename(&tmp, &dest).await.map_err(|e| Error::io(&dest, e)),
            Err(e) => Err(Error::io(&jar, e)),
        };
        if let Err(e) = copied {
            if let Err(re) = tokio::fs::remove_file(&tmp).await {
                if re.kind() != std::io::ErrorKind::NotFound {
                    tracing::warn!("cannot remove {}: {re}", tmp.display());
                }
            }
            return Err(e);
        }
        tracing::info!("client jar {} copied to {}", jar.display(), dest.display());
    } else if let Some(entry) = mods::client_entry(&mods_file, t.id) {
        tracing::info!("no local client jar: downloading the published {}", entry.file);
        f.plan(entry.size, 1);
        f.run_all(vec![mods::job(&inst, &entry)]).await?;
    } else {
        return Err(Error::msg(format!(
            "no client jar for Minecraft {0}: build it (see the README) or put it in {1}",
            t.id,
            ctx.dirs.client_jars().join(t.id).display()
        )));
    }
    managed.push(jar_name);

    let marker = Marker { schema: 1, version: t.id.into(), vanilla_id, loader_id, java_major, java_exe: java_exe.display().to_string(), managed_mods: managed };
    write_atomic(&inst.marker(), &serde_json::to_vec_pretty(&marker).map_err(|e| Error::json("marker", e))?)?;
    let _ = std::fs::remove_file(prev_marker_path(&inst));
    verify(&inst).map_err(|r| Error::msg(format!("the instance does not verify after install: {r}")))?;
    rep.phase(t.id, "Instance ready");
    Ok(())
}

/// Removes a mod an earlier install placed. Only a bare file name inside `mods` is accepted: the name comes from the
/// marker on disk. A file that is already gone is fine; one that cannot be removed would keep loading, so it fails.
async fn remove_managed(mods: &Path, name: &str) -> Result<()> {
    if name.is_empty() || name.contains(['/', '\\']) || name.starts_with('.') {
        tracing::warn!("the instance marker names an odd mod file {name:?}: left alone");
        return Ok(());
    }
    let path = mods.join(name);
    match tokio::fs::remove_file(&path).await {
        Ok(()) => {
            tracing::info!("removed {name}, no longer part of this install");
            Ok(())
        }
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(()),
        Err(e) => Err(Error::io(&path, e)),
    }
}

/// Maven libraries without a published hash get their `.sha1` sidecar when the repository has one.
async fn resolve_sidecars(f: &Fetcher, mut libs: Vec<Resolved>) -> Vec<Resolved> {
    for r in libs.iter_mut().filter(|r| r.sidecar_hash) {
        match f.get_bytes(&format!("{}.sha1", r.url)).await {
            Ok(b) => {
                let text = String::from_utf8_lossy(&b);
                let hash = text.split_whitespace().next().unwrap_or("");
                if crate::mojang::is_sha1(hash) {
                    r.expect_sha1 = Some(hash.to_ascii_lowercase());
                    r.sidecar_hash = false;
                }
            }
            Err(e) => tracing::warn!("no checksum published for {}: {e}; it will be checked as a jar only", r.path),
        }
    }
    libs
}

/// Libraries that came with no checksum at all must at least open as a zip archive.
async fn check_unhashed_jars(inst: &Instance, libs: &[Resolved]) -> Result<()> {
    let paths: Vec<PathBuf> = libs.iter().filter(|r| r.sidecar_hash).map(|r| inst.libraries().join(&r.path)).collect();
    tokio::task::spawn_blocking(move || {
        for p in paths {
            let ok = std::fs::File::open(&p).ok().and_then(|f| zip::ZipArchive::new(f).ok()).is_some();
            if !ok {
                let _ = std::fs::remove_file(&p);
                return Err(Error::Archive { what: p.display().to_string(), message: "not a readable jar".into() });
            }
        }
        Ok(())
    })
    .await
    .map_err(|e| Error::msg(format!("jar check task failed: {e}")))?
}

pub fn extract_natives(libraries: &Path, natives: &Path, list: &[Resolved]) -> Result<()> {
    let _ = std::fs::remove_dir_all(natives);
    std::fs::create_dir_all(natives).map_err(|e| Error::io(natives, e))?;
    for r in list {
        let path = libraries.join(&r.path);
        let file = std::fs::File::open(&path).map_err(|e| Error::io(&path, e))?;
        let mut zip = zip::ZipArchive::new(file).map_err(|e| Error::Archive { what: path.display().to_string(), message: e.to_string() })?;
        for i in 0..zip.len() {
            let mut entry = zip.by_index(i).map_err(|e| Error::Archive { what: path.display().to_string(), message: e.to_string() })?;
            let Some(rel) = entry.enclosed_name() else { continue };
            let name = rel.to_string_lossy().replace('\\', "/");
            if entry.is_dir() || r.exclude.iter().any(|x| name.starts_with(x.as_str())) {
                continue;
            }
            let out = natives.join(&rel);
            if let Some(p) = out.parent() {
                std::fs::create_dir_all(p).map_err(|e| Error::io(p, e))?;
            }
            let mut dst = std::fs::File::create(&out).map_err(|e| Error::io(&out, e))?;
            std::io::copy(&mut entry, &mut dst).map_err(|e| Error::io(&out, e))?;
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn assets_sharing_a_hash_are_downloaded_once() {
        let h = "e9bab7d3d15541f0aaa93fad31ad37fd07e03a6c";
        let json = format!(r#"{{"objects":{{"a.ogg":{{"hash":"{h}","size":7}},"b.ogg":{{"hash":"{h}","size":7}}}}}}"#);
        let index: AssetIndex = serde_json::from_str(&json).unwrap();
        let (jobs, bytes) = asset_jobs(Path::new("objects"), &index).unwrap();
        assert_eq!((jobs.len(), bytes), (1, 7));
        assert!(jobs[0].dest.ends_with(format!("e9/{h}")));
    }

    #[test]
    fn jar_name_filter_skips_dev_and_source_jars() {
        assert!(is_client_jar_name("skidded-client-1.21.11-0.1.0.jar"));
        assert!(!is_client_jar_name("skidded-client-1.21.11-0.1.0-sources.jar"));
        assert!(!is_client_jar_name("skidded-client-1.21.11-0.1.0-dev.jar"));
        assert!(!is_client_jar_name("notes.txt"));
    }

    #[test]
    fn natives_are_extracted_without_excluded_and_escaping_entries() {
        let tmp = tempfile::tempdir().unwrap();
        let libs = tmp.path().join("libs");
        std::fs::create_dir_all(&libs).unwrap();
        {
            let mut w = zip::ZipWriter::new(std::fs::File::create(libs.join("n.jar")).unwrap());
            let o = zip::write::SimpleFileOptions::default();
            for (name, body) in [("lwjgl.dll", "dll"), ("META-INF/MANIFEST.MF", "m"), ("../evil.dll", "x")] {
                w.start_file(name, o).unwrap();
                w.write_all(body.as_bytes()).unwrap();
            }
            w.finish().unwrap();
        }
        let r = Resolved {
            path: "n.jar".into(),
            url: String::new(),
            expect_sha1: None,
            expect_sha256: None,
            expect_sha512: None,
            size: None,
            native: true,
            exclude: vec!["META-INF/".into()],
            key: "n".into(),
            sidecar_hash: false,
        };
        let out = tmp.path().join("natives");
        extract_natives(&libs, &out, &[r]).unwrap();
        assert!(out.join("lwjgl.dll").is_file());
        assert!(!out.join("META-INF").exists() && !tmp.path().join("evil.dll").exists());
    }

    #[tokio::test]
    async fn stale_mods_are_removed_only_inside_mods() {
        let tmp = tempfile::tempdir().unwrap();
        let mods = tmp.path().join("mods");
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join("old.jar"), "x").unwrap();
        std::fs::write(tmp.path().join("outside.jar"), "x").unwrap();
        remove_managed(&mods, "old.jar").await.unwrap();
        remove_managed(&mods, "gone.jar").await.unwrap();
        remove_managed(&mods, "../outside.jar").await.unwrap();
        assert!(!mods.join("old.jar").exists());
        assert!(tmp.path().join("outside.jar").exists());
    }

    #[test]
    fn a_retired_marker_still_names_the_managed_mods() {
        let tmp = tempfile::tempdir().unwrap();
        let inst = Dirs::at(tmp.path()).instance("1.8.9");
        retire_marker(&inst).unwrap(); // nothing to retire yet
        let m = Marker {
            schema: 1,
            version: "1.8.9".into(),
            vanilla_id: "1.8.9".into(),
            loader_id: "l".into(),
            java_major: 8,
            java_exe: "java".into(),
            managed_mods: vec!["old.jar".into()],
        };
        write_atomic(&inst.marker(), &serde_json::to_vec(&m).unwrap()).unwrap();
        retire_marker(&inst).unwrap();
        assert!(read_marker(&inst).is_none(), "a retired instance is not ready");
        assert_eq!(previous_marker(&inst).unwrap().managed_mods, ["old.jar"]);
        retire_marker(&inst).unwrap(); // a second failed attempt keeps the copy
        assert_eq!(previous_marker(&inst).unwrap().managed_mods, ["old.jar"]);
    }

    #[test]
    fn a_mod_that_differs_from_mods_json_is_stale() {
        use sha2::{Digest, Sha512};
        let tmp = tempfile::tempdir().unwrap();
        let entry = |file: &str, body: &[u8]| mods::ModEntry {
            id: file.into(),
            role: "required".into(),
            file: file.into(),
            url: String::new(),
            sha512: format!("{:x}", Sha512::digest(body)),
            size: body.len() as u64,
            license: String::new(),
        };
        std::fs::write(tmp.path().join("a.jar"), b"new").unwrap();
        std::fs::write(tmp.path().join("c.jar"), b"local build").unwrap();
        let managed = vec!["a.jar".to_string(), "c.jar".to_string()];
        let listed = vec![entry("a.jar", b"new"), entry("c.jar", b"published")];
        assert_eq!(first_stale(tmp.path(), &managed, &listed, Some("c.jar")), None, "same bytes, local client jar left out");
        assert!(first_stale(tmp.path(), &managed, &listed, None).unwrap().contains("c.jar"), "a client jar of another release is stale");
        std::fs::write(tmp.path().join("a.jar"), b"old").unwrap();
        assert!(first_stale(tmp.path(), &managed, &listed, Some("c.jar")).unwrap().contains("a.jar"), "same size, other bytes");
        assert!(first_stale(tmp.path(), &["gone.jar".to_string()], &listed, None).unwrap().contains("no longer listed"));
    }

    #[test]
    fn state_is_absent_then_partial_without_marker() {
        let tmp = tempfile::tempdir().unwrap();
        let dirs = Dirs::at(tmp.path());
        assert_eq!(state(&dirs, "1.8.9"), InstanceState::Absent);
        std::fs::create_dir_all(dirs.instance("1.8.9").root()).unwrap();
        assert_eq!(state(&dirs, "1.8.9"), InstanceState::Partial);
    }
}
