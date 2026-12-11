# CLAUDE.md

Sakin is a personal Android launcher (Kotlin, Jetpack Compose, Material 3; minSdk 31, targetSdk 36, package `app.sakin.launcher`): a living sky, Search, Capture (notes and tasks), Inbox, Expenses from bank SMS, and on-device Gemma AI.
Everything runs on the phone. Users, install steps, features and privacy are in [README.md](README.md); the project's words (Capture, Item, Note, Task, Voice capture, Recording, Quick action, Next meeting, Search, Inbox, Today, Done, Settings, Gemma model) are defined in [GLOSSARY.md](GLOSSARY.md). Use them in code, UI text and commits. Design notes for Capture, Inbox and reminders: [docs/productivity-plan.md](docs/productivity-plan.md).

## Build and test

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"   # Android Studio's JDK (17)
./gradlew :app:testDebugUnitTest      # JVM unit tests: run before every commit
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease        # R8 on; signed with the debug key; run it when you touch dependencies or reflection
./gradlew :app:assembleRelease -PcheckR8   # same minified app but debuggable, so the debug hooks work
```

- If Gradle hangs for more than ~10 minutes: `./gradlew --stop`, then retry.
- `compileReleaseArtProfile` failing: `--stop`, then `./gradlew --refresh-dependencies :app:assembleRelease`.
- `local.properties` (SDK path) is per machine and git-ignored.
- Install and run on a device: `adb install -r app/build/outputs/apk/debug/app-debug.apk` (or `.../release/app-release.apk`), then `adb shell am start -n app.sakin.launcher/.MainActivity`. Sakin is a Home app: Home/Back behave differently from normal apps.
- Gemma model for manual testing: `adb push gemma-4-E2B-it.litertlm /sdcard/Android/data/app.sakin.launcher/files/`.

## Package map (`app/src/main/java/app/sakin/launcher/`)

- `ambient/`: the sky. `Ambient.kt` weather + sun model (fixed `LAT`/`LON`), `LivingBackground.kt` the scene, `SkyPrefs.kt` style/words prefs, `SkyPicker.kt`, `AuroraAndGradient.kt`, `Constellations.kt`.
- `apps/`: installed apps and usage ranking ("For now").
- `calendar/`: Next meeting.
- `capture/`: the Quick Settings tile. `CaptureActivity.kt` (root) is the Capture pop-up.
- `expenses/`: `SmsParser` (bank SMS to `Txn`), `Categorizer` (rules, then Gemma), `ExpenseRepository`/`ExpenseStore`, `GemmaEngine`, `TxnNotifier`.
- `feed/`: AI Today (RSS, Hacker News, Medium).
- `items/`: Items (Note/Task), SQLite store, `TimeParser`, `Reminders`, daily cleanup.
- `quickactions/`: the Quick action set.
- `search/`: Search logic. Pure Kotlin where possible: `SearchEngine`, providers, `Matching`, `Calculator`, `Conversions`, `SwipeGesture`/`DirectionLock`.
- `settings/`: `SakinSettings`, `Pages`, `SettingsSection`, model download (`ModelDownload` pure, `ModelInstaller` worker).
- `ui/`: all Compose screens; `ui/Theme.kt` palettes; `ui/settings/` the Settings screen and model card.
- `voice/`: Recorder, Voice capture, JSON from the model.
- Root: `MainActivity.kt` (pager, gestures, debug hooks), `LauncherViewModel.kt`, `QuickCategorizeActivity.kt`.

## Conventions

- **Theme.** Read colours as `Sakin.ink`, `Sakin.glass`, `Sakin.card`, ... (a `CompositionLocal` in `ui/Theme.kt`), never raw `Color(...)` in screens. Use `Sakin.accent` for terracotta text (not `Sakin.claude`) and `Sakin.control` inside cards. Home always sits on the dark sky, so its text stays light in both themes. New colour pairs need a contrast check in the existing tests (`ThemeContrastTest`, `SettingsContrastTest`, `SpotlightContrastTest`): 4.5:1 for text, 3:1 for icons.
- **Settings** live in the `"settings"` SharedPreferences, read through `SakinSettings` (typed values and a `StateFlow`, so screens update live). Defaults must equal the behaviour before the switch existed. Keys are constants in `SakinSettings.kt`; `sky_style` / `sky_words` / `living_bg` belong to `ambient/SkyPrefs.kt`.
- **Pager pages** come from `settings/Pages.kt` (`Pages.visible(...)`). Never hard-code a page index; ask the current list (`Pages.isHome`, `Pages.retarget`).
- **Gestures.** Swipe up/down on Home is classified by `search/SwipeGesture` (thresholds in dp) after `DirectionLock` settles the direction; double-tap and long-press on empty space use `ui/DoubleTapTracker` and passive pointer handlers in `HomeScreen`. Keep these pure and tested; they must not steal touches from buttons, cards or the pager.
- **Off the main thread:** disk, SQLite, model, calendar, contacts and bitmap work. Nothing allocates per frame in the sky.
- **Debug-only hooks** (`bg_min`, `bg_sky`, `test_sender`, `bench_gemma`, `bench_voice`, `debug_dump`, ...) are honoured only when `ApplicationInfo.FLAG_DEBUGGABLE` is set. Gate any new hook the same way. They are listed in the README.
- **R8 is on in release.** Add a keep rule in `app/proguard-rules.pro` for anything reached by reflection or JNI, and check the release build.
- **Comments** explain why, briefly. Keep UI copy calm and short.

## Privacy and secrets (hard rules)

- No personal data in the repo, tests, fixtures, screenshots or commit messages: no real SMS, merchants tied to a person, account or phone numbers, names, emails, recordings. Use obviously fake samples (`0100 123 4567`, "Hello", generic brands).
- No secrets: API keys, tokens, keystores (`*.jks`, `*.keystore`), `local.properties`, `.litertlm` models and APKs stay out of git (see `.gitignore`).
- On-device only. SMS, contacts, calendar, Items and Recordings never leave the phone. The only hosts the app may call are listed in README "Privacy"; adding a network call means updating that list and sending no identifiers.
- Permissions are optional and asked at first use with a one-line reason; a refused permission turns that feature off, never breaks Home.

## How to add...

- **A sky style:** add an entry to `SkyStyle` in `ambient/SkyPrefs.kt` (the enum name is the stored value; update the label test in `SkyTest`), draw it in `ambient/LivingBackground.kt` (`SkyScene`; follow `AuroraAndGradient.kt`), set its frame rate there, and make sure `SkyPicker` shows it. Static layers go in the cached bitmap, no per-frame allocation.
- **A Settings toggle:** add the key and typed value in `settings/SakinSettings.kt` (default = old behaviour), a row in the right section of `ui/settings/SettingsScreen.kt` (sections are the `SettingsSection` enum), and read it where the feature lives. Cover parsing/defaults in `SettingsTest`.
- **A bank parser:** `expenses/SmsParser.kt`: add the sender to `bankSenders`, add regexes for its wording beside the existing ones, return a `Txn` with the right `Kind`. Add JVM tests with invented messages. Merchant categories are in `expenses/Categorizer.kt`.
- **A search provider:** implement `SearchProvider` (`search/SearchModel.kt`; suspend, cancellable, off the main thread), add a `Section` if needed, and register it in the provider list in `ui/SpotlightPanel.kt`. Ranking lives in `SearchEngine.assemble` and `Matching`.
- **A Quick action:** `quickactions/QuickActions.kt` (enum entry, how it runs), shown by `ui/QuickActionsRow.kt`.
- **A page:** add to `Page` and `Pages.visible` in `settings/Pages.kt`, wire it in `MainActivity`'s pager, and give it a Settings switch if it can be turned off.

## Testing

- Pure logic (parsers, ranking, gesture classification, settings, model download state, time parsing, contrast) gets JVM unit tests in `app/src/test/` under the same package. Keep logic out of composables so it can be tested this way.
- UI, animation, permissions and gestures are checked on a device (debug build, then a release build for performance). There are no instrumented tests.
- Run `:app:testDebugUnitTest` before committing; run `:app:assembleRelease` too when touching dependencies, manifest or ProGuard rules.
