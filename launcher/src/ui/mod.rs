//! The window: accounts, version matrix with per-version instance state, install / play, download progress per file
//! (bytes and rate), cancel, error dialog and a scrolling log panel. Painting helpers live in `fx`.

use crate::accounts::Accounts;
use crate::engine::Engine;
use crate::events::{Event, InstanceState, Reporter};
use crate::fx::{self, Background, Btn, Logo};
use crate::logging::Ring;
use crate::matrix::{Target, MATRIX};
use crate::paths::Dirs;
use crate::settings::Settings;
use eframe::egui::{self, pos2, vec2, Align2, Color32, CornerRadius, FontId, Frame, Id, Rect, Sense, UiBuilder};
use std::collections::{BTreeMap, HashMap};
use std::sync::{Arc, Mutex};
use std::time::Instant;
use tokio::sync::mpsc;

pub const W: f32 = 980.0;
pub const H: f32 = 716.0;

struct FileRow {
    label: String,
    total: Option<u64>,
    bytes: u64,
    rate: f64,
    sample: (Instant, u64),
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

pub struct App {
    engine: Engine,
    rx: mpsc::UnboundedReceiver<Event>,
    ring: Ring,
    dirs: Dirs,
    settings: Settings,
    accounts: Accounts,
    name_input: String,
    states: HashMap<String, InstanceState>,
    files: BTreeMap<u64, FileRow>,
    overall: Overall,
    phase: String,
    busy_version: Option<String>,
    error: Option<(String, String)>,
    bg: Background,
    logo: Logo,
    icon: egui::TextureHandle,
    t0: Option<f64>,
    shot: Option<String>,
}

impl App {
    pub fn new(cc: &eframe::CreationContext<'_>, dirs: Dirs, ring: Ring, shot: Option<String>, demo: bool) -> Result<Self, crate::error::Error> {
        fx::setup(&cc.egui_ctx);
        let (tex, size) = fx::texture(&cc.egui_ctx, "logo", fx::LOGO_FULL, Some(720));
        let (icon, _) = fx::texture(&cc.egui_ctx, "icon", fx::LOGO_ICON, None);
        let (tx, rx) = mpsc::unbounded_channel();
        let ctx = cc.egui_ctx.clone();
        let rep = Reporter::new(tx, Arc::new(move || ctx.request_repaint()));
        let engine = Engine::new(dirs.clone(), rep)?;
        engine.refresh_all();
        let mut app = App {
            engine,
            rx,
            ring,
            settings: Settings::load(&dirs),
            accounts: Accounts::load(&dirs),
            dirs,
            name_input: String::new(),
            states: HashMap::new(),
            files: BTreeMap::new(),
            overall: Overall::default(),
            phase: "Ready".into(),
            busy_version: None,
            error: None,
            bg: Background::new(vec2(W, H)),
            logo: Logo { tex, size },
            icon,
            t0: None,
            shot,
        };
        if demo {
            app.demo();
        }
        Ok(app)
    }

    fn demo(&mut self) {
        let now = Instant::now();
        self.busy_version = Some("1.21.11".into());
        self.phase = "Downloading 4381 files (libraries, client, 4251 assets)".into();
        self.overall = Overall { done: 211_000_000, total: 455_000_000, files_done: 1893, files_total: 4381, rate: 18.4e6, sample: None };
        for (i, (l, t, b)) in [
            ("lwjgl-3.3.3-natives-windows.jar", 112_000u64, 80_000u64),
            ("a41f9c7e...  asset", 2_400_000, 900_000),
            ("minecraft 1.21.11.jar", 31_152_600, 12_700_000),
        ]
        .iter()
        .enumerate()
        {
            self.files.insert(i as u64, FileRow { label: (*l).into(), total: Some(*t), bytes: *b, rate: 4.2e6 + i as f64 * 1.1e6, sample: (now, *b) });
        }
        self.states.insert("1.21.11".into(), InstanceState::Partial);
        self.states.insert("1.8.9".into(), InstanceState::Ready);
        self.states.insert("26.2".into(), InstanceState::Absent);
        if self.accounts.accounts.is_empty() {
            let _ = self.accounts.add("Skidded");
            let _ = self.accounts.add("Steve_2");
        }
        tracing::info!("demo mode: nothing is downloaded");
    }

