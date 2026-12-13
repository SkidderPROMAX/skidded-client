//! Procedural art of the window: the hero backdrop (gradient, glows, stars, a voxel skyline in three layers), the
//! navigation icons and the pixel avatar of a player. Nothing here is an image file: it is all drawn with the painter, so
//! it scales and costs no asset. Every color comes from `fx` or is a tint of it.

use crate::fx;
use eframe::egui::{pos2, vec2, Color32, CornerRadius, Mesh, Painter, Pos2, Rect, Shape, Stroke, StrokeKind};

/// Vertical gradient over `rect`.
pub fn vgradient(p: &Painter, rect: Rect, top: Color32, bottom: Color32) {
    let mut m = Mesh::default();
    m.colored_vertex(rect.left_top(), top);
    m.colored_vertex(rect.right_top(), top);
    m.colored_vertex(rect.right_bottom(), bottom);
    m.colored_vertex(rect.left_bottom(), bottom);
    m.add_triangle(0, 1, 2);
    m.add_triangle(0, 2, 3);
    p.add(Shape::mesh(m));
}

/// Soft radial glow: `color` at the center, fading to nothing at `radius`.
pub fn glow(p: &Painter, c: Pos2, radius: f32, color: Color32) {
    const N: u32 = 48;
    let mut m = Mesh::default();
    m.colored_vertex(c, color);
    for i in 0..=N {
        let a = i as f32 / N as f32 * std::f32::consts::TAU;
        m.colored_vertex(c + vec2(a.cos(), a.sin()) * radius, Color32::TRANSPARENT);
    }
    for i in 1..=N {
        m.add_triangle(0, i, i + 1);
    }
    p.add(Shape::mesh(m));
}

/// Deterministic pseudo-random number in 0..1 for an index and a seed (no state, so the picture never flickers).
fn hash01(i: i32, seed: u32) -> f32 {
    let mut x = (i as u32).wrapping_mul(0x9E37_79B9) ^ seed.wrapping_mul(0x85EB_CA6B);
    x ^= x >> 16;
    x = x.wrapping_mul(0x7FEB_352D);
    x ^= x >> 15;
    x = x.wrapping_mul(0x846C_A68B);
    x ^= x >> 16;
    (x & 0xFFFF) as f32 / 65535.0
}

/// Height in blocks of a skyline column: two slow waves plus a little noise, so hills read as terrain, not static.
fn column_height(i: i32, seed: u32, base: f32, amp: f32) -> i32 {
    let f = i as f32;
    let s = seed as f32;
    let wave = (f * 0.11 + s).sin() * 0.6 + (f * 0.037 + s * 1.7).sin() * 0.9 + (f * 0.23 + s * 0.3).sin() * 0.25;
    (base + wave * amp + hash01(i, seed) * 1.2).round().max(1.0) as i32
}

