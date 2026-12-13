//! Look of the launcher: a flat dark theme, one accent, one type scale, and the hand-painted widgets the window uses
//! (panel, button, field, slider, switch, chip, progress bar, title bar). Every interactive widget draws its hover,
//! pressed and keyboard-focus states. Nothing here animates on its own: the window repaints only when something changes.

use eframe::egui::{
    self, pos2, vec2, Align, Align2, Color32, Context, CornerRadius, FontData, FontDefinitions, FontFamily, FontId, Id, Painter, Pos2, Rect, Response, Sense,
    Stroke, StrokeKind, TextEdit, TextStyle, TextureHandle, TextureOptions, Ui, Vec2, ViewportCommand,
};
use std::sync::Arc;

pub const LOGO_ICON: &[u8] = include_bytes!("../assets/logo_icon.png");
pub const APP_ICON: &[u8] = include_bytes!("../assets/app_icon.png");
const FONT_MEDIUM: &[u8] = include_bytes!("../assets/Rajdhani-Medium.ttf");
const FONT_BOLD: &[u8] = include_bytes!("../assets/Rajdhani-Bold.ttf");

// ---------------------------------------------------------------- palette

pub const BG: Color32 = Color32::from_rgb(11, 12, 16);
pub const PANEL: Color32 = Color32::from_rgb(18, 20, 26);
pub const RAISED: Color32 = Color32::from_rgb(26, 29, 37);
pub const BORDER: Color32 = Color32::from_rgb(37, 41, 53);
pub const BORDER_HI: Color32 = Color32::from_rgb(58, 64, 80);
pub const TEXT: Color32 = Color32::from_rgb(230, 232, 238);
pub const MUTED: Color32 = Color32::from_rgb(146, 153, 172);
pub const DIM: Color32 = Color32::from_rgb(98, 105, 122);
pub const ACCENT: Color32 = Color32::from_rgb(124, 92, 255);
pub const ACCENT_HI: Color32 = Color32::from_rgb(146, 120, 255);
pub const ACCENT_LO: Color32 = Color32::from_rgb(98, 72, 214);
pub const OK: Color32 = Color32::from_rgb(79, 209, 139);
pub const WARN: Color32 = Color32::from_rgb(242, 184, 75);
pub const ERROR: Color32 = Color32::from_rgb(255, 106, 132);

// ---------------------------------------------------------------- type scale (Rajdhani is narrow: sizes run larger)

pub const CAPS: f32 = 13.0;
pub const SMALL: f32 = 15.0;
pub const BODY: f32 = 17.0;
pub const TITLE: f32 = 21.0;
pub const MONO: f32 = 12.5;

pub fn bold() -> FontFamily {
    FontFamily::Name("bold".into())
}
pub fn body(size: f32) -> FontId {
    FontId::new(size, FontFamily::Proportional)
}
pub fn strong(size: f32) -> FontId {
    FontId::new(size, bold())
}

/// Text with letter spacing (egui has none): each character is laid out on its own and advanced by `font.size * 0.12`.
/// No special space glyph is inserted, so it works with any font that has the letters themselves.
pub fn tracked(p: &Painter, pos: Pos2, align: Align2, text: &str, font: FontId, color: Color32) -> Rect {
    let tracking = font.size * 0.12;
    let galleys: Vec<_> = text.chars().map(|c| p.layout_no_wrap(c.to_string(), font.clone(), color)).collect();
    let width = galleys.iter().map(|g| g.size().x).sum::<f32>() + tracking * galleys.len().saturating_sub(1) as f32;
    let height = galleys.iter().map(|g| g.size().y).fold(0.0, f32::max);
    let mut x = pos.x - width * align.x().to_factor();
    let y = pos.y - height * align.y().to_factor();
    let rect = Rect::from_min_size(pos2(x, y), vec2(width, height));
    for g in galleys {
        let w = g.size().x;
        p.galley(pos2(x, y), g, color);
        x += w + tracking;
    }
    rect
}

/// Upper-case section label, the smallest step of the scale.
pub fn caps(p: &Painter, pos: Pos2, align: Align2, text: &str, color: Color32) -> Rect {
    tracked(p, pos, align, &text.to_uppercase(), strong(CAPS), color)
}