    fn state_of(&self, v: &str) -> InstanceState {
        self.states.get(v).copied().unwrap_or(InstanceState::Absent)
    }

    fn drain(&mut self) {
        while let Ok(ev) = self.rx.try_recv() {
            match ev {
                Event::Phase { text, .. } => self.phase = text,
                Event::FileStart { id, label, total } => {
                    self.files.insert(id, FileRow { label, total, bytes: 0, rate: 0.0, sample: (Instant::now(), 0) });
                }
                Event::FileBytes { id, bytes } => {
                    if let Some(f) = self.files.get_mut(&id) {
                        let dt = f.sample.0.elapsed().as_secs_f64();
                        if dt > 0.05 {
                            let inst = bytes.saturating_sub(f.sample.1) as f64 / dt;
                            f.rate = if f.rate == 0.0 { inst } else { f.rate * 0.6 + inst * 0.4 };
                            f.sample = (Instant::now(), bytes);
                        }
                        f.bytes = bytes;
                    }
                }
                Event::FileDone { id } => {
                    self.files.remove(&id);
                }
                Event::Overall { done, total, files_done, files_total } => {
                    let o = &mut self.overall;
                    if let Some((t, b)) = o.sample {
                        let dt = t.elapsed().as_secs_f64();
                        if dt > 0.4 {
                            let inst = done.saturating_sub(b) as f64 / dt;
                            o.rate = if o.rate == 0.0 { inst } else { o.rate * 0.6 + inst * 0.4 };
                            o.sample = Some((Instant::now(), done));
                        }
                    } else {
                        o.sample = Some((Instant::now(), done));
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
                    match result {
                        Ok(()) => self.phase = format!("Minecraft {version} is ready"),
                        Err(e) if e == "cancelled" => self.phase = "Cancelled".into(),
                        Err(e) => {
                            self.phase = "Failed".into();
                            self.error = Some((format!("Install of Minecraft {version} failed"), e));
                        }
                    }
                }
                Event::Launched { version, pid, log } => self.phase = format!("Minecraft {version} started (pid {pid}), log: {}", log.display()),
                Event::Failed { title, detail } => self.error = Some((title, detail)),
            }
        }
    }

    fn install(&mut self) {
        let v = self.settings.version.clone();
        if self.engine.busy() {
            return;
        }
        if let Err(e) = self.settings.save(&self.dirs) {
            self.error = Some(("Cannot save settings".into(), e.to_string()));
            return;
        }
        self.busy_version = Some(v.clone());
        self.overall = Overall::default();
        self.engine.install(&v, self.settings.clone());
    }

    fn play(&mut self) {
        let Some(acc) = self.accounts.current().cloned() else {
            self.error = Some(("No account".into(), "Add an offline account first.".into()));
            return;
        };
        let _ = self.settings.save(&self.dirs);
        self.engine.play(&self.settings.version, acc, self.settings.clone());
    }
}

fn bytes_text(b: u64) -> String {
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

fn rate_text(r: f64) -> String {
    format!("{}/s", bytes_text(r.max(0.0) as u64))
}

fn state_color(s: InstanceState) -> Color32 {
    match s {
        InstanceState::Absent => fx::MUTED,
        InstanceState::Partial => Color32::from_rgb(255, 196, 92),
        InstanceState::Ready => Color32::from_rgb(92, 235, 170),
    }
}

impl eframe::App for App {
    fn clear_color(&self, _: &egui::Visuals) -> [f32; 4] {
        [0.0, 0.0, 0.0, 0.0]
    }

    fn update(&mut self, ctx: &egui::Context, _: &mut eframe::Frame) {
        self.drain();
        let t = ctx.input(|i| i.time);
        let t0 = *self.t0.get_or_insert(t);
        let age = (t - t0) as f32;
        ctx.request_repaint();

        if let Some(path) = self.shot.clone() {
            if age > 2.6 && age < 2.7 {
                ctx.send_viewport_cmd(egui::ViewportCommand::Screenshot(Default::default()));
            }
            let img = ctx.input(|i| i.events.iter().find_map(|e| if let egui::Event::Screenshot { image, .. } = e { Some(image.clone()) } else { None }));
            if let Some(img) = img {
                let raw: Vec<u8> = img.pixels.iter().flat_map(|c| c.to_srgba_unmultiplied()).collect();
                let _ = image::save_buffer(path, &raw, img.width() as u32, img.height() as u32, image::ColorType::Rgba8);
                std::process::exit(0);
            }
        }

        egui::CentralPanel::default().frame(Frame::NONE).show(ctx, |ui| {
            let full = ui.max_rect();
            let mouse = ctx.input(|i| i.pointer.hover_pos()).filter(|p| full.contains(*p));
            let painter = ui.painter().clone();
            fx::window_frame(&painter, full);
            self.bg.paint(&painter.with_clip_rect(full), full, t, mouse);

            let lw = 300.0;
            let lrect = Rect::from_min_size(pos2(full.left() + 34.0, full.top() + 58.0), vec2(lw, lw * self.logo.size.y / self.logo.size.x));
            self.logo.paint(&painter, lrect, t, (age / 1.3).min(1.0));

            let e = ((age - 0.3) / 0.8).clamp(0.0, 1.0);
            ui.set_opacity(e * e * (3.0 - 2.0 * e));

            let busy = self.engine.busy() || self.busy_version.is_some();
            let top = full.top() + 150.0;
            let left = Rect::from_min_size(pos2(full.left() + 24.0, top), vec2(300.0, 298.0));
            let right = Rect::from_min_size(pos2(left.right() + 18.0, top), vec2(full.right() - left.right() - 18.0 - 24.0, 298.0));
            self.accounts_card(ui, left, busy);
            self.versions_card(ui, right, busy);
            self.bottom(ui, Rect::from_min_max(pos2(full.left() + 24.0, right.bottom() + 16.0), pos2(full.right() - 24.0, full.bottom() - 18.0)), t, busy);

            ui.set_opacity(1.0);
            let bar = Rect::from_min_size(full.min, vec2(W, 46.0));
            if fx::title_bar(ui, bar, "Skidded Launcher", Some(&self.icon)) {
                ctx.send_viewport_cmd(egui::ViewportCommand::Close);
            }
            fx::window_border(&painter, full);
        });
        self.error_dialog(ctx);
    }
}

impl App {
    fn accounts_card(&mut self, ui: &mut egui::Ui, rect: Rect, busy: bool) {
        let p = ui.painter().clone();
        fx::card(&p, rect);
        let (x0, x1) = (rect.left() + 20.0, rect.right() - 20.0);
        fx::label(&p, pos2(x0, rect.top() + 16.0), Align2::LEFT_TOP, "Offline accounts");
        let mut remove = None;
        let mut select = None;
        let mut y = rect.top() + 44.0;
        for a in self.accounts.accounts.iter().take(5) {
            let row = Rect::from_min_size(pos2(x0, y), vec2(x1 - x0, 32.0));
            let sel = self.accounts.selected.as_deref() == Some(a.uuid.as_str());
            let r = ui.interact(row, Id::new(("acc", &a.uuid)), Sense::click());
            if sel || r.hovered() {
                p.rect_filled(row, CornerRadius::same(9), fx::col(fx::VIOLET, if sel { 0.28 } else { 0.12 }));
            }
            p.text(row.left_center() + vec2(12.0, 0.0), Align2::LEFT_CENTER, &a.name, FontId::new(18.0, fx::bold()), fx::TEXT);
            let x = Rect::from_center_size(row.right_center() - vec2(16.0, 0.0), vec2(24.0, 24.0));
            let xr = ui.interact(x, Id::new(("del", &a.uuid)), Sense::click());
            p.text(x.center(), Align2::CENTER_CENTER, "x", FontId::new(18.0, fx::bold()), if xr.hovered() { fx::ERROR } else { fx::MUTED });
            if xr.clicked() {
                remove = Some(a.uuid.clone());
            } else if r.clicked() {
                select = Some(a.uuid.clone());
            }
            y += 36.0;
        }
        if self.accounts.accounts.is_empty() {
            p.text(pos2(x0 + 4.0, y + 12.0), Align2::LEFT_CENTER, "No account yet", FontId::new(16.0, egui::FontFamily::Proportional), fx::MUTED);
        }
        let mut changed = false;
        if let Some(u) = select {
            self.accounts.selected = Some(u);
            changed = true;
        }
        if let Some(u) = remove {
            self.accounts.remove(&u);
            changed = true;
        }
        let fy = rect.bottom() - 112.0;
        fx::field(ui, Rect::from_min_size(pos2(x0, fy), vec2(x1 - x0 - 74.0, 40.0)), Id::new("newname"), &mut self.name_input, 16);
        let add = Rect::from_min_size(pos2(x1 - 66.0, fy), vec2(66.0, 40.0));
        let ar = ui.interact(add, Id::new("addacc"), Sense::click());
        p.rect_filled(add, CornerRadius::same(11), fx::col(fx::VIOLET, if ar.hovered() { 0.7 } else { 0.45 }));
        p.text(add.center(), Align2::CENTER_CENTER, "ADD", FontId::new(16.0, fx::bold()), Color32::WHITE);
        if ar.clicked() || ui.input(|i| i.key_pressed(egui::Key::Enter)) && ui.memory(|m| m.has_focus(Id::new("newname"))) {
            match self.accounts.add(&self.name_input.clone()) {
                Ok(_) => {
                    self.name_input.clear();
                    changed = true;
                }
                Err(e) => self.error = Some(("Invalid username".into(), e.to_string())),
            }
        }
        if changed {
            if let Err(e) = self.accounts.save(&self.dirs) {
                self.error = Some(("Cannot save accounts".into(), e.to_string()));
            }
        }
        fx::label(&p, pos2(x0, rect.bottom() - 56.0), Align2::LEFT_TOP, "Memory");
        p.text(pos2(x1, rect.bottom() - 59.0), Align2::RIGHT_TOP, format!("{} GB", self.settings.ram_gb), FontId::new(18.0, fx::bold()), fx::TEXT);
        fx::slider(ui, Rect::from_min_size(pos2(x0 + 4.0, rect.bottom() - 30.0), vec2(x1 - x0 - 8.0, 20.0)), Id::new("ram"), &mut self.settings.ram_gb, 1, 16);
        let _ = busy;
    }

    fn versions_card(&mut self, ui: &mut egui::Ui, rect: Rect, busy: bool) {
        let p = ui.painter().clone();
        fx::card(&p, rect);
        let (x0, x1) = (rect.left() + 20.0, rect.right() - 20.0);
        fx::label(&p, pos2(x0, rect.top() + 16.0), Align2::LEFT_TOP, "Minecraft version");
        let cols = [x0 + 14.0, x0 + 110.0, x0 + 330.0, x0 + 440.0];
        for (c, h) in cols.iter().zip(["Version", "Render engine", "JDK", "Instance"]) {
            p.text(pos2(*c, rect.top() + 46.0), Align2::LEFT_TOP, h, FontId::new(13.0, egui::FontFamily::Proportional), fx::MUTED);
        }
        let mut pick = None;
        // The rows share what is left between the header and the toggle row, so the last one never runs under the toggle.
        let pitch = ((rect.height() - 68.0 - 46.0) / MATRIX.len() as f32).min(36.0);
        for (i, tg) in MATRIX.iter().enumerate() {
            let row = Rect::from_min_size(pos2(x0, rect.top() + 68.0 + i as f32 * pitch), vec2(x1 - x0, pitch - 2.0));
            let sel = self.settings.version == tg.id;
            let r = ui.interact(row, Id::new(("ver", tg.id)), if busy { Sense::hover() } else { Sense::click() });
            if sel || (r.hovered() && !busy) {
                p.rect_filled(row, CornerRadius::same(10), fx::col(fx::VIOLET, if sel { 0.30 } else { 0.12 }));
            }
            let mid = row.center().y;
            p.text(pos2(cols[0], mid), Align2::LEFT_CENTER, tg.id, FontId::new(19.0, fx::bold()), fx::TEXT);
            p.text(
                pos2(cols[1], mid),
                Align2::LEFT_CENTER,
                format!("{}  ({})", tg.renderer, tg.mappings),
                FontId::new(16.0, egui::FontFamily::Proportional),
                fx::MUTED,
            );
            p.text(pos2(cols[2], mid), Align2::LEFT_CENTER, format!("Java {}", tg.java), FontId::new(16.0, egui::FontFamily::Proportional), fx::MUTED);
            let s = self.state_of(tg.id);
            p.circle_filled(pos2(cols[3] + 4.0, mid), 4.5, state_color(s));
            p.text(pos2(cols[3] + 16.0, mid), Align2::LEFT_CENTER, s.label(), FontId::new(16.0, fx::bold()), state_color(s));
            if r.clicked() {
                pick = Some(tg);
            }
        }
        if let Some(tg) = pick {
            self.settings.version = tg.id.to_string();
        }
        let ty = rect.bottom() - 36.0;
        p.text(pos2(x0 + 4.0, ty + 12.0), Align2::LEFT_CENTER, "Optimization mods", FontId::new(17.0, fx::bold()), fx::TEXT);
        p.text(pos2(x0 + 168.0, ty + 13.0), Align2::LEFT_CENTER, "from compat/mods.json, hashed", FontId::new(14.0, egui::FontFamily::Proportional), fx::MUTED);
        fx::toggle(ui, pos2(x1 - 50.0, ty), Id::new("optmods"), &mut self.settings.optimization_mods);
    }

    fn bottom(&mut self, ui: &mut egui::Ui, rect: Rect, t: f64, busy: bool) {
        let p = ui.painter().clone();
        let target: &Target = crate::matrix::find(&self.settings.version).unwrap_or(&MATRIX[0]);
        let state = self.state_of(target.id);

        // buttons, right
        let (iw, pw, bh) = (200.0, 300.0, 56.0);
        let play_r = Rect::from_min_size(pos2(rect.right() - pw, rect.top()), vec2(pw, bh));
        let inst_r = Rect::from_min_size(pos2(play_r.left() - 14.0 - iw, rect.top()), vec2(iw, bh));
        let install_label = match state {
            InstanceState::Absent => "INSTALL",
            InstanceState::Partial => "REPAIR",
            InstanceState::Ready => "VERIFY",
        };
        if fx::big_button(ui, inst_r, Id::new("install"), install_label, if busy { Btn::Busy } else { Btn::Ready }, t) {
            self.install();
        }
        let can_play = state == InstanceState::Ready && !busy && self.accounts.current().is_some();
        if fx::big_button(ui, play_r, Id::new("play"), "PLAY", if can_play { Btn::Ready } else { Btn::Off }, t) && can_play {
            self.play();
        }

        // progress, left
        let pw_left = inst_r.left() - rect.left() - 20.0;
        let (x0, x1) = (rect.left(), rect.left() + pw_left);
        p.text(pos2(x0, rect.top() + 6.0), Align2::LEFT_CENTER, &self.phase, FontId::new(16.0, egui::FontFamily::Proportional), fx::MUTED);
        let o = &self.overall;
        let frac = (o.total > 0).then(|| (o.done as f32 / o.total as f32).min(1.0));
        fx::progress(&p, Rect::from_min_size(pos2(x0, rect.top() + 22.0), vec2(x1 - x0, 7.0)), frac, busy, t);
        if busy && o.total > 0 {
            let line = format!("{} / {}   {}   {} / {} files", bytes_text(o.done), bytes_text(o.total), rate_text(o.rate), o.files_done, o.files_total);
            p.text(pos2(x0, rect.top() + 44.0), Align2::LEFT_CENTER, line, FontId::new(15.0, fx::bold()), fx::TEXT);
            let cancel = Rect::from_min_size(pos2(x1 - 78.0, rect.top() + 34.0), vec2(78.0, 24.0));
            let cr = ui.interact(cancel, Id::new("cancel"), Sense::click());
            p.rect_stroke(
                cancel,
                CornerRadius::same(8),
                egui::Stroke::new(1.0_f32, if cr.hovered() { fx::ERROR } else { fx::col(fx::WHITE, 0.3) }),
                egui::StrokeKind::Inside,
            );
            p.text(cancel.center(), Align2::CENTER_CENTER, "CANCEL", FontId::new(13.5, fx::bold()), if cr.hovered() { fx::ERROR } else { fx::MUTED });
            if cr.clicked() {
                self.engine.cancel();
            }
        } else if busy {
            let cancel = Rect::from_min_size(pos2(x1 - 78.0, rect.top() + 34.0), vec2(78.0, 24.0));
            if ui.interact(cancel, Id::new("cancel2"), Sense::click()).clicked() {
                self.engine.cancel();
            }
            p.text(cancel.center(), Align2::CENTER_CENTER, "CANCEL", FontId::new(13.5, fx::bold()), fx::MUTED);
        }

        // active files (left) and log (right)
        let lower = Rect::from_min_max(pos2(rect.left(), rect.top() + bh + 14.0), rect.max);
        let half = (lower.width() - 14.0) / 2.0;
        let files_r = Rect::from_min_size(lower.min, vec2(half, lower.height()));
        let log_r = Rect::from_min_size(pos2(files_r.right() + 14.0, lower.top()), vec2(half, lower.height()));
        fx::card(&p, files_r);
        fx::card(&p, log_r);
        fx::label(&p, pos2(files_r.left() + 14.0, files_r.top() + 8.0), Align2::LEFT_TOP, "Active downloads");
        fx::label(&p, pos2(log_r.left() + 14.0, log_r.top() + 8.0), Align2::LEFT_TOP, "Log");
        let mut y = files_r.top() + 30.0;
        for f in self.files.values().take(((files_r.height() - 34.0) / 24.0) as usize) {
            let total = f.total.map(bytes_text).unwrap_or_else(|| "?".into());
            p.text(
                pos2(files_r.left() + 14.0, y + 10.0),
                Align2::LEFT_CENTER,
                ellipsize(&f.label, 34),
                FontId::new(14.5, egui::FontFamily::Proportional),
                fx::TEXT,
            );
            p.text(
                pos2(files_r.right() - 14.0, y + 10.0),
                Align2::RIGHT_CENTER,
                format!("{} / {}  {}", bytes_text(f.bytes), total, rate_text(f.rate)),
                FontId::new(14.5, egui::FontFamily::Proportional),
                fx::MUTED,
            );
            y += 24.0;
        }
        if self.files.is_empty() {
            p.text(
                pos2(files_r.left() + 14.0, y + 10.0),
                Align2::LEFT_CENTER,
                "Nothing in progress",
                FontId::new(14.5, egui::FontFamily::Proportional),
                fx::MUTED,
            );
        }
        let lines: Vec<String> = self.ring.lock().map(|r| r.iter().cloned().collect()).unwrap_or_default();
        let inner = log_r.shrink2(vec2(12.0, 6.0)).with_min_y(log_r.top() + 28.0);
        ui.scope_builder(UiBuilder::new().max_rect(inner), |ui| {
            egui::ScrollArea::vertical().stick_to_bottom(true).auto_shrink([false, false]).show(ui, |ui| {
                for l in &lines {
                    ui.label(egui::RichText::new(l).font(FontId::monospace(12.0)).color(if l.trim_start().starts_with("ERROR") {
                        fx::ERROR
                    } else {
                        fx::MUTED
                    }));
                }
            });
        });
    }

    fn error_dialog(&mut self, ctx: &egui::Context) {
        let Some((title, detail)) = self.error.clone() else { return };
        let mut open = true;
        egui::Window::new(egui::RichText::new(&title).font(FontId::new(19.0, fx::bold())).color(fx::ERROR))
            .collapsible(false)
            .resizable(false)
            .anchor(Align2::CENTER_CENTER, vec2(0.0, 0.0))
            .fixed_size(vec2(560.0, 0.0))
            .open(&mut open)
            .show(ctx, |ui| {
                ui.add(egui::Label::new(egui::RichText::new(&detail).font(FontId::new(16.0, egui::FontFamily::Proportional))).wrap());
                ui.add_space(10.0);
                ui.horizontal(|ui| {
                    if ui.button("Copy").clicked() {
                        ui.ctx().copy_text(format!("{title}\n{detail}"));
                    }
                    if ui.button("Close").clicked() {
                        self.error = None;
                    }
                });
            });
        if !open {
            self.error = None;
        }
    }
}

fn ellipsize(s: &str, max: usize) -> String {
    if s.chars().count() <= max {
        s.to_string()
    } else {
        format!("{}...", s.chars().take(max - 3).collect::<String>())
    }
}

/// Used by `main` for the data folder, logging and window options.
pub fn shared_ring_for_tests() -> Ring {
    Arc::new(Mutex::new(Default::default()))
}
