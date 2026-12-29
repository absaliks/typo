# Typo

A Compose Multiplatform desktop typing test application.

## Features

- Displays typing speed (CPM), accuracy, and typo count when finished

## Project Structure

- [shared](./shared) — Shared typing test engine, Compose UI, and Compose resources.
- [desktopApp](./desktopApp) — JVM desktop application entry point

Texts for typing tests are loaded from the bundled, AI-generated `shared/src/commonMain/composeResources/files/texts.txt` (100 lines, ~175 characters each). To use your own, pass a file path as a command-line argument or `texts` VM option.

## Running

```bash
./gradlew :desktopApp:run
# Or with a custom texts file:
./gradlew :desktopApp:run --args="path/to/texts.txt"
```

## Testing

```bash
./gradlew :shared:jvmTest
```
