#!/usr/bin/env bash
# Builds an AppImage with linuxdeploy. Run from launcher/ on Linux after `cargo build --release`.
# Needs linuxdeploy (https://github.com/linuxdeploy/linuxdeploy) on PATH. Not run in CI yet.
set -euo pipefail
rm -rf target/AppDir
mkdir -p target/AppDir/usr/bin
cp target/release/skidded-launcher target/AppDir/usr/bin/
linuxdeploy --appdir target/AppDir \
  --executable target/release/skidded-launcher \
  --desktop-file packaging/skidded-launcher.desktop \
  --icon-file assets/app_icon.png \
  --icon-filename skidded-launcher \
  --output appimage
