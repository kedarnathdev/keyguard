# Changelog

All notable changes to KeyGuard will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.10.0] - 2026-12-20

### Changed
- Typing is quicker. The key preview used to be a popup window: every press
  added or moved that window and every release removed it, which is two
  window-manager transactions per character on the thread that has to deliver
  the next one, plus a 60 ms fade-and-scale on the way in. It is now drawn by
  the keyboard itself, in the frame the pressed key is already painted in, the
  way AOSP's keyboard keeps its preview inside the keyboard window. Measured in
  the test harness, a keystroke with the preview on went from 5.07 ms to 0.038 ms
- The haptic is requested after the character reaches the editor instead of
  before it, so the letter never waits behind a call into the window manager.
  Same system key-click effect as before, so the feel of the buzz is unchanged
- Typing an ordinary lowercase letter no longer rebuilds the whole key layout.
  Only a letter typed while shift is on changes the labels, so only that one
  does the work. The plain keystroke path halved, 142 us to 79 us

### Removed
- The preview popup window and its two animations

## [Unreleased]

### Fixed
- The pin and delete controls on a clipboard row were font characters in
  wrap-content TextViews, so their size came from text measurement and the
  device's font: on a real phone they rendered a few dp tall (the star as a dot,
  the cross as two short strokes) and left nothing to tap. They are drawn
  icons now, 20dp inside a fixed 44dp touch target
- The screenshot harness renders the clipboard panel at the smaller pixel scale
  a downscaled capture shows, and a layout test asserts the icon targets are a
  fixed 44dp, so this class of bug is caught before a build goes out

### Added
- Clipboard history: a clipboard button in the toolbar opens a panel of recent
  copies. Tap a clip to paste it, pin one so it survives clearing and eviction,
  delete a single clip, or clear every unpinned clip. The last 20 unpinned
  clips are kept and unpinned clips expire after 12 hours; pinned clips stay
  until deleted. History is captured when the keyboard appears and whenever the
  clipboard changes while it is up, and is never captured in a password or
  no-personalized-learning field. Text only, stored on the device
- A Clipboard history switch in Settings > Keyboard

### Fixed
- Settings and the keyboard read different preference files: the settings
  screen wrote to the framework default while the keyboard, suggestions,
  autocorrect and the app theme read "keyguard_prefs", so choosing a keyboard
  theme (and the vibration, popup and suggestion switches) did nothing. They
  now share one file, and values already stored in the old one are carried
  across on first launch
- A theme chosen in Settings now also reaches a keyboard that is already open

### Changed
- The toolbar strip no longer carries an emoji button; the emoji key in the
  bottom row opens the panel. Settings and hide-keyboard remain

### Added
- Keyboard themes: Gboard Dark, Gboard Light, KeyGuard Purple, Ocean, Sunset,
  Forest and Mono, plus "follow system", chosen from Settings and applied to
  the keys, toolbar strip, suggestions, key preview and emoji panel
- The choice re-themes an open keyboard immediately, without restarting it

### Fixed
- Shift and caps lock now change the letter labels on the keys, not only the
  text that reaches the editor; caps lock draws its own locked glyph
- The shift glyph keeps its contrast on the active (accent) key in every theme

### Changed
- Keyboard layout now follows Gboard: a digit row on top, uppercase letter
  labels, 4.6dp key gaps and 4.3dp edge padding on a ten-unit grid, 36dp / 38dp
  / 41dp rows, a 1.5-unit shift and backspace, and the
  `?123 , emoji space . enter` bottom row with a language label on the space bar
  and a pill-shaped Enter key
- Wide keys now cover the gaps they span, so every ten-unit row is exactly the
  same width instead of the shift row sitting 11px narrow and off-centre
- Suggestion strip is now a 52dp strip that shows the toolbar (settings, emoji,
  hide keyboard) when there are no suggestions
- Key press shows a short sink-and-shrink travel, and the key preview animates
  in over 60ms instead of 90ms
- Keys resolve a tap in the gap between two keys to the nearer key in the same
  row; a tap in the gap between rows no longer types a key from the row above

### Added
- Emoji panel behind the emoji key and the toolbar
- Reference-metric layout tests and a screenshot renderer for the whole keyboard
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
