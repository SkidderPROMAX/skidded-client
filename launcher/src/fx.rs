//! Look of the launcher: dark theme, additive glows, particles,
//! breathing logo, hand-painted widgets (field, slider, toggle, big button, bar).

use eframe::egui::epaint::{PathShape, PathStroke};
use eframe::egui::{
    self, pos2, vec2, Align, Align2, Color32, Context, CornerRadius, FontData, FontDefinitions, FontFamily, FontId, Id, Mesh, Painter, Pos2, Rect, Sense,
    Shape, Stroke, StrokeKind, TextEdit, TextStyle, TextureHandle, TextureOptions, Ui, Vec2, ViewportCommand,
};
use std::f32::consts::TAU;
use std::sync::Arc;

pub const LOGO_FULL: &[u8] = include_bytes!("../assets/logo_full.png");
pub const LOGO_ICON: &[u8] = include_bytes!("../assets/logo_icon.png");
pub const APP_ICON: &[u8] = include_bytes!("../assets/app_icon.png");
const FONT_MEDIUM: &[u8] = include_bytes!("../assets/Rajdhani-Medium.ttf");
const FONT_BOLD: &[u8] = include_bytes!("../assets/Rajdhani-Bold.ttf");

pub const VIOLET: [f32; 3] = [124.0, 92.0, 255.0];
pub const CYAN: [f32; 3] = [53.0, 208.0, 255.0];
pub const WHITE: [f32; 3] = [255.0, 255.0, 255.0];
pub const BG: Color32 = Color32::from_rgb(5, 6, 11);
pub const TEXT: Color32 = Color32::from_rgb(232, 235, 245);
pub const MUTED: Color32 = Color32::from_rgb(138, 144, 168);
pub const ERROR: Color32 = Color32::from_rgb(255, 106, 132);

pub fn bold() -> FontFamily {
    FontFamily::Name("bold".into())
}

// ---------------------------------------------------------------- colors

fn mix(a: [f32; 3], b: [f32; 3], t: f32) -> [f32; 3] {
    let t = t.clamp(0.0, 1.0);
    [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t]
}
/// Regular opaque or translucent color (alpha 0..1).
pub fn col(c: [f32; 3], a: f32) -> Color32 {
    Color32::from_rgba_unmultiplied(c[0] as u8, c[1] as u8, c[2] as u8, (a.clamp(0.0, 1.0) * 255.0) as u8)
}
/// Additive color: adds to what is underneath (premultiplied alpha of zero).
pub fn add(c: [f32; 3], a: f32) -> Color32 {
    let a = a.clamp(0.0, 1.0);
    Color32::from_rgba_premultiplied((c[0] * a) as u8, (c[1] * a) as u8, (c[2] * a) as u8, 0)
}
fn smooth(x: f32) -> f32 {
    let x = x.clamp(0.0, 1.0);
    x * x * (3.0 - 2.0 * x)
}
/// Text with letter spacing (egui has none): each character is laid out on its own and advanced by `font.size * 0.12`.
/// No special space glyph is inserted, so it works with any font that has the letters themselves.
pub fn tracked(p: &Painter, pos: Pos2, align: Align2, text: &str, font: FontId, color: Color32) {
    let tracking = font.size * 0.12;
    let galleys: Vec<_> = text.chars().map(|c| p.layout_no_wrap(c.to_string(), font.clone(), color)).collect();
    let width = galleys.iter().map(|g| g.size().x).sum::<f32>() + tracking * galleys.len().saturating_sub(1) as f32;
    let height = galleys.iter().map(|g| g.size().y).fold(0.0, f32::max);
    let mut x = pos.x - width * align.x().to_factor();
    let y = pos.y - height * align.y().to_factor();
    for g in galleys {
        let w = g.size().x;
        p.galley(pos2(x, y), g, color);
        x += w + tracking;
    }
}

// ---------------------------------------------------------------- setup

