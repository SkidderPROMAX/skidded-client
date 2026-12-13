//! The window: a navigation rail and four pages. Home is the hero (procedural backdrop, player, version picker and the
//! big Play button with its progress), Versions lists the six versions as cards, Settings holds players, memory,
//! optimization mods and folders, Console shows the downloads and the filterable log. Painting helpers live in `fx`
//! and `art`. Every string shown here is ASCII (a test checks it), so Rajdhani always has the glyph.

mod art;

use crate::accounts::{self, Accounts};
use crate::engine::Engine;
use crate::events::{Event, InstanceState, Reporter};
use crate::fx::{self, Kind};
use crate::logging::Ring;
use crate::matrix::{Target, MATRIX};
use crate::paths::Dirs;
use crate::settings::{Settings, RAM_MAX_GB, RAM_MIN_GB};
use art::Icon;
use eframe::egui::{self, pos2, vec2, Align2, Color32, CornerRadius, Id, Order, Rect, Sense, Stroke, StrokeKind, UiBuilder};
use std::collections::{BTreeMap, HashMap, HashSet};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::sync::mpsc;

pub const W: f32 = 980.0;
pub const H: f32 = 716.0;
const BAR: f32 = 44.0;
const RAIL: f32 = 76.0;

/// What changed in this release, shown on the home page. Kept short: one line each.
const NEWS: [&str; 4] = [
    "Click GUI: Insert on 26.2, Right Shift on the others.",
    "Discord status with a Download button.",
    "Update button when a new client is out.",
    "Optimization mods for more versions, safer installs.",
];

struct FileRow {
    label: String,
    total: Option<u64>,
    bytes: u64,
}

