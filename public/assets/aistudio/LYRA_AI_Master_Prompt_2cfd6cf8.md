# LYRA AI — Complete Master Prompt for Google AI Studio (Android)

*Native Android AI assistant · Kotlin + Jetpack Compose · built phase by phase*

---

## How to use this file

1. In Google AI Studio, start a new **Android** app.
2. Paste **Part 0 (Project brief)** first. It tells AI Studio what LYRA is, the rules and the design system.
3. Paste **one phase at a time**: 1A, 1B, 2, 3, 4, 5. After each phase, test the app in the emulator or on your phone, tell AI Studio exactly what failed, fix it, and only then paste the next phase.
4. When you paste Phase 1A, attach your reference screenshots (Home, Voice engine, Settings, onboarding) so the design matches.
5. Never paste your Gemini API key into a prompt. LYRA asks for it inside the app on first launch.
6. Some features in Phases 2 to 5 need low-level Android capabilities (foreground microphone service, overlay window, accessibility service, Shizuku, Termux). If AI Studio cannot generate or build one of them, export the project (ZIP or GitHub) and finish that feature in Android Studio or a coding agent. Keep the same architecture.

---

# PART 0 — Project brief (paste this first)

## Role and goal

Act as a senior Android engineer (Kotlin, Jetpack Compose), AI engineer and UI/UX designer. Build **LYRA AI** (`com.lyra.ai`): a real, native Android assistant that talks with me, opens apps, controls the phone when I grant permission, reads the screen, scans things with the camera, remembers what I tell it, and helps with coding through Termux. It is an autonomous assistant, not a chatbot. It is not a website, mockup, clickable prototype or fake demo.

## Non-negotiable rules

- No fake buttons, dummy replies, simulated results or design-only screens.
- A feature that is not fully implemented is hidden (feature flag), never shown as a dead button.
- Build one phase at a time. After each phase, stop and wait for my test report. Fix that phase before starting the next.
- Never claim a feature works until it is implemented. If something cannot be built inside AI Studio, say so clearly and tell me what to do instead.
- Never hardcode, log or show a full API key.
- Use original LYRA branding. The default centre artwork is the LYRA orb; the user may pick their own image from the gallery. Do not use any other app's name, logo or character art.

## Stack

- Kotlin, Jetpack Compose with Material 3, `minSdk` 26 or higher, `compileSdk` and `targetSdk` as in AI Studio's current Android template.
- Kotlinx Serialization, OkHttp 4, Coroutines and StateFlow, Room (with real migrations), DataStore.
- Keep every file under about 300 lines.

## Architecture (built for the future)

- **Four layers:** `ui/` → `ViewModel` → `TaskDispatcher` / `LyraLiveService` only. UI never calls tools or the network directly.
- **Skill registry:** every ability implements `LyraTool` and is registered in `ToolRegistry`. Categories: `CORE` (always on), `SYSTEM`, `COMMUNICATION`, `MEMORY`, `ACCESSIBILITY`, `CAMERA`, `CODING`, `TERMUX`. Each tool has an `ExecutionMode` (`BACKGROUND` or `FOREGROUND_UI`) and a `RiskLevel` (`SAFE` or `SENSITIVE`). A new feature means one new tool file plus one registration line.
- **Provider layer:** all AI calls go through an `LlmProvider` interface. Gemini is the default implementation. Later phases add OpenAI-compatible providers.
- **Action gate:** `SafetyGate` pauses every `SENSITIVE` tool for Approve or Cancel. Every phone action is written to an action log the user can read.
- **Versioned storage:** Room with migrations, so updates never wipe memory.
- **Feature flags:** unfinished features do not appear in the UI.
- **Separate screens:** Home, Calling, Chat, Yaadein (Memory Vault), Notifications, Terminal, Browser, Journal, Touch Guard, Settings. Each opens as its own screen.

## Brain: Gemini (bring your own key)

- The user's Gemini API key goes only in the `x-goog-api-key` header. Store it encrypted with AndroidKeyStore (AES-GCM) in `ApiKeyStore.kt` and show only the last 4 characters.
- `GeminiClient.kt`: v1beta REST `generateContent` with exponential backoff on 429 and 5xx, `testConnection()`, `generateStructuredJson()`, `generateWithTools()`.
- Model IDs are editable settings. Fill the model pickers from the `models.list` endpoint and verify each choice with Test Connection. Do not assume any model ID exists.
- `MemoryStore.kt`: crash-safe atomic writes behind a `Mutex`, injected into system prompts (maximum about 50 facts plus 20 lessons learned).

## Multi-task engine

