//! Mod loader profiles. Fabric for every version that has a Fabric intermediary, Ornithe (Fabric Loader on
//! intermediary gen2) for 1.8.9. Both metadata services answer with a Mojang-style profile JSON.
//!
//! Endpoints (checked against the live services before use):
//! - Fabric:  `https://meta.fabricmc.net/v2/versions/loader/<game>/<loader>/profile/json`
//! - Ornithe: `https://meta.ornithemc.net/v3/versions/fabric-loader/<game>/<loader>/profile/json`

use crate::matrix::{Loader, Target, FABRIC_LOADER};

pub fn profile_url(target: &Target) -> String {
    match target.loader {
        Loader::Fabric => format!("https://meta.fabricmc.net/v2/versions/loader/{}/{FABRIC_LOADER}/profile/json", target.id),
        Loader::Ornithe => format!("https://meta.ornithemc.net/v3/versions/fabric-loader/{}/{FABRIC_LOADER}/profile/json", target.id),
    }
}

pub fn label(loader: Loader) -> &'static str {
    match loader {
        Loader::Fabric => "Fabric",
        Loader::Ornithe => "Ornithe (Fabric Loader, intermediary gen2)",
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::matrix::find;

    #[test]
    fn urls_per_loader() {
        assert_eq!(profile_url(find("26.2").unwrap()), "https://meta.fabricmc.net/v2/versions/loader/26.2/0.20.1/profile/json");
        assert_eq!(profile_url(find("1.8.9").unwrap()), "https://meta.ornithemc.net/v3/versions/fabric-loader/1.8.9/0.20.1/profile/json");
    }
}
