//! The async engine: owns the tokio runtime, runs install and launch jobs off the UI thread, and reports through
//! [`Reporter`]. One install at a time; `cancel` stops it through its `CancellationToken`.

use crate::accounts::Account;
use crate::error::{Error, Result};
use crate::events::{Event, Reporter};
use crate::instance::{self, InstallCtx};
use crate::launch;
use crate::matrix;
use crate::net::Fetcher;
use crate::paths::Dirs;
use crate::settings::Settings;
use std::sync::{Arc, Mutex};
use tokio::runtime::Runtime;
use tokio_util::sync::CancellationToken;
use tracing::Instrument;

pub struct Engine {
    rt: Runtime,
    dirs: Dirs,
    rep: Reporter,
    current: Arc<Mutex<Option<CancellationToken>>>,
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
        Ok(Engine { rt, dirs, rep, current: Arc::new(Mutex::new(None)) })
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
        self.rt.spawn(async move {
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

    /// Installs or repairs the instance of `version`. Ignored while another job runs.
    pub fn install(&self, version: &str, settings: Settings) {
        let Some(target) = matrix::find(version) else { return };
        let token = CancellationToken::new();
        match self.current.lock() {
            Ok(mut c) if c.is_none() => *c = Some(token.clone()),
            _ => return,
        }
        let (dirs, rep, current) = (self.dirs.clone(), self.rep.clone(), self.current.clone());
        let span = tracing::info_span!("instance", instance = %version);
        self.rt.spawn(
            async move {
                let result = match Fetcher::new(settings.concurrency, token, rep.clone()) {
                    Ok(fetcher) => instance::install(&InstallCtx { dirs: dirs.clone(), target, settings, fetcher, rep: rep.clone() }).await,
                    Err(e) => Err(e),
                };
                if let Err(e) = &result {
                    tracing::error!("install failed: {e}");
                }
                if let Ok(mut c) = current.lock() {
                    *c = None;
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
    }

    /// Builds the command line and starts the game detached. Reports `Launched` or `Failed`.
    pub fn play(&self, version: &str, account: Account, settings: Settings) {
        let (dirs, rep, version) = (self.dirs.clone(), self.rep.clone(), version.to_string());
        let span = tracing::info_span!("instance", instance = %version);
        self.rt.spawn(
            async move {
                let v = version.clone();
                let outcome = tokio::task::spawn_blocking(move || -> Result<(u32, std::path::PathBuf)> {
                    let plan = launch::build(&dirs, &v, &account, &settings)?;
                    let log = dirs.instance(&v).game_log();
                    tracing::info!("starting {} with {} arguments, log {}", plan.java.display(), plan.args.len(), log.display());
                    Ok((launch::spawn(&plan, &log)?, log))
                })
                .await
                .map_err(|e| Error::msg(format!("launch task failed: {e}")))
                .and_then(|r| r);
                match outcome {
                    Ok((pid, log)) => rep.send(Event::Launched { version, pid, log }),
                    Err(e) => {
                        tracing::error!("launch failed: {e}");
                        rep.send(Event::Failed { title: format!("Cannot start Minecraft {version}"), detail: e.to_string() });
                    }
                }
            }
            .instrument(span),
        );
    }
}
