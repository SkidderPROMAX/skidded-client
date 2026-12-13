//! The async engine: owns the tokio runtime, runs install and launch jobs off the UI thread, and reports through
//! [`Reporter`]. One install at a time; `cancel` stops it through its `CancellationToken`. A started game is watched
//! until it exits.

use crate::accounts::Account;
use crate::error::{Error, Result};
use crate::events::{Event, Reporter};
use crate::instance::{self, InstallCtx};
use crate::launch;
use crate::matrix;
use crate::net::Fetcher;
use crate::paths::Dirs;
use crate::settings::Settings;
use futures_util::FutureExt;
use std::collections::HashSet;
use std::panic::AssertUnwindSafe;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use tokio::runtime::Runtime;
use tokio_util::sync::CancellationToken;
use tracing::Instrument;

pub struct Engine {
    /// Always `Some` until drop, which takes it to shut it down without waiting.
    rt: Option<Runtime>,
    dirs: Dirs,
    rep: Reporter,
    current: Arc<Mutex<Option<CancellationToken>>>,
    running: Arc<Mutex<HashSet<String>>>,
}

impl Engine {
    pub fn new(dirs: Dirs, rep: Reporter) -> Result<Engine> {
        // Two workers: downloads are I/O bound, hashing and unpacking go to the blocking pool.
        let rt = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .thread_name("skidded-engine")
            .build()
            .map_err(|e| Error::msg(format!("cannot start the async runtime: {e}")))?;
        Ok(Engine { rt: Some(rt), dirs, rep, current: Arc::new(Mutex::new(None)), running: Arc::new(Mutex::new(HashSet::new())) })
    }

    fn rt(&self) -> &Runtime {
        self.rt.as_ref().expect("the runtime lives until the engine is dropped")
    }

    pub fn dirs(&self) -> &Dirs {
        &self.dirs
    }

    pub fn busy(&self) -> bool {
        self.current.lock().map(|c| c.is_some()).unwrap_or(false)
    }

    pub fn cancel(&self) {
        if let Ok(c) = self.current.lock() {
            if let Some(t) = c.as_ref() {
                tracing::info!("cancel requested");
                t.cancel();
            }
        }
    }

    /// Recomputes the state of one instance (file checks run on the blocking pool).
    pub fn refresh(&self, version: &str) {
        let (dirs, rep, version) = (self.dirs.clone(), self.rep.clone(), version.to_string());
        self.rt().spawn(async move {
            let v = version.clone();
            let state = tokio::task::spawn_blocking(move || instance::state(&dirs, &v)).await;
            if let Ok(state) = state {
                rep.send(Event::State { version, state });
            }
        });
    }

    pub fn refresh_all(&self) {
        for t in matrix::MATRIX {
            self.refresh(t.id);
        }
    }

    /// Versions whose game is starting or running: a second Play or an install on them is refused.
    pub fn running(&self, version: &str) -> bool {
        self.running.lock().map(|r| r.contains(version)).unwrap_or(false)
    }

    /// Installs or repairs the instance of `version`. Refused (with the reason) for an unknown version, while another
    /// install runs, or while that version's game is running. Once accepted, exactly one `Finished` follows, even if
    /// the install task panics.
    pub fn install(&self, version: &str, settings: Settings) -> Result<()> {
        let target = matrix::find(version).ok_or_else(|| Error::msg(format!("Minecraft {version} is not a supported version")))?;
        if self.running(version) {
            return Err(Error::msg(format!("Minecraft {version} is running: close the game before changing its files")));
        }
        let token = CancellationToken::new();
        match self.current.lock() {
            Ok(mut c) if c.is_none() => *c = Some(token.clone()),
            Ok(_) => return Err(Error::msg("another install is already running")),
            Err(_) => return Err(Error::msg("the install state is unavailable after an internal error")),
        }
        let (dirs, rep, current) = (self.dirs.clone(), self.rep.clone(), self.current.clone());
        let span = tracing::info_span!("instance", instance = %version);
        self.rt().spawn(
            async move {
                let job = async {
                    let fetcher = Fetcher::new(settings.concurrency, token, rep.clone())?;
                    instance::install(&InstallCtx { dirs: dirs.clone(), target, settings, fetcher, rep: rep.clone() }).await
                };
                let result = match AssertUnwindSafe(job).catch_unwind().await {
                    Ok(r) => r,
                    Err(panic) => Err(Error::msg(format!("internal error during the install: {}", panic_text(&*panic)))),
                };
                if let Err(e) = &result {
                    tracing::error!("install failed: {e}");
                }
                match current.lock() {
                    Ok(mut c) => *c = None,
                    Err(poisoned) => *poisoned.into_inner() = None,
                }
                let v = target.id.to_string();
                if let Ok(state) = tokio::task::spawn_blocking({
                    let (dirs, v) = (dirs.clone(), v.clone());
                    move || instance::state(&dirs, &v)
                })
                .await
                {
                    rep.send(Event::State { version: v.clone(), state });
                }
                rep.send(Event::Finished { version: v, result: result.map_err(|e| e.to_string()) });
            }
            .instrument(span),
        );
        Ok(())
    }