#[derive(Default)]
struct Overall {
    done: u64,
    total: u64,
    files_done: u32,
    files_total: u32,
    rate: f64,
    sample: Option<(Instant, u64)>,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum Tone {
    Plain,
    Good,
    Warn,
    Bad,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum LogFilter {
    All,
    Warnings,
    Errors,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
enum Page {
    Home,
    Versions,
    Settings,
    Console,
}

/// A dropdown open over the window: where it hangs from, and the pass it was opened in (the click that opened it must
/// not also close it).
#[derive(Clone, Copy, PartialEq)]
enum Picker {
    Version(Rect, u64),
    Player(Rect, u64),
}

pub struct App {
    engine: Engine,
    rx: mpsc::UnboundedReceiver<Event>,
    ring: Ring,
    dirs: Dirs,
    settings: Settings,
    saved: Settings,
    accounts: Accounts,
    name_input: String,
    name_error: Option<String>,
    states: HashMap<String, InstanceState>,
    files: BTreeMap<u64, FileRow>,
    overall: Overall,
    /// Last thing that happened, shown under the Play button. `None`: a hint computed from the current state.
    status: Option<(String, Tone)>,
    busy_version: Option<String>,
    launching: Option<String>,
    running: HashSet<String>,
    error: Option<(String, String)>,
    log_filter: LogFilter,
    optimization_names: HashMap<String, Vec<String>>,
    icon: egui::TextureHandle,
    page: Page,
    picker: Option<Picker>,
    demo: bool,
    shot: Option<String>,
    started: Instant,
}

impl App {
    pub fn new(cc: &eframe::CreationContext<'_>, dirs: Dirs, ring: Ring, shot: Option<String>, demo: bool) -> Result<Self, crate::error::Error> {
        fx::setup(&cc.egui_ctx);
        let icon = fx::texture(&cc.egui_ctx, "icon", fx::LOGO_ICON);
        let (tx, rx) = mpsc::unbounded_channel();
        let ctx = cc.egui_ctx.clone();
        let rep = Reporter::new(tx, Arc::new(move || ctx.request_repaint()));
        let engine = Engine::new(dirs.clone(), rep)?;
        if !demo {
            engine.refresh_all();
        }
        let optimization_names = match crate::mods::load(&dirs) {
            Ok(f) => MATRIX.iter().map(|t| (t.id.to_string(), optimization_names(&f, t.id))).collect(),
            Err(e) => {
                tracing::warn!("{e}");
                HashMap::new()
            }
        };
        let settings = Settings::load(&dirs);
        // `--screenshot` with SKIDDED_PAGE=versions|settings|console captures another page (for the README and reviews).
        let page = match std::env::var("SKIDDED_PAGE").as_deref() {
            Ok("versions") => Page::Versions,
            Ok("settings") => Page::Settings,
            Ok("console") => Page::Console,
            _ => Page::Home,
        };
        let mut app = App {
            engine,
            rx,
            ring,
            saved: settings.clone(),
            settings,
            accounts: Accounts::load(&dirs),
            dirs,
            name_input: String::new(),
            name_error: None,
            states: HashMap::new(),
            files: BTreeMap::new(),
            overall: Overall::default(),
            status: None,
            busy_version: None,
            launching: None,
            running: HashSet::new(),
            error: None,
            log_filter: LogFilter::All,
            optimization_names,
            icon,
            page,
            picker: None,
            demo,
            shot,
            started: Instant::now(),
        };
        if demo {
            app.demo();
        }
        Ok(app)
    }

    /// Fills the window with a plausible install in progress, for screenshots. Nothing is downloaded or saved.
    fn demo(&mut self) {
        self.settings.version = "1.21.11".into();
        self.busy_version = Some("1.21.11".into());
        self.status = Some(("Downloading 4381 files (libraries, client, 4251 assets)".into(), Tone::Plain));
        self.overall = Overall { done: 211_000_000, total: 455_000_000, files_done: 1893, files_total: 4381, rate: 18.4e6, sample: None };
        for (i, (l, t, b)) in [
            ("lwjgl-3.3.3-natives-windows.jar", 112_000u64, 80_000u64),
            ("asset minecraft/sounds/ambient/cave/cave13.ogg", 2_400_000, 900_000),
            ("minecraft 1.21.11.jar", 31_152_600, 12_700_000),
        ]
        .iter()
        .enumerate()
        {
            self.files.insert(i as u64, FileRow { label: (*l).into(), total: Some(*t), bytes: *b });
        }
        self.states.insert("26.2".into(), InstanceState::Ready);
        self.states.insert("1.21.11".into(), InstanceState::Partial);
        self.states.insert("1.8.9".into(), InstanceState::Ready);
        self.running.insert("1.8.9".into());
        if self.accounts.accounts.is_empty() {
            let _ = self.accounts.add("Steve_2");
            let _ = self.accounts.add("Skidded");
        }
        tracing::info!("demo mode: nothing is downloaded or saved");
    }

    fn state_of(&self, v: &str) -> InstanceState {
        self.states.get(v).copied().unwrap_or(InstanceState::Absent)
    }

    fn busy(&self) -> bool {
        self.busy_version.is_some() || self.engine.busy()
    }

    fn drain(&mut self) {
        while let Ok(ev) = self.rx.try_recv() {
            match ev {
                Event::Phase { text, .. } => self.status = Some((text, Tone::Plain)),
                Event::FileStart { id, label, total } => {
                    self.files.insert(id, FileRow { label, total, bytes: 0 });
                }
                Event::FileBytes { id, bytes } => {
                    if let Some(f) = self.files.get_mut(&id) {
                        f.bytes = bytes;
                    }
                }
                Event::FileDone { id } => {
                    self.files.remove(&id);
                }
                Event::Overall { done, total, files_done, files_total } => {
                    let o = &mut self.overall;
                    match o.sample {
                        Some((t, b)) if t.elapsed().as_secs_f64() > 0.5 => {
                            let inst = done.saturating_sub(b) as f64 / t.elapsed().as_secs_f64();
                            o.rate = if o.rate == 0.0 { inst } else { o.rate * 0.6 + inst * 0.4 };
                            o.sample = Some((Instant::now(), done));
                        }
                        Some(_) => {}
                        None => o.sample = Some((Instant::now(), done)),
                    }
                    (o.done, o.total, o.files_done, o.files_total) = (done, total, files_done, files_total);
                }
                Event::State { version, state } => {
                    self.states.insert(version, state);
                }
                Event::Finished { result, version } => {
                    self.busy_version = None;
                    self.files.clear();
                    self.overall = Overall::default();
                    self.status = Some(match result {
                        Ok(()) => (format!("Minecraft {version} is installed and ready to play."), Tone::Good),
                        Err(e) if e == "cancelled" => ("Install cancelled. Files already downloaded are kept.".into(), Tone::Warn),
                        Err(e) => {
                            self.error = Some((format!("Install of Minecraft {version} failed"), e));
                            ("Install failed. Details are in the console.".into(), Tone::Bad)
                        }
                    });
                }
                Event::Launched { version, pid, .. } => {
                    self.launching = None;
                    self.running.insert(version.clone());
                    self.status = Some((format!("Minecraft {version} is running (process {pid})."), Tone::Good));
                }
                Event::Exited { version, code, log } => {
                    self.running.remove(&version);
                    self.status = Some(match code {
                        Some(0) => (format!("Minecraft {version} was closed."), Tone::Plain),
                        other => {
                            let how = other.map_or("without an exit code".to_string(), |c| format!("with exit code {c}"));
                            self.error =
                                Some((format!("Minecraft {version} stopped with an error"), format!("The game ended {how}.\n\nGame log: {}", log.display())));
                            (format!("Minecraft {version} stopped {how}."), Tone::Bad)
                        }
                    });
                }
                Event::Failed { title, detail } => {
                    self.launching = None;
                    self.status = Some(("Minecraft could not start. Details are in the console.".into(), Tone::Bad));
                    self.error = Some((title, detail));
                }
            }
        }
    }

    fn install(&mut self) {
        let v = self.settings.version.clone();
        match self.engine.install(&v, self.settings.clone()) {
            Ok(()) => {
                self.busy_version = Some(v);
                self.files.clear();
                self.overall = Overall::default();
                self.status = Some(("Preparing the install".into(), Tone::Plain));
            }
            Err(e) => self.error = Some(("Cannot start the install".into(), e.to_string())),
        }
    }

    fn play(&mut self) {
        let Some(acc) = self.accounts.current().cloned() else {
            self.name_error = Some("Add a player name first.".into());
            return;
        };
        let v = self.settings.version.clone();
        match self.engine.play(&v, acc, self.settings.clone()) {
            Ok(()) => {
                self.launching = Some(v.clone());
                self.status = Some((format!("Starting Minecraft {v}"), Tone::Plain));
            }
            Err(e) => self.error = Some(("Cannot start Minecraft".into(), e.to_string())),
        }
    }

    fn add_account(&mut self) {
        match self.accounts.add(&self.name_input.clone()) {
            Ok(_) => {
                self.name_input.clear();
                self.name_error = None;
                self.save_accounts();
            }
            Err(e) => self.name_error = Some(e.to_string()),
        }
    }

    fn save_accounts(&mut self) {
        if self.demo {
            return;
        }
        if let Err(e) = self.accounts.save(&self.dirs) {
            self.error = Some(("Cannot save the player list".into(), e.to_string()));
        }
    }

    /// Settings are written as soon as they change, once no mouse button is held (a slider drag writes once).
    fn save_settings_if_changed(&mut self, ctx: &egui::Context) {
        if self.settings == self.saved || self.demo || ctx.input(|i| i.pointer.any_down()) {
            return;
        }
        self.saved = self.settings.clone();
        if let Err(e) = self.settings.save(&self.dirs) {
            self.error = Some(("Cannot save the settings".into(), e.to_string()));
        }
    }

    /// What the status line says when nothing happened yet for the selected version.
    fn hint(&self, t: &Target) -> (String, Tone) {
        match (self.state_of(t.id), self.accounts.current()) {
            (_, _) if self.running.contains(t.id) => (format!("Minecraft {} is running.", t.id), Tone::Good),
            (InstanceState::Absent, _) => (format!("Minecraft {} is not installed yet.", t.id), Tone::Plain),
            (InstanceState::Partial, _) => ("Some files are missing or damaged. Repair downloads them again.".into(), Tone::Warn),
            (InstanceState::Outdated, _) => ("A new version is out: click Update.".into(), Tone::Warn),
            (InstanceState::Ready, None) => ("Add a player name to play.".into(), Tone::Warn),
            (InstanceState::Ready, Some(a)) => (format!("Ready to play as {}.", a.name), Tone::Plain),
        }
    }

    /// Status label and color of a version (running and installing win over the files on disk).
    fn version_status(&self, id: &str) -> (&'static str, Color32) {
        if self.running.contains(id) {
            ("Running", fx::ACCENT_HI)
        } else if self.busy_version.as_deref() == Some(id) {
            ("Installing", fx::ACCENT_HI)
        } else {
            let s = self.state_of(id);
            (s.label(), state_color(s))
        }
    }

    fn select_version(&mut self, id: &str) {
        if self.settings.version != id {
            self.settings.version = id.to_string();
            self.status = None;
        }
    }

    fn open(&mut self, what: &str, path: std::path::PathBuf) {
        if let Err(e) = open_folder(&path) {
            self.error = Some((format!("Cannot open the {what} folder"), format!("{}: {e}", path.display())));
        }
    }
}

fn optimization_names(f: &crate::mods::ModsFile, version: &str) -> Vec<String> {
    let pretty = |id: &str| match id {
        "lithium" => "Lithium".to_string(),
        "ferrite-core" | "ferritecore" => "FerriteCore".to_string(),
        "immediatelyfast" => "ImmediatelyFast".to_string(),
        "sodium" => "Sodium".to_string(),
        other => other.to_string(),
    };
    f.versions.get(version).map(|v| v.iter().filter(|m| m.role == "optimization").map(|m| pretty(&m.id)).collect()).unwrap_or_default()
}

pub fn bytes_text(b: u64) -> String {
    let f = b as f64;
    if f >= 1e9 {
        format!("{:.2} GB", f / 1e9)
    } else if f >= 1e6 {
        format!("{:.1} MB", f / 1e6)
    } else if f >= 1e3 {
        format!("{:.0} KB", f / 1e3)
    } else {
        format!("{b} B")
    }
}

fn tone_color(t: Tone) -> Color32 {
    match t {
        Tone::Plain => fx::MUTED,
        Tone::Good => fx::OK,
        Tone::Warn => fx::WARN,
        Tone::Bad => fx::ERROR,
    }
}

fn state_color(s: InstanceState) -> Color32 {
    match s {
        InstanceState::Absent => fx::DIM,
        InstanceState::Partial | InstanceState::Outdated => fx::WARN,
        InstanceState::Ready => fx::OK,
    }
}

/// The kind of combat a version stands for, as players call it.
fn era(id: &str) -> &'static str {
    match id {
        "1.8.9" => "Legacy PvP",
        "1.16.5" | "1.16.1" => "Classic PvP",
        _ => "Modern PvP",
    }
}

/// One line on what a version is good for, shown on its card.
fn blurb(id: &str) -> &'static str {
    match id {
        "26.2" => "The newest Minecraft, with the full Skidded module set.",
        "1.21.11" => "Current servers and modern combat with the attack cooldown.",
        "1.20.4" => "Modern servers that stayed on 1.20.",
        "1.16.5" => "Classic 1.16 servers, Nether update era.",
        "1.16.1" => "For servers locked to 1.16.1.",
        "1.8.9" => "Old combat without cooldown: Hypixel, practice servers, legacy PvP.",
        _ => "",
    }
}

/// Level and message of a log ring line (`"WARN message"`).
fn split_level(line: &str) -> (&str, &str) {
    line.split_once(' ').unwrap_or(("", line))
}

fn open_folder(path: &std::path::Path) -> std::io::Result<()> {
    std::fs::create_dir_all(path)?;
    let opener = if cfg!(windows) {
        "explorer"
    } else if cfg!(target_os = "macos") {
        "open"
    } else {
        "xdg-open"
    };
    std::process::Command::new(opener).arg(path).spawn().map(|_| ())
}

impl eframe::App for App {
    fn clear_color(&self, _: &egui::Visuals) -> [f32; 4] {
        [0.0, 0.0, 0.0, 0.0]
    }