pub fn setup(ctx: &Context) {
    let mut fonts = FontDefinitions::default();
    fonts.font_data.insert("rj".into(), Arc::new(FontData::from_static(FONT_MEDIUM)));
    fonts.font_data.insert("rjb".into(), Arc::new(FontData::from_static(FONT_BOLD)));
    if let Some(family) = fonts.families.get_mut(&FontFamily::Proportional) {
        family.insert(0, "rj".into());
    }
    fonts.families.insert(bold(), vec!["rjb".into(), "rj".into()]);
    ctx.set_fonts(fonts);
    ctx.style_mut(|s| {
        s.text_styles.insert(TextStyle::Body, FontId::new(17.0, FontFamily::Proportional));
        s.text_styles.insert(TextStyle::Button, FontId::new(17.0, FontFamily::Proportional));
        s.text_styles.insert(TextStyle::Small, FontId::new(13.0, FontFamily::Proportional));
        let v = &mut s.visuals;
        v.dark_mode = true;
        v.override_text_color = Some(TEXT);
        v.panel_fill = Color32::TRANSPARENT;
        v.window_fill = Color32::from_rgb(14, 15, 26);
        v.window_stroke = Stroke::new(1.0_f32, col(WHITE, 0.14));
        v.window_corner_radius = CornerRadius::same(12);
        v.popup_shadow = egui::Shadow::NONE;
        v.selection.bg_fill = col(VIOLET, 0.55);
        v.selection.stroke = Stroke::new(1.0_f32, Color32::WHITE);
        v.extreme_bg_color = Color32::from_rgb(10, 11, 20);
        for w in [&mut v.widgets.inactive, &mut v.widgets.hovered, &mut v.widgets.active, &mut v.widgets.open] {
            w.corner_radius = CornerRadius::same(10);
        }
        v.widgets.inactive.bg_fill = col(WHITE, 0.06);
        v.widgets.inactive.weak_bg_fill = col(WHITE, 0.06);
        v.widgets.inactive.bg_stroke = Stroke::new(1.0_f32, col(WHITE, 0.12));
        v.widgets.hovered.bg_fill = col(WHITE, 0.12);
        v.widgets.hovered.weak_bg_fill = col(VIOLET, 0.28);
        v.widgets.hovered.bg_stroke = Stroke::new(1.0_f32, col(VIOLET, 0.8));
        v.widgets.active.bg_fill = col(VIOLET, 0.4);
        v.widgets.active.weak_bg_fill = col(VIOLET, 0.4);
        v.widgets.open.weak_bg_fill = col(WHITE, 0.1);
        s.spacing.item_spacing = vec2(8.0, 6.0);
    });
}

pub fn texture(ctx: &Context, name: &str, png: &[u8], max_w: Option<u32>) -> (TextureHandle, Vec2) {
    let mut img = image::load_from_memory(png).expect("png").to_rgba8();
    if let Some(w) = max_w.filter(|w| *w < img.width()) {
        let h = (img.height() as f32 * w as f32 / img.width() as f32) as u32;
        img = image::imageops::resize(&img, w, h, image::imageops::FilterType::Lanczos3);
        // clean downscale, no moire
    }
    let size = [img.width() as usize, img.height() as usize];
    let t = ctx.load_texture(name, egui::ColorImage::from_rgba_unmultiplied(size, img.as_raw()), TextureOptions::LINEAR);
    (t, vec2(size[0] as f32, size[1] as f32))
}

pub fn window_icon() -> egui::IconData {
    let img = image::load_from_memory(APP_ICON).expect("png").to_rgba8();
    egui::IconData { width: img.width(), height: img.height(), rgba: img.into_raw() }
}

// ---------------------------------------------------------------- shapes

pub fn round_rect_pts(r: Rect, rad: f32, seg: usize) -> Vec<Pos2> {
    let rad = rad.min(r.height() / 2.0).min(r.width() / 2.0);
    let corners = [
        (r.right() - rad, r.top() + rad, 270.0f32),
        (r.right() - rad, r.bottom() - rad, 0.0),
        (r.left() + rad, r.bottom() - rad, 90.0),
        (r.left() + rad, r.top() + rad, 180.0),
    ];
    let mut pts = Vec::with_capacity(4 * (seg + 1));
    for (cx, cy, a0) in corners {
        for i in 0..=seg {
            let a = (a0 + 90.0 * i as f32 / seg as f32).to_radians();
            pts.push(pos2(cx + rad * a.cos(), cy + rad * a.sin()));
        }
    }
    pts
}