    /// Builds the command line and starts the game detached. Reports `Launched` or `Failed`, then `Exited` when the
    /// game ends. Refused while that version is already starting or running, or while an install runs.
    pub fn play(&self, version: &str, account: Account, settings: Settings) -> Result<()> {
        if matrix::find(version).is_none() {
            return Err(Error::msg(format!("Minecraft {version} is not a supported version")));
        }
        if self.busy() {
            return Err(Error::msg("an install is running: wait for it to finish"));
        }
        match self.running.lock() {
            Ok(mut r) if !r.contains(version) => {
                r.insert(version.to_string());
            }
            Ok(_) => return Err(Error::msg(format!("Minecraft {version} is already running"))),
            Err(_) => return Err(Error::msg("the launch state is unavailable after an internal error")),
        }
        let (dirs, rep, version, running) = (self.dirs.clone(), self.rep.clone(), version.to_string(), self.running.clone());
        let span = tracing::info_span!("instance", instance = %version);
        self.rt().spawn(
            async move {
                let v = version.clone();
                let started = tokio::task::spawn_blocking(move || -> Result<(std::process::Child, PathBuf)> {
                    let plan = launch::build(&dirs, &v, &account, &settings)?;
                    let log = dirs.instance(&v).game_log();
                    tracing::info!("starting {} with {} arguments, log {}", plan.java.display(), plan.args.len(), log.display());
                    Ok((launch::spawn(&plan, &log)?, log))
                })
                .await
                .map_err(|e| Error::msg(format!("launch task failed: {e}")))
                .and_then(|r| r);
                let (mut child, log) = match started {
                    Ok(x) => x,
                    Err(e) => {
                        tracing::error!("launch failed: {e}");
                        forget(&running, &version);
                        rep.send(Event::Failed { title: format!("Cannot start Minecraft {version}"), detail: e.to_string() });
                        return;
                    }
                };
                rep.send(Event::Launched { version: version.clone(), pid: child.id(), log: log.clone() });
                let code = tokio::task::spawn_blocking(move || child.wait()).await;
                let code = match code {
                    Ok(Ok(status)) => status.code(),
                    Ok(Err(e)) => {
                        tracing::warn!("cannot wait for the game process: {e}");
                        None
                    }
                    Err(e) => {
                        tracing::warn!("game watcher failed: {e}");
                        None
                    }
                };
                match code {
                    Some(0) => tracing::info!("the game exited normally"),
                    Some(c) => tracing::warn!("the game exited with code {c}, see {}", log.display()),
                    None => tracing::warn!("the game ended without an exit code, see {}", log.display()),
                }
                forget(&running, &version);
                rep.send(Event::Exited { version, code, log });
            }
            .instrument(span),
        );
        Ok(())
    }
}

impl Drop for Engine {
    /// A plain runtime drop waits for every blocking task, including the `child.wait()` of a running game: the launcher
    /// would hang until the game closes. The game itself is a detached process and keeps running.
    fn drop(&mut self) {
        if let Some(rt) = self.rt.take() {
            rt.shutdown_background();
        }
    }
}

fn forget(running: &Mutex<HashSet<String>>, version: &str) {
    match running.lock() {
        Ok(mut r) => r.remove(version),
        Err(poisoned) => poisoned.into_inner().remove(version),
    };
}

fn panic_text(panic: &(dyn std::any::Any + Send)) -> String {
    panic.downcast_ref::<&str>().map(|s| s.to_string()).or_else(|| panic.downcast_ref::<String>().cloned()).unwrap_or_else(|| "unknown panic".into())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn engine() -> (Engine, tokio::sync::mpsc::UnboundedReceiver<Event>, tempfile::TempDir) {
        let tmp = tempfile::tempdir().unwrap();
        let (rep, rx) = Reporter::silent();
        (Engine::new(Dirs::at(tmp.path()), rep).unwrap(), rx, tmp)
    }

    #[test]
    fn unknown_versions_are_refused_and_leave_the_engine_idle() {
        let (e, _rx, _tmp) = engine();
        assert!(e.install("1.12.2", Settings::default()).is_err());
        assert!(!e.busy());
        let acc = Account { name: "Steve_1".into(), uuid: crate::accounts::offline_uuid("Steve_1") };
        assert!(e.play("1.12.2", acc, Settings::default()).is_err());
        assert!(!e.running("1.12.2"));
    }

    #[test]
    fn a_failed_launch_reports_and_frees_the_version() {
        let (e, mut rx, _tmp) = engine();
        let acc = Account { name: "Steve_1".into(), uuid: crate::accounts::offline_uuid("Steve_1") };
        e.play("1.8.9", acc, Settings::default()).unwrap();
        match rx.blocking_recv() {
            Some(Event::Failed { detail, .. }) => assert!(detail.contains("not installed"), "{detail}"),
            other => panic!("expected Failed, got {other:?}"),
        }
        assert!(!e.running("1.8.9"));
    }

    #[test]
    fn a_running_version_refuses_play_and_install() {
        let (e, _rx, _tmp) = engine();
        e.running.lock().unwrap().insert("1.8.9".into());
        let acc = Account { name: "Steve_1".into(), uuid: crate::accounts::offline_uuid("Steve_1") };
        assert!(e.play("1.8.9", acc, Settings::default()).is_err());
        assert!(e.install("1.8.9", Settings::default()).is_err());
        assert!(!e.busy());
    }

    #[test]
    fn dropping_the_engine_does_not_wait_for_blocking_tasks() {
        let (e, _rx, _tmp) = engine();
        e.rt().spawn_blocking(|| std::thread::sleep(std::time::Duration::from_secs(30)));
        let t = std::time::Instant::now();
        drop(e);
        assert!(t.elapsed() < std::time::Duration::from_secs(5));
    }

    #[test]
    fn panics_become_errors() {
        let p: Box<dyn std::any::Any + Send> = Box::new("byte index 8 is out of bounds");
        assert_eq!(panic_text(&*p), "byte index 8 is out of bounds");
    }
}