    fn update(&mut self, ctx: &egui::Context, _: &mut eframe::Frame) {
        self.drain();
        let t = ctx.input(|i| i.time);
        self.screenshot(ctx);

        egui::CentralPanel::default().frame(egui::Frame::NONE).show(ctx, |ui| {
            let full = ui.max_rect();
            let painter = ui.painter().clone();
            fx::window_frame(&painter, full);
            let page = Rect::from_min_max(pos2(full.left() + RAIL, full.top() + BAR), full.max);
            if self.page == Page::Home {
                // The backdrop runs under the title bar too, so the window reads as one picture.
                let hero = Rect::from_min_max(pos2(full.left() + RAIL, full.top()), pos2(full.right(), full.top() + 470.0));
                art::backdrop(&painter.with_clip_rect(full.shrink(1.0)), hero, t);
            }
            self.rail(ui, Rect::from_min_max(pos2(full.left(), full.top() + BAR), pos2(full.left() + RAIL, full.bottom())));
            let bar = Rect::from_min_size(full.min, vec2(full.width(), BAR));
            if fx::title_bar(ui, bar, "Skidded Launcher", concat!("v", env!("CARGO_PKG_VERSION")), &self.icon) {
                ctx.send_viewport_cmd(egui::ViewportCommand::Close);
            }
            match self.page {
                Page::Home => self.home(ui, page, t),
                Page::Versions => self.versions_page(ui, page),
                Page::Settings => self.settings_page(ui, page),
                Page::Console => self.console_page(ui, page),
            }
            fx::window_border(&painter, full);
        });
        self.pickers(ctx);
        self.error_dialog(ctx);
        self.save_settings_if_changed(ctx);

        // Repaint only while something moves: an install, or the home backdrop while the window has focus (20 fps).
        if self.busy() {
            ctx.request_repaint_after(if self.overall.total == 0 { Duration::from_millis(33) } else { Duration::from_millis(500) });
        }
        if self.page == Page::Home && ctx.input(|i| i.focused) {
            ctx.request_repaint_after(Duration::from_millis(50));
        }
    }
}

impl App {
    /// `--screenshot <file>`: writes one frame to a PNG about a second after start, then exits.
    fn screenshot(&mut self, ctx: &egui::Context) {
        let Some(path) = self.shot.clone() else { return };
        ctx.request_repaint();
        if self.started.elapsed() > Duration::from_millis(1200) && !ctx.data(|d| d.get_temp::<bool>(Id::new("shot-asked")).unwrap_or(false)) {
            ctx.data_mut(|d| d.insert_temp(Id::new("shot-asked"), true));
            ctx.send_viewport_cmd(egui::ViewportCommand::Screenshot(Default::default()));
        }
        let img = ctx.input(|i| i.events.iter().find_map(|e| if let egui::Event::Screenshot { image, .. } = e { Some(image.clone()) } else { None }));
        if let Some(img) = img {
            let raw: Vec<u8> = img.pixels.iter().flat_map(|c| c.to_srgba_unmultiplied()).collect();
            if let Err(e) = image::save_buffer(&path, &raw, img.width() as u32, img.height() as u32, image::ColorType::Rgba8) {
                eprintln!("cannot write {path}: {e}");
                std::process::exit(1);
            }
            std::process::exit(0);
        }
    }

    // ------------------------------------------------------------ navigation rail

    fn rail(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        p.rect_filled(rect, CornerRadius { sw: 12, ..Default::default() }, Color32::from_rgb(13, 14, 19));
        p.line_segment([rect.right_top(), rect.right_bottom() - vec2(0.0, 1.0)], Stroke::new(1.0_f32, fx::BORDER));
        let items = [
            (Page::Home, Icon::Home, "Home"),
            (Page::Versions, Icon::Versions, "Versions"),
            (Page::Settings, Icon::Settings, "Settings"),
            (Page::Console, Icon::Console, "Console"),
        ];
        for (i, (pg, icon, label)) in items.into_iter().enumerate() {
            let cell = Rect::from_min_size(pos2(rect.left() + 8.0, rect.top() + 14.0 + i as f32 * 66.0), vec2(RAIL - 16.0, 58.0));
            let r = ui.interact(cell, Id::new(("nav", label)), Sense::click()).on_hover_text(label);
            let sel = self.page == pg;
            if sel {
                p.rect_filled(cell, CornerRadius::same(10), fx::RAISED);
                p.rect_filled(Rect::from_min_size(pos2(rect.left(), cell.top() + 14.0), vec2(3.0, 30.0)), CornerRadius::same(2), fx::ACCENT);
            } else if r.hovered() {
                p.rect_filled(cell, CornerRadius::same(10), Color32::from_rgb(20, 22, 29));
                ui.ctx().set_cursor_icon(egui::CursorIcon::PointingHand);
            }
            fx::focus_ring(&p, &r, cell);
            let color = if sel {
                fx::TEXT
            } else if r.hovered() {
                fx::MUTED
            } else {
                fx::DIM
            };
            art::icon(&p, icon, cell.center() - vec2(0.0, 8.0), if sel { fx::ACCENT_HI } else { color });
            p.text(cell.center() + vec2(0.0, 16.0), Align2::CENTER_CENTER, label, fx::body(12.5), color);
            if label == "Console" && !self.files.is_empty() {
                p.circle_filled(cell.right_top() + vec2(-12.0, 12.0), 4.0, fx::ACCENT_HI);
            }
            if r.clicked() {
                self.page = pg;
                self.picker = None;
            }
        }
        // The current player, at the bottom: a click opens the player list.
        if let Some(a) = self.accounts.current().cloned() {
            let face = Rect::from_center_size(pos2(rect.center().x, rect.bottom() - 34.0), vec2(36.0, 36.0));
            art::avatar(&p, face, &a.name);
            let r = ui.interact(face, Id::new("rail-player"), Sense::click()).on_hover_text(format!("Playing as {}", a.name));
            if r.clicked() {
                self.page = Page::Settings;
            }
        }
    }

    // ------------------------------------------------------------ home

    fn home(&mut self, ui: &mut egui::Ui, page: Rect, t: f64) {
        let p = ui.painter().clone();
        let x = page.left() + 40.0;
        let title = fx::tracked(&p, pos2(x - 2.0, page.top() + 74.0), Align2::LEFT_CENTER, "SKIDDED", fx::strong(76.0), fx::TEXT);
        fx::tracked(&p, pos2(x, title.bottom() + 6.0), Align2::LEFT_CENTER, "CLIENT", fx::strong(22.0), fx::ACCENT_HI);
        p.text(
            pos2(x, title.bottom() + 40.0),
            Align2::LEFT_CENTER,
            "One launcher, six Minecraft versions: 1.8.9 to 26.2.",
            fx::body(fx::BODY + 1.0),
            fx::MUTED,
        );
        // Version badge in the hero corner.
        let target: &Target = crate::matrix::find(&self.settings.version).unwrap_or(&MATRIX[0]);
        let badge = fx::size_of(&p, era(target.id), fx::strong(fx::SMALL));
        let b = Rect::from_min_size(pos2(page.right() - 40.0 - badge.x - 24.0, page.top() + 28.0), vec2(badge.x + 24.0, 28.0));
        art::glass(&p, b, 14);
        p.text(b.center() + vec2(0.0, 1.0), Align2::CENTER_CENTER, era(target.id), fx::strong(fx::SMALL), fx::ACCENT_HI);

        let dock = Rect::from_min_max(pos2(x, page.top() + 252.0), pos2(page.right() - 40.0, page.top() + 372.0));
        self.dock(ui, dock, t);

        let cards_top = dock.bottom() + 22.0;
        let w = (page.right() - 40.0 - x - 2.0 * 14.0) / 3.0;
        let card = |i: f32| Rect::from_min_size(pos2(x + i * (w + 14.0), cards_top), vec2(w, page.bottom() - 22.0 - cards_top));
        self.news_card(ui, card(0.0));
        self.performance_card(ui, card(1.0));
        self.activity_card(ui, card(2.0), t);
    }

