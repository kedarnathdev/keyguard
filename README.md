# KeyGuard - Privacy-First Android Keyboard 🔐

<div align="center">

[![Build Status](https://github.com/kedarnathdev/keyguard/workflows/Build%20and%20Release%20APK/badge.svg)](https://github.com/kedarnathdev/keyguard/actions)
[![Release](https://img.shields.io/github/v/release/kedarnathdev/keyguard)](https://github.com/kedarnathdev/keyguard/releases/latest)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0%2B-green.svg)](https://www.android.com/)

**A privacy-focused Android keyboard with zero data collection, no internet access, and complete transparency.**

[Download APK](https://github.com/kedarnathdev/keyguard/releases) • [Features](#features) • [Installation](#installation) • [Contributing](#contributing)

</div>

---

## 🛡️ Privacy First

**Your keyboard sees everything you type.** That's why KeyGuard was built from the ground up to protect your privacy:

- ✅ **No Internet Access** - Zero network permissions (enforced by Android OS)
- ✅ **No Telemetry** - No analytics, tracking, or usage data
- ✅ **No Cloud Storage** - Everything stays on your device
- ✅ **No Data Collection** - Your typing data never leaves your phone
- ✅ **Open Source** - Full transparency, audit the code yourself

**Not a promise. An architectural constraint.**

---

## ✨ Features

### Core Functionality
- 🎹 **Full QWERTY Keyboard** - Proper row-based layout with correct key alignment
- 🔤 **Word Suggestions** - Smart autocomplete powered by local dictionary and learned words (3 suggestions)
- ✏️ **Autocorrect** - Automatically fixes 30+ common misspellings (e.g., "teh" → "the")
- 📝 **Word Learning** - Remembers frequently used words locally with frequency tracking
- 📋 **Clipboard Support** - Easy paste functionality
- 🎯 **Context-Aware** - Different keyboard layouts for text, numbers, phone, and symbols

### Keyboard Behavior
- ⇧ **Smart Shift** - Single tap for one uppercase letter
- ⇪ **Caps Lock** - Double-tap Shift for all caps
- ⌫ **Backspace Repeat** - Hold to delete continuously
- ⎵ **Space + Autocorrect** - Automatically corrects last word on space
- ↵ **Context-Aware Enter** - Different actions (send, search, newline) based on field type

### User Experience
- 🎨 **Beautiful Themes** - Light, Dark, and System Default modes
- ✨ **Visual Feedback** - Keys highlight on press
- 📱 **Haptic Feedback** - Responsive key vibration (no VIBRATE permission needed!)
- ⚡ **Fast & Lightweight** - Optimized for performance (~1.5 MB)
- 📐 **Proper Key Sizing** - Standard Android keyboard layout

### Customization
- 🎚️ **Adjustable Settings** - Fine-tune your typing experience
- 🔊 **Toggle Haptic Feedback** - Enable/disable key vibration
- 💡 **Toggle Autocorrect** - Enable/disable spell correction
- 📝 **Toggle Word Learning** - Control whether keyboard learns new words
- 🎯 **Toggle Suggestions** - Enable/disable autocomplete

---

## 📥 Installation

### From Release APK

1. **Download** the latest APK from [Releases](https://github.com/kedarnathdev/keyguard/releases)
2. **Enable** "Install from Unknown Sources" in Android settings
3. **Install** the APK
4. **Configure** your keyboard:
   - Go to: Settings → System → Languages & input → Virtual keyboard
   - Enable **KeyGuard Keyboard**
   - Select it as your default keyboard

### From Source

```bash
# Clone the repository
git clone https://github.com/kedarnathdev/keyguard.git
cd keyguard

# Build debug APK
./gradlew assembleDebug

# Build release APK (app/build/outputs/apk/release/app-release.apk)
./gradlew assembleRelease

# Run the unit tests
./gradlew testDebugUnitTest

# Install on connected device
./gradlew installDebug
```

**Requirements:**
- Android Studio Hedgehog (2023.1.1) or later
- JDK 17
- Android SDK 34
- Gradle 8.2

### Signing

Android will not install an unsigned APK, so the release build needs a key:

- If `keystore.properties` exists at the repo root, `app-release.apk` is signed
  with that key. The file is git-ignored; create it like this:

  ```properties
  storeFile=/absolute/path/to/release.jks
  storePassword=...
  keyAlias=...
  keyPassword=...
  ```

  CI reads the same values from the `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
  `KEY_ALIAS` and `KEY_PASSWORD` repository secrets and writes the file itself.

- Without a key, `assembleRelease` leaves the APK unsigned. It will not install,
  and that is deliberate: a debug-signed build must never be published as a
  release. For a throwaway local test build only, pass
  `-PallowDebugSigning=true` to sign with the debug key:

  ```bash
  ./gradlew assembleRelease -PallowDebugSigning=true
  ```

- The `Build APK` workflow only builds and uploads the release APK when the
  `KEYSTORE_BASE64` secret is set, and it fails if that APK turns out to be
  signed with the Android debug key. The `Release APK` workflow refuses to
  publish without a key.

Pick one key before publishing: switching keys later means everyone has to
uninstall and reinstall. Until a key exists, use the debug APK
(`app-debug.apk`) to test on a device - it installs normally.

---

## 🏗️ Architecture

KeyGuard follows clean architecture principles with clear separation of concerns:

```
app/src/main/java/com/keyguard/keyboard/
├── keyboard/                           # Core keyboard implementation
│   ├── KeyGuardInputMethodService.kt  # Main IME service (lifecycle, input handling)
│   ├── KeyGuardKeyboard.kt            # Keyboard layout engine (QWERTY, symbols, numeric)
│   ├── KeyGuardKeyboardView.kt        # UI rendering (Canvas, touch events, suggestions)
│   ├── SuggestionEngine.kt            # Word autocomplete (prefix matching, learning)
│   └── AutocorrectEngine.kt           # Spell correction (misspellings, edit distance)
├── data/                               # Local data storage
│   ├── KeyGuardDatabase.kt            # Room database (singleton pattern)
│   ├── dao/LearnedWordDao.kt          # Data access (CRUD operations)
│   └── entity/LearnedWord.kt          # Data model (word, frequency, timestamp)
├── SettingsFragment.kt                 # Settings UI (preferences)
└── MainActivity.kt                     # Main activity (onboarding)
```

### Key Components

#### Input Layer
- **KeyGuardInputMethodService** - Android's InputMethodService implementation
  - Handles keyboard lifecycle (onCreate, onStartInput)
  - Processes key events and manages InputConnection
  - Coordinates between keyboard, suggestions, and autocorrect engines
  - Implements context-aware behavior (password detection, field types)

#### Keyboard Engine
- **KeyGuardKeyboard** - Layout and state management
  - Manages keyboard modes (text, symbols, numeric, phone)
  - Handles shift and caps lock states
  - Generates key layouts with proper row structure
  - Each key tracks: code, label, width, row, modifiers

#### Intelligence Engines
- **SuggestionEngine** - Word autocomplete
  - Queries Room database for learned words with prefix matching
  - Maintains built-in common English words (100+ words)
  - Ranks suggestions by frequency
  - Learns new words asynchronously
  
- **AutocorrectEngine** - Spell correction
  - Common misspellings map (30+ corrections)
  - Levenshtein edit distance algorithm
  - Preserves capitalization
  - Corrects on space key press

#### Data Layer
- **Room Database** - Local SQLite storage
  - Stores learned words with frequency tracking
  - Provides async CRUD operations via DAO
  - Indexed queries for fast prefix matching
  - Private app storage (no external access)

#### UI Layer
- **KeyGuardKeyboardView** - Custom View for rendering
  - Canvas-based hardware-accelerated drawing
  - Row-based key layout calculation
  - Touch event handling with key detection
  - Suggestion bar display
  - Theme-aware rendering (light/dark)

---

## 🔒 Security & Privacy

### Permissions
**KeyGuard requires ZERO dangerous permissions:**
- ❌ No Internet
- ❌ No Storage Access
- ❌ No Location
- ❌ No Contacts
- ❌ No Vibration (uses HapticFeedbackConstants)
- ✅ Only `BIND_INPUT_METHOD` (required for keyboard functionality)

### Privacy Guarantees
1. **Network Isolation** - No INTERNET permission means data cannot leave device
2. **Local Storage Only** - All data stored in app's private storage
3. **User Control** - Can disable word learning, clear learned words
4. **No Logging** - Keystrokes are not logged or stored permanently
5. **Open Source** - Code can be audited by anyone

### Haptic Feedback
Uses `View.performHapticFeedback()` instead of `VIBRATE` permission:
- Respects system settings
- No special permission required
- Feels natural and responsive

### For Sensitive Input
- Password fields detected automatically
- Suggestions disabled in password fields
- No permanent storage of sensitive text

---

## 🧪 Testing

KeyGuard includes comprehensive unit tests:

```bash
# Run all tests
./gradlew test

# Run specific test class
./gradlew test --tests KeyGuardKeyboardTest
```

### Test Coverage
- **KeyGuardKeyboardTest** (14 tests)
  - Keyboard mode switching
  - Shift and caps lock behavior
  - Layout structure
  - Key properties

- **AutocorrectEngineTest** (8 tests)
  - Common misspellings correction
  - Capitalization preservation
  - Edit distance algorithm
  - Enable/disable toggles

- **SuggestionEngineTest** (10 tests)
  - Suggestion generation
  - Prefix matching
  - Word learning
  - Enable/disable toggles

---

## 🤝 Contributing

Contributions are welcome! Please read our [Contributing Guidelines](CONTRIBUTING.md) first.

### Development Setup

1. Fork the repository
2. Clone your fork: `git clone https://github.com/YOUR-USERNAME/keyguard.git`
3. Create a feature branch: `git checkout -b feature/amazing-feature`
4. Make your changes
5. Run tests: `./gradlew test`
6. Commit: `git commit -m 'Add amazing feature'`
7. Push: `git push origin feature/amazing-feature`
8. Open a Pull Request

### Code Style
- Kotlin coding conventions
- 120 character line limit
- Meaningful variable names
- KDoc comments for public APIs
- Follow Material Design guidelines

### Code Quality Checks
```bash
# Run lint
./gradlew lint

# Run tests
./gradlew test

# Build release
./gradlew assembleRelease
```

---

## 📋 Roadmap

### Current Version (v1.0)
- ✅ QWERTY keyboard with proper layout
- ✅ Word suggestions with database backing
- ✅ Autocorrect for common misspellings
- ✅ Word learning and frequency tracking
- ✅ Theme support (light/dark/system)
- ✅ Symbol, numeric, and phone keyboards
- ✅ Caps lock and key repeat
- ✅ Comprehensive unit tests

### Planned Features
- [ ] Emoji keyboard
- [ ] Swipe typing (gesture input)
- [ ] Additional languages (Spanish, French, German)
- [ ] Custom theme editor
- [ ] Tablet optimizations
- [ ] One-handed mode
- [ ] Clipboard history
- [ ] Backup/restore settings

---

## 📊 Technical Specifications

- **Language**: Kotlin 1.9.20
- **Min SDK**: 26 (Android 8.0 Oreo)
- **Target SDK**: 34 (Android 14)
- **Build System**: Gradle 8.2 with Kotlin DSL
- **Architecture**: MVVM-ready, clean architecture
- **Database**: Room 2.6.1
- **Concurrency**: Kotlin Coroutines
- **Testing**: JUnit 4, Mockito 5
- **License**: GNU GPL v3.0

---

## 📄 License

This project is licensed under the GNU General Public License v3.0 - see the [LICENSE](LICENSE) file for details.

```
KeyGuard - Privacy-First Android Keyboard
Copyright (C) 2024 Kedarnath

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.
```

---

## 🙏 Acknowledgments

- [Android InputMethod Framework](https://developer.android.com/develop/ui/views/touch-and-input/creating-input-method)
- [Material Design Guidelines](https://material.io/design)
- [Room Persistence Library](https://developer.android.com/training/data-storage/room)
- [Kotlin Coroutines](https://kotlinlang.org/docs/coroutines-overview.html)
- Open source keyboard projects for inspiration

---

## 📞 Support

- **Bug Reports**: [GitHub Issues](https://github.com/kedarnathdev/keyguard/issues)
- **Feature Requests**: [GitHub Issues](https://github.com/kedarnathdev/keyguard/issues)
- **Questions**: [GitHub Discussions](https://github.com/kedarnathdev/keyguard/discussions)
- **Security Issues**: See [SECURITY.md](SECURITY.md) for responsible disclosure

---

## ⭐ Show Your Support

If you find KeyGuard useful, please consider:
- ⭐ Starring this repository
- 🐛 Reporting bugs
- 💡 Suggesting features
- 🤝 Contributing code
- 📢 Spreading the word

**Every contribution helps make privacy-first software more accessible!**

---

<div align="center">

**Made with ❤️ for privacy**

**Remember: KeyGuard has zero internet access. Your typing data cannot leave your device. This is enforced at the OS level.**

[⬆ Back to Top](#keyguard---privacy-first-android-keyboard-)

</div>
