//! The supported version matrix: the only versions the selector offers. Kept in step with `platform/stonecutter.properties.toml`,
//! the root build (26.2) and `docs/compat-matrix.md`.

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Loader {
    /// Fabric Loader through meta.fabricmc.net.
    Fabric,
    /// Fabric Loader on Ornithe intermediary gen2 through meta.ornithemc.net (1.8.9, built with Feather gen2).
    Ornithe,
}

#[derive(Debug, Clone, Copy)]
pub struct Target {
    pub id: &'static str,
    pub renderer: &'static str,
    pub mappings: &'static str,
    /// Java major the version is expected to run on. The Mojang profile (`javaVersion`) wins when it disagrees; a warning is logged.
    pub java: u32,
    pub loader: Loader,
    /// Where a build of the client for this version puts its jar, relative to the repository root (used to find it from a checkout).
    pub build_dir: &'static str,
}

pub const FABRIC_LOADER: &str = "0.20.1";

pub const MATRIX: [Target; 6] = [
    Target { id: "26.2", renderer: "Meteor (own)", mappings: "Mojang", java: 25, loader: Loader::Fabric, build_dir: "build/libs" },
    Target { id: "1.21.11", renderer: "GuiGraphics", mappings: "Mojang", java: 21, loader: Loader::Fabric, build_dir: "platform/versions/1.21.11/build/libs" },
    Target { id: "1.20.4", renderer: "GuiGraphics", mappings: "Mojang", java: 17, loader: Loader::Fabric, build_dir: "platform/versions/1.20.4/build/libs" },
    Target { id: "1.16.5", renderer: "PoseStack", mappings: "Mojang", java: 8, loader: Loader::Fabric, build_dir: "platform/versions/1.16.5/build/libs" },
    Target { id: "1.16.1", renderer: "PoseStack", mappings: "Mojang", java: 8, loader: Loader::Fabric, build_dir: "platform/versions/1.16.1/build/libs" },
    Target {
        id: "1.8.9",
        renderer: "fixed-function GL",
        mappings: "Feather gen2",
        java: 8,
        loader: Loader::Ornithe,
        build_dir: "platform/versions/1.8.9/build/libs",
    },
];

pub fn find(id: &str) -> Option<&'static Target> {
    MATRIX.iter().find(|t| t.id == id)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn matrix_is_the_six_supported_versions() {
        let ids: Vec<_> = MATRIX.iter().map(|t| t.id).collect();
        assert_eq!(ids, ["26.2", "1.21.11", "1.20.4", "1.16.5", "1.16.1", "1.8.9"]);
        assert_eq!(find("1.8.9").map(|t| t.loader), Some(Loader::Ornithe));
        assert_eq!(find("1.8.9").map(|t| t.java), Some(8));
        assert!(find("1.12.2").is_none());
    }
}
