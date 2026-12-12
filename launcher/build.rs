fn main() {
    // Executable icon (Explorer, taskbar): assets/app.ico through assets/launcher.rc.
    if std::env::var("CARGO_CFG_TARGET_OS").map(|o| o == "windows").unwrap_or(false) {
        embed_resource::compile("assets/launcher.rc", embed_resource::NONE);
    }
}