- `TaskPlanner` splits a request into 1 to 4 JSON sub-tasks with `mode` and `dependsOn`.
- `TaskDispatcher` runs independent `BACKGROUND` tasks in parallel, serializes `FOREGROUND_UI` tasks with one `Mutex`, passes outputs through a thread-safe `TaskContext`, isolates failures, and exposes `getLiveStatusSummary()` and `stopAll()`.
- `AgentOrchestrator`: ReAct loop per sub-task (max 6 steps, 25 s timeout, stuck detector, failure lessons saved to memory).
- Home shows a live multi-task checklist: a `BG` or `UI` badge, live status, active tool and a summary. A red STOP button kills everything.

## Design system (dark and light, neumorphic)

Colours below are approximate. Compare against the reference screenshots.

**Dark theme (default)**

- Background: deep navy gradient, about `#161D40` at the top to `#2A3567`.
- Cards: the same navy (`#161D42`) with soft neumorphic shadows (darker bottom right, faint light highlight top left). Corner radius 20 to 24 dp.
- Selected state: bright blue gradient card (about `#3B9BFF` to `#5AB0FF`) with a soft blue glow, a white rounded icon tile on the left and a small white circular check badge at the top right.
- Unselected rows: dark inset circle indicator on the right.
- Badge: small yellow pill (about `#FFC93C`) with dark bold text.
- Text: white, bold, rounded sans-serif (Nunito or similar). Secondary text in soft blue-grey.
- Icon tiles: rounded squares about 40 dp, slightly lighter navy, thin light-blue icons.
- Toggles: pill switch, dark knob when off, blue when on.

**Light theme**

- Background: light blue (about `#C7D9F5` to `#E3EEFB`), near-white neumorphic cards with soft shadows, dark navy text, the same blue accent.

**Theme switching:** follow the system setting, with a manual switch in Settings → Advanced.

**Common components:** round neumorphic back button and bell button in the top bar, bold title, selectable rows, toggle rows, outlined buttons, primary blue gradient buttons, section headers in small uppercase.

**Bottom navigation:** Home, Scan, large glowing blue mic orb in the centre (shows a stop square while listening), Yaadein, Chat.

## Screens (what each one contains)

**Home**

- Header: round hamburger button (opens the side menu), title "LYRA", round bell button.
- Greeting: "Good afternoon," in normal weight and the user's name below in large bold.
- Mic status line under the greeting, for example "Mic mute hai — unmute ya live tap karo".
- Centre artwork slot (the LYRA orb by default).
- Two pill chips: **Gaane** and **Journal**.
- Three info cards: **Mausam** (temperature, condition), **Aaj** (date, weekday), **Mood** (mood label, short line).
- Message bar: attach icon, placeholder "LYRA se kuch bhi poochho...", send button. Bottom navigation sits under it.

**Chat**

- Header with menu button, title "Chat", bell. Empty state: chat icon and "LYRA se kuch bhi poochho — text likho, ya image / PDF / .md file bhejo." Input bar with attach icon and send button. "LYRA is live" status, Clear and History in the header.
- Dark chat bubbles, a blue gradient bubble for the user. Hinglish conversation.

**Yaadein (Memory Vault)**

- Header with menu button, title and bell.
- Card **Mere baare me**. Empty text: "Abhi khaali hai. Apni details batao ya resume bhejo — main yaad rakhungi."
- Card **Sikhe hue tasks**: saved routines, each with its step count and a "Chalao" button.
- Toggle **Baat ke baad khud yaad rakhe**: "Har baat khatam hone par kaam ki baatein khud save karti hai".
- The list of saved memories with edit and delete. Everything is encrypted on the device.

**Voice engine**

- Status line at the top: "Ready — <brain> · <voice>".
- Two mode cards side by side: **Normal** (selected) and **Advanced Agentic (Beta)**.
- A "Normal mode" panel with three selectable rows: **LYRA Swift** ("Sabse tez"), **LYRA Soul** ("Asli emotions", yellow badge), **LYRA Mind** ("Tez dimaag"), then a toggle row "Uski awaaz me emotion (affective)". Each preset maps to a model and voice-style setting.
- **Ears card:** on-device speech recognition plus "pause after I speak": Auto, Fast, Sabar wala, Off.
- **Brain card:** provider dropdown (Gemini, OpenRouter, DeepSeek, Groq, OpenAI, Custom endpoint), model name field with a "Provider ki list se chuno" button, masked API key field ("Key saved hai ••••1234") with Save and Test buttons, a **Thinking mode** toggle, and usage meters (today, this week) with Refresh.
- **Voice card:** voice picker with an "Ek test line bulwao" button. Options: Gemini voice (Fast or Expressive), on-device voice, and style presets (Cute, Soft, Smart).

**Terminal**