    /// The play dock: player, version picker, status, progress and the big button.
    fn dock(&mut self, ui: &mut egui::Ui, rect: Rect, t: f64) {
        let p = ui.painter().clone();
        art::glass(&p, rect, 14);
        let target: &Target = crate::matrix::find(&self.settings.version).unwrap_or(&MATRIX[0]);
        let v = target.id;
        let state = self.state_of(v);
        let busy = self.busy();
        let installing_this = self.busy_version.as_deref() == Some(v);
        let running = self.running.contains(v);
        let launching = self.launching.as_deref() == Some(v);
        let pass = ui.ctx().cumulative_pass_nr();

        // Player block.
        let pl = Rect::from_min_size(rect.min + vec2(18.0, 20.0), vec2(220.0, 52.0));
        if let Some(a) = self.accounts.current().cloned() {
            let r = ui.interact(pl, Id::new("dock-player"), Sense::click()).on_hover_text("Switch or add a player");
            if r.hovered() {
                p.rect_filled(pl.expand(4.0), CornerRadius::same(10), Color32::from_rgba_unmultiplied(255, 255, 255, 10));
                ui.ctx().set_cursor_icon(egui::CursorIcon::PointingHand);
            }
            fx::focus_ring(&p, &r, pl);
            art::avatar(&p, Rect::from_min_size(pl.min, vec2(52.0, 52.0)), &a.name);
            fx::text_fit(&p, pl.min + vec2(66.0, 16.0), Align2::LEFT_CENTER, &a.name, fx::strong(fx::TITLE), fx::TEXT, 130.0);
            p.text(pl.min + vec2(66.0, 38.0), Align2::LEFT_CENTER, "Offline account", fx::body(fx::SMALL), fx::DIM);
            art::icon(&p, Icon::Chevron, pl.right_center() - vec2(10.0, 0.0), fx::MUTED);
            if r.clicked() {
                self.picker = Some(Picker::Player(pl, pass));
            }
        } else {
            // No player yet: the name field sits right here, where Play needs it.
            let field_r = Rect::from_min_size(pl.min + vec2(0.0, 6.0), vec2(150.0, 36.0));
            let add_r = Rect::from_min_size(pos2(field_r.right() + 8.0, field_r.top()), vec2(62.0, 36.0));
            let fr = fx::field(ui, field_r, Id::new("dock-name"), &mut self.name_input, "Player name", 16, |c| c.is_ascii_alphanumeric() || c == '_');
            if fr.changed() {
                self.name_error = None;
            }
            let submitted = fr.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) && !self.name_input.is_empty();
            if fx::button(ui, add_r, Id::new("dock-add"), "Add", Kind::Secondary, accounts::valid_name(&self.name_input), fx::strong(fx::SMALL)).clicked()
                || submitted
            {
                self.add_account();
            }
            let (note, color) = match &self.name_error {
                Some(e) => (e.as_str(), fx::ERROR),
                None => ("3 to 16 letters, digits or _", fx::DIM),
            };
            fx::text_fit(&p, pos2(field_r.left(), field_r.bottom() + 12.0), Align2::LEFT_CENTER, note, fx::body(13.0), color, 230.0);
        }

        // Version picker.
        let vp = Rect::from_min_size(pos2(pl.right() + 26.0, pl.top()), vec2(220.0, 52.0));
        p.line_segment([pos2(vp.left() - 13.0, rect.top() + 22.0), pos2(vp.left() - 13.0, rect.bottom() - 22.0)], Stroke::new(1.0_f32, fx::BORDER_HI));
        let vr = ui.interact(vp, Id::new("dock-version"), if busy { Sense::hover() } else { Sense::click() });
        let vr = if busy { vr.on_hover_text("Wait for the install to finish") } else { vr.on_hover_text("Choose the Minecraft version") };
        if vr.hovered() && !busy {
            p.rect_filled(vp.expand(4.0), CornerRadius::same(10), Color32::from_rgba_unmultiplied(255, 255, 255, 10));
            ui.ctx().set_cursor_icon(egui::CursorIcon::PointingHand);
        }
        fx::focus_ring(&p, &vr, vp);
        fx::caps(&p, vp.min + vec2(12.0, 12.0), Align2::LEFT_CENTER, "Version", fx::DIM);
        p.text(vp.min + vec2(12.0, 36.0), Align2::LEFT_CENTER, format!("Minecraft {v}"), fx::strong(fx::TITLE), fx::TEXT);
        let (label, color) = self.version_status(v);
        p.circle_filled(pos2(vp.right() - 50.0, vp.top() + 12.0), 3.5, color);
        p.text(pos2(vp.right() - 42.0, vp.top() + 12.0), Align2::LEFT_CENTER, label, fx::body(13.0), color);
        art::icon(&p, Icon::Chevron, pos2(vp.right() - 12.0, vp.top() + 36.0), fx::MUTED);
        if vr.clicked() {
            self.picker = Some(Picker::Version(vp, pass));
        }

        // Main button and its secondary action.
        let (bw, bh) = (210.0, 56.0);
        let primary = Rect::from_min_size(pos2(rect.right() - 20.0 - bw, rect.center().y - bh / 2.0 - 6.0), vec2(bw, bh));
        let small = Rect::from_min_size(pos2(primary.left() - 12.0 - 46.0, primary.top() + 5.0), vec2(46.0, 46.0));
        let (label, enabled) = if installing_this {
            ("Installing", false)
        } else if launching {
            ("Starting", false)
        } else if running {
            ("Running", false)
        } else {
            match state {
                InstanceState::Absent => ("Install", !busy),
                InstanceState::Partial => ("Repair", !busy),
                InstanceState::Outdated => ("Update", !busy),
                InstanceState::Ready => ("Play", !busy && self.accounts.current().is_some()),
            }
        };
        if enabled {
            art::button_glow(&p, primary, (0.5 + 0.5 * (t as f32 * 2.2).sin()).clamp(0.0, 1.0));
        }
        let pr = fx::button(ui, primary, Id::new("primary"), label, Kind::Primary, enabled, fx::strong(26.0));
        let pr = match (state, enabled, self.accounts.current().is_some()) {
            (InstanceState::Ready, false, false) => pr.on_hover_text("Add a player name first."),
            (_, false, _) if busy && !installing_this => pr.on_hover_text("Another install is running."),
            _ => pr,
        };
        if pr.clicked() {
            match state {
                InstanceState::Ready => self.play(),
                _ => self.install(),
            }
        }
        if busy {
            if fx::button(ui, small, Id::new("cancel"), "X", Kind::Danger, true, fx::strong(fx::TITLE))
                .on_hover_text("Cancel the install. Finished files are kept.")
                .clicked()
            {
                self.engine.cancel();
                self.status = Some(("Cancelling".into(), Tone::Warn));
            }
        } else if state == InstanceState::Ready && !running && !launching {
            let r = fx::button(ui, small, Id::new("check"), "", Kind::Secondary, true, fx::body(fx::BODY));
            art::icon(&p, Icon::Refresh, small.center(), if r.hovered() { fx::TEXT } else { fx::MUTED });
            if r.on_hover_text("Check files: verify everything and download what is missing or damaged.").clicked() {
                self.install();
            }
        }

        // Status line and progress along the bottom of the dock.
        let sx = vp.left() + 12.0;
        let (status, tone) = self.status.clone().unwrap_or_else(|| self.hint(target));
        let right = small.left() - 18.0;
        fx::text_fit(&p, pos2(sx, rect.bottom() - 26.0), Align2::LEFT_CENTER, &status, fx::body(fx::SMALL), tone_color(tone), right - sx);
        if busy {
            let o = &self.overall;
            let frac = (o.total > 0).then(|| (o.done as f32 / o.total as f32).min(1.0));
            fx::progress(&p, Rect::from_min_max(pos2(rect.left() + 18.0, rect.bottom() - 9.0), pos2(rect.right() - 18.0, rect.bottom() - 6.0)), frac, t);
            if let Some(f) = frac {
                p.text(
                    pos2(primary.center().x, primary.bottom() + 12.0),
                    Align2::CENTER_CENTER,
                    format!("{:.0}%  |  {}/s", f * 100.0, bytes_text(o.rate as u64)),
                    fx::body(13.0),
                    fx::MUTED,
                );
            }
        }
    }

    fn news_card(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        art::glass(&p, rect, 12);
        fx::caps(&p, rect.min + vec2(18.0, 22.0), Align2::LEFT_CENTER, concat!("New in ", env!("CARGO_PKG_VERSION")), fx::ACCENT_HI);
        let mut y = rect.top() + 50.0;
        for line in NEWS {
            p.circle_filled(pos2(rect.left() + 22.0, y), 2.5, fx::ACCENT);
            let g = p.layout(line.to_string(), fx::body(fx::SMALL), fx::TEXT, rect.width() - 52.0);
            let h = g.size().y;
            p.galley(pos2(rect.left() + 34.0, y - 9.0), g, fx::TEXT);
            y += h + 9.0;
            if y > rect.bottom() - 14.0 {
                break;
            }
        }
        let _ = ui;
    }