/// One line of text cut with "..." so that it never runs past `max_w`.
pub fn text_fit(p: &Painter, pos: Pos2, align: Align2, text: &str, font: FontId, color: Color32, max_w: f32) -> Rect {
    let fits = |s: &str| p.layout_no_wrap(s.to_string(), font.clone(), color).size().x <= max_w;
    let shown = if fits(text) {
        text.to_string()
    } else {
        let chars: Vec<char> = text.chars().collect();
        let (mut lo, mut hi) = (0usize, chars.len());
        while lo < hi {
            let mid = (lo + hi).div_ceil(2);
            if fits(&format!("{}...", chars[..mid].iter().collect::<String>())) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        format!("{}...", chars[..lo].iter().collect::<String>().trim_end())
    };
    p.text(pos, align, shown, font, color)
}

// ---------------------------------------------------------------- setup

pub fn fonts() -> FontDefinitions {
    let mut fonts = FontDefinitions::default();
    fonts.font_data.insert("rj".into(), Arc::new(FontData::from_static(FONT_MEDIUM)));
    fonts.font_data.insert("rjb".into(), Arc::new(FontData::from_static(FONT_BOLD)));
    if let Some(family) = fonts.families.get_mut(&FontFamily::Proportional) {
        family.insert(0, "rj".into());
    }
    // Bold falls back to egui's own fonts for anything Rajdhani lacks, instead of drawing a box.
    let fallback = fonts.families.get(&FontFamily::Proportional).cloned().unwrap_or_default();
    fonts.families.insert(bold(), std::iter::once("rjb".to_string()).chain(fallback).collect());
    fonts
}

pub fn setup(ctx: &Context) {
    ctx.set_fonts(fonts());
    ctx.style_mut(|s| {
        s.text_styles.insert(TextStyle::Body, body(BODY));
        s.text_styles.insert(TextStyle::Button, body(BODY));
        s.text_styles.insert(TextStyle::Small, body(SMALL));
        s.text_styles.insert(TextStyle::Monospace, FontId::monospace(MONO));
        let v = &mut s.visuals;
        v.dark_mode = true;
        v.override_text_color = Some(TEXT);
        v.panel_fill = Color32::TRANSPARENT;
        v.window_fill = PANEL;
        v.window_stroke = Stroke::new(1.0_f32, BORDER_HI);
        v.window_corner_radius = CornerRadius::same(10);
        v.window_shadow = egui::Shadow::NONE;
        v.popup_shadow = egui::Shadow::NONE;
        v.selection.bg_fill = ACCENT_LO;
        v.selection.stroke = Stroke::new(1.0_f32, Color32::WHITE);
        v.text_cursor.stroke = Stroke::new(2.0_f32, ACCENT_HI);
        v.extreme_bg_color = BG;
        v.widgets.noninteractive.fg_stroke = Stroke::new(1.0_f32, MUTED);
        v.widgets.inactive.bg_fill = RAISED;
        v.widgets.inactive.weak_bg_fill = RAISED;
        v.widgets.hovered.bg_fill = BORDER_HI;
        v.widgets.hovered.weak_bg_fill = BORDER_HI;
        v.widgets.active.bg_fill = ACCENT_LO;
        v.widgets.active.weak_bg_fill = ACCENT_LO;
        s.spacing.item_spacing = vec2(8.0, 2.0);
        s.spacing.scroll = egui::style::ScrollStyle::thin();
    });
}

/// Decodes an embedded PNG. The assets are compiled in and checked by a test, so a failure is a build defect.
pub fn texture(ctx: &Context, name: &str, png: &[u8]) -> TextureHandle {
    let img = image::load_from_memory(png).expect("embedded PNG").to_rgba8();
    let size = [img.width() as usize, img.height() as usize];
    ctx.load_texture(name, egui::ColorImage::from_rgba_unmultiplied(size, img.as_raw()), TextureOptions::LINEAR)
}

pub fn window_icon() -> egui::IconData {
    let img = image::load_from_memory(APP_ICON).expect("embedded PNG").to_rgba8();
    egui::IconData { width: img.width(), height: img.height(), rgba: img.into_raw() }
}

// ---------------------------------------------------------------- frame

/// Rounded window background and border (the native window itself is transparent).
pub fn window_frame(p: &Painter, rect: Rect) {
    p.rect_filled(rect, CornerRadius::same(12), BG);
}
pub fn window_border(p: &Painter, rect: Rect) {
    p.rect_stroke(rect, CornerRadius::same(12), Stroke::new(1.0_f32, BORDER_HI), StrokeKind::Inside);
}

/// Title bar: drag handle, minimize, close. Returns true when "close" is clicked.
pub fn title_bar(ui: &mut Ui, rect: Rect, title: &str, version: &str, icon: &TextureHandle) -> bool {
    let ctx = ui.ctx().clone();
    let drag = ui.interact(rect.with_max_x(rect.right() - 92.0), Id::new("drag"), Sense::click_and_drag());
    if drag.drag_started() {
        ctx.send_viewport_cmd(ViewportCommand::StartDrag);
    }
    let p = ui.painter().clone();
    p.line_segment([rect.left_bottom() + vec2(1.0, 0.0), rect.right_bottom() - vec2(1.0, 0.0)], Stroke::new(1.0_f32, BORDER));
    let cy = rect.center().y;
    p.image(
        icon.id(),
        Rect::from_center_size(pos2(rect.left() + 28.0, cy), vec2(20.0, 18.0)),
        Rect::from_min_max(pos2(0.0, 0.0), pos2(1.0, 1.0)),
        Color32::WHITE,
    );
    let t = caps(&p, pos2(rect.left() + 48.0, cy), Align2::LEFT_CENTER, title, TEXT);
    p.text(pos2(t.right() + 10.0, cy), Align2::LEFT_CENTER, version, body(SMALL), DIM);
    let mut closed = false;
    for (i, name) in ["Minimize", "Close"].into_iter().enumerate() {
        let b = Rect::from_min_size(pos2(rect.right() - 92.0 + i as f32 * 46.0, rect.top() + 1.0), vec2(45.0, rect.height() - 2.0));
        let r = ui.interact(b, Id::new(("title", name)), Sense::click()).on_hover_text(name);
        let fill = match (i, r.hovered()) {
            (1, true) => Color32::from_rgb(196, 43, 60),
            (_, true) => RAISED,
            _ => Color32::TRANSPARENT,
        };
        let radius = if i == 1 { CornerRadius { ne: 11, ..Default::default() } } else { CornerRadius::ZERO };
        p.rect_filled(b, radius, fill);
        focus_ring(&p, &r, b.shrink(3.0));
        let c = b.center();
        let s = Stroke::new(1.3_f32, if r.hovered() { TEXT } else { MUTED });
        if i == 0 {
            p.line_segment([c + vec2(-5.0, 0.0), c + vec2(5.0, 0.0)], s);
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

/// Panel with a caps title in its top-left corner. Returns the body area under the title.
pub fn panel(p: &Painter, rect: Rect, title: &str) -> Rect {
    p.rect_filled(rect, CornerRadius::same(8), PANEL);
    p.rect_stroke(rect, CornerRadius::same(8), Stroke::new(1.0_f32, BORDER), StrokeKind::Inside);
    caps(p, pos2(rect.left() + 16.0, rect.top() + 20.0), Align2::LEFT_CENTER, title, MUTED);
    Rect::from_min_max(pos2(rect.left() + 16.0, rect.top() + 38.0), pos2(rect.right() - 16.0, rect.bottom() - 14.0))
}

/// Two-pixel accent outline, shown only while the widget has keyboard focus.
pub fn focus_ring(p: &Painter, r: &Response, rect: Rect) {
    if r.has_focus() {
        p.rect_stroke(rect.expand(2.0), CornerRadius::same(8), Stroke::new(2.0_f32, ACCENT_HI), StrokeKind::Outside);
    }
}

// ---------------------------------------------------------------- widgets

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Kind {
    /// The one action the window wants next: filled with the accent.
    Primary,
    /// An alternative action: outlined.
    Secondary,
    /// Stops something: outlined, red on hover.
    Danger,
}

/// Painted button. Disabled buttons do not react to the pointer and are drawn flat. Returns the response (Enter or
/// Space on a focused button counts as a click).
pub fn button(ui: &mut Ui, rect: Rect, id: Id, label: &str, kind: Kind, enabled: bool, font: FontId) -> Response {
    let r = ui.interact(rect, id, if enabled { Sense::click() } else { Sense::hover() });
    let p = ui.painter();
    let (hover, down) = (enabled && r.hovered(), enabled && r.is_pointer_button_down_on());
    let (fill, stroke, text) = match (kind, enabled) {
        (_, false) => (RAISED, BORDER, DIM),
        (Kind::Primary, true) => (
            if down {
                ACCENT_LO
            } else if hover {
                ACCENT_HI
            } else {
                ACCENT
            },
            Color32::TRANSPARENT,
            Color32::WHITE,
        ),
        (Kind::Secondary, true) => (
            if down {
                BORDER
            } else if hover {
                RAISED
            } else {
                PANEL
            },
            if hover { MUTED } else { BORDER_HI },
            TEXT,
        ),
        (Kind::Danger, true) => {
            (if down { Color32::from_rgb(60, 24, 32) } else { PANEL }, if hover { ERROR } else { BORDER_HI }, if hover { ERROR } else { TEXT })
        }
    };
    p.rect_filled(rect, CornerRadius::same(6), fill);
    if stroke != Color32::TRANSPARENT {
        p.rect_stroke(rect, CornerRadius::same(6), Stroke::new(1.0_f32, stroke), StrokeKind::Inside);
    }
    focus_ring(p, &r, rect);
    let shown = if font.family == bold() { label.to_uppercase() } else { label.to_string() };
    if font.family == bold() {
        tracked(p, rect.center() + vec2(0.0, 1.0), Align2::CENTER_CENTER, &shown, font, text);
    } else {
        p.text(rect.center() + vec2(0.0, 1.0), Align2::CENTER_CENTER, shown, font, text);
    }
    if hover {
        ui.ctx().set_cursor_icon(egui::CursorIcon::PointingHand);
    }
    r
}

/// Single-line text field with a placeholder. Only `allowed` characters are kept, at most `max` of them.
pub fn field(ui: &mut Ui, rect: Rect, id: Id, text: &mut String, hint: &str, max: usize, allowed: fn(char) -> bool) -> Response {
    let p = ui.painter().clone();
    p.rect_filled(rect, CornerRadius::same(6), BG);
    let r = ui.put(
        rect.shrink2(vec2(10.0, 0.0)),
        TextEdit::singleline(text)
            .id(id)
            .frame(false)
            .font(body(BODY))
            .hint_text(egui::RichText::new(hint).color(DIM))
            .vertical_align(Align::Center)
            .char_limit(max)
            .desired_width(f32::INFINITY),
    );
    text.retain(allowed);
    let border = if r.has_focus() {
        ACCENT_HI
    } else if r.hovered() {
        MUTED
    } else {
        BORDER_HI
    };
    p.rect_stroke(rect, CornerRadius::same(6), Stroke::new(if r.has_focus() { 1.5_f32 } else { 1.0 }, border), StrokeKind::Inside);
    r
}

/// Horizontal slider over `lo..=hi`: drag, click, or arrow keys once focused.
pub fn slider(ui: &mut Ui, rect: Rect, id: Id, v: &mut u32, lo: u32, hi: u32) -> Response {
    let r = ui.interact(rect.expand2(vec2(6.0, 6.0)), id, Sense::click_and_drag());
    if r.dragged() || r.clicked() {
        if let Some(pos) = r.interact_pointer_pos() {
            let f = ((pos.x - rect.left()) / rect.width()).clamp(0.0, 1.0);
            *v = lo + (f * (hi - lo) as f32).round() as u32;
        }
    }
    if r.has_focus() {
        let (left, right) = ui.input(|i| (i.key_pressed(egui::Key::ArrowLeft), i.key_pressed(egui::Key::ArrowRight)));
        if left {
            *v = v.saturating_sub(1).max(lo);
        }
        if right {
            *v = (*v + 1).min(hi);
        }
    }
    *v = (*v).clamp(lo, hi);
    let p = ui.painter();
    let cy = rect.center().y;
    let x = rect.left() + rect.width() * (*v - lo) as f32 / (hi - lo).max(1) as f32;
    let track = Rect::from_min_max(pos2(rect.left(), cy - 2.0), pos2(rect.right(), cy + 2.0));
    p.rect_filled(track, CornerRadius::same(2), BORDER_HI);
    p.rect_filled(track.with_max_x(x), CornerRadius::same(2), ACCENT);
    let active = r.hovered() || r.dragged() || r.has_focus();
    p.circle_filled(pos2(x, cy), if active { 8.0 } else { 7.0 }, if active { Color32::WHITE } else { TEXT });
    if r.has_focus() {
        p.circle_stroke(pos2(x, cy), 11.0, Stroke::new(2.0_f32, ACCENT_HI));
    }
    r
}

/// On/off switch. Returns the response; `on` flips on click, Enter or Space.
pub fn switch(ui: &mut Ui, rect: Rect, id: Id, on: &mut bool) -> Response {
    let r = ui.interact(rect, id, Sense::click());
    if r.clicked() {
        *on = !*on;
    }
    let p = ui.painter();
    let fill = match (*on, r.hovered()) {
        (true, true) => ACCENT_HI,
        (true, false) => ACCENT,
        (false, true) => BORDER_HI,
        (false, false) => BORDER,
    };
    let rad = (rect.height() / 2.0) as u8;
    p.rect_filled(rect, CornerRadius::same(rad), fill);
    let k = if *on { rect.right() - rect.height() / 2.0 } else { rect.left() + rect.height() / 2.0 };
    p.circle_filled(pos2(k, rect.center().y), rect.height() / 2.0 - 3.0, if *on { Color32::WHITE } else { MUTED });
    focus_ring(p, &r, rect);
    r
}

/// Small selectable label (log filters). Returns true when clicked.
pub fn chip(ui: &mut Ui, rect: Rect, id: Id, label: &str, selected: bool) -> bool {
    let r = ui.interact(rect, id, Sense::click());
    let p = ui.painter();
    let fill = if selected {
        RAISED
    } else if r.hovered() {
        Color32::from_rgb(22, 24, 31)
    } else {
        Color32::TRANSPARENT
    };
    p.rect_filled(rect, CornerRadius::same(5), fill);
    if selected {
        p.rect_stroke(rect, CornerRadius::same(5), Stroke::new(1.0_f32, BORDER_HI), StrokeKind::Inside);
    }
    focus_ring(p, &r, rect);
    p.text(rect.center() + vec2(0.0, 1.0), Align2::CENTER_CENTER, label, body(SMALL), if selected || r.hovered() { TEXT } else { MUTED });
    r.clicked()
}

/// Thin progress bar. `None` with `busy` draws a sliding segment (the caller keeps repainting while it shows).
pub fn progress(p: &Painter, rect: Rect, frac: Option<f32>, t: f64) {
    p.rect_filled(rect, CornerRadius::same(2), BORDER);
    let (a, b) = match frac {
        Some(f) => (0.0, f.clamp(0.0, 1.0)),
        None => {
            let c = (t as f32 * 0.6) % 1.3 - 0.3;
            (c.max(0.0), (c + 0.3).min(1.0))
        }
    };
    if b > a {
        let seg = Rect::from_min_max(pos2(rect.left() + rect.width() * a, rect.top()), pos2(rect.left() + rect.width() * b, rect.bottom()));
        p.rect_filled(seg, CornerRadius::same(2), ACCENT);
    }
}

pub fn size_of(p: &Painter, text: &str, font: FontId) -> Vec2 {
    p.layout_no_wrap(text.to_string(), font, TEXT).size()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn embedded_images_decode() {
        for png in [LOGO_ICON, APP_ICON] {
            assert!(image::load_from_memory(png).is_ok());
        }
    }

    /// Every character the window prints with Rajdhani must be in Rajdhani itself, not borrowed from a fallback font
    /// or drawn as a box: the UI strings are ASCII by rule, so the whole printable ASCII range is checked.
    #[test]
    fn rajdhani_covers_printable_ascii() {
        let ctx = Context::default();
        let mut defs = FontDefinitions::empty();
        defs.font_data.insert("rj".into(), Arc::new(FontData::from_static(FONT_MEDIUM)));
        defs.font_data.insert("rjb".into(), Arc::new(FontData::from_static(FONT_BOLD)));
        defs.families.insert(FontFamily::Name("m".into()), vec!["rj".into()]);
        defs.families.insert(FontFamily::Name("b".into()), vec!["rjb".into()]);
        defs.families.insert(FontFamily::Proportional, vec!["rj".into()]);
        defs.families.insert(FontFamily::Monospace, vec!["rj".into()]);
        ctx.set_fonts(defs);
        let _ = ctx.run(Default::default(), |_| {});
        // '?' is skipped: without a box glyph in the font, egui uses '?' as its replacement, so has_glyph('?') is false
        // by construction even though Rajdhani draws it.
        let ascii: String = (0x20u8..0x7f).map(char::from).filter(|c| *c != '?').collect();
        for fam in ["m", "b"] {
            let id = FontId::new(16.0, FontFamily::Name(fam.into()));
            ctx.fonts(|f| {
                for c in ascii.chars() {
                    assert!(f.has_glyph(&id, c), "Rajdhani {fam} has no glyph for {c:?}");
                }
            });
        }
    }
}