- Title "Terminal", history and fullscreen buttons in the header, a card with `lyra@termux $ _`, and the empty text "Abhi tak koi command nahi chali. LYRA jab Termux me kuch chalayegi, wo yahan live dikhega. Bolke dekho: 'mere liye ek calculator app bana do'."
- Guided fix cards for each Termux failure (see the Termux section).

**Side menu (hamburger)**

- Header with the LYRA name, search field "Settings me dhundo", row Home, section **KAAM-KAAJ**: Website / Coding, Terminal, Browser, Accessibility. App version in the footer.

**Settings (trimmed)**

- **ACCOUNT:** Personal (name, Gemini key, preferred music app).
- **ASSISTANT:** LYRA (persona, voice, language: Hindi, English, Hinglish), Voice engine, Typing, Skills (local only).
- **PRIVACY:** App Lock & Privacy (PIN or fingerprint), Touch Guard.
- **YAADEIN AUR DATA:** Backup (export and restore memories, journal and chats).
- **SYSTEM:** Advanced (behaviour, safety, permissions, theme, backend for touch control, "Trust workspace commands", free-form Shizuku shell, reopen setup wizard), Battery saver.
- Version text at the bottom.

## Opening and onboarding (setup wizard)

Background: dark navy with tiny drifting stars. Top left: "Chhodo" (skip) text button. Top right: speaker icon to mute the spoken narration. Bottom: page dots, the active dot glows yellow. Skip is available on every page, and the flow resumes where the user left it. It can be reopened from Settings → Advanced.

**Page 1 — "Roshni ko chhuo".** A glowing blue orb in the centre and the text "Roshni ko chhuo" low on the screen. Touching the orb bursts it into a starburst of thin lines and dots, with small round feature icons orbiting it, each with a label. Show only features that exist in the current build. Examples: Call, Alarm, Phone chalana, Yaad dilana, Gaane.

**Page 2 — Gemini key.** Heading: "Ab mera dimaag jodte hain: Google Gemini. Uski ek muft chaabi chahiye." Four numbered steps with yellow-outlined number badges:

1. Tap "Free key lo", Google AI Studio opens.
2. Sign in with a Google account.
3. Tap "Create API key", pick any project, tap Copy.
4. Come back and tap "Paste karo".

Controls: outlined "Free key lo" button with an external-link icon, masked input "Apni key yahan daalo" with a lock icon, "Paste karo" button with a key icon, primary "Save karke aage badho" (disabled until Test Connection succeeds), and two text links: "Maine key pehle hi daal di hai" and "Abhi skip karo". Footnote: "Key free hai. Ye encrypted rehti hai aur sirf tumhare liye LYRA chalane me use hoti hai."

**Page 3 — Permissions.** Intro: "Ek tap — Android ek ek karke sab poochega. Sirf microphone zaroori hai, baaki se kaam ki banti hai." Cards with icon, title and one reason line: Microphone ("Taaki tum LYRA se baat kar sako"), Notifications, Camera, Phone calls, Contacts ("Taaki sirf naam kaafi ho — number wo khud dhoondh legi"). Each card shows a green check when granted or a "Baaki hai" chip. Buttons: primary "Sab allow karo" (asks for each permission in turn) and secondary "Aage badho". Only the microphone is mandatory. Ask only for permissions that the current build uses.

**Page 4 — Shizuku (optional).** Three checks (installed, running, permission granted to LYRA), a button "Shizuku se sab permissions do" that runs the grant helper, and a Skip button. See the Shizuku section.

**Page 5 — Special access.** Rows that open the Android settings page and return: Display over other apps (needed for the rainbow glow), Accessibility (with a help screen for the Android 13 "Allow restricted settings" step), Default digital assistant app (system picker, choose LYRA), and Battery optimisation exemption. Each row shows Done or Pending and is re-checked when the app resumes. Rows that Shizuku already granted show as Done. "Finish" goes to Home.

**Page 6 — Termux (optional).** Four checks (Termux installed, Termux:API installed, RUN_COMMAND permission granted, `allow-external-apps` working), a "Copy setup command" button, an "Open Termux" button and a "Test" button that runs the self-test. Skippable.

Only show pages and rows for features that exist in the current phase.

## Rainbow glow while talking (required)