    fn performance_card(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        art::glass(&p, rect, 12);
        fx::caps(&p, rect.min + vec2(18.0, 22.0), Align2::LEFT_CENTER, "Performance", fx::ACCENT_HI);
        let body = Rect::from_min_max(rect.min + vec2(18.0, 46.0), rect.max - vec2(18.0, 16.0));
        self.memory_and_mods(ui, body);
    }

    /// Memory slider and the optimization switch, shared by the home card and the settings page.
    fn memory_and_mods(&mut self, ui: &mut egui::Ui, body: Rect) {
        let p = ui.painter().clone();
        let y = body.top() + 6.0;
        p.text(pos2(body.left(), y), Align2::LEFT_CENTER, "Memory", fx::body(fx::BODY), fx::TEXT);
        p.text(pos2(body.right(), y), Align2::RIGHT_CENTER, format!("{} GB", self.settings.ram_gb), fx::strong(fx::BODY), fx::TEXT);
        let sr = fx::slider(
            ui,
            Rect::from_min_max(pos2(body.left() + 6.0, y + 16.0), pos2(body.right() - 6.0, y + 34.0)),
            Id::new(("ram", body.left() as i32)),
            &mut self.settings.ram_gb,
            RAM_MIN_GB,
            RAM_MAX_GB,
        );
        sr.on_hover_text(format!("Maximum heap given to the game, {RAM_MIN_GB} to {RAM_MAX_GB} GB. 4 GB suits most setups."));

        let ty = y + 60.0;
        p.text(pos2(body.left(), ty), Align2::LEFT_CENTER, "Optimization mods", fx::body(fx::BODY), fx::TEXT);
        let names = self.optimization_names.get(&self.settings.version).cloned().unwrap_or_default();
        let sub = if names.is_empty() { format!("None available for {}", self.settings.version) } else { names.join(", ") };
        let g = p.layout(sub, fx::body(13.5), fx::DIM, body.width());
        p.galley(pos2(body.left(), ty + 12.0), g, fx::DIM);
        let before = self.settings.optimization_mods;
        let sw = fx::switch(
            ui,
            Rect::from_min_size(pos2(body.right() - 40.0, ty - 11.0), vec2(40.0, 22.0)),
            Id::new(("optimization", body.left() as i32)),
            &mut self.settings.optimization_mods,
        );
        sw.on_hover_text("Installed next to the client. A change applies at the next install or file check.");
        if self.settings.optimization_mods != before && self.state_of(&self.settings.version) == InstanceState::Ready {
            let what = if self.settings.optimization_mods { "added" } else { "removed" };
            self.status = Some((format!("Optimization mods will be {what} at the next file check."), Tone::Warn));
        }
    }

    /// Downloads while an install runs; otherwise the versions at a glance.
    fn activity_card(&mut self, ui: &mut egui::Ui, rect: Rect, t: f64) {
        let p = ui.painter().clone();
        art::glass(&p, rect, 12);
        if self.busy() {
            fx::caps(&p, rect.min + vec2(18.0, 22.0), Align2::LEFT_CENTER, "Downloading", fx::ACCENT_HI);
            let body = Rect::from_min_max(rect.min + vec2(18.0, 44.0), rect.max - vec2(18.0, 14.0));
            self.download_rows(&p, body, t);
            return;
        }
        fx::caps(&p, rect.min + vec2(18.0, 22.0), Align2::LEFT_CENTER, "Your versions", fx::ACCENT_HI);
        let installed = MATRIX.iter().filter(|tg| self.state_of(tg.id) == InstanceState::Ready).count();
        fx::caps(&p, pos2(rect.right() - 18.0, rect.top() + 22.0), Align2::RIGHT_CENTER, &format!("{installed} / {} ready", MATRIX.len()), fx::DIM);
        let mut pick = None;
        for (i, tg) in MATRIX.iter().enumerate() {
            let row = Rect::from_min_size(pos2(rect.left() + 10.0, rect.top() + 40.0 + i as f32 * 25.0), vec2(rect.width() - 20.0, 24.0));
            if row.bottom() > rect.bottom() - 6.0 {
                break;
            }
            let r = ui.interact(row, Id::new(("glance", tg.id)), if self.busy() { Sense::hover() } else { Sense::click() });
            let sel = self.settings.version == tg.id;
            if sel || r.hovered() {
                p.rect_filled(
                    row,
                    CornerRadius::same(6),
                    if sel { fx::ACCENT.gamma_multiply(0.22) } else { Color32::from_rgba_unmultiplied(255, 255, 255, 8) },
                );
            }
            let (label, color) = self.version_status(tg.id);
            p.text(row.left_center() + vec2(8.0, 1.0), Align2::LEFT_CENTER, tg.id, fx::strong(fx::SMALL + 1.0), if sel { fx::TEXT } else { fx::MUTED });
            p.circle_filled(pos2(row.right() - 96.0, row.center().y), 3.5, color);
            p.text(pos2(row.right() - 88.0, row.center().y + 1.0), Align2::LEFT_CENTER, label, fx::body(13.5), color);
            if r.clicked() {
                pick = Some(tg.id);
            }
        }
        if let Some(id) = pick {
            self.select_version(id);
        }
    }

    fn download_rows(&self, p: &egui::Painter, body: Rect, t: f64) {
        let o = &self.overall;
        let mut y = body.top() + 6.0;
        if o.total > 0 {
            p.text(pos2(body.left(), y), Align2::LEFT_CENTER, format!("{} of {}", bytes_text(o.done), bytes_text(o.total)), fx::strong(fx::BODY), fx::TEXT);
            if o.rate > 0.0 {
                p.text(pos2(body.right(), y), Align2::RIGHT_CENTER, format!("{}/s", bytes_text(o.rate as u64)), fx::strong(fx::BODY), fx::TEXT);
            }
            y += 14.0;
            fx::progress(p, Rect::from_min_max(pos2(body.left(), y), pos2(body.right(), y + 3.0)), Some((o.done as f32 / o.total as f32).min(1.0)), t);
            y += 16.0;
        }
        if o.files_total > 0 {
            p.text(pos2(body.left(), y), Align2::LEFT_CENTER, format!("{} / {} files", o.files_done, o.files_total), fx::body(13.5), fx::DIM);
            y += 20.0;
        }
        if self.files.is_empty() {
            p.text(pos2(body.left(), y), Align2::LEFT_CENTER, "Waiting for the next files", fx::body(fx::SMALL), fx::DIM);
            return;
        }
        let rows = ((body.bottom() - y) / 21.0).floor().max(0.0) as usize;
        for f in self.files.values().take(rows) {
            let size = match f.total {
                Some(t) => format!("{} / {}", bytes_text(f.bytes), bytes_text(t)),
                None => bytes_text(f.bytes),
            };
            let sr = p.text(pos2(body.right(), y), Align2::RIGHT_CENTER, size, fx::body(13.5), fx::MUTED);
            fx::text_fit(p, pos2(body.left(), y), Align2::LEFT_CENTER, &f.label, fx::body(13.5), fx::TEXT, sr.left() - body.left() - 10.0);
            y += 21.0;
        }
    }

    // ------------------------------------------------------------ dropdowns

