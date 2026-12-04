# Changelog

All notable changes to KeyGuard will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- Room database implementation for learned words storage
- Suggestion engine with autocomplete functionality
- Autocorrect engine with common misspelling corrections
- Comprehensive unit tests for keyboard, suggestion, and autocorrect engines
- Key repeat functionality for backspace key
- Proper keyboard layout with row-based rendering
- Caps lock support (double-tap shift)
- Security documentation (SECURITY.md)
- Changelog file

### Changed
- Completely redesigned keyboard layout engine with proper row tracking
- Improved keyboard view with better touch handling
- Updated dependencies to latest versions
- Enhanced ProGuard rules for Room database
- Fixed hardcoded strings to use string resources
- Improved error handling and null safety

### Fixed
- Keyboard keys now properly align in rows
- Suggestion bar now displays actual suggestions
- Shift key properly resets after typing
- Backspace key repeat now works correctly
- Theme issues with dark mode
- Missing Room database implementation

## [1.0.0] - 2024-01-XX

### Added
- Initial release of KeyGuard Privacy Keyboard
- QWERTY keyboard layout
- Support for numeric and phone keypads
- Symbol keyboard
- Dark and light themes
- Haptic feedback (no vibration permission needed)
- Settings activity with customization options
- Open source under GPL-3.0 license

### Security
- No internet permission
- No data collection
- No telemetry
- Privacy-first design

---

## Version numbering

- **Major (X.0.0)**: Breaking changes, major features
- **Minor (1.X.0)**: New features, backwards compatible
- **Patch (1.0.X)**: Bug fixes, minor improvements

## Release Notes

Each release includes APKs for:
- **app-debug.apk**: For testing and development
- **app-release.apk**: Signed production build

See [Releases](https://github.com/kedarnathdev/keyguard/releases) for download.