- A rainbow light runs around all four edges of the screen, following the device's corner radius, while LYRA is Listening, Thinking or Speaking. It shows on top of any app and on the home screen, not only inside LYRA.
- Implementation: a click-through overlay window (`TYPE_APPLICATION_OVERLAY`) owned by `LyraLiveService`, with `FLAG_NOT_TOUCHABLE`, `FLAG_NOT_FOCUSABLE`, `FLAG_LAYOUT_IN_SCREEN` and `FLAG_LAYOUT_NO_LIMITS`. It needs the "Display over other apps" permission.
- A custom `View` draws a rounded-rectangle stroke (about 6 dp) with a `SweepGradient` of red, orange, yellow, green, cyan, blue and violet, plus a soft outer glow (about 18 dp).
- Listening: slow rotation, medium glow. Thinking: faster rotation. Speaking: brighter glow whose width pulses with the audio output level. Sleeping or muted: remove the overlay window.
- Touches pass through to the app underneath. Limit to 30 fps and stop animating when hidden.
- If the overlay permission is missing, show the same glow inside LYRA only and tell the user once how to enable it.

## Talking while using other apps (background)

- `LyraLiveService` (microphone foreground service) keeps the conversation going when LYRA is closed or another app is open. The ongoing notification shows Listening, Speaking or Sleeping, with Mute, Wake and Stop actions.
- The user can keep talking and giving commands with other apps on screen. Tasks from `TaskDispatcher` keep running in the background and LYRA says when they finish.
- Voice, the glow and Accessibility actions keep working in the background. Camera and live frame work only while LYRA is on screen (Android limit) and resume when the user comes back.
- The battery exemption and overlay steps in the wizard are what make this reliable.

## Termux system (RUN_COMMAND and Termux:API)

LYRA runs commands inside Termux and uses Termux:API for extra phone features, through Android intents. This powers the Terminal screen, the coding assistant and the Termux device tools.

**What must exist on the phone**

- Termux and Termux:API installed from F-Droid or the GitHub releases, both from the same source. Do not use the outdated Play Store builds.
- Inside Termux: the `termux-api` package installed, `allow-external-apps=true` in `~/.termux/termux.properties`, and `termux-reload-settings` run. Termux has been opened at least once.
- LYRA declares `<uses-permission android:name="com.termux.permission.RUN_COMMAND" />` and a `<queries>` entry for the packages `com.termux` and `com.termux.api`. The user must grant the "Run commands in Termux environment" permission to LYRA in the app's permission settings.
- The wizard and the Terminal screen offer a "Copy setup command" button that copies this line for the user to paste into Termux:

```
mkdir -p ~/.termux && (grep -qxF 'allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties); pkg install -y termux-api; termux-reload-settings
```

**`TermuxBridge` (`core/termux/`)**

- Sends the `com.termux.RUN_COMMAND` intent to `com.termux/com.termux.app.RunCommandService` with the executable path (`/data/data/com.termux/files/usr/bin/bash`), arguments (`-lc` and the command), working directory, background flag and a result `PendingIntent`. Check the extra names and the result bundle (`stdout`, `stderr`, `exitCode`, `err`, `errmsg`) against the official Termux RUN_COMMAND documentation before coding.
- API: `suspend fun run(command, workdir, timeoutMs): TermuxResult`, plus `isTermuxInstalled()`, `isTermuxApiInstalled()`, `hasRunCommandPermission()`.
- Every command has a correlation ID, a default 30 second timeout and an output cap of about 20 KB.
- `selfTest()` runs `echo lyra-check` and checks the output. It reports the exact failure: Termux not installed, permission not granted, `allow-external-apps` not enabled (the Termux error text mentions it), Termux never opened, or timeout. The Terminal screen shows a guided fix card for each case.
- Long-running commands can open a visible Termux session. Normal commands run in the background.

**Termux:API tools (category `TERMUX`)**

Each one is a `LyraTool` that calls a `termux-*` command through the bridge. Read-only tools are `SAFE`. Tools that send, call, write or capture are `SENSITIVE` and go through `SafetyGate`.

- `SAFE`: `termux-battery-status`, `termux-location`, `termux-wifi-connectioninfo`, `termux-clipboard-get`, `termux-contact-list`, `termux-call-log`, `termux-volume`, `termux-torch`, `termux-vibrate`, `termux-notification`.
- `SENSITIVE`: `termux-sms-send`, `termux-telephony-call`, `termux-clipboard-set`, `termux-camera-photo`.
- These commands use permissions granted to the Termux:API app, not to LYRA. The Termux wizard page lists what to allow there.

**Coding assistant over Termux**

- Each project lives in `~/lyra-workspace/<project>/`. Gemini returns structured JSON steps (write file, run command, read output). LYRA executes them through the bridge, feeds the output back and repeats until done, with a maximum number of steps per task.
- All commands are `SENSITIVE` by default and the Approve/Cancel banner shows the exact command. A Settings → Advanced toggle, "Trust workspace commands", auto-approves a read-only and in-workspace allowlist (for example `ls`, `cat`, `git status`, running `python` or `node` inside the workspace).
- Always blocked: `su`, deleting or writing outside the workspace, `rm -rf` on broad paths, and piping a downloaded script into a shell.
- Every command and result goes to the action log. The Terminal screen shows live commands, output, exit codes and history.