    fn pickers(&mut self, ctx: &egui::Context) {
        let Some(picker) = self.picker else { return };
        let pass = ctx.cumulative_pass_nr();
        let (anchor, opened, rows) = match picker {
            Picker::Version(a, o) => (a, o, MATRIX.len()),
            Picker::Player(a, o) => (a, o, self.accounts.accounts.len() + 1),
        };
        let row_h = 38.0;
        let w = anchor.width().max(250.0);
        let panel = Rect::from_min_size(anchor.left_bottom() + vec2(-4.0, 10.0), vec2(w, rows as f32 * row_h + 16.0));
        let mut close = ctx.input(|i| i.key_pressed(egui::Key::Escape));
        let mut select_version = None;
        let mut select_player = None;
        let mut remove_player = None;
        let mut manage = false;
        egui::Area::new(Id::new("picker")).order(Order::Foreground).fixed_pos(panel.min).show(ctx, |ui| {
            let bg = ui.allocate_rect(panel, Sense::click());
            let p = ui.painter().clone();
            p.rect_filled(panel.expand(6.0), CornerRadius::same(16), Color32::from_black_alpha(60));
            p.rect_filled(panel, CornerRadius::same(12), Color32::from_rgb(20, 21, 30));
            p.rect_stroke(panel, CornerRadius::same(12), Stroke::new(1.0_f32, fx::BORDER_HI), StrokeKind::Inside);
            for i in 0..rows {
                let row = Rect::from_min_size(panel.min + vec2(8.0, 8.0 + i as f32 * row_h), vec2(w - 16.0, row_h - 2.0));
                let r = ui.interact(row, Id::new(("pick", i)), Sense::click());
                if r.hovered() {
                    p.rect_filled(row, CornerRadius::same(8), fx::RAISED);
                    ctx.set_cursor_icon(egui::CursorIcon::PointingHand);
                }
                match picker {
                    Picker::Version(..) => {
                        let Some(tg) = MATRIX.get(i) else { continue };
                        let sel = self.settings.version == tg.id;
                        if sel {
                            p.rect_filled(Rect::from_min_size(row.min + vec2(0.0, 9.0), vec2(3.0, row.height() - 18.0)), CornerRadius::same(2), fx::ACCENT);
                        }
                        p.text(row.left_center() + vec2(14.0, 1.0), Align2::LEFT_CENTER, tg.id, fx::strong(fx::BODY), fx::TEXT);
                        p.text(row.left_center() + vec2(86.0, 1.0), Align2::LEFT_CENTER, era(tg.id), fx::body(13.5), fx::DIM);
                        let (label, color) = self.version_status(tg.id);
                        p.circle_filled(pos2(row.right() - 84.0, row.center().y), 3.5, color);
                        p.text(pos2(row.right() - 76.0, row.center().y + 1.0), Align2::LEFT_CENTER, label, fx::body(13.5), color);
                        if r.clicked() {
                            select_version = Some(tg.id);
                        }
                    }
                    Picker::Player(..) => {
                        if let Some(a) = self.accounts.accounts.get(i) {
                            let sel = self.accounts.selected.as_deref() == Some(a.uuid.as_str());
                            art::avatar(&p, Rect::from_center_size(row.left_center() + vec2(22.0, 0.0), vec2(26.0, 26.0)), &a.name);
                            p.text(
                                row.left_center() + vec2(44.0, 1.0),
                                Align2::LEFT_CENTER,
                                &a.name,
                                if sel { fx::strong(fx::BODY) } else { fx::body(fx::BODY) },
                                if sel { fx::TEXT } else { fx::MUTED },
                            );
                            let del = Rect::from_center_size(row.right_center() - vec2(18.0, 0.0), vec2(26.0, 26.0));
                            let dr = ui.interact(del, Id::new(("pick-del", i)), Sense::click()).on_hover_text(format!("Remove {}", a.name));
                            if r.hovered() || dr.hovered() {
                                let s = Stroke::new(1.3_f32, if dr.hovered() { fx::ERROR } else { fx::DIM });
                                let c = del.center();
                                p.line_segment([c + vec2(-4.0, -4.0), c + vec2(4.0, 4.0)], s);
                                p.line_segment([c + vec2(-4.0, 4.0), c + vec2(4.0, -4.0)], s);
                            }
                            if dr.clicked() {
                                remove_player = Some(a.uuid.clone());
                            } else if r.clicked() {
                                select_player = Some(a.uuid.clone());
                            }
                        } else {
                            p.text(row.left_center() + vec2(14.0, 1.0), Align2::LEFT_CENTER, "+  Add or manage players", fx::body(fx::BODY), fx::ACCENT_HI);
                            if r.clicked() {
                                manage = true;
                            }
                        }
                    }
                }
            }
            if bg.clicked_elsewhere() && pass != opened {
                close = true;
            }
        });
        if let Some(id) = select_version {
            self.select_version(id);
            close = true;
        }
        if let Some(u) = select_player {
            self.accounts.selected = Some(u);
            self.save_accounts();
            close = true;
        }
        if let Some(u) = remove_player {
            self.accounts.remove(&u);
            self.save_accounts();
            if self.accounts.accounts.is_empty() {
                close = true;
            }
        }
        if manage {
            self.page = Page::Settings;
            close = true;
        }
        if close {
            self.picker = None;
        }
    }

    // ------------------------------------------------------------ versions

    fn page_title(p: &egui::Painter, page: Rect, title: &str, sub: &str) {
        fx::tracked(p, pos2(page.left() + 32.0, page.top() + 40.0), Align2::LEFT_CENTER, title, fx::strong(34.0), fx::TEXT);
        p.text(pos2(page.left() + 32.0, page.top() + 70.0), Align2::LEFT_CENTER, sub, fx::body(fx::BODY), fx::MUTED);
    }

    fn versions_page(&mut self, ui: &mut egui::Ui, page: Rect) {
        let p = ui.painter().clone();
        Self::page_title(&p, page, "VERSIONS", "Pick the Minecraft you play. Each one is installed in its own folder.");
        let busy = self.busy();
        let (x0, top) = (page.left() + 32.0, page.top() + 100.0);
        let gap = 16.0;
        let w = (page.right() - 32.0 - x0 - 2.0 * gap) / 3.0;
        let h = (page.bottom() - 24.0 - top - gap) / 2.0;
        let mut pick = None;
        let mut act = None;
        for (i, tg) in MATRIX.iter().enumerate() {
            let card = Rect::from_min_size(pos2(x0 + (i % 3) as f32 * (w + gap), top + (i / 3) as f32 * (h + gap)), vec2(w, h));
            let sel = self.settings.version == tg.id;
            let r = ui.interact(card, Id::new(("vcard", tg.id)), if busy { Sense::hover() } else { Sense::click() });
            p.rect_filled(card, CornerRadius::same(14), if sel { Color32::from_rgb(24, 22, 40) } else { fx::PANEL });
            if sel {
                art::glow(&p.with_clip_rect(card), card.right_top() + vec2(-30.0, 30.0), w * 0.8, fx::ACCENT.gamma_multiply(0.22));
            }
            let border = if sel {
                fx::ACCENT
            } else if r.hovered() && !busy {
                fx::BORDER_HI
            } else {
                fx::BORDER
            };
            p.rect_stroke(card, CornerRadius::same(14), Stroke::new(if sel { 1.5_f32 } else { 1.0 }, border), StrokeKind::Inside);
            fx::focus_ring(&p, &r, card);
            fx::caps(&p, card.min + vec2(20.0, 26.0), Align2::LEFT_CENTER, era(tg.id), if sel { fx::ACCENT_HI } else { fx::DIM });
            fx::tracked(&p, card.min + vec2(18.0, 66.0), Align2::LEFT_CENTER, tg.id, fx::strong(40.0), fx::TEXT);
            let loader = if tg.loader == crate::matrix::Loader::Ornithe { "Ornithe Fabric" } else { "Fabric" };
            p.text(card.min + vec2(20.0, 102.0), Align2::LEFT_CENTER, format!("{loader}  |  Java {}", tg.java), fx::body(fx::SMALL), fx::MUTED);
            p.text(card.min + vec2(20.0, 122.0), Align2::LEFT_CENTER, format!("{}  |  {}", tg.renderer, tg.mappings), fx::body(13.0), fx::DIM);
            let g = p.layout(blurb(tg.id).to_string(), fx::body(fx::SMALL), fx::MUTED, card.width() - 40.0);
            p.galley(card.min + vec2(20.0, 142.0), g, fx::MUTED);
            let (label, color) = self.version_status(tg.id);
            p.circle_filled(pos2(card.right() - 92.0, card.top() + 26.0), 4.0, color);
            p.text(pos2(card.right() - 84.0, card.top() + 27.0), Align2::LEFT_CENTER, label, fx::body(fx::SMALL), color);
            let state = self.state_of(tg.id);
            let b = Rect::from_min_size(pos2(card.left() + 18.0, card.bottom() - 54.0), vec2(card.width() - 36.0, 38.0));
            let (blabel, kind) = match state {
                _ if self.running.contains(tg.id) => ("Running", Kind::Secondary),
                InstanceState::Absent => ("Install", Kind::Primary),
                InstanceState::Partial => ("Repair", Kind::Primary),
                InstanceState::Outdated => ("Update", Kind::Primary),
                InstanceState::Ready if sel => ("Selected", Kind::Secondary),
                InstanceState::Ready => ("Select", Kind::Secondary),
            };
            let enabled = !busy && !self.running.contains(tg.id) && !(state == InstanceState::Ready && sel);
            if fx::button(ui, b, Id::new(("vbtn", tg.id)), blabel, kind, enabled, fx::strong(fx::BODY)).clicked() {
                act = Some((tg.id, state));
            }
            if r.clicked() {
                pick = Some(tg.id);
            }
        }
        if let Some(id) = pick {
            self.select_version(id);
        }
        if let Some((id, state)) = act {
            self.select_version(id);
            if state != InstanceState::Ready {
                self.install();
            }
        }
    }

