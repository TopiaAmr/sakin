# Productivity features — design and build plan

Agreed with the owner on 2026-12-10. Vocabulary is defined in [`GLOSSARY.md`](../GLOSSARY.md); use those words in code, UI and commits (Capture, Item, Note, Task, Voice capture, Recording, Quick action, Next meeting, Inbox, Today, Done).

Out of scope for now: Focus mode, and deeper Claude integration (presets, screenshot to Claude).

## 1. What the owner gets

| Feature | Behaviour |
|---|---|
| **Capture (typed)** | The Claude card's text box gets a **Save** action next to Ask Claude. Typed text is saved word for word as one Item; no AI. | A floating **Capture button** (bottom-right, above the dock) on Home, Inbox and AI Today opens the Capture pop-up on tap and starts a Voice capture on long-press.
| **Kind guessing** | It's a **Task** if the text starts with `todo`, `[]`, `- [ ]`, or contains a time; otherwise a **Note**. One tap switches it (in the confirmation and in the Inbox). |
| **Time parsing (rules only)** | English and Egyptian Arabic, Western and Arabic-Indic digits. Must handle at least: `tomorrow 10am`, `today 5pm`, `at 14:30`, `in 2h`, `in 30 min`, `tonight`, `بكرة الساعة ١٠`, `النهاردة ٥`, `بعد ساعتين`, `بعد نص ساعة`, weekday names (`sunday`, `الأحد`). Times in the past roll forward to the next occurrence. The detected time phrase is shown highlighted, and removed from the Task title only if the owner confirms. Default: keep the text as typed and store the time separately. |
| **Voice capture** | A 🎙 mic button on the Claude card and in the Capture pop-up. Hold-to-talk or tap-to-start/tap-to-stop, max 60 s. On-device Gemma (the `.litertlm` already on the phone has an audio encoder) turns the Recording into **one or more Items** in the language spoken (Egyptian Arabic, English, or mixed; no translation). |
| **Voice preview** | The Items from a Voice capture appear in a short preview: edit text, switch Note/Task, drop one, **Save all**. If untouched for 10 s it saves automatically (a visible countdown, cancelled by any touch). |
| **Recording retention** | The audio is attached to the Items it produced, replayable, and deleted after 7 days. |
| **Reminders** | A Task with a time gets a notification at that time with **Done** and **Snooze 1h**. Tasks without a time never notify. Reminders survive reboot. |
| **Today (on Home)** | Under the Next meeting line: up to 3 open Tasks that are due today or overdue, oldest due first. Tap the checkbox to complete. Hidden when empty. |
| **Inbox page** | New page between Expenses and Home: **Expenses \| Inbox \| Home \| AI Today**; Home stays the start page. It holds open Tasks (timed ones first, by time), then Notes (newest first), then a collapsed **Done** section, plus search. Swipe right to complete a Task, swipe left to delete (with Undo). Share/export an Item to any app via the Android share sheet. |
| **Done** | Completed Tasks leave Home immediately, show under Done for 30 days, then are deleted. Notes are never auto-deleted. |
| **Quick Settings tile** | A "Capture" tile. Tap opens the **Capture pop-up** (small bottom card over the current app, like `QuickCategorizeActivity`) with a text field, mic, **Save** and **Ask Claude**. Long-press opens the same pop-up already recording. |
| **Next meeting** | One line under the date: `Next · 14:00 Sprint review · in 25 min`. It's the soonest event in the next 12 h from your own calendars (contributor access or higher; read-only shared calendars are ignored), skipping all-day events and ones the owner declined. A **Join** button appears when the event has a Teams, Meet or Zoom link; tapping the line opens the event in the calendar app. Requires calendar permission, asked for with a one-line explanation. |
| **Quick actions** | A row of round icon buttons under the Claude card. Default set: **Scan QR**, **Pomodoro 25 min**, **Clipboard → Claude**, **Add expense**. Long-press the row to edit: pick up to 5 from Scan QR, Pomodoro, Clipboard → Claude, Add expense, Teams call/meeting, Flashlight, Hotspot, New Outlook email. Each action does the thing directly where Android allows it (Pomodoro uses `AlarmClock.ACTION_SET_TIMER` with skip-UI; flashlight toggles the torch; hotspot opens the tethering settings, since apps can't toggle it). |

## 2. Privacy and platform rules (all stages)

- Everything is stored on the phone. No new network calls. Voice is processed by the local Gemma only.
- Follow the existing style: Compose, `Sakin`/`Type` theme objects in `ui/Theme.kt`, `Modifier.glass()`, calm and minimal. Main thread never blocks on disk, DB, model or calendar work.
- New permissions are requested only at the moment of first use, with a one-line reason: `RECORD_AUDIO`, `READ_CALENDAR`, `SCHEDULE_EXACT_ALARM` (fall back to inexact if refused), `RECEIVE_BOOT_COMPLETED`, `com.android.alarm.permission.SET_ALARM`.
- R8 is on in release; add keep rules for anything reached by reflection.
- Code comments explain *why*, briefly, as in the rest of the codebase.

## 3. Build stages and file ownership

Stage A must land first; B1 and B2 then run in parallel, in separate git worktrees, and are merged afterwards. **Stay inside your stage's files**; if you must touch a shared file, keep the edit minimal and say so in your report.

### Stage A — Items core (main checkout)

- `items/Item.kt` — the model: id, kind (NOTE/TASK), text, createdAt, dueAt?, doneAt?, recordingPath?, source (TYPED/VOICE).
- `items/ItemStore.kt` — SQLite (like `expenses/ExpenseStore.kt`), plus a `Flow`/listener for changes, and a cleanup of Done Tasks older than 30 days and Recordings older than 7 days (run at app start and daily).
- `items/TimeParser.kt` — pure Kotlin, no Android types, with **JUnit tests** in `app/src/test/.../TimeParserTest.kt` covering every phrase listed above (add `testImplementation("junit:junit:4.13.2")`). Exposes `parse(text, now): Parsed(dueAt?, matchedRange?)` and `guessKind(text)`.
- `items/Reminders.kt` — AlarmManager scheduling (exact when allowed), `ReminderReceiver` (notification with Done / Snooze 1h), `BootReceiver` (reschedule).
- `ui/InboxScreen.kt`, the Today section in `ui/HomeScreen.kt`, the **Save** action in `ui/ClaudeCard.kt`, `CaptureActivity.kt` (the pop-up, text only in this stage, with a clearly marked slot where the mic button will go), `capture/CaptureTileService.kt`, pager change in `MainActivity.kt`, `AndroidManifest.xml`.
- Public API for later stages: `ItemStore.add(items: List<NewItem>)`, and a composable slot or callback in `CaptureActivity` and `ClaudeCard` where B1 adds the mic.

### Stage B1 — Voice capture (worktree)

- `voice/Recorder.kt` (16 kHz mono PCM via AudioRecord, max 60 s, writes WAV into `filesDir/recordings/`).
- `voice/VoiceToItems.kt`: sends the audio to Gemma through LiteRT-LM (`Content.AudioBytes`/`AudioFile`, and the engine's audio backend) with a prompt that returns strict JSON `[{kind, text, time_phrase}]`. Then it runs `time_phrase` through `TimeParser`, and on bad JSON falls back to a single Note with the raw transcript. It shares `expenses/GemmaEngine.kt` carefully: Expenses categorization must keep working, and the engine is closed after use.
- `ui/VoicePreview.kt` (preview with 10 s auto-save), the mic button in `ClaudeCard.kt` and `CaptureActivity.kt`, and long-press on the tile starting a recording.
- **Spike first:** before building UI, verify on the phone that Gemma transcribes a short mixed Arabic/English clip and returns usable JSON, and report the latency. If audio fails on GPU, try CPU for the audio backend. If Gemma audio is unusable, fall back to Android `SpeechRecognizer` (offline preferred, `ar-EG` + `en-US`) feeding the transcript to Gemma as text, and report which route was used.
- Permission `RECORD_AUDIO`.

### Stage B2 — Next meeting and Quick actions (worktree)

- `calendar/NextMeeting.kt` (CalendarContract.Instances over the next 12 h, `SELF_ATTENDEE_STATUS != DECLINED`, not all-day; join-link detection in location/description/URL for `teams.microsoft.com`, `teams.live.com`, `meet.google.com`, `zoom.us`). Refresh on resume and every minute while Home is visible.
- `quickactions/QuickActions.kt` (definitions + execution), the row and editor UI (`ui/QuickActionsRow.kt`), and placing both in `ui/HomeScreen.kt`. For QR use Google's code scanner (`com.google.android.gms:play-services-code-scanner`), which needs no camera permission; check its current API in the docs. The result is offered as Open link / Copy / Save as Note.
- `Add expense` must open the Expenses page with its add form, via a small hook in `MainActivity.kt`.
- Permissions: `READ_CALENDAR`, `SET_ALARM`, and the camera flash API (no permission needed).

## 4. Definition of done (every stage)

- `./gradlew :app:assembleDebug` and `:app:testDebugUnitTest` pass; `./gradlew :app:assembleRelease` passes (R8).
- No regressions to Home, the drawer, Expenses, AI Today or the living background.
- A short report: what was built, files touched, anything deferred, how it was verified.