/// Rounded rectangle filled by a color(position) function: gradient, sheen, ripple...
pub fn gradient_rrect<F>(p: &Painter, rect: Rect, rad: f32, f: F)
where
    F: Fn(Pos2) -> Color32 + Send + Sync + Clone + 'static,
{
    const K: usize = 10;
    let pts = round_rect_pts(rect, rad, 8);
    let (c, n) = (rect.center(), pts.len() as u32);
    let mut m = Mesh::default();
    m.colored_vertex(c, f(c));
    for k in 1..=K {
        let t = k as f32 / K as f32;
        for q in &pts {
            let pos = c + (*q - c) * t;
            m.colored_vertex(pos, f(pos));
        }
    }
    for i in 0..n {
        m.add_triangle(0, 1 + i, 1 + (i + 1) % n);
    }
    for k in 0..(K as u32 - 1) {
        let (a, b) = (1 + k * n, 1 + (k + 1) * n);
        for i in 0..n {
            let j = (i + 1) % n;
            m.add_triangle(a + i, b + i, b + j);
            m.add_triangle(a + i, b + j, a + j);
        }
    }
    p.add(Shape::mesh(m));
    // smooth edge: the mesh alone is jagged
    let g = f.clone();
    p.add(Shape::Path(PathShape { points: pts, closed: true, fill: Color32::TRANSPARENT, stroke: PathStroke::new_uv(1.2_f32, move |_, pos| g(pos)) }));
}

/// Radial additive glow, softer than any filled circle.
pub fn glow(p: &Painter, c: Pos2, radius: f32, rgb: [f32; 3], s: f32) {
    const SEG: u32 = 36;
    const RINGS: u32 = 7;
    if s <= 0.0 || radius <= 0.0 {
        return;
    }
    let mut m = Mesh::default();
    m.colored_vertex(c, add(rgb, s));
    for k in 1..=RINGS {
        let f = k as f32 / RINGS as f32;
        let a = s * (1.0 - f).powf(2.4);
        for i in 0..SEG {
            let ang = TAU * i as f32 / SEG as f32;
            m.colored_vertex(c + vec2(ang.cos(), ang.sin()) * radius * f, add(rgb, a));
        }
    }
    for i in 0..SEG {
        m.add_triangle(0, 1 + i, 1 + (i + 1) % SEG);
    }
    for k in 0..RINGS - 1 {
        let (a, b) = (1 + k * SEG, 1 + (k + 1) * SEG);
        for i in 0..SEG {
            let j = (i + 1) % SEG;
            m.add_triangle(a + i, b + i, b + j);
            m.add_triangle(a + i, b + j, a + j);
        }
    }
    p.add(Shape::mesh(m));
}

// ---------------------------------------------------------------- background: aurora + particles + constellations

struct Particle {
    pos: Vec2,
    vel: Vec2,
    z: f32,
    ph: f32,
}

pub struct Background {
    ps: Vec<Particle>,
    last: f64,
}

impl Background {
    pub fn new(size: Vec2) -> Self {
        let mut seed = 0x2545F491u32;
        let mut r = move || {
            seed ^= seed << 13;
            seed ^= seed >> 17;
            seed ^= seed << 5;
            (seed >> 8) as f32 / 16777216.0
        };
        let ps = (0..90)
            .map(|_| Particle { pos: vec2(r() * size.x, r() * size.y), vel: vec2(r() - 0.5, r() - 0.5) * 14.0, z: 0.35 + r() * 0.65, ph: r() * TAU })
            .collect();
        Background { ps, last: 0.0 }
    }

