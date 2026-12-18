# NovelReader

An ad-free Android browser for reading web novels.

## Modes

- **Clean Web** (default): the site with ads and trackers filtered out.
- **Reader**: the chapter text extracted from the page and shown natively.
- **Normal Web**: the site unfiltered, as a fallback when filtering breaks a page.

![NovelReader UI mockup](docs/design/mockup.jpg)

## Stack

- Kotlin, Jetpack Compose, MVVM
- Android WebView, with filtering by Brave's adblock-rust through JNI
- Room and DataStore for local data
- minSdk 29 (Android 10), targetSdk 36

## Modules

- `:app` is the application, organized by package.
- `:adblock` is the native filter library.

## Design

The technical design spec is kept outside the repo. Ask the project owner for access.

## Contributing

Read [CLAUDE.md](CLAUDE.md) before writing code. It holds the coding guidelines for people and AI assistants alike.
