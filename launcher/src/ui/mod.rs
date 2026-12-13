//! The window: players, versions with their install state, the main action (Install, Repair or Play), download
//! progress per file, and a filterable log. Painting helpers live in `fx`. Every string shown here is ASCII (a test
//! checks it), so Rajdhani always has the glyph.

use crate::accounts::{self, Accounts};
use crate::engine::Engine;
use crate::events::{Event, InstanceState, Reporter};
use crate::fx::{self, Kind};
use crate::logging::Ring;
use crate::matrix::{Target, MATRIX};
use crate::paths::Dirs;
use crate::settings::{Settings, RAM_MAX_GB, RAM_MIN_GB};
use eframe::egui::{self, pos2, vec2, Align2, Color32, CornerRadius, Id, Order, Rect, Sense, Stroke, StrokeKind, UiBuilder};
use std::collections::{BTreeMap, HashMap, HashSet};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::sync::mpsc;

pub const W: f32 = 980.0;
pub const H: f32 = 716.0;
const PAD: f32 = 16.0;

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
    /// Last thing that happened, shown under the version title. `None`: a hint computed from the current state.
    status: Option<(String, Tone)>,
    busy_version: Option<String>,
    launching: Option<String>,
    running: HashSet<String>,
    error: Option<(String, String)>,
    log_filter: LogFilter,
    optimization_names: HashMap<String, Vec<String>>,
    icon: egui::TextureHandle,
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
                            ("Install failed. Details are in the log.".into(), Tone::Bad)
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
                    self.status = Some(("Minecraft could not start. Details are in the log.".into(), Tone::Bad));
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
            (InstanceState::Ready, None) => ("Add a player name to play.".into(), Tone::Warn),
            (InstanceState::Ready, Some(a)) => (format!("Ready to play as {}.", a.name), Tone::Plain),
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
        InstanceState::Partial => fx::WARN,
        InstanceState::Ready => fx::OK,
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
            let bar = Rect::from_min_size(full.min, vec2(full.width(), 44.0));
            if fx::title_bar(ui, bar, "Skidded Launcher", concat!("v", env!("CARGO_PKG_VERSION")), &self.icon) {
                ctx.send_viewport_cmd(egui::ViewportCommand::Close);
            }
            let (x0, x1) = (full.left() + PAD, full.right() - PAD);
            let left = 300.0;
            let top = full.top() + 56.0;
            self.players_panel(ui, Rect::from_min_max(pos2(x0, top), pos2(x0 + left, top + 188.0)));
            self.settings_panel(ui, Rect::from_min_max(pos2(x0, top + 200.0), pos2(x0 + left, top + 332.0)));
            self.versions_panel(ui, Rect::from_min_max(pos2(x0 + left + 12.0, top), pos2(x1, top + 332.0)));
            self.action_bar(ui, Rect::from_min_max(pos2(x0, top + 344.0), pos2(x1, top + 408.0)), t);
            let low = top + 420.0;
            self.downloads_panel(ui, Rect::from_min_max(pos2(x0, low), pos2(x0 + 360.0, full.bottom() - PAD)));
            self.log_panel(ui, Rect::from_min_max(pos2(x0 + 372.0, low), pos2(x1, full.bottom() - PAD)));
            fx::window_border(&painter, full);
        });
        self.error_dialog(ctx);
        self.save_settings_if_changed(ctx);

        // Repaint only while something moves: the sliding bar of an install that has no byte count yet, or rates.
        if self.busy() {
            ctx.request_repaint_after(if self.overall.total == 0 { Duration::from_millis(33) } else { Duration::from_millis(500) });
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

    fn players_panel(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        let body = fx::panel(&p, rect, "Player");
        if !self.accounts.accounts.is_empty() {
            let n = self.accounts.accounts.len();
            fx::caps(&p, pos2(rect.right() - 16.0, rect.top() + 20.0), Align2::RIGHT_CENTER, &format!("{n} saved"), fx::DIM);
        }
        let field_r = Rect::from_min_max(pos2(body.left(), body.bottom() - 34.0), pos2(body.right() - 72.0, body.bottom()));
        let add_r = Rect::from_min_max(pos2(field_r.right() + 8.0, field_r.top()), pos2(body.right(), field_r.bottom()));
        let note_y = field_r.top() - 12.0;
        let list = Rect::from_min_max(body.min, pos2(body.right(), note_y - 12.0));

        let mut select = None;
        let mut remove = None;
        if self.accounts.accounts.is_empty() {
            p.text(list.left_top() + vec2(0.0, 6.0), Align2::LEFT_TOP, "No player yet.", fx::body(fx::BODY), fx::MUTED);
            p.text(list.left_top() + vec2(0.0, 28.0), Align2::LEFT_TOP, "Type a name below, then press Enter.", fx::body(fx::SMALL), fx::DIM);
        } else {
            ui.scope_builder(UiBuilder::new().max_rect(list), |ui| {
                egui::ScrollArea::vertical().id_salt("players").auto_shrink([false, false]).show(ui, |ui| {
                    ui.spacing_mut().item_spacing.y = 2.0;
                    for a in &self.accounts.accounts {
                        let sel = self.accounts.selected.as_deref() == Some(a.uuid.as_str());
                        let (row, r) = ui.allocate_exact_size(vec2(ui.available_width(), 28.0), Sense::click());
                        let del = Rect::from_center_size(row.right_center() - vec2(16.0, 0.0), vec2(24.0, 24.0));
                        let dr = ui.interact(del, Id::new(("remove", &a.uuid)), Sense::click()).on_hover_text(format!("Remove {}", a.name));
                        let r = r.on_hover_text(if sel { "Selected player".to_string() } else { format!("Play as {}", a.name) });
                        let p = ui.painter();
                        if sel {
                            p.rect_filled(row, CornerRadius::same(5), fx::RAISED);
                            p.rect_filled(Rect::from_min_size(row.min, vec2(3.0, row.height())), CornerRadius::same(1), fx::ACCENT);
                        } else if r.hovered() || dr.hovered() {
                            p.rect_filled(row, CornerRadius::same(5), Color32::from_rgb(22, 24, 31));
                        }
                        fx::focus_ring(p, &r, row.shrink(1.0));
                        let font = if sel { fx::strong(fx::BODY) } else { fx::body(fx::BODY) };
                        p.text(row.left_center() + vec2(12.0, 1.0), Align2::LEFT_CENTER, &a.name, font, if sel { fx::TEXT } else { fx::MUTED });
                        if dr.hovered() || r.hovered() || dr.has_focus() {
                            if dr.hovered() {
                                p.rect_filled(del, CornerRadius::same(4), Color32::from_rgb(60, 24, 32));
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

    fn settings_panel(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        let body = fx::panel(&p, rect, "Game settings");
        let y = body.top() + 8.0;
        p.text(pos2(body.left(), y), Align2::LEFT_CENTER, "Memory", fx::body(fx::BODY), fx::TEXT);
        p.text(pos2(body.right(), y), Align2::RIGHT_CENTER, format!("{} GB", self.settings.ram_gb), fx::strong(fx::BODY), fx::TEXT);
        let sr = fx::slider(
            ui,
            Rect::from_min_max(pos2(body.left() + 6.0, y + 16.0), pos2(body.right() - 6.0, y + 34.0)),
            Id::new("ram"),
            &mut self.settings.ram_gb,
            RAM_MIN_GB,
            RAM_MAX_GB,
        );
        sr.on_hover_text(format!("Maximum heap given to the game, {RAM_MIN_GB} to {RAM_MAX_GB} GB. 4 GB suits most setups."));

        let ty = y + 54.0;
        p.text(pos2(body.left(), ty), Align2::LEFT_CENTER, "Optimization mods", fx::body(fx::BODY), fx::TEXT);
        let names = self.optimization_names.get(&self.settings.version).cloned().unwrap_or_default();
        let sub = if names.is_empty() { format!("None available for {}", self.settings.version) } else { names.join(", ") };
        fx::text_fit(&p, pos2(body.left(), ty + 20.0), Align2::LEFT_CENTER, &sub, fx::body(fx::SMALL), fx::DIM, body.width());
        let before = self.settings.optimization_mods;
        let sw = fx::switch(
            ui,
            Rect::from_min_size(pos2(body.right() - 40.0, ty - 11.0), vec2(40.0, 22.0)),
            Id::new("optimization"),
            &mut self.settings.optimization_mods,
        );
        sw.on_hover_text("Installed next to the client. A change applies at the next install or file check.");
        if self.settings.optimization_mods != before && self.state_of(&self.settings.version) == InstanceState::Ready {
            let what = if self.settings.optimization_mods { "added" } else { "removed" };
            self.status = Some((format!("Optimization mods will be {what} at the next file check."), Tone::Warn));
        }
    }

    fn versions_panel(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        let body = fx::panel(&p, rect, "Minecraft version");
        let busy = self.busy();
        let x = body.left();
        let cols = [x + 14.0, x + 120.0, x + 280.0, x + 400.0, x + 476.0];
        for (c, h) in cols.iter().zip(["Version", "Renderer", "Mappings", "Java", "Status"]) {
            fx::caps(&p, pos2(*c, body.top() + 6.0), Align2::LEFT_CENTER, h, fx::DIM);
        }
        let rows_top = body.top() + 20.0;
        let pitch = ((body.bottom() - rows_top) / MATRIX.len() as f32).min(44.0);
        let mut pick = None;
        for (i, tg) in MATRIX.iter().enumerate() {
            let row = Rect::from_min_size(pos2(body.left(), rows_top + i as f32 * pitch), vec2(body.width(), pitch - 4.0));
            let sel = self.settings.version == tg.id;
            let r = ui.interact(row, Id::new(("version", tg.id)), if busy { Sense::hover() } else { Sense::click() });
            if sel {
                p.rect_filled(row, CornerRadius::same(6), fx::RAISED);
                p.rect_stroke(row, CornerRadius::same(6), Stroke::new(1.0_f32, fx::BORDER_HI), StrokeKind::Inside);
                p.rect_filled(Rect::from_min_size(row.min + vec2(0.0, 6.0), vec2(3.0, row.height() - 12.0)), CornerRadius::same(1), fx::ACCENT);
            } else if r.hovered() && !busy {
                p.rect_filled(row, CornerRadius::same(6), Color32::from_rgb(22, 24, 31));
            }
            fx::focus_ring(&p, &r, row);
            let mid = row.center().y + 1.0;
            let dim = if sel { fx::TEXT } else { fx::MUTED };
            p.text(pos2(cols[0], mid), Align2::LEFT_CENTER, tg.id, fx::strong(fx::BODY + 1.0), fx::TEXT);
            p.text(pos2(cols[1], mid), Align2::LEFT_CENTER, tg.renderer, fx::body(fx::BODY), dim);
            p.text(pos2(cols[2], mid), Align2::LEFT_CENTER, tg.mappings, fx::body(fx::BODY), dim);
            p.text(pos2(cols[3], mid), Align2::LEFT_CENTER, format!("Java {}", tg.java), fx::body(fx::BODY), dim);
            let (label, color) = if self.running.contains(tg.id) {
                ("Running", fx::ACCENT_HI)
            } else if self.busy_version.as_deref() == Some(tg.id) {
                ("Installing", fx::ACCENT_HI)
            } else {
                let s = self.state_of(tg.id);
                (s.label(), state_color(s))
            };
            p.circle_filled(pos2(cols[4] + 4.0, mid - 1.0), 4.0, color);
            p.text(pos2(cols[4] + 16.0, mid), Align2::LEFT_CENTER, label, fx::body(fx::BODY), color);
            if r.clicked() {
                pick = Some(tg);
            }
        }
        if let Some(tg) = pick {
            if self.settings.version != tg.id {
                self.settings.version = tg.id.to_string();
                self.status = None;
            }
        }
    }

    fn action_bar(&mut self, ui: &mut egui::Ui, rect: Rect, t: f64) {
        let p = ui.painter().clone();
        p.rect_filled(rect, CornerRadius::same(8), fx::PANEL);
        p.rect_stroke(rect, CornerRadius::same(8), Stroke::new(1.0_f32, fx::BORDER), StrokeKind::Inside);
        let target: &Target = crate::matrix::find(&self.settings.version).unwrap_or(&MATRIX[0]);
        let v = target.id;
        let state = self.state_of(v);
        let busy = self.busy();
        let installing_this = self.busy_version.as_deref() == Some(v);
        let running = self.running.contains(v);
        let launching = self.launching.as_deref() == Some(v);

        let (bw, sw, bh) = (200.0, 150.0, 44.0);
        let primary = Rect::from_min_size(pos2(rect.right() - 10.0 - bw, rect.center().y - bh / 2.0), vec2(bw, bh));
        let secondary = Rect::from_min_size(pos2(primary.left() - 10.0 - sw, primary.top()), vec2(sw, bh));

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
                InstanceState::Ready => ("Play", !busy && self.accounts.current().is_some()),
            }
        };
        let pr = fx::button(ui, primary, Id::new("primary"), label, Kind::Primary, enabled, fx::strong(fx::TITLE));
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
            if fx::button(ui, secondary, Id::new("cancel"), "Cancel", Kind::Danger, true, fx::strong(fx::BODY))
                .on_hover_text("Stop the install. Finished files are kept.")
                .clicked()
            {
                self.engine.cancel();
                self.status = Some(("Cancelling".into(), Tone::Warn));
            }
        } else if state == InstanceState::Ready && !running && !launching {
            let r = fx::button(ui, secondary, Id::new("check"), "Check files", Kind::Secondary, true, fx::strong(fx::BODY));
            if r.on_hover_text("Verify every file and download what is missing or damaged.").clicked() {
                self.install();
            }
        }

        let text_right = if busy || (state == InstanceState::Ready && !running && !launching) { secondary.left() } else { primary.left() } - 24.0;
        let x = rect.left() + 18.0;
        let title = format!("Minecraft {v}");
        let tr = p.text(pos2(x, rect.top() + 21.0), Align2::LEFT_CENTER, &title, fx::strong(fx::TITLE), fx::TEXT);
        let detail = format!(
            "{}  |  Java {}  |  {} GB",
            if target.loader == crate::matrix::Loader::Ornithe { "Ornithe Fabric" } else { "Fabric" },
            target.java,
            self.settings.ram_gb
        );
        p.text(pos2(tr.right() + 14.0, rect.top() + 22.0), Align2::LEFT_CENTER, detail, fx::body(fx::SMALL), fx::DIM);
        let (status, tone) = self.status.clone().unwrap_or_else(|| self.hint(target));
        fx::text_fit(&p, pos2(x, rect.top() + 44.0), Align2::LEFT_CENTER, &status, fx::body(fx::SMALL), tone_color(tone), text_right - x);
        if busy {
            let o = &self.overall;
            let frac = (o.total > 0).then(|| (o.done as f32 / o.total as f32).min(1.0));
            fx::progress(&p, Rect::from_min_max(pos2(x, rect.bottom() - 9.0), pos2(text_right, rect.bottom() - 6.0)), frac, t);
            if let Some(f) = frac {
                p.text(pos2(text_right, rect.top() + 21.0), Align2::RIGHT_CENTER, format!("{:.0}%", f * 100.0), fx::strong(fx::TITLE), fx::TEXT);
            }
        }
    }

    fn downloads_panel(&mut self, ui: &mut egui::Ui, rect: Rect) {
        let p = ui.painter().clone();
        let body = fx::panel(&p, rect, "Downloads");
        let o = &self.overall;
        if o.files_total > 0 {
            fx::caps(&p, pos2(rect.right() - 16.0, rect.top() + 20.0), Align2::RIGHT_CENTER, &format!("{} / {} files", o.files_done, o.files_total), fx::DIM);
        }
        let mut y = body.top() + 8.0;
        if self.busy() && o.total > 0 {
            p.text(pos2(body.left(), y), Align2::LEFT_CENTER, format!("{} of {}", bytes_text(o.done), bytes_text(o.total)), fx::strong(fx::BODY), fx::TEXT);
            if o.rate > 0.0 {
                p.text(pos2(body.right(), y), Align2::RIGHT_CENTER, format!("{}/s", bytes_text(o.rate as u64)), fx::strong(fx::BODY), fx::TEXT);
            }
            y += 26.0;
        }
        if self.files.is_empty() {
            let empty = if self.busy() { "Waiting for the next files" } else { "No download in progress." };
            p.text(pos2(body.left(), y), Align2::LEFT_CENTER, empty, fx::body(fx::SMALL), fx::DIM);
            return;
        }
        let rows = ((body.bottom() - y) / 22.0).floor().max(0.0) as usize;
        for f in self.files.values().take(rows) {
            let size = match f.total {
                Some(t) => format!("{} / {}", bytes_text(f.bytes), bytes_text(t)),
                None => bytes_text(f.bytes),
            };
            let sr = p.text(pos2(body.right(), y), Align2::RIGHT_CENTER, size, fx::body(fx::SMALL), fx::MUTED);
            fx::text_fit(&p, pos2(body.left(), y), Align2::LEFT_CENTER, &f.label, fx::body(fx::SMALL), fx::TEXT, sr.left() - body.left() - 12.0);
            y += 22.0;
        }
        if self.files.len() > rows {
            fx::caps(&p, pos2(body.right(), rect.top() + 20.0), Align2::RIGHT_CENTER, "", fx::DIM);
        }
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
            if let Err(e) = open_folder(&self.dirs.logs()) {
                self.error = Some(("Cannot open the log folder".into(), format!("{}: {e}", self.dirs.logs().display())));
            }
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
            p.rect_filled(d, CornerRadius::same(10), fx::PANEL);
            p.rect_stroke(d, CornerRadius::same(10), Stroke::new(1.0_f32, fx::BORDER_HI), StrokeKind::Inside);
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
        for (name, src) in [("ui/mod.rs", include_str!("mod.rs")), ("events.rs", include_str!("../events.rs")), ("accounts.rs", include_str!("../accounts.rs"))]
        {
            if let Some((i, line)) = src.lines().enumerate().find(|(_, l)| !l.is_ascii() && !l.trim_start().starts_with("//")) {
                panic!("{name}:{} has a non-ASCII character: {line}", i + 1);
            }
        }
    }

    #[test]
    fn sizes_and_levels() {
        assert_eq!(bytes_text(999), "999 B");
        assert_eq!(bytes_text(455_000_000), "455.0 MB");
        assert_eq!(bytes_text(1_200_000_000), "1.20 GB");
        assert_eq!(split_level("WARN the game exited with code 1"), ("WARN", "the game exited with code 1"));
        assert_eq!(split_level("ERROR"), ("", "ERROR"));
    }
}