    /// `origin`: top-left corner of the background; `mouse`: pointer position when it is inside the window.
    pub fn paint(&mut self, p: &Painter, rect: Rect, t: f64, mouse: Option<Pos2>) {
        let dt = ((t - self.last) as f32).clamp(0.0, 0.05);
        self.last = t;
        let (tf, size, o) = (t as f32, rect.size(), rect.min.to_vec2());

        // aurora: three slow sheets
        let blobs = [(0.22, 0.18, VIOLET, 0.20, 0.55, 0.0), (0.82, 0.30, CYAN, 0.13, 0.50, 2.1), (0.50, 0.95, [150.0, 60.0, 255.0], 0.16, 0.65, 4.2)];
        for (bx, by, c, s, rad, ph) in blobs {
            let dx = (tf * 0.13 + ph).sin() * 0.07 + (tf * 0.07 + ph * 2.0).cos() * 0.04;
            let dy = (tf * 0.11 + ph).cos() * 0.06;
            glow(p, rect.min + vec2((bx + dx) * size.x, (by + dy) * size.y), rad * size.x, c, s * (0.85 + 0.15 * (tf * 0.5 + ph).sin()));
        }

        // motion
        for q in &mut self.ps {
            q.pos += q.vel * q.z * dt;
            if let Some(m) = mouse {
                let d = q.pos + o - m.to_vec2();
                let l = d.length();
                if l < 130.0 && l > 0.1 {
                    q.pos += d / l * (1.0 - l / 130.0) * 90.0 * dt;
                    q.pos += vec2(-d.y, d.x) / l * (1.0 - l / 130.0) * 25.0 * dt;
                    // small swirl
                }
            }
            q.pos.x = q.pos.x.rem_euclid(size.x);
            q.pos.y = q.pos.y.rem_euclid(size.y);
        }

        // constellations: lines between nearby particles, brighter near the pointer
        for i in 0..self.ps.len() {
            for j in i + 1..self.ps.len() {
                let d = (self.ps[i].pos - self.ps[j].pos).length();
                if d < 92.0 {
                    let a = (1.0 - d / 92.0) * 0.20 * self.ps[i].z.min(self.ps[j].z);
                    p.line_segment([rect.min + self.ps[i].pos, rect.min + self.ps[j].pos], Stroke::new(1.0_f32, add([170.0, 150.0, 255.0], a)));
                }
            }
            if let Some(m) = mouse {
                let d = (rect.min + self.ps[i].pos - m).length();
                if d < 150.0 {
                    p.line_segment([rect.min + self.ps[i].pos, m], Stroke::new(1.0_f32, add(CYAN, (1.0 - d / 150.0) * 0.45)));
                }
            }
        }
        for q in &self.ps {
            let tw = 0.6 + 0.4 * (tf * 1.3 + q.ph).sin();
            let c = mix(WHITE, if q.ph < 3.0 { VIOLET } else { CYAN }, 0.45);
            let pos = rect.min + q.pos;
            p.add(Shape::circle_filled(pos, 7.0 * q.z, add(c, 0.07 * tw)));
            p.add(Shape::circle_filled(pos, 1.7 * q.z, add(c, 0.85 * tw * q.z)));
        }
        if let Some(m) = mouse {
            glow(p, m, 120.0, VIOLET, 0.16);
        }
    }
}

// ---------------------------------------------------------------- logo

pub struct Logo {
    pub tex: TextureHandle,
    pub size: Vec2,
}

impl Logo {
    /// `rect`: placement; `intro` 0..1: appearance (fade + slight zoom).
    pub fn paint(&self, p: &Painter, rect: Rect, t: f64, intro: f32) {
        let tf = t as f32;
        let e = smooth(intro);
        let rect = Rect::from_center_size(rect.center(), rect.size() * (0.94 + 0.06 * e));
        let breathe = 0.5 + 0.5 * (tf * 1.1).sin();
        glow(p, rect.center(), rect.width() * 0.62, [190.0, 170.0, 255.0], (0.16 + 0.07 * breathe) * e);
        glow(p, rect.center(), rect.width() * 0.30, WHITE, (0.05 + 0.04 * breathe) * e);
        p.image(self.tex.id(), rect, Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)), Color32::from_white_alpha((255.0 * e) as u8));
        // sheen: the same textured mesh, additive tint, sweeping the logo diagonally every ~5 s
        let cycle = (tf % 5.5) / 1.6;
        if cycle < 1.0 {
            let (cols, rows) = (48usize, 10usize);
            let mut m = Mesh::with_texture(self.tex.id());
            for r in 0..=rows {
                for c in 0..=cols {
                    let (u, v) = (c as f32 / cols as f32, r as f32 / rows as f32);
                    let x = u + v * 0.25; // diagonal
                    let pos = -0.25 + cycle * 1.7;
                    let d = (x - pos) / 0.11;
                    let i = (-d * d).exp() * 0.95 * e;
                    m.vertices.push(egui::epaint::Vertex {
                        pos: rect.min + vec2(u * rect.width(), v * rect.height()),
                        uv: pos2(u, v),
                        color: add([210.0, 225.0, 255.0], i),
                    });
                }
            }
            for r in 0..rows as u32 {
                for c in 0..cols as u32 {
                    let a = r * (cols as u32 + 1) + c;
                    let b = a + cols as u32 + 1;
                    m.add_triangle(a, b, a + 1);
                    m.add_triangle(a + 1, b, b + 1);
                }
            }
            p.add(Shape::mesh(m));
        }
    }
}

