#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

APP_NAME="Typo"
PACKAGE_NAME="absaliks.typo"
ARCH="${ARCH:-$(uname -m)}"
DIST_DIR="$ROOT_DIR/desktopApp/build/compose/binaries/main-release/app/$PACKAGE_NAME"
WORK_DIR="$ROOT_DIR/desktopApp/build/appimage"
APPDIR="$WORK_DIR/AppDir"
OUTPUT_FILE="$ROOT_DIR/build/${APP_NAME}-${ARCH}.AppImage"

"$ROOT_DIR/gradlew" -p "$ROOT_DIR" :desktopApp:createReleaseDistributable

if [[ ! -x "$DIST_DIR/bin/$PACKAGE_NAME" ]]; then
    echo "Error: expected release launcher not found at $DIST_DIR/bin/$PACKAGE_NAME" >&2
    exit 1
fi

mkdir -p "$WORK_DIR"

USE_EXTRACT_AND_RUN=0
if command -v appimagetool >/dev/null 2>&1; then
    APPIMAGETOOL="$(command -v appimagetool)"
else
    APPIMAGETOOL="$WORK_DIR/appimagetool-${ARCH}.AppImage"
    USE_EXTRACT_AND_RUN=1
    if [[ ! -x "$APPIMAGETOOL" ]]; then
        APPIMAGETOOL_URL="https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-${ARCH}.AppImage"
        TMP_TOOL="${APPIMAGETOOL}.tmp"
        rm -f "$TMP_TOOL"
        echo "Downloading appimagetool from $APPIMAGETOOL_URL..."
        if command -v curl >/dev/null 2>&1; then
            curl -fsSL "$APPIMAGETOOL_URL" -o "$TMP_TOOL"
        elif command -v wget >/dev/null 2>&1; then
            wget -qO "$TMP_TOOL" "$APPIMAGETOOL_URL"
        else
            echo "Error: neither curl nor wget is available to download appimagetool" >&2
            exit 1
        fi
        chmod +x "$TMP_TOOL"
        mv "$TMP_TOOL" "$APPIMAGETOOL"
    fi
fi

rm -rf "$APPDIR"
mkdir -p "$APPDIR/usr"

cp -a "$DIST_DIR/." "$APPDIR/usr/"
cp "$APPDIR/usr/lib/${PACKAGE_NAME}.png" "$APPDIR/typo.png"
ln -sf typo.png "$APPDIR/.DirIcon"

cat <<EOF > "$APPDIR/typo.desktop"
[Desktop Entry]
Type=Application
Name=$APP_NAME
Exec=$PACKAGE_NAME
Icon=typo
Categories=Utility;
EOF

cat <<EOF > "$APPDIR/AppRun"
#!/bin/sh
set -eu
HERE="\$(dirname "\$(readlink -f "\$0")")"
exec "\$HERE/usr/bin/$PACKAGE_NAME" "\$@"
EOF
chmod +x "$APPDIR/AppRun"

mkdir -p "$ROOT_DIR/build"
rm -f "$OUTPUT_FILE"

if [[ "$USE_EXTRACT_AND_RUN" -eq 1 ]]; then
    ARCH="$ARCH" APPIMAGE_EXTRACT_AND_RUN=1 "$APPIMAGETOOL" "$APPDIR" "$OUTPUT_FILE"
else
    ARCH="$ARCH" "$APPIMAGETOOL" "$APPDIR" "$OUTPUT_FILE"
fi

chmod +x "$OUTPUT_FILE"
echo "Built $OUTPUT_FILE ($(du -h "$OUTPUT_FILE" | cut -f1))"
