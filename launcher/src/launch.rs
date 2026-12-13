//! Builds the game command line from the merged profile and starts the game as a detached process whose output goes
//! to a log file inside the instance.

use crate::accounts::Account;
use crate::error::{Error, Result};
use crate::instance::{load_profile, read_marker};
use crate::mojang::{expand, substitute, Env};
use crate::paths::Dirs;
use crate::settings::Settings;
use std::collections::HashMap;
use std::path::{Path, PathBuf};

#[derive(Debug, Clone)]
pub struct Plan {
    pub java: PathBuf,
    pub args: Vec<String>,
    pub cwd: PathBuf,
}

pub const LAUNCHER_NAME: &str = "skidded-launcher";

/// Pure construction: reads the instance files, touches nothing else.
pub fn build(dirs: &Dirs, version: &str, account: &Account, settings: &Settings) -> Result<Plan> {
    let env = Env::current();
    let inst = dirs.instance(version);
    let marker = read_marker(&inst).ok_or_else(|| Error::msg(format!("instance {version} is not installed")))?;
    let profile = load_profile(&inst, &marker)?;
    let libs = profile.resolved_libraries(env)?;
    let sep = env.classpath_separator();
    let mut classpath: Vec<String> = libs.iter().filter(|r| !r.native).map(|r| inst.libraries().join(&r.path).display().to_string()).collect();
    classpath.push(inst.version_jar(&marker.vanilla_id).display().to_string());

    let index = profile.asset_index.as_ref().ok_or_else(|| Error::msg("profile without asset index"))?;
    let natives = inst.natives().display().to_string();
    let vars: HashMap<&str, String> = HashMap::from([
        ("auth_player_name", account.name.clone()),
        ("auth_uuid", account.uuid.clone()),
        ("auth_access_token", "0".to_string()),
        ("auth_session", "0".to_string()),
        ("auth_xuid", "0".to_string()),
        ("clientid", "0".to_string()),
        ("user_type", "legacy".to_string()),
        ("user_properties", "{}".to_string()),
        ("version_name", marker.loader_id.clone()),
        ("version_type", profile.kind.clone().unwrap_or_else(|| "release".into())),
        ("game_directory", inst.game().display().to_string()),
        ("assets_root", inst.assets().display().to_string()),
        ("game_assets", inst.assets().display().to_string()),
        ("assets_index_name", index.id.clone()),
        ("natives_directory", natives.clone()),
        ("launcher_name", LAUNCHER_NAME.to_string()),
        ("launcher_version", env!("CARGO_PKG_VERSION").to_string()),
        ("classpath", classpath.join(sep)),
        ("classpath_separator", sep.to_string()),
        ("library_directory", inst.libraries().display().to_string()),
        ("primary_jar_name", format!("{}.jar", marker.vanilla_id)),
    ]);

    let mut jvm: Vec<String> = vec![format!("-Xmx{}G", settings.ram_gb), format!("-Xms{}M", 512.min(settings.ram_gb * 1024))];
    let mut templates = match &profile.arguments {
        Some(a) => expand(&a.jvm, env),
        None => vec![],
    };
    if !templates.iter().any(|t| t.contains("${natives_directory}")) {
        templates.push("-Djava.library.path=${natives_directory}".into());
    }
    if !templates.iter().any(|t| t.contains("${classpath}")) {
        templates.push("-cp".into());
        templates.push("${classpath}".into());
    }
    if let Some(log) = profile.logging.as_ref().and_then(|l| l.client.as_ref()) {
        let path = inst.assets().join("log_configs").join(&log.file.id).display().to_string();
        templates.push(log.argument.replace("${path}", &path));
    }
    let mut game: Vec<String> = match (&profile.arguments, &profile.minecraft_arguments) {
        (Some(a), _) if !a.game.is_empty() => expand(&a.game, env),
        (_, Some(legacy)) => legacy.split_whitespace().map(str::to_string).collect(),
        _ => vec![],
    };
    for t in templates.iter().chain(game.iter()) {
        let (_, missing) = substitute(t, &vars);
        for m in missing {
            tracing::warn!("launch template has an unresolved ${{{m}}} in {t:?}");
        }
    }
    let resolve = |list: &mut Vec<String>| {
        for a in list.iter_mut() {
            *a = substitute(a, &vars).0;
        }
    };
    resolve(&mut templates);
    resolve(&mut game);
    jvm.extend(templates);
    let main = profile.main_class.clone().ok_or_else(|| Error::msg("profile without mainClass"))?;
    let mut args = jvm;
    args.push(main);
    args.extend(game);
    Ok(Plan { java: PathBuf::from(&marker.java_exe), args, cwd: inst.game() })
}