// ---------------------------------------------------------------- borderless window

/// Title bar: drag handle, minimize, close. Returns true when "close" is clicked.
pub fn title_bar(ui: &mut Ui, rect: Rect, title: &str, icon: Option<&TextureHandle>) -> bool {
    let ctx = ui.ctx().clone();
    let drag = ui.interact(rect.shrink2(vec2(0.0, 0.0)).with_max_x(rect.right() - 100.0), Id::new("drag"), Sense::click_and_drag());
    if drag.drag_started() {
        ctx.send_viewport_cmd(ViewportCommand::StartDrag);
    }
    let p = ui.painter();
    let mut x = rect.left() + 20.0;
    if let Some(i) = icon {
        p.image(
            i.id(),
            Rect::from_center_size(pos2(x + 10.0, rect.center().y), vec2(22.0, 20.0)),
            Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
            Color32::WHITE,
        );
        x += 32.0;
    }
    tracked(p, pos2(x, rect.center().y), Align2::LEFT_CENTER, &title.to_uppercase(), FontId::new(13.0, bold()), MUTED);
    let mut closed = false;
    for (i, name) in ["min", "close"].iter().enumerate() {
        let c = pos2(rect.right() - 54.0 + i as f32 * 36.0 - 18.0, rect.center().y);
        let b = Rect::from_center_size(c, vec2(32.0, 32.0));
        let r = ui.interact(b, Id::new(name), Sense::click());
        let h = ctx.animate_bool_with_time(Id::new(name).with("h"), r.hovered(), 0.15);
        let accent = if i == 1 { [255.0, 90.0, 120.0] } else { VIOLET };
        let p = ui.painter();
        glow(p, c, 26.0, accent, 0.35 * h);
        let s = Stroke::new(1.6_f32, mix_col(MUTED, Color32::WHITE, h));
        if i == 0 {
            p.line_segment([c + vec2(-6.0, 3.0), c + vec2(6.0, 3.0)], s);
        } else {
            p.line_segment([c + vec2(-5.0, -5.0), c + vec2(5.0, 5.0)], s);
            p.line_segment([c + vec2(-5.0, 5.0), c + vec2(5.0, -5.0)], s);
        }
        if r.clicked() {
            if i == 0 {
                ctx.send_viewport_cmd(ViewportCommand::Minimized(true));
            } else {
                closed = true;
            }
        }
    }
    closed
}

pub fn mix_col(a: Color32, b: Color32, t: f32) -> Color32 {
    let l = |x: u8, y: u8| (x as f32 + (y as f32 - x as f32) * t) as u8;
    Color32::from_rgb(l(a.r(), b.r()), l(a.g(), b.g()), l(a.b(), b.b()))
}

/// Rounded window background (the window itself is transparent).
pub fn window_frame(p: &Painter, rect: Rect) {
    p.rect_filled(rect, CornerRadius::same(18), BG);
}
pub fn window_border(p: &Painter, rect: Rect) {
    p.add(Shape::Path(PathShape {
        points: round_rect_pts(rect.shrink(0.5), 18.0, 10),
        closed: true,
        fill: Color32::TRANSPARENT,
        stroke: PathStroke::new_uv(1.0_f32, move |r, pos| {
            let t = ((pos.x - r.min.x) / r.width().max(1.0) + (pos.y - r.min.y) / r.height().max(1.0)) * 0.5;
            let c = mix(VIOLET, CYAN, t);
            col(c, 0.40 - 0.22 * (t - 0.5).abs() * 2.0)
        }),
    }));
}

// ---------------------------------------------------------------- painted widgets

pub fn label(p: &Painter, pos: Pos2, align: Align2, text: &str) {
    tracked(p, pos, align, &text.to_uppercase(), FontId::new(12.5, bold()), MUTED);
}

pub fn card(p: &Painter, rect: Rect) {
    p.rect_filled(rect, CornerRadius::same(16), col(WHITE, 0.035));
    p.add(Shape::Path(PathShape {
        points: round_rect_pts(rect, 16.0, 10),
        closed: true,
        fill: Color32::TRANSPARENT,
        stroke: PathStroke::new_uv(1.2_f32, move |r, pos| {
            let t = (pos.x - r.min.x) / r.width().max(1.0);
            col(mix(VIOLET, CYAN, t), 0.32)
        }),
    }));
}