## Shizuku integration (optional, recommended)

Shizuku lets LYRA run a small set of privileged commands without root, so the user does not have to tap through every permission screen and so Termux works right after install. Everything must still work without Shizuku, using the manual wizard steps.

- Add the Shizuku `api` and `provider` libraries (`dev.rikka.shizuku`, latest stable version; check the Shizuku API README), declare `ShizukuProvider` in the manifest exactly as the README shows, and add a `<queries>` entry for `moe.shizuku.privileged.api`.
- Declare `android.permission.WRITE_SECURE_SETTINGS` in the manifest (it can only be granted through Shizuku or adb).
- `ShizukuBridge.kt` (`core/shizuku/`): `isInstalled()`, `isRunning()` (binder ping), `hasPermission()`, `requestPermission()` with the result listener, and `runShell(command)` through a Shizuku `UserService` (AIDL) that runs in the shell process. Do not use the deprecated `Shizuku.newProcess`.
- Shizuku is not running after every reboot on a non-root phone. When the binder is missing, show a card that says so and opens the Shizuku app, with a one-line reminder to start it again using wireless debugging.

**"Give all permissions" helper** — one button that runs these grants through Shizuku and shows each as Done or Failed. Granted permissions stay after Shizuku stops.

1. `pm grant com.lyra.ai com.termux.permission.RUN_COMMAND`
2. `pm grant com.lyra.ai android.permission.WRITE_SECURE_SETTINGS`, then enable LYRA's accessibility service by writing `enabled_accessibility_services` and `accessibility_enabled` in secure settings.
3. `appops set com.lyra.ai SYSTEM_ALERT_WINDOW allow`
4. `appops set com.lyra.ai ACCESS_RESTRICTED_SETTINGS allow` (removes the Android 13 "restricted settings" block for a sideloaded app).
5. `dumpsys deviceidle whitelist +com.lyra.ai`
6. Try `cmd role add-role-holder --user 0 android.app.role.ASSISTANT com.lyra.ai`. If it fails, fall back to the system picker.

The package name in every command is always LYRA's own. Each failure falls back to the normal manual step.

**Termux and Shizuku together.** `allow-external-apps=true` lives in Termux's private files, which Shizuku cannot edit, so the user still pastes the "Copy setup command" line into Termux once. Shizuku only removes the permission step for LYRA. Optional tip: the Shizuku app can export `rish` for terminal apps, which lets LYRA also run privileged commands from inside Termux.

**Safety rules for Shizuku**

- Only fixed command templates run: the grants above, `input`, `screencap` and `am start`. Arguments are validated. The model never sends free-form shell by default.
- Free-form shell through Shizuku is off by default. When the user turns it on in Settings → Advanced, every command is `SENSITIVE`, shown in full in the Approve/Cancel banner, and logged.
- Always blocked: `pm uninstall`, `pm clear`, `rm`, `reboot`, `settings put global`, anything touching other apps' data.

## Features NOT to build

IoT or home-box screens, Markets, Marketing, Documents, Photos, Games, Social media tools, Connectors (GitHub, Notion, Telegram), Voice Guardian (voice lock), secret or romantic modes, PC ↔ Phone, Upgrade or licence screens, energy chip, free-mode banner, online skill store, Sub-agents, Optional integrations, the Padhai chip. The skill registry makes it easy to add any of these later.

## Android notes

- Android 13 sideloaded apps: Accessibility and notification access stay greyed out until "Allow restricted settings" is enabled in the app info page. The wizard explains this, and Shizuku can do it automatically.
- Background camera access is blocked on Android 11 and later unless a foreground service of type `camera` was started while LYRA was on screen.
- Manifest permissions as needed per phase: `INTERNET`, `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_CAMERA`, `POST_NOTIFICATIONS`, `SYSTEM_ALERT_WINDOW`, `SET_ALARM`, `READ_CONTACTS`, `CALL_PHONE`, `CAMERA`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `com.termux.permission.RUN_COMMAND`, `WRITE_SECURE_SETTINGS`. Add each one only in the phase that needs it.

---

# PHASE 1A — UI shell, onboarding and Gemini chat

Build only what is listed here. Do not start Phase 1B.

**Build**