/// Starts the game detached: it survives the launcher, and its stdout/stderr are written to `log`. The caller may wait
/// on the returned child to learn how the game ended.
pub fn spawn(plan: &Plan, log: &Path) -> Result<std::process::Child> {
    if let Some(p) = log.parent() {
        std::fs::create_dir_all(p).map_err(|e| Error::io(p, e))?;
    }
    // Keep the previous session's log next to the new one.
    if log.exists() {
        if let Err(e) = std::fs::rename(log, log.with_file_name("game.previous.log")) {
            tracing::warn!("cannot keep the previous game log {}: {e}", log.display());
        }
    }
    let out = std::fs::File::create(log).map_err(|e| Error::io(log, e))?;
    let err = out.try_clone().map_err(|e| Error::io(log, e))?;
    let mut cmd = std::process::Command::new(&plan.java);
    cmd.args(&plan.args).current_dir(&plan.cwd).stdin(std::process::Stdio::null()).stdout(out).stderr(err);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        const CREATE_NEW_PROCESS_GROUP: u32 = 0x0000_0200;
        cmd.creation_flags(CREATE_NO_WINDOW | CREATE_NEW_PROCESS_GROUP);
    }
    #[cfg(unix)]
    {
        use std::os::unix::process::CommandExt;
        cmd.process_group(0);
    }
    cmd.spawn().map_err(|e| Error::io(&plan.java, e))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::instance::Marker;
    use crate::paths::write_atomic;

    fn write(p: &Path, text: &str) {
        write_atomic(p, text.as_bytes()).unwrap();
    }

    fn fixture(dirs: &Dirs, legacy: bool) {
        let inst = dirs.instance("t");
        let vanilla = if legacy {
            r#"{"id":"t","mainClass":"net.minecraft.client.main.Main","minecraftArguments":"--username ${auth_player_name} --uuid ${auth_uuid} --gameDir ${game_directory} --assetsDir ${assets_root} --assetIndex ${assets_index_name}","assetIndex":{"id":"1.8","sha1":"a","size":1,"url":"u"},
              "libraries":[{"name":"a:b:1","downloads":{"artifact":{"path":"a/b/1/b-1.jar","url":"u","sha1":"x","size":1}}}]}"#
        } else {
            r#"{"id":"t","mainClass":"net.minecraft.client.main.Main","arguments":{"jvm":["-Djava.library.path=${natives_directory}","-cp","${classpath}"],"game":["--username","${auth_player_name}",{"rules":[{"action":"allow","features":{"is_demo_user":true}}],"value":"--demo"}]},"assetIndex":{"id":"12","sha1":"a","size":1,"url":"u"},"libraries":[]}"#
        };
        write(&inst.version_json("t"), vanilla);
        write(
            &inst.version_json("fabric-loader-0.20.1-t"),
            r#"{"id":"fabric-loader-0.20.1-t","inheritsFrom":"t","mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient","arguments":{"jvm":["-Dfabric.gameVersion=t"],"game":[]},"libraries":[{"name":"net.fabricmc:fabric-loader:0.20.1","url":"https://maven.fabricmc.net/"}]}"#,
        );
        let m = Marker {
            schema: 1,
            version: "t".into(),
            vanilla_id: "t".into(),
            loader_id: "fabric-loader-0.20.1-t".into(),
            java_major: 8,
            java_exe: "java".into(),
            managed_mods: vec![],
        };
        write(&inst.marker(), &serde_json::to_string(&m).unwrap());
    }

    fn account() -> Account {
        Account { name: "Steve_1".into(), uuid: crate::accounts::offline_uuid("Steve_1") }
    }

    #[test]
    fn modern_profile_orders_jvm_main_game() {
        let tmp = tempfile::tempdir().unwrap();
        let dirs = Dirs::at(tmp.path());
        fixture(&dirs, false);
        let plan = build(&dirs, "t", &account(), &Settings::default()).unwrap();
        let a = &plan.args;
        let main = a.iter().position(|x| x == "net.fabricmc.loader.impl.launch.knot.KnotClient").unwrap();
        let cp = a.iter().position(|x| x == "-cp").unwrap();
        assert!(a[0].starts_with("-Xmx") && cp < main);
        assert!(a[..main].iter().any(|x| x.starts_with("-Djava.library.path=") && x.ends_with("natives")));
        assert!(a[main + 1..].windows(2).any(|w| w[0] == "--username" && w[1] == "Steve_1"));
        assert!(!a.iter().any(|x| x == "--demo"), "feature-gated arguments are not offered");
        assert!(a[cp + 1].contains("fabric-loader-0.20.1.jar") && a[cp + 1].ends_with("t.jar"), "loader library first, game jar last: {}", a[cp + 1]);
        assert!(!a.iter().any(|x| x.contains("${")));
    }

    #[test]
    fn legacy_profile_gets_default_jvm_arguments() {
        let tmp = tempfile::tempdir().unwrap();
        let dirs = Dirs::at(tmp.path());
        fixture(&dirs, true);
        let plan = build(&dirs, "t", &account(), &Settings::default()).unwrap();
        let a = &plan.args;
        assert!(a.iter().any(|x| x.starts_with("-Djava.library.path=")) && a.iter().any(|x| x == "-cp"));
        let main = a.iter().position(|x| x == "net.fabricmc.loader.impl.launch.knot.KnotClient").unwrap();
        assert_eq!(a[main + 1], "--username");
        assert!(a[main..].iter().any(|x| x == "1.8"));
    }

    #[test]
    fn missing_instance_is_a_readable_error() {
        let tmp = tempfile::tempdir().unwrap();
        let e = build(&Dirs::at(tmp.path()), "1.8.9", &account(), &Settings::default()).unwrap_err();
        assert!(e.to_string().contains("not installed"));
    }
}