    // ------------------------------------------------------------ settings

    fn settings_page(&mut self, ui: &mut egui::Ui, page: Rect) {
        let p = ui.painter().clone();
        Self::page_title(&p, page, "SETTINGS", "Players, memory, optimization mods and folders. Changes are saved at once.");
        let (x0, top) = (page.left() + 32.0, page.top() + 100.0);
        let col = (page.right() - 32.0 - x0 - 16.0) / 2.0;
        let players = Rect::from_min_size(pos2(x0, top), vec2(col, page.bottom() - 24.0 - top));
        self.players_panel(ui, players);
        let game = Rect::from_min_size(pos2(x0 + col + 16.0, top), vec2(col, 210.0));
        let body = fx::panel(&p, game, "Game");
        self.memory_and_mods(ui, body);
        let folders = Rect::from_min_max(pos2(game.left(), game.bottom() + 16.0), pos2(game.right(), players.bottom()));
        let fb = fx::panel(&p, folders, "Folders");
        let v = self.settings.version.clone();
        let entries = [
            ("Game folder", format!("Minecraft {v}: saves, screenshots, resource packs"), self.dirs.instance(&v).game()),
            ("Launcher data", "Players, settings, versions and Java".to_string(), self.dirs.root().to_path_buf()),
            ("Launcher logs", "What the launcher did, for bug reports".to_string(), self.dirs.logs()),
        ];
        for (i, (name, sub, path)) in entries.into_iter().enumerate() {
            let y = fb.top() + 4.0 + i as f32 * 52.0;
            if y + 40.0 > fb.bottom() + 8.0 {
                break;
            }
            p.text(pos2(fb.left(), y + 10.0), Align2::LEFT_CENTER, name, fx::body(fx::BODY), fx::TEXT);
            fx::text_fit(&p, pos2(fb.left(), y + 30.0), Align2::LEFT_CENTER, &sub, fx::body(13.5), fx::DIM, fb.width() - 110.0);
            let b = Rect::from_min_size(pos2(fb.right() - 92.0, y + 2.0), vec2(92.0, 34.0));
            if fx::button(ui, b, Id::new(("open", i)), "Open", Kind::Secondary, true, fx::strong(fx::SMALL)).on_hover_text(path.display().to_string()).clicked()
            {
                self.open(&name.to_lowercase(), path);
            }
        }
    }

    fn players_panel(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        let body = fx::panel(&p, rect, "Players");
        if !self.accounts.accounts.is_empty() {
            let n = self.accounts.accounts.len();
            fx::caps(&p, pos2(rect.right() - 16.0, rect.top() + 20.0), Align2::RIGHT_CENTER, &format!("{n} saved"), fx::DIM);
        }
        let field_r = Rect::from_min_max(pos2(body.left(), body.bottom() - 36.0), pos2(body.right() - 80.0, body.bottom()));
        let add_r = Rect::from_min_max(pos2(field_r.right() + 8.0, field_r.top()), pos2(body.right(), field_r.bottom()));
        let note_y = field_r.top() - 14.0;
        let list = Rect::from_min_max(body.min, pos2(body.right(), note_y - 14.0));

        let mut select = None;
        let mut remove = None;
        if self.accounts.accounts.is_empty() {
            p.text(list.left_top() + vec2(0.0, 6.0), Align2::LEFT_TOP, "No player yet.", fx::body(fx::BODY), fx::MUTED);
            p.text(list.left_top() + vec2(0.0, 28.0), Align2::LEFT_TOP, "Type a name below, then press Enter.", fx::body(fx::SMALL), fx::DIM);
        } else {
            ui.scope_builder(UiBuilder::new().max_rect(list), |ui| {
                egui::ScrollArea::vertical().id_salt("players").auto_shrink([false, false]).show(ui, |ui| {
                    ui.spacing_mut().item_spacing.y = 4.0;
                    for a in &self.accounts.accounts {
                        let sel = self.accounts.selected.as_deref() == Some(a.uuid.as_str());
                        let (row, r) = ui.allocate_exact_size(vec2(ui.available_width(), 42.0), Sense::click());
                        let del = Rect::from_center_size(row.right_center() - vec2(18.0, 0.0), vec2(26.0, 26.0));
                        let dr = ui.interact(del, Id::new(("remove", &a.uuid)), Sense::click()).on_hover_text(format!("Remove {}", a.name));
                        let r = r.on_hover_text(if sel { "Selected player".to_string() } else { format!("Play as {}", a.name) });
                        let p = ui.painter();
                        if sel {
                            p.rect_filled(row, CornerRadius::same(8), fx::RAISED);
                            p.rect_filled(Rect::from_min_size(row.min + vec2(0.0, 8.0), vec2(3.0, row.height() - 16.0)), CornerRadius::same(1), fx::ACCENT);
                        } else if r.hovered() || dr.hovered() {
                            p.rect_filled(row, CornerRadius::same(8), Color32::from_rgb(22, 24, 31));
                        }
                        fx::focus_ring(p, &r, row.shrink(1.0));
                        art::avatar(p, Rect::from_center_size(row.left_center() + vec2(26.0, 0.0), vec2(28.0, 28.0)), &a.name);
                        let font = if sel { fx::strong(fx::BODY) } else { fx::body(fx::BODY) };
                        p.text(row.left_center() + vec2(50.0, 1.0), Align2::LEFT_CENTER, &a.name, font, if sel { fx::TEXT } else { fx::MUTED });
                        if dr.hovered() || r.hovered() || dr.has_focus() {
                            if dr.hovered() {
                                p.rect_filled(del, CornerRadius::same(5), Color32::from_rgb(60, 24, 32));
                            }
                            fx::focus_ring(p, &dr, del);
                            let (c, s) = (del.center(), Stroke::new(1.3_f32, if dr.hovered() { fx::ERROR } else { fx::MUTED }));
                            p.line_segment([c + vec2(-4.0, -4.0), c + vec2(4.0, 4.0)], s);
                            p.line_segment([c + vec2(-4.0, 4.0), c + vec2(4.0, -4.0)], s);
                        }
                        if dr.clicked() {
                            remove = Some(a.uuid.clone());
                        } else if r.clicked() {
                            select = Some(a.uuid.clone());
                        }
                    }
                });
            });
        }
        if let Some(u) = select {
            self.accounts.selected = Some(u);
            self.save_accounts();
        }
        if let Some(u) = remove {
            self.accounts.remove(&u);
            self.save_accounts();
        }

        let (note, color) = match &self.name_error {
            Some(e) => (e.as_str(), fx::ERROR),
            None => ("3 to 16 characters: letters, digits or _", fx::DIM),
        };
        fx::text_fit(&p, pos2(body.left(), note_y), Align2::LEFT_CENTER, note, fx::body(fx::SMALL), color, body.width());
        let fr = fx::field(ui, field_r, Id::new("new-player"), &mut self.name_input, "New player name", 16, |c| c.is_ascii_alphanumeric() || c == '_');
        if fr.changed() {
            self.name_error = None;
        }
        let ready = accounts::valid_name(&self.name_input);
        let submitted = fr.lost_focus() && ui.input(|i| i.key_pressed(egui::Key::Enter)) && !self.name_input.is_empty();
        if fx::button(ui, add_r, Id::new("add-player"), "Add", Kind::Secondary, ready, fx::strong(fx::SMALL)).clicked() || submitted {
            self.add_account();
            if submitted && self.name_error.is_none() {
                fr.request_focus();
            }
        }
    }

