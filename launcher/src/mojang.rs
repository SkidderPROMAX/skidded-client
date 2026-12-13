//! Mojang launcher metadata: version manifest, version profiles, libraries, rules, inheritance, argument templates.
//! The same structures read vanilla profiles and the Fabric / Ornithe profiles (`inheritsFrom`).

use crate::error::{Error, Result};
use crate::net::Expect;
use serde::Deserialize;
use std::collections::HashMap;

pub const MANIFEST_URL: &str = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
pub const ASSET_BASE: &str = "https://resources.download.minecraft.net/";

#[derive(Debug, Deserialize)]
pub struct Manifest {
    pub versions: Vec<ManifestEntry>,
}

#[derive(Debug, Deserialize)]
pub struct ManifestEntry {
    pub id: String,
    pub url: String,
    pub sha1: String,
}

impl Manifest {
    pub fn entry(&self, id: &str) -> Result<&ManifestEntry> {
        self.versions.iter().find(|v| v.id == id).ok_or_else(|| Error::msg(format!("Minecraft {id} is not in the Mojang version manifest")))
    }
}

// ---------------------------------------------------------------- environment and rules

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Env {
    /// `windows`, `linux` or `osx`, as written in Mojang rules.
    pub os: &'static str,
    /// `x86_64` or `aarch64`.
    pub arch: &'static str,
}

