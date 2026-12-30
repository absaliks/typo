# Typo

A Compose Multiplatform desktop typing test application.

## Features

- Displays typing speed (CPM, WPM, raw CPM, burst CPM), accuracy, consistency, length, typos/backspaces, and fastest/slowest word highlights when finished
- Persists typing sessions, per-word speeds, and per-character performance in SQLite
- Dedicated **Stats & Progression** view with:
  - Time range filters (`All time`, `7 days`, `30 days`, `Last 20`) and progression chart (CPM, WPM, Accuracy, Consistency) with 5-test moving average and raw CPM overlay
  - Overview KPIs including average speed, personal best, accuracy, consistency, raw speed, volume, practice time, and streaks
  - Fastest & slowest words rankings with length (`3+ chars`) and repetition (`Repeated (2+)`) filters
  - Key performance breakdown (most mistyped and slowest keys)
  - Recent sessions history table and clear-stats action

## Project Structure

- [shared](./shared) — Shared typing test engine, Compose UI, and Compose resources.
- [desktopApp](./desktopApp) — JVM desktop application entry point

Texts for typing tests are loaded from the bundled, AI-generated `shared/src/commonMain/composeResources/files/texts.txt` (100 lines, ~175 characters each). To use your own, pass a file path as a command-line argument or `texts` VM option.

Typing statistics are stored in SQLite at your OS user data directory by default:
- Linux: `${XDG_DATA_HOME:-~/.local/share}/typo/stats.db`
- macOS: `~/Library/Application Support/typo/stats.db`
- Windows: `%APPDATA%\typo\stats.db`

To override the database location, pass `-DstatsDb="path/to/stats.db"`.

## Running

```bash
./gradlew :desktopApp:run
# Or with a custom texts file and/or stats database:
./gradlew :desktopApp:run --args="path/to/texts.txt" -DstatsDb="path/to/stats.db"
```

## Building a Linux AppImage

Build a self-contained single-file executable (no JDK/JRE required on the target machine) using `:desktopApp:createReleaseDistributable`:

```bash
./build-AppImage.sh
```

The script uses `appimagetool` from `PATH` or downloads and caches it automatically in `desktopApp/build/appimage/`, and writes the result to `build/Typo-<arch>.AppImage` (e.g. `build/Typo-x86_64.AppImage`).

```bash
./build/Typo-x86_64.AppImage
# Or with a custom texts file:
./build/Typo-x86_64.AppImage path/to/texts.txt
# If FUSE is unavailable:
APPIMAGE_EXTRACT_AND_RUN=1 ./build/Typo-x86_64.AppImage
```

## Testing

```bash
./gradlew :shared:jvmTest
```