/// The hero backdrop of the home page. `t` (seconds) only moves the glows and the stars, slowly.
pub fn backdrop(p: &Painter, rect: Rect, t: f64) {
    let p = p.with_clip_rect(rect);
    let t = t as f32;
    vgradient(&p, rect, Color32::from_rgb(24, 16, 56), Color32::from_rgb(11, 10, 20));
    let (w, h) = (rect.width(), rect.height());
    glow(&p, rect.min + vec2(w * (0.30 + 0.03 * (t * 0.13).sin()), h * 0.42), w * 0.42, fx::ACCENT.gamma_multiply(0.42));
    glow(&p, rect.min + vec2(w * (0.82 + 0.02 * (t * 0.09).cos()), h * 0.18), w * 0.30, Color32::from_rgb(40, 170, 255).gamma_multiply(0.20));
    glow(&p, rect.min + vec2(w * 0.62, h * 0.70), w * 0.35, Color32::from_rgb(255, 70, 160).gamma_multiply(0.10));

    for i in 0..90 {
        let x = rect.left() + hash01(i, 7) * w;
        let y = rect.top() + hash01(i, 11) * h * 0.62;
        let tw = 0.55 + 0.45 * (t * (0.6 + hash01(i, 13) * 1.4) + hash01(i, 17) * 6.3).sin();
        let r = 0.6 + hash01(i, 19) * 1.1;
        p.circle_filled(pos2(x, y), r, Color32::WHITE.gamma_multiply(0.25 + 0.55 * tw * hash01(i, 23)));
    }

    // Three skyline layers, far to near: bigger blocks, darker and closer to the bottom edge.
    let layers: [(f32, f32, f32, u32, Color32, Color32); 3] = [
        (14.0, 0.50, 3.0, 3, Color32::from_rgb(52, 38, 112), Color32::from_rgb(70, 52, 150)),
        (22.0, 0.34, 2.6, 5, Color32::from_rgb(33, 25, 74), Color32::from_rgb(92, 66, 200)),
        (34.0, 0.20, 2.2, 9, Color32::from_rgb(18, 15, 36), Color32::from_rgb(124, 92, 255)),
    ];
    for (li, (block, rise, amp, seed, body, edge)) in layers.into_iter().enumerate() {
        let base = (h * rise) / block;
        let cols = (w / block).ceil() as i32 + 1;
        for i in 0..cols {
            let n = column_height(i, seed, base, amp);
            let x = rect.left() + i as f32 * block;
            let top = rect.bottom() - n as f32 * block;
            p.rect_filled(Rect::from_min_max(pos2(x, top), pos2(x + block + 0.5, rect.bottom())), CornerRadius::ZERO, body);
            // Lit top face of the column, a thin strip like grass on a block.
            p.rect_filled(
                Rect::from_min_max(pos2(x, top), pos2(x + block + 0.5, top + (block * 0.16).max(2.0))),
                CornerRadius::ZERO,
                edge.gamma_multiply(0.85),
            );
            if li == 2 {
                // Block seams on the nearest layer only: it reads as voxels without busy noise far away.
                let seam = Stroke::new(1.0_f32, Color32::from_rgb(12, 10, 24));
                let mut y = top + block;
                while y < rect.bottom() {
                    p.line_segment([pos2(x, y), pos2(x + block, y)], seam);
                    y += block;
                }
                p.line_segment([pos2(x, top), pos2(x, rect.bottom())], seam);
            }
        }
    }
    // Fade into the page color at the bottom, so cards below sit on a calm surface.
    let fade = Rect::from_min_max(pos2(rect.left(), rect.bottom() - h * 0.38), rect.right_bottom());
    vgradient(&p, fade, Color32::TRANSPARENT, fx::BG.gamma_multiply(0.92));
}

/// Translucent dark card used over the backdrop.
pub fn glass(p: &Painter, rect: Rect, radius: u8) {
    p.rect_filled(rect, CornerRadius::same(radius), Color32::from_rgba_unmultiplied(14, 14, 24, 214));
    p.rect_stroke(rect, CornerRadius::same(radius), Stroke::new(1.0_f32, Color32::from_rgba_unmultiplied(255, 255, 255, 22)), StrokeKind::Inside);
    p.line_segment(
        [rect.left_top() + vec2(radius as f32, 0.5), rect.right_top() + vec2(-(radius as f32), 0.5)],
        Stroke::new(1.0_f32, Color32::from_rgba_unmultiplied(255, 255, 255, 30)),
    );
}

