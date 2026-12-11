# Sakin — a calm Android launcher

**Sakin** (ساكن, "still, calm") is a personal Android home screen. It has a living star sky that writes **Topia** and **Asia**, a Claude card, apps that come to you by time of day, instant search, and an expense tracker that reads bank SMS and categorizes them with an on-device AI model. It also captures notes and tasks by typing or by voice, with reminders, a next-meeting line and one-tap quick actions.

Nothing personal leaves the phone. SMS are parsed and categorized on-device, and voice is turned into text on-device too. The only network calls are the USD/EGP rate and the weather, and neither carries any personal data.

- Kotlin, Jetpack Compose, Material 3.
- minSdk 31, targetSdk 36.
- No root needed.

---

## Contents

1. [Features](#features)
2. [The living background](#the-living-background)
3. [AI Today](#ai-today)
4. [Expenses](#expenses)
5. [Capture & Tasks](#capture--tasks)
6. [Voice capture](#voice-capture)
7. [Next meeting](#next-meeting)
8. [Quick actions](#quick-actions)
9. [Search](#search)
10. [Light and dark](#light-and-dark)
11. [Settings](#settings)
12. [On-device AI (Gemma)](#on-device-ai-gemma)
13. [Build, install, set as Home](#build-install-set-as-home)
14. [Release build and performance](#release-build-and-performance)
15. [Developer hooks (debug builds only)](#developer-hooks-debug-builds-only)
16. [Privacy](#privacy)
17. [Known limitations](#known-limitations)
18. [Project layout](#project-layout)

---

## Features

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

The sky follows the real sun over Cairo:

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

**Custom words.** `sky_words` holds one to three words separated by `|` (default `Topia|Asia`). Each word is trimmed, empty ones are dropped, and each is cut to 10 characters; if nothing is left the default is used. Arabic works: the cursive face has no Arabic letters, so Arabic words use a bold sans-serif face, and the pen writes them right to left.

**Preview tiles.** `SkyPreview(style, words, modifier)` is a live 9:16 miniature (120 dp wide) drawn by the same code, and `SkyStylePicker(selected, onSelect, words)` shows the six as a scrolling row with names and a ring on the selected one. A tile animates only while it is on screen and the app is resumed.

**The names.** The sky alternates between **Topia** and **Asia**. Each word lives for about 18 seconds:

1. A glowing terracotta "pen" sweeps left to right, and stars leave their places in the sky to fly in behind it, each with a short comet tail.
2. The finished word holds and breathes gently for about 5 seconds.
3. The stars drift back to their places, left to right, and the sky rests for a moment with only the planets moving.
4. The pen writes the other word.

Both words have the same letter size and star spacing, and sit in the empty band between the Claude card and the apps. By day the stars are drawn bigger and whiter with a warm halo, so the words stand out against the blue sky. The words are yours to choose; see **Sky styles** below.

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

**Speed.** Measured on the Pixel: the model loads in about 1.8 s, and one clip takes **5–9 s in total**.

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

**Permissions.** SMS (read and receive), notifications and *Usage access* (Settings → Special app access) are asked for on first run. The rest are asked for the first time you use the feature:

| Permission | Used for |
|---|---|
| `RECORD_AUDIO` | Voice capture, only while you are recording |
| `READ_CALENDAR` | The Next meeting line |
| `READ_CONTACTS` | Contacts in Search; asked from the Search panel, and never stored or sent |
| `POST_NOTIFICATIONS` | Task reminders and new-transaction notifications (Android 13+) |
| `SCHEDULE_EXACT_ALARM`, `USE_EXACT_ALARM` | Exact Task reminders |
| `RECEIVE_BOOT_COMPLETED` | Putting reminders back after a reboot |
| `SET_ALARM` | The Pomodoro quick action |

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

**Benchmark Voice capture** (runs WAV clips through the Voice capture pipeline and logs the Items and the time taken under the tag `SakinVoice`):

```bash
adb shell am start -n app.sakin.launcher/.MainActivity --ez bench_voice true [--es wav en.wav]
```

Put the clips in `/sdcard/Android/data/app.sakin.launcher/files/voice_test/`. With `--es wav` it runs that one file (a name in that folder, or an absolute path); without it, every `.wav` there runs.

**Dump how every SMS was read:** create an empty file named `debug_dump` in `/sdcard/Android/data/app.sakin.launcher/files/`. The next load writes `parsed.tsv` next to it. Delete both afterwards, because `parsed.tsv` contains your messages.

## Privacy

- **SMS:** read and parsed on the phone and stored in a local SQLite database. They are never uploaded.
- **AI:** Gemma runs fully offline. It is given the merchant name and the SMS text, or a Recording, and nothing leaves the phone.
- **Items, Recordings and calendar data never leave the phone.** Items are in a local SQLite database, Recordings are files in the app's private storage (deleted after 7 days), and the calendar is only read to show the Next meeting line.
- **Contacts never leave the phone.** Search reads them locally to match what you type, keeps them in memory until they change, and does not store, log or upload them. Calling, messaging and WhatsApp only open those apps with the number filled in.
- **Search text** is only sent out if you tap **Search Google** or **Ask Claude**, which hand it to the browser or the Claude app.
- **Microphone:** used only while you are recording. Audio is processed on the phone.
- **Outgoing requests**, with no identifiers:
  - `api.open-meteo.com` and `air-quality-api.open-meteo.com`, for weather and dust at fixed Cairo coordinates.
  - `open.er-api.com`, for the USD rate.
  - `huggingface.co` (and its CDN), only if you tap **Download** for the Gemma model; no identifiers are sent.
  - The AI Today sources: `openai.com`, `deepmind.google`, `blog.google`, `techcrunch.com`, `theverge.com`, `hn.algolia.com` and `medium.com`. These are plain public feed requests with no account or identifiers.
- **Kept out of the repo:** personal data, sample messages, account numbers, the model and keystores (see `.gitignore`).

## Known limitations

- **EGBANK "InstaPay Transfer" SMS never name the recipient,** so those transfers stay Uncategorized until you file them.
- **Owner detection works by name.** A transfer to someone with the same first two names as you counts as internal.
- **Past USD amounts use today's rate.**
- **The weather is for central Cairo,** not your exact location.
- **The release APK is signed with the debug key.**
- **Voice capture can mishear Arabic numbers** (for example 10 as 12), so a preview with a time always waits for Save.
- **Voice capture needs the Gemma model file** on the phone, and takes 5–9 seconds per clip.

## Project layout

```
app/src/main/java/app/sakin/launcher/
├── MainActivity.kt            pager (Expenses | Inbox | Home | AI Today), dev hooks
├── CaptureActivity.kt         Capture pop-up (text, mic, Save, Ask Claude)
├── LauncherViewModel.kt       state, reload-on-change, AI run
├── settings/                  SakinSettings (typed prefs + StateFlow), page list, model download (WorkManager worker,
│                              state reducer, SHA-256 helper)
├── QuickCategorizeActivity.kt pop-up to file a new transaction
├── ambient/
│   ├── Ambient.kt             Open-Meteo fetch + cache, sky/sun model
│   └── LivingBackground.kt    star sky, solar system, "Topia" / "Asia"
├── apps/                      installed apps, usage ranking
├── search/                    Search panel logic: SearchEngine + providers (apps, contacts, inbox, settings, maps,
│                              web), Calculator, Conversions, Matching, SettingsTable, Recents
├── items/
│   ├── Item.kt                Item, Note / Task
│   ├── ItemStore.kt           SQLite, Undo, 30-day Done and 7-day Recording cleanup
│   ├── ItemsViewModel.kt      Items state for the pages
│   ├── ItemMaintenance.kt     daily cleanup, re-arm reminders after reboot
│   ├── TimeParser.kt          English + Egyptian Arabic time phrases (rules, JVM-tested)
│   └── Reminders.kt           exact alarms, Done / Snooze 1h notification
├── voice/
│   ├── Recorder.kt            16 kHz mono WAV, 60 s cap
│   ├── VoiceCapture.kt        state: permission, record, process, preview
│   ├── VoiceToItems.kt        Gemma audio → Items
│   ├── VoiceJson.kt           reads the model's JSON
│   ├── RecordingPlayer.kt     replay in the Inbox
│   └── VoiceDebug.kt          bench_voice hook
├── capture/
│   └── CaptureTileService.kt  "Capture" Quick Settings tile
├── calendar/
│   └── NextMeeting.kt         next event, join links
├── quickactions/
│   └── QuickActions.kt        the actions and how they run
├── feed/
│   └── FeedRepository.kt      AI news + Medium RSS, HN, parsing, cache
├── expenses/
│   ├── SmsParser.kt           bank SMS → transactions (Arabic + English)
│   ├── ExpenseRepository.kt   load, dedupe, internal transfers, FX
│   ├── ExpenseStore.kt        SQLite: your choices, manual entries
│   ├── Categorizer.kt         rules + AI cache
│   ├── GemmaEngine.kt         LiteRT-LM, GPU → CPU
│   └── TxnNotifier.kt         new-transaction notification
├── ui/settings/               Settings screen, Gemma model card, Home long-press menu, Animation section
└── ui/                        Home, Claude card, drawer, Inbox, voice preview, Next meeting line,
                               Quick actions row, Search panel, Expenses, AI Today, editor, Theme (light and dark palettes)
tools/measure.sh               startup / jank / memory measurement
```
