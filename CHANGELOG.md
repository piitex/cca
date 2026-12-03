# Changelog

All notable changes are listed here. The format follows [Keep a Changelog](https://keepachangelog.com/),
and the project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added
- A model's README can be read on the Download tab: open a repo and pick README, next to its files
- New llama.cpp options on the Models screen: speculative decoding (including MTP and draft models), Adaptive-P
  sampling, reasoning effort and a budget message, unloading the model when idle, the prompt cache in system
  memory, context checkpoints, unified KV cache, the f8_e4m3 cache type, on-demand tensor loading, and keeping
  feed-forward weights or an expert cache for large models
- Generate with AI in the character and user creators: describe who you want and the model writes the name, persona,
  first message, scenario and lorebook. Keep, skip or rewrite each part, or ask for a change, before it goes into
  the form. Nothing is saved until you create or save as usual
- New ideas in the Generate with AI window: the model suggests fresh descriptions to start from, each drawn from
  different settings, or for a user, different ties to the character
- Name options for the roleplay chat style: show or hide names (yours on its own), put them beside, above or below
  the picture, and set their alignment, spacing, size, bold, italic and color

### Fixed
- Setting the repeat or DRY window to -1 (the whole context) made every reply fail on current llama.cpp builds

### Security
- Web pages open in a browser can no longer call the local llama-server

### Changed
- The llama.cpp options now match current builds. Update an old backend on the Updates screen if it won't start
- The Cloud tab's example address uses llama-server's new default port, 9931
- What's new on the Updates screen's App tab shows the release notes formatted
- In the roleplay chat style your picture is the same size as the character's, set by Portrait width and height.
  The separate setting for your size is gone

## [1.1] - 2026-12-02

### Added
- Updates screen, App tab: checks GitHub for a new version of CCA, shows what's new and downloads it with a
  checksum check. On Windows it then opens the installer; on Linux and macOS it says how to install it
- A red count on the Updates button when there's a newer CCA or a newer build of the installed backend, looked
  up when CCA starts
- Editing a character straight from its chat: the Edit Character button, its avatar or a message's right click menu
- Chat avatar options: seven shapes, corner roundness, borders and the size of your own picture
- Tabs along the top, with searchable pages of portrait cards that show their buttons on hover and a button for a
  new one at the bottom

### Changed
- Updated to RenGL 0.2.0

## [1.0] - 2026-11-10

First public release.

### Added
- Character cards: create, edit, import and export (SillyTavern- and BackyardAI-style PNG cards)
- Users (personas), lorebooks, chats and folders
- Local models through llama.cpp, with in-app download of the backend and models from Hugging Face
- Connection to an OpenAI-compatible server or cloud endpoint
- Hardware probe with setting suggestions
- App password that encrypts characters, users, chats, images and stored keys
- Themes, animated backgrounds and a spell checker
- Installers for Windows (x64), Linux (x64, arm64; `.deb` and `.rpm`) and macOS (x64, arm64)

### Notes
- The installers are not code-signed. See the README for how to get past SmartScreen and Gatekeeper.
- Linux and macOS builds have had little testing.