    // ------------------------------------------------------------ console

    fn console_page(&mut self, ui: &mut egui::Ui, page: Rect) {
        let p = ui.painter().clone();
        Self::page_title(&p, page, "CONSOLE", "Downloads in progress and everything the launcher logged.");
        let (x0, top) = (page.left() + 32.0, page.top() + 100.0);
        let x1 = page.right() - 32.0;
        let dl = Rect::from_min_max(pos2(x0, top), pos2(x1, top + 150.0));
        let body = fx::panel(&p, dl, "Downloads");
        if self.busy() {
            self.download_rows(&p, body, ui.input(|i| i.time));
        } else {
            p.text(pos2(body.left(), body.top() + 8.0), Align2::LEFT_CENTER, "No download in progress.", fx::body(fx::SMALL), fx::DIM);
        }
        self.log_panel(ui, Rect::from_min_max(pos2(x0, dl.bottom() + 16.0), pos2(x1, page.bottom() - 24.0)));
    }

    fn log_panel(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        let body = fx::panel(&p, rect, "Log");
        let lines: Vec<String> = self.ring.lock().map(|r| r.iter().cloned().collect()).unwrap_or_default();
        let warns = lines.iter().filter(|l| split_level(l).0 == "WARN").count();
        let errors = lines.iter().filter(|l| split_level(l).0 == "ERROR").count();

        // Header, right to left: Open folder, Copy, then the filters.
        let cy = rect.top() + 20.0;
        let mut right = rect.right() - 12.0;
        let font = fx::body(fx::SMALL);
        let mut place = |w: f32, gap: f32| {
            let r = Rect::from_min_max(pos2(right - w, cy - 12.0), pos2(right, cy + 12.0));
            right -= w + gap;
            r
        };
        let open_r = place(fx::size_of(&p, "Open folder", font.clone()).x + 20.0, 6.0);
        let copy_r = place(fx::size_of(&p, "Copy", font.clone()).x + 20.0, 16.0);
        let filters =
            [(LogFilter::Errors, format!("Errors {errors}")), (LogFilter::Warnings, format!("Warnings {warns}")), (LogFilter::All, "All".to_string())];
        let mut chip_rects = vec![];
        for (f, label) in &filters {
            chip_rects.push((*f, place(fx::size_of(&p, label, font.clone()).x + 18.0, 4.0), label.clone()));
        }
        for (f, r, label) in chip_rects {
            if fx::chip(ui, r, Id::new(("log-filter", label.split(' ').next().unwrap_or(""))), &label, self.log_filter == f) {
                self.log_filter = f;
            }
        }
        let shown: Vec<&String> = lines
            .iter()
            .filter(|l| match self.log_filter {
                LogFilter::All => true,
                LogFilter::Warnings => matches!(split_level(l).0, "WARN" | "ERROR"),
                LogFilter::Errors => split_level(l).0 == "ERROR",
            })
            .collect();
        if fx::button(ui, copy_r, Id::new("log-copy"), "Copy", Kind::Secondary, !shown.is_empty(), font.clone()).on_hover_text("Copy the lines shown").clicked()
        {
            ui.ctx().copy_text(shown.iter().map(|s| s.as_str()).collect::<Vec<_>>().join("\n"));
        }
        if fx::button(ui, open_r, Id::new("log-open"), "Open folder", Kind::Secondary, true, font).on_hover_text("Open the launcher log folder").clicked() {
            self.open("log", self.dirs.logs());
        }

        let inner = Rect::from_min_max(pos2(rect.left() + 8.0, body.top() - 4.0), pos2(rect.right() - 6.0, rect.bottom() - 8.0));
        p.rect_filled(inner, CornerRadius::same(5), fx::BG);
        ui.scope_builder(UiBuilder::new().max_rect(inner.shrink2(vec2(8.0, 4.0))), |ui| {
            egui::ScrollArea::vertical().id_salt("log").stick_to_bottom(true).auto_shrink([false, false]).show(ui, |ui| {
                ui.spacing_mut().item_spacing.y = 1.0;
                if shown.is_empty() {
                    ui.label(egui::RichText::new("Nothing to show.").monospace().color(fx::DIM));
                }
                for l in &shown {
                    let (level, msg) = split_level(l);
                    let color = match level {
                        "ERROR" => fx::ERROR,
                        "WARN" => fx::WARN,
                        _ => fx::MUTED,
                    };
                    ui.add(egui::Label::new(egui::RichText::new(format!("{level:<5} {msg}")).monospace().color(color)).truncate());
                }
            });
        });
    }

    fn error_dialog(&mut self, ctx: &egui::Context) {
        let Some((title, detail)) = self.error.clone() else { return };
        let screen = ctx.screen_rect();
        let mut close = ctx.input(|i| i.key_pressed(egui::Key::Escape));
        egui::Area::new(Id::new("dialog")).order(Order::Foreground).fixed_pos(screen.min).show(ctx, |ui| {
            ui.allocate_rect(screen, Sense::click()); // swallows clicks meant for the window behind
            let p = ui.painter().clone();
            p.rect_filled(screen, CornerRadius::same(12), Color32::from_black_alpha(170));
            let w = 520.0;
            let text = p.layout(detail.clone(), fx::body(fx::BODY), fx::TEXT, w - 48.0);
            let h = 24.0 + 28.0 + 14.0 + text.size().y.min(300.0) + 24.0 + 38.0 + 20.0;
            let d = Rect::from_center_size(screen.center(), vec2(w, h));
            p.rect_filled(d, CornerRadius::same(12), fx::PANEL);
            p.rect_stroke(d, CornerRadius::same(12), Stroke::new(1.0_f32, fx::BORDER_HI), StrokeKind::Inside);
            p.rect_filled(Rect::from_min_size(d.min + vec2(0.0, 18.0), vec2(3.0, 28.0)), CornerRadius::same(1), fx::ERROR);
            fx::text_fit(&p, pos2(d.left() + 24.0, d.top() + 32.0), Align2::LEFT_CENTER, &title, fx::strong(fx::TITLE), fx::TEXT, w - 48.0);
            p.with_clip_rect(Rect::from_min_size(d.min + vec2(24.0, 60.0), vec2(w - 48.0, 300.0))).galley(d.min + vec2(24.0, 60.0), text, fx::TEXT);
            let close_r = Rect::from_min_size(pos2(d.right() - 24.0 - 110.0, d.bottom() - 20.0 - 38.0), vec2(110.0, 38.0));
            let copy_r = Rect::from_min_size(pos2(close_r.left() - 10.0 - 140.0, close_r.top()), vec2(140.0, 38.0));
            if fx::button(ui, copy_r, Id::new("dialog-copy"), "Copy details", Kind::Secondary, true, fx::strong(fx::SMALL)).clicked() {
                ui.ctx().copy_text(format!("{title}\n{detail}"));
            }
            if fx::button(ui, close_r, Id::new("dialog-close"), "Close", Kind::Primary, true, fx::strong(fx::SMALL)).clicked() {
                close = true;
            }
        });
        if close {
            self.error = None;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn window_strings_are_ascii() {
        // Rajdhani has no glyph outside its Latin set: anything else would be drawn by a fallback font or as a box.
        for (name, src) in [
            ("ui/mod.rs", include_str!("mod.rs")),
            ("ui/art.rs", include_str!("art.rs")),
            ("events.rs", include_str!("../events.rs")),
            ("accounts.rs", include_str!("../accounts.rs")),
        ] {
            if let Some((i, line)) = src.lines().enumerate().find(|(_, l)| !l.is_ascii() && !l.trim_start().starts_with("//")) {
                panic!("{name}:{} has a non-ASCII character: {line}", i + 1);
            }
        }
    }

    #[test]
    fn sizes_levels_and_eras() {
        assert_eq!(bytes_text(999), "999 B");
        assert_eq!(bytes_text(455_000_000), "455.0 MB");
        assert_eq!(bytes_text(1_200_000_000), "1.20 GB");
        assert_eq!(split_level("WARN the game exited with code 1"), ("WARN", "the game exited with code 1"));
        assert_eq!(split_level("ERROR"), ("", "ERROR"));
        assert_eq!(era("1.8.9"), "Legacy PvP");
        assert_eq!(era("26.2"), "Modern PvP");
    }
}