/// Text field: glass background, outline that lights up on focus. Returns true when the text changed.
pub fn field(ui: &mut Ui, rect: Rect, id: Id, text: &mut String, max: usize) -> bool {
    let ctx = ui.ctx().clone();
    let focus = ctx.memory(|m| m.has_focus(id));
    let a = ctx.animate_bool_with_time(id.with("f"), focus, 0.2);
    let p = ui.painter();
    glow(p, rect.center(), rect.width() * 0.7, VIOLET, 0.07 * a);
    p.rect_filled(rect, CornerRadius::same(11), col([10.0, 11.0, 22.0], 0.85));
    p.rect_stroke(
        rect,
        CornerRadius::same(11),
        Stroke::new(1.0 + a * 0.6, mix_col(Color32::from_white_alpha(34), Color32::from_rgb(124, 92, 255), a)),
        StrokeKind::Inside,
    );
    let before = text.clone();
    ui.put(
        rect.shrink2(vec2(14.0, 0.0)),
        TextEdit::singleline(text).id(id).frame(false).font(FontId::new(19.0, bold())).vertical_align(Align::Center).desired_width(f32::INFINITY),
    );
    text.retain(|c| c.is_ascii_alphanumeric() || c == '_');
    if text.chars().count() > max {
        *text = text.chars().take(max).collect();
    }
    *text != before
}

pub fn slider(ui: &mut Ui, rect: Rect, id: Id, v: &mut u32, lo: u32, hi: u32) {
    let r = ui.interact(rect.expand2(vec2(8.0, 10.0)), id, Sense::click_and_drag());
    if r.dragged() || r.clicked() {
        if let Some(pos) = r.interact_pointer_pos() {
            let f = ((pos.x - rect.left()) / rect.width()).clamp(0.0, 1.0);
            *v = lo + (f * (hi - lo) as f32).round() as u32;
        }
    }
    let ctx = ui.ctx().clone();
    let target = (*v - lo) as f32 / (hi - lo) as f32;
    let f = ctx.animate_value_with_time(id.with("v"), target, 0.12);
    let h = ctx.animate_bool_with_time(id.with("h"), r.hovered() || r.dragged(), 0.15);
    let p = ui.painter();
    let cy = rect.center().y;
    let track = Rect::from_min_max(pos2(rect.left(), cy - 2.5), pos2(rect.right(), cy + 2.5));
    p.rect_filled(track, CornerRadius::same(3), col(WHITE, 0.10));
    for i in 0..=(hi - lo) {
        let x = rect.left() + rect.width() * i as f32 / (hi - lo) as f32;
        p.circle_filled(pos2(x, cy + 11.0), 1.0, col(WHITE, 0.18));
    }
    let x = rect.left() + rect.width() * f;
    if x - rect.left() > 3.0 {
        let w = rect.width();
        let l = rect.left();
        gradient_rrect(p, Rect::from_min_max(track.min, pos2(x, track.max.y)), 2.5, move |q| col(mix(VIOLET, CYAN, (q.x - l) / w), 1.0));
    }
    glow(p, pos2(x, cy), 26.0 + 8.0 * h, mix(VIOLET, CYAN, f), 0.5 + 0.3 * h);
    p.circle_filled(pos2(x, cy), 8.5 + 1.5 * h, Color32::WHITE);
    p.circle_filled(pos2(x, cy), 4.0, col(mix(VIOLET, CYAN, f), 1.0));
}

pub fn toggle(ui: &mut Ui, pos: Pos2, id: Id, on: &mut bool) -> bool {
    let rect = Rect::from_min_size(pos, vec2(46.0, 26.0));
    let r = ui.interact(rect, id, Sense::click());
    if r.clicked() {
        *on = !*on;
    }
    let a = ui.ctx().animate_bool_with_time(id.with("a"), *on, 0.22);
    let h = ui.ctx().animate_bool_with_time(id.with("h"), r.hovered(), 0.15);
    let p = ui.painter();
    glow(p, rect.center(), 40.0, VIOLET, 0.25 * a);
    p.rect_filled(rect, CornerRadius::same(13), col(WHITE, 0.09 + 0.04 * h));
    if a > 0.01 {
        let l = rect.left();
        gradient_rrect(p, rect, 13.0, move |q| col(mix(VIOLET, CYAN, (q.x - l) / 46.0), a));
    }
    let k = pos2(rect.left() + 13.0 + 20.0 * smooth(a), rect.center().y);
    p.circle_filled(k + vec2(0.0, 1.0), 10.0, Color32::from_black_alpha(60));
    p.circle_filled(k, 9.5, Color32::WHITE);
    r.clicked()
}

