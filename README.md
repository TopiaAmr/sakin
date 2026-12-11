# Sakin — a calm Android launcher

**Sakin** (ساكن, "still, calm") is an Android home screen that stays quiet until you need it: a living star sky, a clean Home, instant search, and one-second capture of notes and tasks. Everything runs on the phone, including the small AI model that sorts bank-SMS expenses and turns voice into tasks. It is a personal project, shared as-is under the MIT license. Kotlin, Jetpack Compose, Material 3; no root needed.

- **Living sky** with 6 styles (words written in stars, solar system, aurora, constellations, calm gradient, off) that follows the real sun, moon and weather.
- **Spotlight-style search**: swipe down on Home to find apps, contacts, notes, phone settings, answers (calculator, conversions) and maps.
- **Clean Home**: just the clock, a Claude card and quick actions; double-tap empty space to show or hide your apps.
- **Capture** notes and tasks by text or by voice, with reminders and a Quick Settings tile.
- **Inbox** page for every note and task, with Done, Undo and share.
- **Expenses** from bank SMS, categorised on the phone by a Gemma model (optional download).
- **AI Today**: a feed of AI news and tutorials.
- **Settings** with a switch for every feature, and **light and dark** themes.

**Contents:** [Install on your phone](#install-on-your-phone) · [Gemma model](#the-gemma-model-optional) · [Using Sakin](#using-sakin) · [Privacy](#privacy) · [Customising](#customising) · [Troubleshooting](#troubleshooting) · [How it works](#how-it-works) · [Project structure](#project-structure) · [License](#license)

---

## Install on your phone

**Quickest way:** download the APK from the [latest release](https://github.com/TopiaAmr/sakin/releases/latest), open it on your phone (Android 12+), allow "Install unknown apps" when asked, then press Home and pick **Sakin**. That build is signed with a development key, so uninstall it before installing one you built yourself.

To build it yourself (and change anything you like), follow the steps below.

You build Sakin yourself and install it over USB. No Android experience beyond the steps below is needed.

**You need**

- A computer with [Android Studio](https://developer.android.com/studio). It brings its own JDK (the build uses Java 17) and can install the Android SDK for you (Settings → Languages & Frameworks → Android SDK; the project compiles against API 37.1).
- An Android phone running **Android 12 or newer** (`minSdk` 31; the app targets API 36) and a USB cable.
- Git.

**1. Prepare the phone**

1. Settings → About phone → tap **Build number** seven times to unlock Developer options.
2. Settings → System → Developer options → turn on **USB debugging**.
3. Plug the phone in and accept the "Allow USB debugging?" prompt.

**2. Get the code**

```bash
git clone https://github.com/TopiaAmr/sakin.git
cd sakin
```

**3. Build and install** (pick one)

- **Android Studio:** open the `sakin` folder, wait for the Gradle sync, pick your phone in the device list, press **Run**. Studio writes `local.properties` (your SDK path) for you.
- **Command line:** make sure `local.properties` exists with `sdk.dir=/path/to/Android/sdk` (Android Studio creates it when you open the project once), then:

  ```bash
  # macOS; on Linux/Windows point JAVA_HOME at Android Studio's bundled "jbr" folder
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  ./gradlew installDebug                 # debug build, straight to the connected phone
  ```

  or build the optimised release APK and install it with `adb` (it is in `<sdk>/platform-tools`):

  ```bash
  ./gradlew :app:assembleRelease
  adb install -r app/build/outputs/apk/release/app-release.apk
  ```

**About release signing.** The release build is signed with the **debug key** (`signingConfig = signingConfigs.getByName("debug")` in `app/build.gradle.kts`). That is why it installs over a debug build without losing data, and it needs no keystore setup. Using your own keystore is **not wired up**: if you want to, add a `signingConfigs` block and point `release` at it yourself. Do not commit the keystore (`*.keystore` and `*.jks` are git-ignored). Release is also what turns on R8 shrinking, so it is the faster build; use it for daily driving.

**4. Make Sakin your Home app**

- On the phone: Settings → Apps → Default apps → **Home app** → **Sakin**; or press the Home button and choose Sakin → **Always**.
- Over adb: `adb shell cmd role add-role-holder android.app.role.HOME app.sakin.launcher`
- To go back, pick your old launcher in the same place.

**Permissions.** Every permission is optional: a feature whose permission you refuse stays off and the rest keeps working. Sakin asks for the first group on first run and the rest the first time you use the feature.

| Permission | Why | When |
|---|---|---|
| `READ_SMS`, `RECEIVE_SMS` | The Expenses page: reads bank SMS on the phone | First run, on the Expenses page |
| `POST_NOTIFICATIONS` | Task reminders and new-transaction notifications (Android 13+) | With the SMS prompt, and for reminders |
| *Usage access* (`PACKAGE_USAGE_STATS`, a special-access screen) | "For now": apps ranked by your use at this hour | A prompt on Home |
| `RECORD_AUDIO` | Voice capture, only while you record | First voice capture |
| `READ_CALENDAR` | The Next meeting line | A prompt on Home |
| `READ_CONTACTS` | Contacts in Search | First time from the Search panel |
| `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` | Reminders at the exact minute | First timed Task, only if Android asks (automatic on 13+) |
| `RECEIVE_BOOT_COMPLETED` | Put reminders back after a reboot | none, automatic |
| `SET_ALARM` | The Pomodoro quick action | none, automatic |
| `QUERY_ALL_PACKAGES` | List your installed apps for Home, the drawer and Search | none, automatic |
| `INTERNET`, `ACCESS_NETWORK_STATE` | Weather, USD rate, AI Today feed, model download (see [Privacy](#privacy)) | none, automatic |
| `FOREGROUND_SERVICE(_DATA_SYNC)` | Keeps the model download running | During a download |

## The Gemma model (optional)

Expenses categorisation and Voice capture use an on-device model, **Gemma 4 E2B-it** (about 2.6 GB, LiteRT-LM format). It is not in the repo and not in the APK.

**In the app (recommended).** Settings → **Voice & AI** → **Download Gemma 4 E2B (2.6 GB)**. It asks first if you are on mobile data. You can pause, cancel and come back later: it resumes where it stopped, even after a restart. It needs about 2.7 GB free, downloads from a pinned Hugging Face URL (`huggingface.co/litert-community/gemma-4-E2B-it-litert-lm`, one fixed commit), checks the **SHA-256** after the last byte and deletes the file if it does not match.

**By hand.** Put a `*.litertlm` file in the app's external files folder. Start Sakin once so the folder exists, then:

```bash
adb push gemma-4-E2B-it.litertlm /sdcard/Android/data/app.sakin.launcher/files/
```

Any `*.litertlm` file in that folder is used (the app lists the folder each time, no restart needed); it was tested with Gemma 4 E2B-it.

**Without the model** everything else works: search, capture by typing, Inbox, reminders, the sky, AI Today, and Expenses parsing plus rule-based categories. What needs the model: voice capture, and AI categorising of merchants the rules don't know (they stay *Uncategorized*).

## Using Sakin

| Gesture | What happens |
|---|---|
| **Swipe down** on Home | Search panel (apps, contacts, notes, settings, calculator, maps, web) |
| **Swipe up** on Home | App drawer |
| **Double-tap empty Home space** | Show or hide your apps on Home (hidden by default) |
| **Long-press empty Home space** | Menu: Settings, Animation, Show/Hide apps |
| **Swipe right** | Inbox, then Expenses (if on) |
| **Swipe left** | AI Today (if on) |
| **Tap the clock** | Open alarms |
| **Long-press the clock** | Living background on or off |
| **Tap the Capture button** (in the dock) | Capture pop-up: type a note or task |
| **Hold the Capture button** | Start a Voice capture |
| **Long-press the Quick actions row** | Choose your quick actions |

The pages, left to right, are **Expenses | Inbox | Home | AI Today**; Home is the start page, and Expenses and AI Today can be switched off. Add the **Capture** tile to Quick Settings by swiping down twice → pencil → drag **Capture** in; long-press it for a Voice capture.

**Settings** (long-press empty Home space → Settings) has a section per area, each with its own switches: Home, Animation (sky style and words), Capture & Tasks (reminders), Voice & AI (model, GPU, voice, AI categorising), Search, Next meeting, Expenses, AI Today, Appearance (System / Light / Dark), Gestures, Privacy and About.

The **Claude card** on Home sends your text to the Claude app if it is installed; Sakin works without it.

## Privacy

Sakin has no account, no analytics and no server of its own.

- **On the phone only:** SMS, expenses, notes, tasks, recordings, contacts and calendar data. SMS are parsed into a local SQLite database; Gemma runs fully offline; recordings are private files deleted after 7 days; contacts are held in memory while searching.
- **Network, with no personal data or identifiers** (verified against the code):
  - `api.open-meteo.com` and `air-quality-api.open-meteo.com`: weather and dust, for a fixed city coordinate (the phone's location is never read).
  - `open.er-api.com`: the daily USD/EGP rate.
  - `huggingface.co` (and its CDN): only if you tap **Download** for the model.
  - AI Today feeds, only while that page is on: `openai.com`, `deepmind.google`, `blog.google`, `techcrunch.com`, `theverge.com`, `hn.algolia.com`, `medium.com`.
  - Your search text goes out only if you tap **Search Google** or **Ask Claude**, which hand it to your browser or the Claude app.
- **Backups:** the Gemma model (external files folder) and the Search panel's recent results are excluded from Android backup and device transfer (`backup_rules.xml`, `data_extraction_rules.xml`). Everything else in the app's private storage follows the phone's normal backup settings.
- **Not in this repo:** personal data, sample messages, account numbers, models, keystores (see `.gitignore`).

## Customising

- **Sky words.** Settings → Animation → type one to three words (default `Sakin`). Stored as `sky_words`, separated by `|`, each cut to 10 characters. Arabic works.
- **Your city.** The sky's weather, and the sunrise/sunset fallback, use fixed coordinates, Cairo by default. To change them:
  - `app/src/main/java/app/sakin/launcher/ambient/Ambient.kt`, in `companion object`: set `LAT` and `LON` (currently `30.04` and `31.24`).
  - Same file, near the bottom: `approxSunrise` / `approxSunset` are an offline fallback tuned to Cairo (UTC+2); adjust them if you want the no-network sky to match your city.
  - Open-Meteo picks the time zone from the coordinates, so nothing else is needed.
- **Bank SMS parsers.** `expenses/SmsParser.kt`. Parsing is regex-based, per bank: add the sender's name to `bankSenders` (so a transfer or purchase from it is treated as a bank notice) and add a regex for its message wording next to the existing EGBANK / HSBC / Vodafone Cash ones, returning a `Txn`. Test it in `app/src/test` with made-up messages only. Currently covered: EGBANK, HSBC, Vodafone Cash, InstaPay, plus generic "debited / credited" wording in English and Arabic. Debug builds can replay a message: see [Developer hooks](#developer-hooks-debug-builds-only).
- **Categories.** `expenses/Categorizer.kt`: the `Categories` object lists them, and `rules` maps merchant keywords to a category before Gemma is asked. Currency is EGP (USD is converted); other currencies are not handled.
- **AI Today topics.** `MEDIUM_TAGS` and the RSS list in `feed/FeedRepository.kt`.
- **Quick actions.** `quickactions/QuickActions.kt` lists them and the default set.

## Troubleshooting

- **Gradle hangs for more than ~10 minutes:** `./gradlew --stop`, then run the command again.
- **"SDK location not found":** create `local.properties` containing `sdk.dir=/path/to/Android/sdk`, or open the project once in Android Studio.
- **Wrong Java version:** point `JAVA_HOME` at Android Studio's bundled JDK (the `jbr` folder), as above.
- **`compileReleaseArtProfile` fails:** `./gradlew --stop` then `./gradlew --refresh-dependencies :app:assembleRelease`.
- **"Model not found" / the model card says not installed:** the file must end in `.litertlm` and sit directly in `/sdcard/Android/data/app.sakin.launcher/files/`. Open Sakin once before pushing so the folder exists. A partly downloaded `.part` file is not used.
- **Model download stops:** it needs a network and ~2.7 GB free; open Settings → Voice & AI to see the state and resume. It gives up after ten attempts with no progress.
- **AI is slow or crashes on the GPU:** Sakin tries the GPU first and falls back to the CPU on its own after one failure. Settings → Voice & AI → **Use GPU** off forces the CPU.
- **Reminders don't ring:** Settings → Capture & Tasks shows the status. If Android shows an *Alarms & reminders* screen, allow it for Sakin; allow notifications; make sure Reminders is on. Some phone makers also kill background apps, so exempt Sakin from battery optimisation.
- **Back to your old launcher / Sakin won't become Home:** Settings → Apps → Default apps → Home app. If the phone still shows the old one, press Home and choose Sakin → Always. After an install over a different signing key, uninstall first.
- **Apps are missing on Home:** that is the default; double-tap empty space to show them, or swipe up for the drawer.

---

# How it works

The sections below describe each feature and its code, for people who want to read or change it. See also [`GLOSSARY.md`](GLOSSARY.md) (the words used in code and UI) and [`CLAUDE.md`](CLAUDE.md) (conventions for contributors and AI agents).

## Features in detail

| Area | What it does |
|---|---|
| **Home** | Large clock and date with a greeting. Tap the clock to open alarms. **Long-press the clock** to turn the living background on or off. Home is clean by default: the apps below are hidden until you **double-tap empty space** (anywhere that is not a button, a card or its background, the Today list, the clock or the date); double-tap again to hide them. The choice is remembered, with a light tick and a fade. The first time, a short hint says so and fades after about 4 seconds on screen (it comes back next time if you leave sooner). TalkBack gets the same toggle as a custom action on the clock, **Show apps / Hide apps**. |
| **Claude card** | Type a question and send it to the Claude app. One button pastes from the clipboard, another opens Claude directly. The bookmark button saves what you typed to the Inbox (see Capture below). |
| **For now** | Hidden by default (double-tap empty Home space to show). Six apps ranked by your own usage at this hour (`UsageStatsManager`, needs *Usage access*). |
| **Dock** | The bar always shows the round **Capture** slot. With apps shown it also holds Phone, WhatsApp, Maps and Camera, Capture at the right end; hidden (the default), the bar shrinks to a small centred pill around Capture. Find apps with Search (swipe down) or the drawer (swipe up). |
| **Settings** | **Long-press empty Home space** for a small menu (Settings, Animation, Show/Hide apps), or search "settings" / "sakin" / "إعدادات". See [Settings](#settings). |
| **Search** | **Swipe down on Home** for a Spotlight-style panel: apps, contacts, Notes and Tasks, phone settings, Maps, a calculator and conversions, then Google and Ask Claude. The system's own swipe from the top edge still opens notifications. See [Search](#search). |
| **App drawer** | Swipe up. Search is instant and ranks matches by prefix, then word prefix, then substring, then initials ("ml" → Mobile Legends). |
| **Pages** | Four pages, left to right: **Expenses \| Inbox \| Home \| AI Today**. Home is the start page. |
| **Expenses** | Two swipes right from Home. A full SMS-based money view; see [Expenses](#expenses). |
| **Inbox** | One swipe right from Home. Every Item you saved: open Tasks, Notes and a collapsed Done list, with search; see [Capture & Tasks](#capture--tasks). |
| **AI Today** | Swipe left from Home. The latest AI news and quick Medium tutorials; see [AI Today](#ai-today). |
| **Capture button** | The fifth slot of the Home dock (right-most when apps are shown, centred alone when hidden): a round glass circle with a note-add icon in the accent colour, so it does not look like an app. Tap opens the Capture pop-up; long-press starts a Voice capture. It is fixed: it cannot be moved or removed. |
| **Capture** | Save what you type as an Item: the **Save** button on the Claude card, or the **Capture** Quick Settings tile. Tap the tile for the text pop-up; **long-press it for a Voice capture**. To add the tile: swipe down twice → pencil (edit) → drag **Capture** into your tiles. See [Capture & Tasks](#capture--tasks). |
| **Voice capture** | Speak in Egyptian Arabic, English or both; Gemma on the phone turns it into Items you check before saving. See [Voice capture](#voice-capture). |
| **Tasks & reminders** | A Task with a time rings at that time with **Done** and **Snooze 1h**. Reminders survive a reboot. |
| **Today** | On Home, under the Next meeting line: up to 3 open Tasks due today or overdue, oldest first. Tap the circle to complete one. Hidden when there are none. |
| **Next meeting** | One line under the date, `Next · 14:00 Sprint review · in 25 min`, with a **Join** button for Teams, Meet and Zoom. See [Next meeting](#next-meeting). |
| **Quick actions** | A row of round buttons under the Claude card. Long-press the row to choose them. See [Quick actions](#quick-actions). |

## The living background

*"Written in the stars."* — `ambient/LivingBackground.kt`, `ambient/Ambient.kt`

The sky follows the real sun over the configured city (Cairo by default; see [Customising](#customising)):

- **Night:** near-black navy.
- **Dawn and dusk:** a warm afterglow low in the sky.
- **Day:** a deep blue that never gets bright, so the stars and white text always read.

The moon shows its real phase. A faint band of light crosses the sky.

**Sky styles.** The sky, sun, moon and weather are the same in every style; a style chooses what is drawn on top. It is read from the `settings` preferences and changes live, with no restart. `ambient/SkyPrefs.kt` holds the keys and parsing, `ambient/SkyPicker.kt` the picker.

| Style (`sky_style`) | What you see | Frame rate |
|---|---|---|
| **Written in the stars** (`STARS_WORDS`, the default) | The scene described below: words written in stars over the solar system. | 30 fps |
| **Solar system** (`SOLAR`) | The solar system alone, a little larger, centred where the words were. | 30 fps |
| **Aurora** (`AURORA`) | Three layered curtains of vertical streaks drifting and swaying: green, teal and violet at night, soft teal and peach by day. Added to the sky, dimmed by cloud and dust. | 15 fps (30 while it rains) |
| **Constellations** (`CONSTELLATIONS`) | Orion, Cassiopeia, Ursa Major, Cygnus, Scorpius and Leo, one at a time in the band where the words sit: stars fade in, lines are drawn one after another, it holds about 6 seconds, then fades, with its name in faint small type. Brighter and haloed by day. | 30 fps |
| **Calm gradient** (`GRADIENT`) | The time-of-day sky with four huge soft glows drifting on cycles of minutes and a breathing band at the horizon: indigo and violet at night, terracotta and rose around dusk, teal and peach by day. No stars. | 15 fps |
| **Off** (`OFF`) | The still sky: time-of-day gradient, stars and the current weather frozen. No frame loop at all. | none |

`living_bg = false` also means Off, whatever `sky_style` says. An unknown or missing `sky_style` is the default.

**Custom words.** `sky_words` holds one to three words separated by `|` (default `Sakin`). Each word is trimmed, empty ones are dropped, and each is cut to 10 characters; if nothing is left the default is used. Arabic works: the cursive face has no Arabic letters, so Arabic words use a bold sans-serif face, and the pen writes them right to left.

**Preview tiles.** `SkyPreview(style, words, modifier)` is a live 9:16 miniature (120 dp wide) drawn by the same code, and `SkyStylePicker(selected, onSelect, words)` shows the six as a scrolling row with names and a ring on the selected one. A tile animates only while it is on screen and the app is resumed.

**The words.** The sky writes your words in turn (with a single word, as by default, it writes that word again each round). Each word lives for about 18 seconds:

1. A glowing terracotta "pen" sweeps left to right, and stars leave their places in the sky to fly in behind it, each with a short comet tail.
2. The finished word holds and breathes gently for about 5 seconds.
3. The stars drift back to their places, left to right, and the sky rests for a moment with only the planets moving.
4. The pen writes the next word.

Every word has the same letter size and star spacing, and sit in the empty band between the Claude card and the apps. By day the stars are drawn bigger and whiter with a warm halo, so the words stand out against the blue sky. The words are yours to choose; see Custom words above.

**The solar system.** Behind the words, a tilted solar system turns around a soft warm Sun:

- All eight planets are shown in their real order, drawn large and bright with a glowing core. Earth has its moon and Saturn has its ring.
- One Earth year takes 22 seconds. The other planets keep their real speed ratios, softened by a square root so Neptune still visibly moves (about 4.7 minutes per orbit).
- Planets behind the Sun are drawn smaller and dimmer than those in front, and each one is shaded on the side away from the Sun.
- Orbit rings are faint, a little stronger at night. Cloud and dust dim the whole system.

**How weather changes the scene:**

| Weather (Open-Meteo, WMO codes) | On screen |
|---|---|
| Clear | Full starfield; at night the word is brightest |
| Partly cloudy / overcast | Soft clouds drift *in the wind's real direction and speed*; background stars fade |
| Drizzle / rain / storm | Rain slanted by the wind; storms add a lightning flash every ~10 s |
| Fog | A pale haze in the lower sky |
| Khamaseen dust (`dust` > 60 µg/m³) | An ochre sky with dust grains blowing across |

**Data:**

- Weather is refreshed at most every 30 minutes and cached.
- It uses fixed coordinates, **downtown Cairo (30.04, 31.24)** by default (`Ambient.LAT` / `Ambient.LON`). The phone's location is never read.
- If the network is down, the scene uses the last cached weather and an approximate seasonal sunrise and sunset.

**Cost:**

- The sky gradient and background stars are rendered once a minute into a half-resolution bitmap.
- All glows come from one pre-rendered sprite, and the scene sits on its own render layer.
- Each style keeps to the same budget: static layers in the half-resolution bitmap, a frame loop of at most 30 fps (15 for Aurora and Calm gradient, none for Off) that runs only while Home is resumed and uncovered, and no allocation per frame (sprites, colour filters and paints are built once per minute).
- It animates at 30 fps in the default style, and keeps moving while you swipe between pages so it never stalls and jumps. It pauses under the app drawer, when another app is open, and when the screen is off.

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

## Capture & Tasks

`items/`, `CaptureActivity.kt`, `capture/CaptureTileService.kt`, `ui/InboxScreen.kt`, `ui/CaptureConfirm.kt`

**Capture** saves a thought in a second. Everything you save is an **Item**, and an Item is either a Note or a Task.

| Kind | What it is |
|---|---|
| **Note** | Something to remember. It can't be completed. Notes are never deleted automatically. |
| **Task** | Something to do. It can be completed and may have a time. |

**Ways to capture:**

- **Claude card:** type, then tap the bookmark (Save to Inbox) button.
- **Quick Settings tile:** tap opens the Capture pop-up, a small card over whatever app you are in, with a text field, a mic, **Save** and **Ask Claude**. Long-press starts a Voice capture.
- **Capture button:** the right-most slot of the Home dock (see the table above).

Typed text is saved word for word. No AI is involved. The confirmation step guesses Note or Task, and you can switch it with one tap.

**Note or Task.** It is a Task if the text starts with `todo`, `[]` or `- [ ]`, or contains a time. Otherwise it is a Note.

**Times it understands** (English and Egyptian Arabic, with Western or Arabic-Indic digits, so ٥ and 5 are the same):

| English | Arabic |
|---|---|
| `tomorrow 10am` | `بكرة الساعة ١٠` |
| `today 5pm` | `النهاردة ٥` |
| `at 14:30` | `الساعة ٢:٣٠` |
| `in 2h`, `in 30 min` | `بعد ساعتين`, `بعد نص ساعة` |
| `sunday`, `next friday` | `الأحد`, `يوم الجمعة` |

**The rules:**

- **A date with no time is 09:00.** "Tomorrow" alone means tomorrow at 09:00.
- **A time that has already passed rolls forward** to the next time it happens.
- **Greetings and a lone "today" or "tonight" are not times.** "Today I learned Kotlin" and "مساء الخير" stay Notes.
- **Between 00:00 and 03:59, "tomorrow" means later that same morning,** not the day after.
- The time phrase is highlighted. Tap it to ignore it, or choose to take it out of the text. By default the text stays exactly as typed and the time is stored separately.

**Reminders.**

- A Task with a time rings at that time. The notification has **Done** and **Snooze 1h**. Tasks without a time never notify.
- Alarms are exact. `USE_EXACT_ALARM` covers Android 13+. On older versions Android's exact-alarm screen opens the first time you save a timed Task. If exact alarms are refused, an inexact alarm is used.
- Reminders are put back after a reboot or an app update. A reminder that was missed while the phone was off rings when it starts again.

**Inbox.**

- Open Tasks first (timed ones first, by time), then Notes (newest first), then a collapsed **Done** section. Search is at the top.
- Swipe right to complete a Task. Swipe left to delete; an **Undo** bar appears for a few seconds.
- Tap an Item to edit its text, kind or time. Long-press to share it to any app.
- Items from a Voice capture have a play button for their Recording.

**Done and cleanup.** A completed Task leaves Home at once and stays under Done for **30 days**, then is deleted. The cleanup runs at app start and once a day.

## Voice capture

`voice/`, `ui/VoicePreview.kt`

Start one with the mic on the Claude card or in the Capture pop-up (tap to start and tap to stop, or hold to talk), the Capture button's long-press, or a long-press on the Quick Settings tile. The first time, Android asks for the microphone.

**How it works:**

1. The **Recording** is saved as a 16 kHz mono WAV, up to **60 seconds**.
2. **Gemma runs on the phone** (LiteRT-LM, with the audio backend on the CPU) and returns one or more Items as JSON. Each has a kind, text and the spoken time words.
3. The time words go through the same time parser as typed text, so a spoken "tomorrow at 5" becomes a real time.
4. If the model's JSON can't be read, you get one Note with what it heard.

**Languages.** Egyptian Arabic, English, or both mixed in one clip. The text is kept in the language spoken. Nothing is translated.

**Preview before saving.** You see the Items first. Edit the text, switch Note or Task, drop one, then **Save**.

- **Auto-save after 10 seconds, only when no Item has a time.** A visible countdown runs, and any touch stops it.
- **Items with a time always wait for Save.** A time can be misheard, so you check it first.
- **A capture started by long-pressing the tile never auto-saves.** It always waits for Save.

**Recordings** are attached to the Items they made and can be replayed from the Inbox. They are deleted after **7 days**; the Items stay.

**Speed.** Measured on one phone: the model loads in about 1.8 s, and one clip takes **5–9 s in total**.

**Known limit.** Arabic numbers are sometimes misheard (for example 10 heard as 12). That is why a preview with a time waits for you to check it.

**Needs the model file.** Voice capture uses the same `*.litertlm` file as Expenses; see [On-device AI (Gemma)](#on-device-ai-gemma). Without it, typed Capture still works.

## Next meeting

`calendar/NextMeeting.kt`, `ui/NextMeetingLine.kt`

One line under the date on Home: `Next · 14:00 Sprint review · in 25 min`. Tap it to open the event in your calendar app.

- **The soonest event in the next 12 hours.** An event already running counts while it is fresh (started within 15 minutes) or short (an hour or less); a long block that began hours ago doesn't hide what's coming.
- **Your own calendars only.** Calendars you can merely read (shared or colleague calendars) are ignored.
- **Skipped:** events you declined, cancelled events (including Outlook's "Canceled:" titles), events marked free, and all-day events.
- **Join** appears when the event has a Teams, Meet or Zoom link in its location, description or URL. Outlook Safe Links and `google.com/url` redirects are unwrapped first, so Join opens the real meeting.
- **It refreshes only while Home is visible:** when Home comes to the front, then every minute.
- Until you allow calendar access, a quiet "Show your next meeting here" prompt shows, with ✕ to dismiss it for good.

## Quick actions

`quickactions/QuickActions.kt`, `ui/QuickActionsRow.kt`

A row of round buttons under the Claude card. **Long-press the row** to open the editor: pick up to 5, in the order you tap them. Actions the phone can't do show as disabled.

| Action | What it does |
|---|---|
| **Scan QR** | Google's code scanner (no camera permission). The result offers Open link (for web links), Copy and Save as Note. |
| **Pomodoro 25 min** | Starts a 25-minute timer in the Clock app without opening it. |
| **Clipboard → Claude** | Sends the clipboard text to the Claude app. |
| **Add expense** | Opens the Expenses page with its add form. |
| **Teams call / meeting** | Opens Teams (only if installed). |
| **Flashlight** | Toggles the torch, and shows whether it is on. |
| **Hotspot** | Opens the tethering settings, because Android doesn't let apps switch the hotspot on. |
| **New Outlook email** | Starts a new email in Outlook, or in your default mail app. |

The default set is Scan QR, Pomodoro, Clipboard → Claude and Add expense. **The QR scanner module downloads the first time you use it** (Google Play services), so the first scan needs a network connection.

## Search

Swipe down on Home (a pull that starts within about 55 degrees of vertical, 48 dp or a quick flick; a long-press drag does not count. Once a drag is vertical the pager never pages, so a slightly diagonal thumb pull is fine). A search bar floats near the top over a dimmed Home, the keyboard opens at once, and results appear after you stop typing for about 120 ms. **Back**, a swipe up, a tap on the dim area or opening a result closes it and clears the query. It opens from Home only, and it is not a button.

Results come in groups. The single best match across all of them is the **Top hit**, shown large; **Enter / Go** on the keyboard opens it (with no Top hit, it searches Google).

| Group | What it finds |
|---|---|
| **Apps** | The same matching as the drawer: prefix, then word start, then contains, then initials, in Latin and Arabic, with apps you open often ranked a little higher. For the best matches it also lists the app's launcher shortcuts (`LauncherApps.getShortcuts`; Sakin is the home app, so Android allows it). |
| **Contacts** | By name (Arabic and English, normalized) or by phone digits, at most 4. Each row has **Call** (opens the dialer with the number filled in; no `CALL_PHONE` permission, nothing is dialled until you press call), **Message** and **WhatsApp** (`wa.me`, only if WhatsApp is installed; a local Egyptian number like 0100 123 4567 becomes 20 100 123 4567). Tap the row for the contact card. |
| **Answer** | A calculation or conversion; tap to copy the result. It becomes the Top hit. |
| **Inbox** | Notes and open Tasks whose text matches, at most 3. Tap to open the Inbox page with that Item's editor. |
| **Settings** | About 28 phone settings by English and Arabic words (Wi-Fi, Bluetooth, Battery, Developer options, NFC, VPN, Sakin's own app info and more), at most 3. Each opens its own screen and falls back to main Settings if that fails. |
| **Maps** | "Search Maps for ..." (`geo:0,0?q=`), and a **Directions** button when Google Maps is installed. No location permission. |
| **Web** | Always last: **Search Google** and **Ask Claude**, which hands the text to the Claude app exactly like the Claude card (hidden if Claude is not installed). |

**Calculator.** A hand-written recursive-descent parser, with no script engine: `+ − × ÷ * / ^ %`, parentheses, decimals, and Arabic-Indic digits and separators (`٣×٤`, `١٫٥`). `%` is a percent (`200 * 10%` = 20, `100 + 10%` = 110), or a remainder when a number follows (`10 % 3`). `2(3+1)` multiplies. Division by zero, a missing bracket or anything that is not a number gives no answer. Phone numbers and dates (`0100 123 4567`, `2024-12-10`, `12-10`) are not treated as sums, and a contact with that number outranks any answer. Results keep 15 significant digits.

**Conversions.** `100 usd`, `100 usd to egp`, `egp to usd`; lengths (km, mi, m, ft, cm, in), weights (kg, lb, g, oz) and temperature (c, f), plus a few Arabic words (دولار, جنيه, كيلو, متر). Currency is **USD ↔ EGP only**, at the same rate Expenses shows, with the day it was fetched under the answer (`1 USD = 54.07 EGP · 2026-12-10`, or "approx." if it was never fetched). "pound" and جنيه mean the Egyptian pound; the weight is `lb`. The app has no source for EUR, GBP, SAR or AED, so "50 eur in egp" gives no answer rather than a made-up rate.

**Contacts permission.** Until you allow it, one row reads "Show contacts in search (stays on the phone) →". Tap it to be asked for `READ_CONTACTS`; if you chose "don't ask again", it opens Sakin's app settings instead. The ✕ on that row hides it for good. Contacts are read once on a background thread and kept in memory until Android reports a change, and never stored or sent anywhere.

**With an empty query** it shows **Suggestions** (your 4 most likely apps, the same list as the drawer's Frequent) and **Recent**: the last 5 results you opened, with a **Clear** link. Recent is kept in its own file, left out of backup and device transfer; a contact or Inbox Item is saved as an id only and looked up when shown (hidden if it is gone), and Ask Claude prompts are never saved.

**Code.** `search/` holds the logic and `ui/SpotlightPanel.kt` the panel. `SearchEngine` runs a list of `SearchProvider`s in parallel on a background dispatcher, and a newer keystroke cancels the older search. Ranking (`Matching`, `SearchEngine.assemble`), `Calculator`, `Conversions`, the settings table and the recent-list codec are pure Kotlin with JVM tests. To add a source, implement `SearchProvider` and add it to the list in `SpotlightPanel`.

## Light and dark

`ui/Theme.kt`. Sakin follows the phone's **Light / Dark** setting and switches live, with no restart (the activities handle `uiMode` themselves and Compose recomposes in place).

- **Dark** is the look Sakin always had.
- **Light** gives the Expenses, Inbox and AI Today pages, the app drawer, search, dialogs, sheets and the Capture pop-up a warm off-white page (`#F6F3EE`), white cards with a thin border, near-black text and a darker terracotta (`#A64825`) for accent text, so text keeps at least 4.5:1 contrast (icons and graphics 3:1). `ThemeContrastTest` checks the main pairs.
- **Home** always sits on the dark star sky, so the clock, date, labels and app names stay light in both modes. In Light, Home's glass surfaces (Claude card, Quick-action circles, dock and Capture slot) become frosted white with dark text and icons.
- The status and navigation bar icons turn dark over light pages and the app drawer, and stay light on Home.
- In code, colours are read as `Sakin.ink`, `Sakin.glass`, ... from the palette in force; use `Sakin.control` for anything nested inside a card and `Sakin.accent` (not `Sakin.claude`) for terracotta text.

## Settings

`ui/settings/`, `settings/SakinSettings.kt` — long-press empty Home space (not the clock, a card or the dock; a light tick) and pick **Settings**, or **Animation** to land on that section. Searching `settings`, `sakin` or `إعدادات` shows a **Sakin settings** result. **Back** closes it. The page is opaque, follows Light and Dark, and every switch toggles from anywhere on its row.

Everything is stored in the `settings` preferences and read through `SakinSettings` (typed values plus a `StateFlow`, so screens update live). Defaults are how Sakin behaved before Settings existed.

| Section | Controls |
|---|---|
| **Home** | Show apps on Home (`home_apps_visible`); Show Quick actions; Quick actions labels (a caption under each icon); Show Next meeting; Show Today; Living background (`living_bg`, off shows the wallpaper) |
| **Animation** | The sky style and the words it writes (`sky_style`, `sky_words`; read by `ambient/`) |
| **Capture & Tasks** | Reminders (off: no alarms are scheduled, existing ones are cancelled, nothing rings; on: they are set again); exact-alarm and notification status |
| **Voice & AI** | The Gemma model card (below); Use GPU (`force_cpu`; turning it on also clears an earlier GPU failure); Voice capture (off hides the mic buttons and the Capture button's hold-to-record); AI categorisation for Expenses |
| **Search** | Contacts in Search (off hides them even when allowed) and its permission state; the Maps row; Clear recent searches |
| **Next meeting** | The same switch as Home, plus calendar access |
| **Expenses** | The Expenses page (off removes it from the pager and stops reading SMS); Transaction notifications |
| **AI Today** | The AI Today page (off removes it and its feed downloads) |
| **Appearance** | Theme: System, Light or Dark, for every screen including the Capture pop-up |
| **Gestures** | What each gesture does; **Show hints again** |
| **Privacy** | One line per permission (SMS, Contacts, Calendar, Microphone, Notifications) opening Sakin's page in the phone's settings; what leaves the phone |
| **About** | Version, model file and size |

**Pages.** The pager is built from `Pages.visible(expenses, aiToday)`: Inbox and Home are always there, so indices are computed, never fixed.

**The model card.** Not installed: **Download Gemma 4 E2B (2.6 GB)** asks first (it says so when you are on mobile data). Downloading shows % and MB with **Pause** and **Cancel**; then *Checking the file*; then the file name and size with **Delete model**. Expenses' On-device AI card and Voice capture's "no model" message link here.

- **How it downloads.** A WorkManager worker running as a `dataSync` foreground service (not `DownloadManager`, which has no public pause or resume). It survives leaving Settings, the screen turning off and a process restart, waits for a network, and resumes with an HTTP `Range` request from `gemma-4-E2B-it.litertlm.part` in the app's external files folder.
- **Checks.** At least ~2.7 GB free before it starts; the SHA-256 is verified after the last byte and a mismatch deletes the file; only then is `.part` renamed to `.litertlm`, so the engine never sees a half file. The engine lists the folder each time, so it picks the model up with no restart.
- **Source.** `huggingface.co/litert-community/gemma-4-E2B-it-litert-lm` pinned to one commit (`resolve/<sha>/`), https only, redirects to its CDN followed, `If-Range` with the ETag on resume. Nothing personal is sent. If the network turns into mobile data mid-download, one notification says so; it is never blocked. The model is excluded from backup. Ten attempts in a row with no progress end the download; the card says "Retrying…" while online.

## On-device AI (Gemma)

`expenses/GemmaEngine.kt` uses **LiteRT-LM 0.20.1** with any `*.litertlm` model placed in the app's external files directory. It was tested with **Gemma 4 E2B-it**.

**Installing the model.** It is not in the repo. The main path is **Settings → Voice & AI → Download Gemma 4 E2B** (see [Settings](#settings)). To use a different `*.litertlm`, or with no network on the phone, push it by hand instead (models are git-ignored):

```bash
adb push gemma-4-E2B-it.litertlm /sdcard/Android/data/app.sakin.launcher/files/
```

**How it runs:**

- **GPU first, CPU fallback.** If the GPU fails once, the pref `gpu_failed` is set and the CPU is used from then on. **Use GPU** in Settings sets `force_cpu` (and turning it on clears the failure flags).
- The manifest declares `libOpenCL.so` and `libvndksupport.so` as `uses-native-library` entries, which the GPU backend needs.
- **Strict by design.** Every merchant is asked twice, with the category list in normal order and then reversed. An answer is accepted only when both runs agree at ≥ 80% confidence; otherwise it stays Uncategorized.
- The engine is closed after each run to free memory.
- **Voice capture shares this engine.** It starts the engine with the audio encoder, always on the CPU; if the GPU fails there, a separate pref (`gpu_audio_failed`) is set so Expenses keeps its GPU.

## Release build

Settings in `app/build.gradle.kts`:

- **R8 full mode** with `isShrinkResources`, plus a **baseline profile** installed through `profileinstaller`.
- Release is signed with the debug key, so it installs over a debug build without losing data. There is no keystore option; change `signingConfig` yourself if you need one.
- `./gradlew :app:assembleRelease -PcheckR8` builds the identical minified app but debuggable, so the developer hooks work on it.
- `tools/measure.sh <apk> <label>` measures cold start, jank and memory over adb with scripted swipes (it uses the Android SDK's `adb` at `~/Library/Android/sdk`).

**Keep rules that matter** (`app/proguard-rules.pro`):

- `com.google.ai.edge.litertlm.**` and `com.google.ai.edge.litert.**`: native code calls into these by name.
- `androidx.work.impl.**` and `RoomDatabase` constructors: WorkManager builds its database reflectively; when R8 stripped `WorkDatabase_Impl`, the release build crashed at startup.

**Build workaround.** AGP's `SdkDependencyDataGeneratorTask` fails with a Tink `NoClassDefFoundError`; fixed with `dependenciesInfo { includeInApk = false; includeInBundle = false }`.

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

**Benchmark Voice capture** (runs WAV clips through the Voice capture pipeline and logs the Items and the time taken under the tag `SakinVoice`):

```bash
adb shell am start -n app.sakin.launcher/.MainActivity --ez bench_voice true [--es wav en.wav]
```

Put the clips in `/sdcard/Android/data/app.sakin.launcher/files/voice_test/`. With `--es wav` it runs that one file (a name in that folder, or an absolute path); without it, every `.wav` there runs.

**Dump how every SMS was read:** create an empty file named `debug_dump` in `/sdcard/Android/data/app.sakin.launcher/files/`. The next load writes `parsed.tsv` next to it. Delete both afterwards, because `parsed.tsv` contains your messages.

## Known limitations

- **EGBANK "InstaPay Transfer" SMS never name the recipient,** so those transfers stay Uncategorized until you file them.
- **Owner detection works by name.** A transfer to someone with the same first two names as you counts as internal.
- **Past USD amounts use today's rate**, and USD/EGP is the only currency pair.
- **The weather is for one fixed city,** not your exact location.
- **The release APK is signed with the debug key.**
- **Voice capture can mishear Arabic numbers** (for example 10 as 12), so a preview with a time always waits for Save. It needs the Gemma model and takes 5-9 seconds per clip.

## Project structure

```
app/src/main/java/app/sakin/launcher/
├── MainActivity.kt            pager (Expenses | Inbox | Home | AI Today), gestures, dev hooks
├── CaptureActivity.kt         Capture pop-up (text, mic, Save, Ask Claude)
├── QuickCategorizeActivity.kt pop-up to file a new transaction
├── LauncherViewModel.kt       Home / Expenses state, reload-on-change, AI run
├── ambient/                   sky: Ambient.kt (weather fetch + cache, sun model), LivingBackground.kt (star sky, solar
│                              system, words), AuroraAndGradient.kt, Constellations.kt, SkyPicker.kt (style tiles),
│                              SkyPrefs.kt (style / words settings)
├── apps/                      AppRepository (installed apps), UsageRanker ("For now")
├── calendar/NextMeeting.kt    next event, join links
├── capture/CaptureTileService.kt  "Capture" Quick Settings tile
├── expenses/                  SmsParser, ExpenseRepository, ExpenseStore (SQLite), Categorizer, GemmaEngine, TxnNotifier
├── feed/FeedRepository.kt     AI news + Medium RSS, Hacker News, parsing, cache
├── items/                     Item, ItemStore (SQLite, Undo, cleanup), ItemsViewModel, ItemMaintenance, TimeParser, Reminders
├── quickactions/QuickActions.kt   the actions and how they run
├── search/                    Search logic: SearchEngine + providers, Calculator, Conversions, Matching, SettingsTable,
│                              Recents, SwipeGesture / DirectionLock
├── settings/                  SakinSettings (typed prefs + StateFlow), Pages, SettingsSection, ModelDownload (spec, state
│                              reducer, SHA-256), ModelInstaller (WorkManager worker)
├── ui/                        Home, Claude card, drawer, Inbox, Expenses, AI Today, Search panel (SpotlightPanel),
│                              voice preview, editors, Theme (light and dark palettes)
├── ui/settings/               Settings screen, Gemma model card, Home long-press menu, Animation section
└── voice/                     Recorder, VoiceCapture, VoiceToItems, VoiceJson, RecordingPlayer, VoiceDebug
app/src/test/                  JVM unit tests for the pure logic
docs/productivity-plan.md      design notes for Capture, Inbox, reminders and Quick actions
tools/measure.sh               startup / jank / memory measurement
GLOSSARY.md                    the project's vocabulary
```

## License

MIT, copyright (c) 2026 TopiaAmr. See [`LICENSE`](LICENSE).