1. Project skeleton with package `com.lyra.ai`, the four-layer folders, the dark and light themes and the shared components from the design system (neumorphic card, selectable row, toggle row, round icon button, gradient button, yellow badge, section header, top bar).
2. Navigation: splash → onboarding (first launch) → Home. Bottom navigation (Home, Scan, mic orb, Yaadein, Chat) and the hamburger side menu. Screens that are not built yet stay hidden or are not reachable.
3. Opening and onboarding pages 1 to 3 (Roshni ko chhuo, Gemini key, Permissions). Page 2 saves the key with `ApiKeyStore` and runs Test Connection before "Save karke aage badho" turns on. Page 3 requests only Microphone, Notifications and Contacts for now.
4. `GeminiClient` with `generateContent`, `models.list` and `testConnection()`. Streaming responses in Chat.
5. Home screen exactly as described: greeting, mic status line, orb in the centre slot, Gaane and Journal chips (visible but hidden until built), Mausam, Aaj and Mood cards (use the user's name from onboarding; weather can stay hidden until a weather source exists), message bar and bottom navigation.
6. Chat screen: text, attach an image, PDF or .md file, "LYRA is live", Clear, History.
7. Settings (trimmed): Personal, LYRA (persona, language), Voice engine (Mode cards, Brain card with Gemini only, usage meters), Backup (export and import of chats), Advanced (theme switch, reopen wizard), version text. Settings search in the side menu.
8. Yaadein screen: "Mere baare me" card and the saved-memories list with edit and delete, backed by `MemoryStore`.

**Test checklist (tell AI Studio what fails)**

- First launch shows the starry opening, the orb bursts when touched, and Skip works.
- A wrong key fails Test Connection with a clear message. A valid key unlocks "Save karke aage badho".
- Chat sends a real message to Gemini and streams the answer. Attaching an image works.
- Dark and light themes both look right and the switch works.
- Nothing on screen is a dead button.

---

# PHASE 1B — Tool engine, safety, Termux and Shizuku bridges

Build only what is listed here. Do not start Phase 2.

**Build**

1. `LyraTool`, `ToolRegistry` with category toggles, `ExecutionMode`, `RiskLevel`.
2. `TaskPlanner`, `TaskDispatcher`, `AgentOrchestrator` and `SafetyGate` with the Approve/Cancel banner and the red STOP button. Live multi-task checklist on Home.
3. Starter tools: `GetDeviceStatusTool` (BG, SAFE), `SetAlarmTool` (BG, SAFE), `SearchContactsTool` (BG, SAFE), `OpenAppTool` (UI, SAFE), `DraftSmsTool` (UI, SENSITIVE, never sends without approval), memory tools `remember_fact`, `forget_fact`, `list_memories` (BG, SAFE). Add the matching permissions and the `<queries>` entry for launcher apps.
4. Action log screen reachable from Settings → Advanced.
5. Wizard page 3 now also requests Camera and Phone calls only if a tool uses them. "Sab allow karo" works.
6. OpenAI-compatible provider behind `LlmProvider` (OpenRouter, DeepSeek, Groq, OpenAI, Custom endpoint) with the provider dropdown, model field, "Provider ki list se chuno", key storage per provider, Save and Test. Gemini stays the default and is required for voice later.
7. `TermuxBridge` with `selfTest()`, the manifest permission and queries, the Terminal screen (empty state, guided fix cards, "Copy setup command", "Open Termux") and the Termux wizard page 6.
8. `ShizukuBridge`, the "Give all permissions" helper, the Shizuku wizard page 4 and the Special access page 5 (only rows that exist so far: battery exemption and the default assistant picker).

**Test checklist**

- "Alarm lagao subah 6 baje aur Ravi ka number dhundo" runs two tasks in parallel and shows the live checklist.
- A draft SMS pauses on Approve/Cancel. STOP kills running tasks.
- The Terminal screen's self-test passes after the setup command is pasted in Termux, and shows the right fix card when it is not set up.
- With Shizuku running, "Shizuku se sab permissions do" shows Done or Failed per item.
- The switch to an OpenAI-compatible provider answers a chat message.

---

# PHASE 2 — Voice, wake word, rainbow glow, background talking

Build only what is listed here. Do not start Phase 3.

**Build**

1. `AudioStreamManager`: 16 kHz PCM mic with `VOICE_COMMUNICATION` and hardware `AcousticEchoCanceler`, 24 kHz playback with `USAGE_VOICE_COMMUNICATION`, loudspeaker routing with `MODE_IN_COMMUNICATION` (restore `MODE_NORMAL` on stop), a 300 ms post-speech barge-in gate, `flushPlayback()`, `setMuted()`.
2. `GeminiLiveClient`: OkHttp WebSocket to the v1beta `BidiGenerateContent` endpoint with audio responses, barge-in on `interrupted`, a 2 minute idle auto-sleep, and exactly four bridge tools: `dispatch_tasks(goal)`, `get_task_status()`, `stop_all_tasks()`, `go_to_sleep()`. Choose the Live model from `models.list`; do not hardcode an ID.
3. `LyraLiveService`: foreground microphone service with the notification (Listening, Speaking, Sleeping; Mute, Wake, Stop). On `go_to_sleep()` or idle timeout, close the WebSocket fully (zero API cost) and hand the mic to the wake word engine. On wake, reconnect and replay the buffered pre-roll audio.
4. Calling screen with the large orb, mic, mute and end-call controls, and the language setting (Hindi, English, Hinglish) applied to text and voice.
5. Voice engine screen: Ears card (pause after I speak: Auto, Fast, Sabar wala, Off) and Voice card (voice picker, test line, presets). The Normal-mode presets (Swift, Soul, Mind) now change the model and voice style.
6. Rainbow glow overlay and background talking exactly as described in Part 0, including the "Display over other apps" row on the Special access page.
7. Wake word: `WakeWordEngine` interface (`isReady`, `startListening()`, `stopListening()`, `feed(pcm)`, `setSensitivity()`, `onWakeWordDetected(phrase, confidence)`), `WakeWordFactory`, `AudioRingBuffer` (2 s circular buffer), `EnergyGate`, and `SherpaWakeWordEngine`.
   - It uses sherpa-onnx with the English GigaSpeech keyword-spotting zipformer (3.3M, INT8). Phrases come from a keywords file: `HEY LYRA`, `HELLO LYRA`, `WAKE UP LYRA`, plus spelling variants (LIRA, LEERA), generated with `sherpa-onnx-cli text2token` with a boost score and threshold per phrase.
   - Model files go in `assets/kws/` (encoder, decoder, joiner, `tokens.txt`, `bpe.model`) plus the ARM64 library. I will add them myself. If they are missing, `isReady` is false, Settings says so, and the manual mic button keeps working.
   - The sensitivity slider (0.15 to 0.60) maps to the threshold, calibrated per engine.
   - If AI Studio cannot include sherpa-onnx, build everything else with a stub engine that reports `isReady = false`, and tell me so.

**Test checklist**

- Tapping the mic orb starts a live voice conversation. Interrupting LYRA mid-sentence stops her.
- Leaving LYRA open in another app, the conversation continues and the rainbow glow shows around the whole screen.
- 2 minutes of silence puts LYRA to sleep and the notification shows Sleeping.
- Wake word works if the model files are present; otherwise Settings says it is not installed.

---

# PHASE 3 — Camera, live frame, memory, daily life features, Touch Guard

Build only what is listed here. Do not start Phase 4.

**Build**

1. **Scan (camera):** CameraX photo to Gemini for objects, text and translation. Camera permission step in the wizard.
2. **Live frame:** a camera on/off button on the Calling screen with front/back flip. CameraX `ImageAnalysis` takes about 1 frame per second, downscales to roughly 768 px on the long side, encodes JPEG and sends the frames over the same Live WebSocket as the audio. Show a small preview and a clear "camera on" badge. The camera runs only while LYRA is on screen and stops when the Live session sleeps. Frames are never saved to disk.
3. **Yaadein finished:** "Sikhe hue tasks" (saved routines with a "Chalao" button), the toggle "Baat ke baad khud yaad rakhe", encrypted storage, included in Backup.
4. **Notifications screen** listing LYRA's own reminders and task results.
5. **Gaane:** `PlayMusicTool` (UI, SAFE) opens the user's preferred music app with a search for the requested song or artist (media play-from-search intent, falling back to a YouTube search). Pause, resume, next and previous use media key events. The preferred music app is set in Settings → Personal.
6. **Journal:** the Journal chip opens a Journal screen with a dated list of entries and a button to add one by voice or text. Tools `journal_add(text)` and `journal_read(date)` (BG, SAFE). Entries are encrypted and included in Backup. An optional daily reminder time is off by default.
7. **Browser:** an in-app browser screen (WebView with address bar) reachable from the side menu. Tools `open_url` (UI, SAFE), `search_web` (SAFE, Gemini with Google Search grounding), `read_page` (SAFE, extracts the visible text of the current page). No automatic logins or form filling.
8. **Email:** `DraftEmailTool` (UI, SENSITIVE) opens the user's mail app through an `ACTION_SENDTO` `mailto:` intent with recipient, subject and body filled in. The user taps Send. The Approve/Cancel banner shows the full draft first.
9. **Termux:API tools** (category `TERMUX`) as listed in Part 0, with the SAFE and SENSITIVE split.
10. **Touch Guard** (Settings → PRIVACY → Touch Guard):
    - Title "Touch Guard", subtitle "Tum paas na ho tab phone pe nazar rakhta hai". Toggle "Touch Guard chalu karo" (off by default). Hint: after the first time, the user can say "touch guard on karo" and "touch guard band karo".
    - Triggers: `ACTION_SCREEN_ON`, accelerometer motion above a threshold, `ACTION_POWER_DISCONNECTED`.
    - When a trigger fires, start a 10 second grace period. If the owner unlocks the phone in that time (`ACTION_USER_PRESENT`) or says the disarm phrase, cancel it. Otherwise take a front-camera photo, speak the warning out loud and play the siren on the alarm stream at high volume until the owner unlocks or disarms.
    - Arming starts a foreground service of type `camera` from the Touch Guard screen, with a persistent "Touch Guard armed" notification. Declare `FOREGROUND_SERVICE_CAMERA` and request the camera permission.
    - Photos stay in app-private storage and show in a log inside the Touch Guard screen with time and trigger type. Nothing is uploaded or sent anywhere.

**Test checklist**

- Scan identifies an object and reads text. Live frame answers "ye kya hai?" while the camera is on.
- "Gaane chalao" opens the music app; pause and next work. A journal entry saved by voice shows in the list and in Backup.
- Browser search and page reading work. The email draft opens in the mail app after approval.
- Armed Touch Guard: picking up the phone starts the grace period; unlocking cancels it; ignoring it takes a photo and sounds the siren.

---

# PHASE 4 — Screen reading, touch control, realistic typing, agentic mode

Build only what is listed here. Do not start Phase 5.

**Build**

1. **Accessibility service** (`AccessibilityService` with a proper config): read the on-screen node tree first; use a screenshot for Gemini vision only when text is not enough. Respect secure screens (`FLAG_SECURE`) and password fields. Never try to bypass them.
2. **Touch control:** tap, swipe, scroll and type through the same service. A `ScreenController` interface with two backends: `AccessibilityScreenController` and `ShizukuScreenController` (`input tap`, `input swipe`, `input text`, `input keyevent`, `screencap -p`). Settings → Advanced lets the user choose the backend; Shizuku is the fallback when the accessibility service is off. All actions are `SENSITIVE`, gated, logged and stoppable with STOP.
3. Guided setup for enabling the service, including the Android 13 "Allow restricted settings" help screen. The Special access page now has the Accessibility row.
4. **Realistic typing** (Settings → ASSISTANT → Typing): toggle "Editors me insaan jaisi typing", speed selector Dheere / Normal / Tez, toggle "Coding ke waqt bhi realistic typing", and a comma-separated list of package names where it applies (defaults: Keep, Google Docs, a notes app, Termux, Markor, Acode). Outside the list, text is entered instantly. The service appends characters one by one with `ACTION_SET_TEXT`, with small random delays (about 40 to 120 ms at Normal) and short pauses at spaces and line ends. STOP or any touch from the user cancels it immediately. Typing is `SENSITIVE` the first time per app.
5. **Advanced Agentic mode:** multi-app tasks through the accessibility layer, for example reading stats across two social apps in one request. A floating overlay shows the elapsed time, the current step and a per-step timeout of 15 to 20 seconds, then a summary at the end. Every step goes through `SafetyGate`.

**Test checklist**

- "Screen par kya hai?" reads the current screen correctly. A password field is not read.
- "YouTube kholo aur search me lofi likho" completes with approval, and STOP interrupts it.
- Realistic typing types into Notes at the chosen speed and stops on touch.
- With the accessibility service off, the Shizuku backend still taps and takes screenshots.

---

# PHASE 5 — Coding assistant over Termux

Build only what is listed here.

**Build**

1. The coding flow described in Part 0: each project in `~/lyra-workspace/<project>/`, Gemini returns structured JSON steps (write file, run command, read output), LYRA executes them through `TermuxBridge`, feeds the output back and repeats with a maximum number of steps per task.
2. The **Website / Coding** screen: a project list, the current plan, the steps as they run, the live output and a Stop button.
3. The **Terminal** screen with live commands, output, exit codes, history and the fullscreen toggle.
4. The Approve/Cancel banner shows the exact command. The Settings → Advanced toggle "Trust workspace commands" auto-approves the read-only and in-workspace allowlist. The blocked-command list from Part 0 is enforced in code.
5. Error recovery: when a command fails, Gemini reads the error, fixes the code and retries up to the step limit, then reports clearly if it could not finish.

**Test checklist**

- "Mere liye ek calculator app bana do" creates a project folder, writes the files, runs them and shows the output live.
- A blocked command (`rm -rf` outside the workspace) is refused.
- Every command appears in the action log.

---

# After each phase

Reply to AI Studio with: what worked, what failed (exact error text or a screenshot), and what looks wrong. Ask it to fix only those issues. Paste the next phase only when the current one passes the checklist.