#[derive(Clone, Copy, PartialEq)]
pub enum Btn {
    Ready,
    Busy,
    Off,
}

/// Big pill button: violet -> cyan gradient, pulsing halo, ripple on click, running sheen while waiting.
pub fn big_button(ui: &mut Ui, rect: Rect, id: Id, label: &str, state: Btn, t: f64) -> bool {
    let ctx = ui.ctx().clone();
    let r = ui.interact(rect, id, if state == Btn::Ready { Sense::click() } else { Sense::hover() });
    let h = ctx.animate_bool_with_time(id.with("h"), r.hovered() && state == Btn::Ready, 0.18);
    let down = ctx.animate_bool_with_time(id.with("d"), r.is_pointer_button_down_on(), 0.08);
    if r.clicked() {
        let at = r.interact_pointer_pos().unwrap_or(rect.center());
        ctx.data_mut(|d| d.insert_temp(id.with("rip"), (at, t)));
    }
    let rip: Option<(Pos2, f64)> = ctx.data(|d| d.get_temp(id.with("rip")));
    let dim = if state == Btn::Off { 0.45 } else { 1.0 };
    let tf = t as f32;
    let pulse = 0.5 + 0.5 * (tf * 2.2).sin();
    let rr = rect.expand(2.5 * h - 1.5 * down);
    let p = ui.painter();
    glow(p, rr.center(), rr.width() * 0.62, mix(VIOLET, CYAN, 0.5 + 0.5 * (tf * 0.6).sin()), (0.13 + 0.10 * pulse + 0.14 * h) * dim);
    let (l, w) = (rr.left(), rr.width());
    let busy = state == Btn::Busy;
    let ripple = rip.map(|(at, t0)| (at, ((t - t0) as f32 / 0.8))).filter(|(_, k)| *k < 1.0);
    gradient_rrect(p, rr, rr.height() / 2.0, move |q| {
        let u = (q.x - l) / w;
        let mut c = mix(VIOLET, CYAN, 0.1 + 0.9 * u + 0.12 * (tf * 0.8).sin());
        let mut sheen = 0.14 * (1.0 - (q.y - rr.top()) / rr.height()); // light from above
        if busy {
            let d = (u - ((tf * 0.55) % 1.6 - 0.3)) / 0.12;
            sheen += 0.5 * (-d * d).exp();
        }
        if let Some((at, k)) = ripple {
            let d = ((q - at).length() - k * w * 0.55) / 40.0;
            sheen += 0.45 * (-d * d).exp() * (1.0 - k);
        }
        c = mix(c, WHITE, sheen);
        col(mix([20.0, 20.0, 30.0], c, dim), 1.0)
    });
    tracked(p, rr.center() + vec2(0.0, -1.0), Align2::CENTER_CENTER, label, FontId::new(24.0, bold()), Color32::from_white_alpha((255.0 * dim) as u8));
    r.clicked()
}

pub fn progress(p: &Painter, rect: Rect, frac: Option<f32>, busy: bool, t: f64) {
    p.rect_filled(rect, CornerRadius::same(4), col(WHITE, 0.08));
    let tf = t as f32;
    let (a, b) = match frac {
        Some(f) => (0.0, f.clamp(0.0, 1.0)),
        None if busy => {
            let c = (tf * 0.7) % 1.4 - 0.2;
            (c.max(0.0), (c + 0.25).min(1.0))
        }
        None => return,
    };
    if b - a < 0.01 {
        return;
    }
    let seg = Rect::from_min_max(pos2(rect.left() + rect.width() * a, rect.top()), pos2(rect.left() + rect.width() * b, rect.bottom()));
    let (l, w) = (rect.left(), rect.width());
    glow(p, pos2(seg.right(), seg.center().y), 34.0, CYAN, 0.55);
    gradient_rrect(p, seg, rect.height() / 2.0, move |q| col(mix(VIOLET, CYAN, (q.x - l) / w * 1.2), 1.0));
}
