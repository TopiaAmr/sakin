# Sakin — a calm Android launcher

**Sakin** (ساكن, "still, calm") is a personal Android home screen. It has a living star sky that writes **Topia** and **Asia**, a Claude card, apps that come to you by time of day, instant search, and an expense tracker that reads bank SMS and categorizes them with an on-device AI model.

Nothing personal leaves the phone. SMS are parsed and categorized on-device. The only network calls are the USD/EGP rate and the weather, and neither carries any personal data.

- Kotlin, Jetpack Compose, Material 3.
- minSdk 31, targetSdk 36.
- No root needed.

---

## Contents

1. [Features](#features)
2. [The living background](#the-living-background)
3. [AI Today](#ai-today)
4. [Expenses](#expenses)
5. [On-device AI (Gemma)](#on-device-ai-gemma)
6. [Build, install, set as Home](#build-install-set-as-home)
7. [Release build and performance](#release-build-and-performance)
8. [Developer hooks (debug builds only)](#developer-hooks-debug-builds-only)
9. [Privacy](#privacy)
10. [Known limitations](#known-limitations)
11. [Project layout](#project-layout)

---

## Features

| Area | What it does |
|---|---|
| **Home** | Large clock and date with a greeting. Tap the clock to open alarms. **Long-press the clock** to turn the living background on or off. |
| **Claude card** | Type a question and send it to the Claude app. One button pastes from the clipboard, another opens Claude directly. |
| **For now** | Six apps ranked by your own usage at this hour (`UsageStatsManager`, needs *Usage access*). |
| **Dock** | Phone, WhatsApp, Maps and Camera. |
| **App drawer** | Swipe up. Search is instant and ranks matches by prefix, then word prefix, then substring, then initials ("ml" → Mobile Legends). |
| **Expenses** | Swipe right from Home. A full SMS-based money view; see [Expenses](#expenses). |
| **AI Today** | Swipe left from Home. The latest AI news and quick Medium tutorials; see [AI Today](#ai-today). |
| **Capture button** | A round floating button above the Home dock on Home, Inbox and AI Today (hidden on Expenses, under the app drawer and while the keyboard is open). Tap opens the Capture pop-up; long-press starts a Voice capture. |

## The living background

*"Written in the stars."* — `ambient/LivingBackground.kt`, `ambient/Ambient.kt`

The sky follows the real sun over Cairo:

- **Night:** near-black navy.
- **Dawn and dusk:** a warm afterglow low in the sky.
- **Day:** a deep blue that never gets bright, so the stars and white text always read.

The moon shows its real phase. A faint band of light crosses the sky.

**The names.** The sky alternates between **Topia** and **Asia**. Each word lives for about 18 seconds:

1. A glowing terracotta "pen" sweeps left to right, and stars leave their places in the sky to fly in behind it, each with a short comet tail.
2. The finished word holds and breathes gently for about 5 seconds.
3. The stars drift back to their places, left to right, and the sky rests for a moment with only the planets moving.
4. The pen writes the other word.

Both words have the same letter size and star spacing, and sit in the empty band between the Claude card and the apps. By day the stars are drawn bigger and whiter with a warm halo, so the words stand out against the blue sky. To change the words, edit `WORDS` in `LivingBackground.kt`.

**The solar system.** Behind the words, a tilted solar system turns around a soft warm Sun:

- All eight planets are shown in their real order, drawn large and bright with a glowing core. Earth has its moon and Saturn has its ring.
- One Earth year takes 22 seconds. The other planets keep their real speed ratios, softened by a square root so Neptune still visibly moves (about 4.7 minutes per orbit).
- Planets behind the Sun are drawn smaller and dimmer than those in front, and each one is shaded on the side away from the Sun.
- Orbit rings are faint, a little stronger at night. Cloud and dust dim the whole system.
- It replaces the old time-of-day sun glow; the moon still rises at night.

**How weather changes the scene:**

| Weather (Open-Meteo, WMO codes) | On screen |
|---|---|
| Clear | Full starfield; at night the word is brightest |
| Partly cloudy / overcast | Soft clouds drift *in the wind's real direction and speed*; background stars fade |
| Drizzle / rain / storm | Rain slanted by the wind; storms add a lightning flash every ~10 s |
| Fog | A pale haze in the lower sky |
| Khamaseen dust (`dust` > 60 µg/m³) | An ochre sky with dust grains blowing across |

**Data:**

- Weather is fetched every 10 minutes while Home is visible and cached for 30 minutes.
- It uses fixed **Cairo centre coordinates (30.04, 31.24)**. The phone's location is never read.
- If the network is down, the scene uses the last cached weather and an approximate seasonal sunrise and sunset.

**Cost:**

- The sky gradient and background stars are rendered once a minute into a half-resolution bitmap.
- All glows come from one pre-rendered sprite, and the scene sits on its own render layer.
- It animates at 30 fps, and keeps moving while you swipe between pages so it never stalls and jumps. It pauses under the app drawer, when another app is open, and when the screen is off.

## AI Today

`feed/FeedRepository.kt`, `ui/FeedScreen.kt` — the page to the right of Home.

**News tab:** the last 4 days, newest first.

| Source | Feed |
|---|---|
| OpenAI, Google DeepMind, Google AI | Official blog RSS. Marked with an orange dot as announcements |
| TechCrunch AI, The Verge AI | Category RSS |
| Hacker News | AI stories from the last 3 days with 150+ points (Algolia search API). 400+ points also get the dot |

Hacker News stories are kept only when the title is about AI, matched by keywords (AI, LLM, Claude, OpenAI, agents, Nvidia, …). Duplicate headlines across sources are shown once.

**Tutorials tab:** Medium stories from the last 10 days tagged `#llm`, `#ai-agents`, `#claude`, `#prompt-engineering` and `#generative-ai-tools`.

- Titles that look hands-on ("How to…", "Step by step", "Guide", "Tutorial", "Tips", "Explained", …) are tagged **GUIDE** and listed first; the rest follow under *More from Medium*.
- Tapping a story opens it in the **Medium app**, where you're signed in, so member-only stories are readable. If Medium isn't installed, it opens in the browser.
- **Your Medium** opens the app itself for your personal home feed, lists and saved stories. Medium offers no public API for a signed-in feed, so the page can't show it directly.
- To follow other topics, edit `MEDIUM_TAGS` in `FeedRepository.kt`.

**Refreshing:** the page refreshes when you swipe to it if the last fetch is over 30 minutes old, and the refresh button forces it. Results are cached, so the page fills instantly even offline. Every source is fetched in parallel, and one that fails doesn't block the rest.

## Expenses

`expenses/` — reads the SMS inbox (`READ_SMS`) and listens for new messages (`RECEIVE_SMS`).

### Parsing (`SmsParser.kt`)

- **Senders covered:**
  - EGBANK, in Arabic and English.
  - HSBC, including IPN transfers, card purchases and reversals.
  - Vodafone Cash.
  - InstaPay.
  - Generic "debited / credited" messages.
- **Arabic amounts:** جم, ج.م, جنيه, ج, دولار and دولار أمريكي, plus amounts like `.50`.
- **Promotions are ignored:** offers, statements, points, and "سوف يتم خصم" reminders.

**Transaction kinds:**

| Kind | Notes |
|---|---|
| Purchase | |
| Transfer out / transfer in | |
| Cashback | |
| ATM | |
| Repayment | |
| Installment | |
| Reversal | |
| Card payment | |
| Account debit | An unexplained debit; excluded from totals until you file it |
| Salary notice | A notice that carries no amount; you add the amount |

### What counts as spending

- **Internal transfers are excluded.** These are:
  - Credit-card payments.
  - InstaPay top-ups.
  - USD → EGP moves.
  - Transfers between your own accounts. The owner is detected from the name that most often appears on both legs, so it is never hard-coded.
  - Reversals paired with their original purchase.
- **Duplicate debits are dropped.** This covers the same debit reported by both the card and the account notice.
- **USD amounts** are converted at the live USD/EGP rate (open.er-api.com, cached daily). Past USD amounts use today's rate.

### Categorizing (`Categorizer.kt`)

1. **Rules first:** merchant keywords for groceries, food, transport, subscriptions (odoo, grok, hetzner, cloudflare, …), bills, installments, cash, refunds and salary.
2. **Then on-device Gemma**, only for merchants the rules don't know. Payment rails and processor prefixes (`fawrypf*`, `geidea*`, `paymob*`) are stripped first.
3. **When unsure, it stays *Uncategorized*.** The app never guesses.

### The screen (`ui/ExpensesScreen.kt`)

- A month strip with bars across the whole SMS history, income included.
- **"N transactions need you"**: uncategorized items, unexplained debits ("tap to file") and salary notices ("tap to add amount").
- Tap any transaction to change its category, amount or note, or to exclude it.
- **+** adds a manual income or expense.
- When a new transaction SMS arrives, a notification offers one-tap category actions, and a small pop-up (`QuickCategorizeActivity`) lets you file it on the spot.

## On-device AI (Gemma)

`expenses/GemmaEngine.kt` uses **LiteRT-LM 0.20.1** with any `*.litertlm` model placed in the app's external files directory. It was tested with **Gemma 4 E2B-it**.

**Installing the model.** It is not in the repo; models are git-ignored:

```bash
adb push gemma-4-E2B-it.litertlm /sdcard/Android/data/app.sakin.launcher/files/
```

**How it runs:**

- **GPU first, CPU fallback.** If the GPU fails once, the pref `gpu_failed` is set and the CPU is used from then on.
- The manifest declares `libOpenCL.so` and `libvndksupport.so` as `uses-native-library` entries, which the GPU backend needs.
- **Strict by design.** Every merchant is asked twice, with the category list in normal order and then reversed. An answer is accepted only when both runs agree at ≥ 80% confidence; otherwise it stays Uncategorized.
- The engine is closed after each run to free memory.

## Build, install, set as Home

**Requirements:**

- Android Studio's bundled JDK.
- Android SDK.
- A phone with USB debugging enabled.

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
```

```bash
./gradlew :app:assembleRelease
```

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

**Set it as the default Home:**

- **On the phone:** Settings → Apps → Default apps → Home app → **Sakin**.
- **Over adb:**
  ```bash
  adb shell cmd role add-role-holder android.app.role.HOME app.sakin.launcher
  ```

**To go back,** pick the stock launcher in the same Settings screen.

**Permissions** (granted on first run): SMS (read and receive), notifications, and *Usage access* (Settings → Special app access).

## Release build and performance

**Release build settings** (`app/build.gradle.kts`):

- **R8 full mode** with `isShrinkResources`, plus a **baseline profile** installed through `profileinstaller`.
- Release is signed with the debug key, so it installs over a debug build without losing data. Use a real keystore before sharing the APK.
- `./gradlew :app:assembleRelease -PcheckR8` builds the identical minified app but debuggable, so the developer hooks work on it.

**Keep rules that matter** (`app/proguard-rules.pro`):

- `com.google.ai.edge.litertlm.**` and `com.google.ai.edge.litert.**`: native code calls into these by name.
- `androidx.work.impl.**` and `RoomDatabase` constructors. WorkManager is pulled in by Play asset delivery; when R8 stripped `WorkDatabase_Impl`, the release build crashed at startup.

**Build workarounds:**

- **AGP `SdkDependencyDataGeneratorTask` fails with a Tink `NoClassDefFoundError`.** Fixed with `dependenciesInfo { includeInApk = false; includeInBundle = false }`.
- **`compileReleaseArtProfile` fails with a bundletool / shadow error.** Run:
  ```bash
  ./gradlew --stop
  ```
  ```bash
  ./gradlew --refresh-dependencies :app:assembleRelease
  ```

**Measured on a Pixel (Android 17)** with `tools/measure.sh` (cold start, then scripted swipes across Home, the drawer and Expenses):

| | Debug | Release |
|---|---|---|
| Launcher appears | 415 ms | **197 ms** |
| Expense load (≈2,700 SMS transactions) | 3.4 s ×2 | **0.84 s ×1** |
| Janky frames while swiping | 11.2% | **1.1%** |
| p90 / p99 frame | 26 / 57 ms | **11 / 22 ms** |
| Memory (PSS) | 156 MB | **109 MB** |

- **Home idle with the star animation running:** 1.2–1.9% janky frames, p90 12–14 ms, about 20% of one CPU core.
- **Swiping between Expenses, Home and AI Today, with the sky animating:** 0.6% janky frames, p90 12 ms.
- **Pressing Home again** triggers no reload. Expenses reload only when the SMS inbox signature changes.

```bash
tools/measure.sh app/build/outputs/apk/release/app-release.apk "label"
```

## Developer hooks (debug builds only)

These are honoured only when the app is debuggable (`FLAG_DEBUGGABLE`). In release they are ignored.

**Preview the background at any time or weather:**

```bash
adb shell am start -n app.sakin.launcher/.MainActivity --ei bg_min 1380 --es bg_sky CLEAR --ef bg_cloud 0
```

| Extra | Meaning |
|---|---|
| `bg_min` | Minute of the day (0–1439) |
| `bg_sky` | `CLEAR`, `PARTLY`, `OVERCAST`, `FOG`, `DRIZZLE`, `RAIN` or `STORM` |
| `bg_cloud` | Cloud cover, 0–1 |
| `bg_wind` | Wind speed, km/h |
| `bg_dust` | Dust, µg/m³ (e.g. 380 for a khamaseen) |

**Back to live weather:**

```bash
adb shell am start -n app.sakin.launcher/.MainActivity --ez bg_live true
```

**Feed a fake SMS through the parser and notification:**

```bash
adb shell am start -n app.sakin.launcher/.MainActivity --es test_sender "EGBANK" --es test_body "…"
```

**Benchmark Gemma** (add `--ez force_cpu true` to force the CPU backend):

```bash
adb shell am start -n app.sakin.launcher/.MainActivity --ez bench_gemma true
```

**Dump how every SMS was read:** create an empty file named `debug_dump` in `/sdcard/Android/data/app.sakin.launcher/files/`. The next load writes `parsed.tsv` next to it. Delete both afterwards, because `parsed.tsv` contains your messages.

## Privacy

- **SMS:** read and parsed on the phone and stored in a local SQLite database. They are never uploaded.
- **AI:** Gemma runs fully offline. It is given the merchant name and the SMS text, and nothing leaves the phone.
- **Outgoing requests**, with no identifiers:
  - `api.open-meteo.com` and `air-quality-api.open-meteo.com`, for weather and dust at fixed Cairo coordinates.
  - `open.er-api.com`, for the USD rate.
  - The AI Today sources: `openai.com`, `deepmind.google`, `blog.google`, `techcrunch.com`, `theverge.com`, `hn.algolia.com` and `medium.com`. These are plain public feed requests with no account or identifiers.
- **Kept out of the repo:** personal data, sample messages, account numbers, the model and keystores (see `.gitignore`).

## Known limitations

- **EGBANK "InstaPay Transfer" SMS never name the recipient,** so those transfers stay Uncategorized until you file them.
- **Owner detection works by name.** A transfer to someone with the same first two names as you counts as internal.
- **Past USD amounts use today's rate.**
- **The weather is for central Cairo,** not your exact location.
- **The release APK is signed with the debug key.**

## Project layout

```
app/src/main/java/app/sakin/launcher/
├── MainActivity.kt            pager (Expenses | Home | AI Today), background, dev hooks
├── LauncherViewModel.kt       state, reload-on-change, AI run
├── QuickCategorizeActivity.kt pop-up to file a new transaction
├── ambient/
│   ├── Ambient.kt             Open-Meteo fetch + cache, sky/sun model
│   └── LivingBackground.kt    star sky, solar system, "Topia" / "Asia"
├── apps/                      installed apps, usage ranking
├── feed/
│   └── FeedRepository.kt      AI news + Medium RSS, HN, parsing, cache
├── expenses/
│   ├── SmsParser.kt           bank SMS → transactions (Arabic + English)
│   ├── ExpenseRepository.kt   load, dedupe, internal transfers, FX
│   ├── ExpenseStore.kt        SQLite: your choices, manual entries
│   ├── Categorizer.kt         rules + AI cache
│   ├── GemmaEngine.kt         LiteRT-LM, GPU → CPU
│   └── TxnNotifier.kt         new-transaction notification
└── ui/                        Home, Claude card, drawer, Expenses, AI Today, editor
tools/measure.sh               startup / jank / memory measurement
```
