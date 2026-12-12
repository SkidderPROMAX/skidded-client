//! Skidded Launcher library: everything except the window shell.
//!
//! The GUI (`ui`, `fx`) is a thin layer over the async engine (`engine`, `net`, `mojang`, `loader`, `java`, `mods`,
//! `instance`, `launch`). The engine never touches egui: it talks to the UI through [`events::Event`] values.

pub mod accounts;
pub mod engine;
pub mod error;
pub mod events;
pub mod fx;
pub mod instance;
pub mod java;
pub mod launch;
pub mod loader;
pub mod logging;
pub mod matrix;
pub mod mods;
pub mod mojang;
pub mod net;
pub mod paths;
pub mod settings;
pub mod ui;