/// Accent halo behind the main button; `pulse` 0..1 breathes it while the button is usable.
pub fn button_glow(p: &Painter, rect: Rect, pulse: f32) {
    for i in 1..=6 {
        let e = i as f32 * 3.0;
        let a = (0.10 + 0.06 * pulse) * (1.0 - i as f32 / 7.0);
        p.rect_filled(rect.expand(e), CornerRadius::same((8.0 + e) as u8), fx::ACCENT.gamma_multiply(a));
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Icon {
    Home,
    Versions,
    Settings,
    Console,
    Refresh,
    Chevron,
}

/// Line icon, about 20 px, centered on `c`.
pub fn icon(p: &Painter, kind: Icon, c: Pos2, color: Color32) {
    let s = Stroke::new(1.7_f32, color);
    match kind {
        Icon::Home => {
            p.line_segment([c + vec2(-9.0, -1.0), c + vec2(0.0, -9.0)], s);
            p.line_segment([c + vec2(0.0, -9.0), c + vec2(9.0, -1.0)], s);
            p.rect_stroke(Rect::from_min_max(c + vec2(-6.5, -2.5), c + vec2(6.5, 8.0)), CornerRadius::same(1), s, StrokeKind::Middle);
            p.rect_filled(Rect::from_min_max(c + vec2(-2.0, 2.5), c + vec2(2.0, 8.0)), CornerRadius::same(1), color);
        }
        Icon::Versions => {
            for (dx, dy) in [(-5.0, -5.0), (5.0, -5.0), (-5.0, 5.0), (5.0, 5.0)] {
                p.rect_stroke(Rect::from_center_size(c + vec2(dx, dy), vec2(7.5, 7.5)), CornerRadius::same(2), s, StrokeKind::Middle);
            }
        }
        Icon::Settings => {
            p.circle_stroke(c, 5.5, s);
            p.circle_filled(c, 2.0, color);
            for i in 0..8 {
                let a = i as f32 * std::f32::consts::TAU / 8.0;
                let d = vec2(a.cos(), a.sin());
                p.line_segment([c + d * 7.0, c + d * 10.0], Stroke::new(2.4_f32, color));
            }
        }
        Icon::Console => {
            p.rect_stroke(Rect::from_center_size(c, vec2(20.0, 16.0)), CornerRadius::same(3), s, StrokeKind::Middle);
            p.line_segment([c + vec2(-6.0, -3.0), c + vec2(-2.5, 0.0)], s);
            p.line_segment([c + vec2(-2.5, 0.0), c + vec2(-6.0, 3.0)], s);
            p.line_segment([c + vec2(0.5, 3.5), c + vec2(6.0, 3.5)], s);
        }
        Icon::Refresh => {
            let pts: Vec<Pos2> = (0..=20)
                .map(|i| {
                    let a = 0.5 + i as f32 / 20.0 * 4.9;
                    c + vec2(a.cos(), a.sin()) * 7.0
                })
                .collect();
            let end = *pts.last().unwrap_or(&c);
            p.add(Shape::line(pts, s));
            p.line_segment([end, end + vec2(1.0, -5.0)], s);
            p.line_segment([end, end + vec2(5.0, 1.0)], s);
        }
        Icon::Chevron => {
            p.line_segment([c + vec2(-4.0, -2.0), c + vec2(0.0, 2.5)], s);
            p.line_segment([c + vec2(0.0, 2.5), c + vec2(4.0, -2.0)], s);
        }
    }
}

/// FNV-1a of a name: the same player always gets the same avatar.
fn name_hash(name: &str) -> u32 {
    name.bytes().fold(0x811C_9DC5u32, |h, b| (h ^ b as u32).wrapping_mul(0x0100_0193))
}

/// 8 x 8 pixel face drawn from the player name (skin, hair and eye colors picked from small palettes), in `rect`.
pub fn avatar(p: &Painter, rect: Rect, name: &str) {
    const SKIN: [(u8, u8, u8); 5] = [(245, 205, 170), (224, 172, 130), (198, 140, 100), (150, 100, 70), (110, 72, 50)];
    const HAIR: [(u8, u8, u8); 6] = [(40, 28, 20), (90, 56, 30), (200, 150, 70), (20, 20, 24), (170, 60, 40), (124, 92, 255)];
    const EYES: [(u8, u8, u8); 4] = [(60, 90, 200), (60, 140, 80), (90, 60, 40), (124, 92, 255)];
    let h = name_hash(name);
    let rgb = |c: (u8, u8, u8)| Color32::from_rgb(c.0, c.1, c.2);
    let skin = rgb(SKIN[(h % 5) as usize]);
    let hair = rgb(HAIR[((h >> 4) % 6) as usize]);
    let eye = rgb(EYES[((h >> 8) % 4) as usize]);
    let fringe = 1 + ((h >> 12) % 2) as usize;
    let px = rect.width() / 8.0;
    p.rect_filled(rect, CornerRadius::same(4), skin);
    let p2 = p.with_clip_rect(rect);
    for y in 0..8usize {
        for x in 0..8usize {
            let c = if y <= fringe || (y == fringe + 1 && (x == 0 || x == 7)) {
                Some(hair)
            } else if y == 4 && (x == 1 || x == 6) {
                Some(Color32::WHITE)
            } else if y == 4 && (x == 2 || x == 5) {
                Some(eye)
            } else if y == 6 && (x == 3 || x == 4) {
                Some(skin.gamma_multiply(0.62))
            } else {
                None
            };
            if let Some(c) = c {
                let r = Rect::from_min_size(rect.min + vec2(x as f32 * px, y as f32 * px), vec2(px + 0.5, px + 0.5));
                p2.rect_filled(r, CornerRadius::ZERO, c);
            }
        }
    }
    p.rect_stroke(rect, CornerRadius::same(4), Stroke::new(1.0_f32, Color32::from_rgba_unmultiplied(255, 255, 255, 40)), StrokeKind::Inside);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn same_name_same_face_and_stable_noise() {
        assert_eq!(name_hash("Skidded"), name_hash("Skidded"));
        assert_ne!(name_hash("Skidded"), name_hash("Steve"));
        for i in -50..200 {
            let v = hash01(i, 3);
            assert!((0.0..=1.0).contains(&v));
            assert!(column_height(i, 3, 8.0, 3.0) >= 1);
        }
    }
}
