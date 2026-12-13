#![windows_subsystem = "windows"]
//! Skidded Launcher entry point: logging, data folder, window.

use eframe::egui;
use skidded_launcher::accounts::{self, Account};
use skidded_launcher::engine::Engine;
use skidded_launcher::events::{Event, Reporter};
use skidded_launcher::paths::Dirs;
use skidded_launcher::settings::Settings;
use skidded_launcher::ui::{App, H, W};
use skidded_launcher::{fx, logging, net};

fn main() -> eframe::Result {
    let args: Vec<String> = std::env::args().collect();
    let shot = args.iter().position(|a| a == "--screenshot").and_then(|i| args.get(i + 1).cloned());
    let demo = args.iter().any(|a| a == "--demo");
    let dirs = match args.iter().position(|a| a == "--data-dir").and_then(|i| args.get(i + 1)) {
        Some(p) => match std::path::absolute(p) {
            Ok(p) => Dirs::at(p),
            Err(e) => return fatal(&format!("invalid --data-dir {p:?}: {e}")),
        },
        None => match Dirs::discover() {
            Ok(d) => d,
            Err(e) => return fatal(&e.to_string()),
        },
    };
    net::init_tls();
    let ring = logging::init(&dirs);
    if let Some(i) = args.iter().position(|a| a == "--install") {
        return headless(&dirs, args.get(i + 1).map(String::as_str), None);
    }
    if let Some(i) = args.iter().position(|a| a == "--launch") {
        return headless(&dirs, args.get(i + 1).map(String::as_str), Some(args.get(i + 2).map(String::as_str).unwrap_or("Skidded")));
    }
    tracing::info!("Skidded Launcher {} starting, data folder {}", env!("CARGO_PKG_VERSION"), dirs.root().display());
    let opts = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default()
            .with_inner_size([W, H])
            .with_decorations(false)
            .with_transparent(true)
            .with_resizable(false)
            .with_title("Skidded Launcher")
            .with_icon(fx::window_icon()),
        centered: true,
        ..Default::default()
    };
    eframe::run_native(
        "Skidded Launcher",
        opts,
        Box::new(move |cc| match App::new(cc, dirs, ring, shot, demo) {
            Ok(app) => Ok(Box::new(app)),
            Err(e) => Err(e.to_string().into()),
        }),
    )
}

fn fatal(message: &str) -> eframe::Result {
    eprintln!("skidded-launcher: {message}");
    Err(eframe::Error::AppCreation(message.to_string().into()))
}

/// Developer mode without a window: `--install <version>` runs the install, `--launch <version> [name]` starts the game.
/// Progress goes to stdout (visible when the launcher is started from a terminal that redirects it).
fn headless(dirs: &Dirs, version: Option<&str>, play_as: Option<&str>) -> eframe::Result {
    let Some(version) = version else { return fatal("missing version argument") };
    let (tx, mut rx) = tokio::sync::mpsc::unbounded_channel();
    let engine = match Engine::new(dirs.clone(), Reporter::new(tx, std::sync::Arc::new(|| {}))) {
        Ok(e) => e,
        Err(e) => return fatal(&e.to_string()),
    };
    let settings = Settings::load(dirs);
    let accepted = match play_as {
        None => engine.install(version, settings),
        Some(name) if accounts::valid_name(name) => engine.play(version, Account { name: name.to_string(), uuid: accounts::offline_uuid(name) }, settings),
        Some(name) => return fatal(&format!("invalid player name {name:?}: 3 to 16 letters, digits or _")),
    };
    // A refused job sends no event: waiting for one would hang forever.
    if let Err(e) = accepted {
        return fatal(&e.to_string());
    }
    let mut next_pct = 0u64;
    while let Some(ev) = rx.blocking_recv() {
        match ev {
            Event::Phase { text, .. } => println!("{text}"),
            Event::Overall { done, total, .. } if total > 0 && done * 100 / total >= next_pct => {
                println!("  {}% ({} / {} bytes)", done * 100 / total, done, total);
                next_pct = done * 100 / total + 10;
            }
            Event::Finished { result: Ok(()), .. } => {
                println!("install finished");
                return Ok(());
            }
            Event::Finished { result: Err(e), .. } => return fatal(&e),
            Event::Launched { pid, log, .. } => {
                println!("started pid {pid}, log {}", log.display());
                return Ok(());
            }
            Event::Failed { title, detail } => return fatal(&format!("{title}: {detail}")),
            _ => {}
        }
    }
    Ok(())
}