impl Env {
    pub fn current() -> Env {
        Env {
            os: if cfg!(windows) {
                "windows"
            } else if cfg!(target_os = "macos") {
                "osx"
            } else {
                "linux"
            },
            arch: if cfg!(target_arch = "aarch64") { "aarch64" } else { "x86_64" },
        }
    }
    pub fn classpath_separator(self) -> &'static str {
        if self.os == "windows" {
            ";"
        } else {
            ":"
        }
    }
    /// 32 or 64: substituted for `${arch}` in legacy native classifiers.
    pub fn bits(self) -> &'static str {
        "64"
    }
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct OsRule {
    pub name: Option<String>,
    pub arch: Option<String>,
    pub version: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Rule {
    pub action: String,
    pub os: Option<OsRule>,
    pub features: Option<HashMap<String, bool>>,
}

impl Rule {
    fn matches(&self, env: Env) -> bool {
        if let Some(os) = &self.os {
            if os.name.as_deref().is_some_and(|n| n != env.os) {
                return false;
            }
            if let Some(a) = os.arch.as_deref() {
                // Mojang writes "x86" for 32-bit only; this launcher never runs there.
                let ours = if env.arch == "aarch64" { "arm64" } else { "x86_64" };
                if a != ours {
                    return false;
                }
            }
            if let Some(v) = os.version.as_deref() {
                // Only the Windows 10/11 flavour ("^10\\.") appears in practice; anything else is treated as not matching.
                if !(env.os == "windows" && v.starts_with("^10")) {
                    return false;
                }
            }
        }
        // No optional launcher feature is offered (demo user, custom resolution, quick play): a rule that requires one never matches.
        self.features.as_ref().is_none_or(|f| f.values().all(|wanted| !wanted))
    }
}

/// Mojang semantics: no rules means allowed; otherwise the last matching rule decides, default deny.
pub fn allowed(rules: &[Rule], env: Env) -> bool {
    if rules.is_empty() {
        return true;
    }
    let mut ok = false;
    for r in rules {
        if r.matches(env) {
            ok = r.action == "allow";
        }
    }
    ok
}

// ---------------------------------------------------------------- libraries

#[derive(Debug, Clone, Deserialize)]
pub struct Artifact {
    pub path: Option<String>,
    pub url: String,
    pub sha1: Option<String>,
    pub size: Option<u64>,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct LibDownloads {
    pub artifact: Option<Artifact>,
    pub classifiers: Option<HashMap<String, Artifact>>,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct Extract {
    #[serde(default)]
    pub exclude: Vec<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Library {
    pub name: String,
    pub downloads: Option<LibDownloads>,
    /// Fabric / Ornithe style: a Maven base URL instead of `downloads`.
    pub url: Option<String>,
    pub sha1: Option<String>,
    pub sha256: Option<String>,
    pub sha512: Option<String>,
    pub size: Option<u64>,
    #[serde(default)]
    pub rules: Vec<Rule>,
    pub natives: Option<HashMap<String, String>>,
    pub extract: Option<Extract>,
}

/// One file a library contributes: a classpath jar or a jar of native libraries to extract.
#[derive(Debug, Clone, PartialEq)]
pub struct Resolved {
    /// Path under the instance `libraries/` folder.
    pub path: String,
    pub url: String,
    pub expect_sha1: Option<String>,
    pub expect_sha256: Option<String>,
    pub expect_sha512: Option<String>,
    pub size: Option<u64>,
    pub native: bool,
    pub exclude: Vec<String>,
    /// `group:artifact[:classifier]`: later duplicates of the same key are dropped (child profile wins).
    pub key: String,
    /// True when the metadata gave no hash: a Maven `.sha1` sidecar is tried before the download.
    pub sidecar_hash: bool,
}

impl Resolved {
    pub fn expect(&self) -> Expect {
        Expect { sha1: self.expect_sha1.clone(), sha256: self.expect_sha256.clone(), sha512: self.expect_sha512.clone(), size: self.size }
    }
}

/// `group:artifact:version[:classifier][@ext]` to its Maven repository path.
pub fn maven_path(name: &str, classifier: Option<&str>) -> Result<String> {
    let (coords, ext) = name.split_once('@').unwrap_or((name, "jar"));
    let parts: Vec<&str> = coords.split(':').collect();
    if parts.len() < 3 {
        return Err(Error::msg(format!("malformed library name {name:?}")));
    }
    let (group, artifact, version) = (parts[0].replace('.', "/"), parts[1], parts[2]);
    let classifier = classifier.or_else(|| parts.get(3).copied());
    let file = match classifier {
        Some(c) => format!("{artifact}-{version}-{c}.{ext}"),
        None => format!("{artifact}-{version}.{ext}"),
    };
    Ok(format!("{group}/{artifact}/{version}/{file}"))
}

/// A relative path from the network that stays below the folder it is joined to: no root, no drive or `:`, and no
/// empty, `.` or `..` component.
pub fn safe_rel_path(p: &str) -> bool {
    !p.contains(':') && p.split(['/', '\\']).all(|c| !matches!(c, "" | "." | ".."))
}

/// A single file or folder name from the network (a profile or asset index id).
pub fn safe_name(s: &str) -> bool {
    safe_rel_path(s) && !s.contains(['/', '\\'])
}

fn key_of(name: &str) -> String {
    let parts: Vec<&str> = name.split('@').next().unwrap_or(name).split(':').collect();
    match parts.get(3) {
        Some(c) => format!("{}:{}:{c}", parts[0], parts[1]),
        None => format!("{}:{}", parts[0], parts.get(1).unwrap_or(&"")),
    }
}

impl Library {
    pub fn resolve(&self, env: Env) -> Result<Vec<Resolved>> {
        if !allowed(&self.rules, env) {
            return Ok(vec![]);
        }
        let mut out = vec![];
        let dl = self.downloads.clone().unwrap_or_default();
        if let Some(a) = &dl.artifact {
            out.push(self.artifact_to_resolved(a, false, key_of(&self.name))?);
        } else if dl.classifiers.is_none() && self.natives.is_none() {
            // Maven-style entry (Fabric, Ornithe, other loaders).
            let base = self.url.clone().unwrap_or_else(|| "https://libraries.minecraft.net/".to_string());
            let path = maven_path(&self.name, None)?;
            let known = self.sha1.is_some() || self.sha256.is_some() || self.sha512.is_some();
            out.push(Resolved {
                url: format!("{}{}", if base.ends_with('/') { base } else { format!("{base}/") }, path),
                path,
                expect_sha1: self.sha1.clone(),
                expect_sha256: self.sha256.clone(),
                expect_sha512: self.sha512.clone(),
                size: self.size,
                native: false,
                exclude: vec![],
                key: key_of(&self.name),
                sidecar_hash: !known,
            });
        }
        if let (Some(natives), Some(classifiers)) = (&self.natives, &dl.classifiers) {
            if let Some(template) = natives.get(env.os) {
                let classifier = template.replace("${arch}", env.bits());
                if let Some(a) = classifiers.get(&classifier) {
                    let mut r = self.artifact_to_resolved(a, true, format!("{}:{classifier}", key_of(&self.name)))?;
                    r.exclude = self.extract.as_ref().map(|e| e.exclude.clone()).unwrap_or_default();
                    out.push(r);
                }
            }
        }
        if let Some(bad) = out.iter().find(|r| !safe_rel_path(&r.path)) {
            return Err(Error::msg(format!("library {} has an unsafe path {:?}", self.name, bad.path)));
        }
        Ok(out)
    }

    fn artifact_to_resolved(&self, a: &Artifact, native: bool, key: String) -> Result<Resolved> {
        let path = match &a.path {
            Some(p) => p.clone(),
            None => maven_path(&self.name, None)?,
        };
        Ok(Resolved {
            path,
            url: a.url.clone(),
            expect_sha1: a.sha1.clone(),
            expect_sha256: None,
            expect_sha512: None,
            size: a.size,
            native,
            exclude: vec![],
            key,
            sidecar_hash: false,
        })
    }
}

// ---------------------------------------------------------------- arguments

#[derive(Debug, Clone, Deserialize)]
#[serde(untagged)]
pub enum OneOrMany {
    One(String),
    Many(Vec<String>),
}

#[derive(Debug, Clone, Deserialize)]
#[serde(untagged)]
pub enum Arg {
    Plain(String),
    Ruled {
        #[serde(default)]
        rules: Vec<Rule>,
        value: OneOrMany,
    },
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct Arguments {
    #[serde(default)]
    pub game: Vec<Arg>,
    #[serde(default)]
    pub jvm: Vec<Arg>,
}

pub fn expand(args: &[Arg], env: Env) -> Vec<String> {
    let mut out = vec![];
    for a in args {
        match a {
            Arg::Plain(s) => out.push(s.clone()),
            Arg::Ruled { rules, value } if allowed(rules, env) => match value {
                OneOrMany::One(s) => out.push(s.clone()),
                OneOrMany::Many(v) => out.extend(v.iter().cloned()),
            },
            Arg::Ruled { .. } => {}
        }
    }
    out
}

/// Replaces every `${name}` found in `vars`; reports the names it could not resolve.
pub fn substitute(template: &str, vars: &HashMap<&str, String>) -> (String, Vec<String>) {
    let mut out = String::with_capacity(template.len());
    let mut missing = vec![];
    let mut rest = template;
    while let Some(start) = rest.find("${") {
        out.push_str(&rest[..start]);
        let after = &rest[start + 2..];
        match after.find('}') {
            Some(end) => {
                let name = &after[..end];
                match vars.get(name) {
                    Some(v) => out.push_str(v),
                    None => {
                        missing.push(name.to_string());
                        out.push_str(&rest[start..start + 3 + end]);
                    }
                }
                rest = &after[end + 1..];
            }
            None => {
                out.push_str(&rest[start..]);
                rest = "";
            }
        }
    }
    out.push_str(rest);
    (out, missing)
}

// ---------------------------------------------------------------- profile

#[derive(Debug, Clone, Deserialize)]
pub struct AssetIndexRef {
    pub id: String,
    pub sha1: String,
    pub size: u64,
    pub url: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct DownloadRef {
    pub sha1: String,
    pub size: u64,
    pub url: String,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct Downloads {
    pub client: Option<DownloadRef>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct JavaVersion {
    #[serde(rename = "majorVersion")]
    pub major: u32,
}

#[derive(Debug, Clone, Deserialize)]
pub struct LogFile {
    pub id: String,
    pub sha1: String,
    pub size: u64,
    pub url: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct LogClient {
    pub argument: String,
    pub file: LogFile,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Logging {
    pub client: Option<LogClient>,
}

#[derive(Debug, Clone, Deserialize, Default)]
pub struct Profile {
    #[serde(default)]
    pub id: String,
    #[serde(rename = "inheritsFrom")]
    pub inherits_from: Option<String>,
    #[serde(rename = "mainClass")]
    pub main_class: Option<String>,
    #[serde(rename = "minecraftArguments")]
    pub minecraft_arguments: Option<String>,
    pub arguments: Option<Arguments>,
    #[serde(default)]
    pub libraries: Vec<Library>,
    #[serde(rename = "assetIndex")]
    pub asset_index: Option<AssetIndexRef>,
    pub assets: Option<String>,
    pub downloads: Option<Downloads>,
    #[serde(rename = "javaVersion")]
    pub java_version: Option<JavaVersion>,
    pub logging: Option<Logging>,
    #[serde(rename = "type")]
    pub kind: Option<String>,
}

impl Profile {
    pub fn parse(bytes: &[u8], what: &str) -> Result<Profile> {
        serde_json::from_slice(bytes).map_err(|e| Error::json(what, e))
    }

    /// `child` on top of `self` (the parent): child libraries come first, JVM and game arguments are appended in order.
    pub fn merged_with(&self, child: &Profile) -> Profile {
        let mut args = Arguments::default();
        for p in [self, child] {
            if let Some(a) = &p.arguments {
                args.jvm.extend(a.jvm.iter().cloned());
                args.game.extend(a.game.iter().cloned());
            }
        }
        let mut libraries = child.libraries.clone();
        libraries.extend(self.libraries.iter().cloned());
        Profile {
            id: child.id.clone(),
            inherits_from: None,
            main_class: child.main_class.clone().or_else(|| self.main_class.clone()),
            minecraft_arguments: child.minecraft_arguments.clone().or_else(|| self.minecraft_arguments.clone()),
            arguments: if self.arguments.is_some() || child.arguments.is_some() { Some(args) } else { None },
            libraries,
            asset_index: child.asset_index.clone().or_else(|| self.asset_index.clone()),
            assets: child.assets.clone().or_else(|| self.assets.clone()),
            downloads: child.downloads.clone().or_else(|| self.downloads.clone()),
            java_version: child.java_version.clone().or_else(|| self.java_version.clone()),
            logging: child.logging.clone().or_else(|| self.logging.clone()),
            kind: child.kind.clone().or_else(|| self.kind.clone()),
        }
    }

    /// Every file the libraries contribute for this platform, first occurrence of a key wins.
    pub fn resolved_libraries(&self, env: Env) -> Result<Vec<Resolved>> {
        let mut seen = std::collections::HashSet::new();
        let mut out = vec![];
        for lib in &self.libraries {
            for r in lib.resolve(env)? {
                if seen.insert(r.key.clone()) {
                    out.push(r);
                }
            }
        }
        Ok(out)
    }
}

// ---------------------------------------------------------------- assets

#[derive(Debug, Deserialize)]
pub struct AssetIndex {
    pub objects: HashMap<String, AssetObject>,
}

#[derive(Debug, Deserialize)]
pub struct AssetObject {
    pub hash: String,
    pub size: u64,
}

/// 40 hexadecimal digits: the only shape a SHA-1 from Mojang or a Maven sidecar may have.
pub fn is_sha1(s: &str) -> bool {
    s.len() == 40 && s.bytes().all(|b| b.is_ascii_hexdigit())
}

impl AssetObject {
    /// `ab/abcdef...`: the object's path on the CDN and in `assets/objects`. `None` when the index gives something that
    /// is not a SHA-1 (it would otherwise be sliced or joined to a path as is).
    pub fn rel_path(&self) -> Option<String> {
        is_sha1(&self.hash).then(|| format!("{}/{}", &self.hash[..2], self.hash))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn asset_paths_need_a_real_sha1() {
        let ok = AssetObject { hash: "a94a8fe5ccb19ba61c4c0873d391e987982fbbd3".into(), size: 1 };
        assert_eq!(ok.rel_path().as_deref(), Some("a9/a94a8fe5ccb19ba61c4c0873d391e987982fbbd3"));
        for bad in ["", "ab", "../../../../etc/passwd/aaaaaaaaaaaaaaaaaaaaaaa", "é94a8fe5ccb19ba61c4c0873d391e987982fbbd"] {
            assert!(AssetObject { hash: bad.into(), size: 1 }.rel_path().is_none(), "{bad:?}");
        }
    }

    const WIN: Env = Env { os: "windows", arch: "x86_64" };
    const LIN: Env = Env { os: "linux", arch: "x86_64" };

    fn rules(json: &str) -> Vec<Rule> {
        serde_json::from_str(json).unwrap()
    }

    #[test]
    fn rules_follow_mojang_semantics() {
        assert!(allowed(&[], WIN));
        let only_osx = rules(r#"[{"action":"allow","os":{"name":"osx"}}]"#);
        assert!(!allowed(&only_osx, WIN));
        let not_osx = rules(r#"[{"action":"allow"},{"action":"disallow","os":{"name":"osx"}}]"#);
        assert!(allowed(&not_osx, WIN) && allowed(&not_osx, LIN));
        let demo = rules(r#"[{"action":"allow","features":{"is_demo_user":true}}]"#);
        assert!(!allowed(&demo, WIN));
        let arm = rules(r#"[{"action":"allow","os":{"name":"windows","arch":"arm64"}}]"#);
        assert!(!allowed(&arm, WIN));
        let w10 = rules(r#"[{"action":"allow","os":{"name":"windows","version":"^10\\."}}]"#);
        assert!(allowed(&w10, WIN) && !allowed(&w10, LIN));
    }

    #[test]
    fn maven_paths() {
        assert_eq!(maven_path("net.fabricmc:fabric-loader:0.20.1", None).unwrap(), "net/fabricmc/fabric-loader/0.20.1/fabric-loader-0.20.1.jar");
        assert_eq!(maven_path("org.lwjgl:lwjgl:3.3.3:natives-windows", None).unwrap(), "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-windows.jar");
        assert!(maven_path("broken", None).is_err());
        assert_eq!(key_of("org.lwjgl:lwjgl:3.3.3:natives-windows"), "org.lwjgl:lwjgl:natives-windows");
    }

    #[test]
    fn library_paths_must_stay_inside_libraries() {
        for ok in ["a/b/1/b-1.jar", "net/fabricmc/x.jar"] {
            assert!(safe_rel_path(ok), "{ok:?}");
        }
        for bad in ["", "/etc/x.jar", "\\\\host\\x.jar", "C:/x.jar", "C:x.jar", "a/../../x.jar", "a\\..\\x.jar", "a//b.jar", "./a.jar"] {
            assert!(!safe_rel_path(bad), "{bad:?}");
        }
        assert!(safe_name("fabric-loader-0.20.1-1.21.11") && !safe_name("a/b") && !safe_name("..") && !safe_name("c:x"));
        let lib = |json: &str| serde_json::from_str::<Library>(json).unwrap().resolve(WIN);
        assert!(lib(r#"{"name":"a:b:1","downloads":{"artifact":{"path":"../../evil.jar","url":"https://x/e.jar","sha1":"aa","size":1}}}"#).is_err());
        assert!(lib(r#"{"name":"a:..:1","url":"https://m/"}"#).is_err());
        assert!(lib(r#"{"name":"..:b:1","url":"https://m/"}"#).is_err());
    }

    #[test]
    fn legacy_natives_and_maven_libraries_resolve() {
        let lib: Library = serde_json::from_str(
            r#"{"name":"org.lwjgl.lwjgl:lwjgl-platform:2.9.4-nightly-20150209",
                "natives":{"windows":"natives-windows","linux":"natives-linux"},
                "extract":{"exclude":["META-INF/"]},
                "downloads":{"classifiers":{"natives-windows":{"path":"p/win.jar","url":"https://x/win.jar","sha1":"aa","size":3}}}}"#,
        )
        .unwrap();
        let r = lib.resolve(WIN).unwrap();
        assert_eq!(r.len(), 1);
        assert!(r[0].native && r[0].exclude == ["META-INF/"] && r[0].path == "p/win.jar");
        let fabric: Library =
            serde_json::from_str(r#"{"name":"net.ornithemc:calamus-intermediary-gen2:1.8.9","url":"https://maven.ornithemc.net/releases/"}"#).unwrap();
        let r = fabric.resolve(WIN).unwrap();
        assert_eq!(r[0].url, "https://maven.ornithemc.net/releases/net/ornithemc/calamus-intermediary-gen2/1.8.9/calamus-intermediary-gen2-1.8.9.jar");
        assert!(r[0].sidecar_hash);
    }

    #[test]
    fn merge_puts_child_libraries_first_and_dedupes() {
        let parent = Profile::parse(
            br#"{"id":"1.8.9","mainClass":"net.minecraft.client.main.Main","minecraftArguments":"--a ${x}","libraries":[{"name":"a:b:1","url":"https://m/"}]}"#,
            "p",
        )
        .unwrap();
        let child = Profile::parse(br#"{"id":"fabric-loader-0.20.1-1.8.9","inheritsFrom":"1.8.9-vanilla","mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient","arguments":{"jvm":["-Dx=1"],"game":[]},"libraries":[{"name":"a:b:2","url":"https://m/"},{"name":"c:d:1","url":"https://m/"}]}"#, "c").unwrap();
        let m = parent.merged_with(&child);
        assert_eq!(m.main_class.as_deref(), Some("net.fabricmc.loader.impl.launch.knot.KnotClient"));
        assert_eq!(m.minecraft_arguments.as_deref(), Some("--a ${x}"));
        let names: Vec<_> = m.resolved_libraries(WIN).unwrap().into_iter().map(|r| r.path).collect();
        assert_eq!(names, ["a/b/2/b-2.jar", "c/d/1/d-1.jar"]);
    }

    #[test]
    fn substitution_reports_unknown_names() {
        let vars = HashMap::from([("name", "Steve".to_string())]);
        let (s, missing) = substitute("--user ${name} --x ${nope} ${open", &vars);
        assert_eq!(s, "--user Steve --x ${nope} ${open");
        assert_eq!(missing, ["nope"]);
    }

    #[test]
    fn ruled_arguments_expand() {
        let args: Vec<Arg> = serde_json::from_str(r#"["-a",{"rules":[{"action":"allow","os":{"name":"windows"}}],"value":["-b","-c"]},{"rules":[{"action":"allow","os":{"name":"osx"}}],"value":"-d"}]"#).unwrap();
        assert_eq!(expand(&args, WIN), ["-a", "-b", "-c"]);
    }
}
