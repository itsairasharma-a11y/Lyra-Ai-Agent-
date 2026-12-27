# LYRA AI — Deep Audit and Fix Prompt (paste into AI Studio as-is)

---

DEEP AUDIT AND FIX of everything built so far (Phases 1A to 2).

Do NOT add new features. Do NOT start Phase 3. Do NOT remove features that work.

Goal: every feature that remains is real and working, with no duplicates, no dummy or fake behaviour, and no security loopholes.

## Rules

- Read the actual code. Never answer from memory or assumption. For every claim, give the file name and function.
- Be honest. You cannot run the app on my phone. Mark each item as `VERIFIED BY CODE`, `FIXED`, `HIDDEN` or `NEEDS PHONE TEST`. Never say "works" for something only a phone can confirm.
- Fix problems in the code, not only in the report. If an unfinished feature cannot be finished properly now, hide it behind a feature flag and list it.
- Work through the sections in order. If you run out of room, finish the section you are in and tell me exactly which sections are left.

## Section 1 — Inventory and duplicates

1. List every screen, setting, tool, service, permission and manifest entry that exists today.
2. Find anything that appears twice: two screens for one job, two toggles for one setting, two permission flows, the same tool registered twice, duplicated strings, classes or helper functions, the same setting stored in two places.
3. Keep one source of truth (one `SettingsRepository`, one `PermissionManager`, one registration per tool, one shared Termux and Shizuku state) and delete the duplicates. Update every screen to read from it.

## Section 2 — Termux: permission and working check

Check each item in the code and fix what is wrong.

1. **Manifest:** `<uses-permission android:name="com.termux.permission.RUN_COMMAND" />` is present. `<queries>` contains the packages `com.termux` and `com.termux.api`.
2. **Runtime permission:** RUN_COMMAND is requested and checked at runtime with the normal permission API. If the system does not show a dialog, show a card that opens LYRA's app settings page. The granted state is live and shared by the wizard Termux page, the Terminal screen and Settings.
3. **The intent:** action `com.termux.RUN_COMMAND`, component `com.termux/com.termux.app.RunCommandService`, and extras exactly as in the official Termux RUN_COMMAND documentation (executable path, arguments, working directory, background flag, session action, result PendingIntent). Verify every extra name against the documentation and fix any typo. The command is passed as one argument after `-lc`. Never build it by joining untrusted text without quoting.
4. **Result handling:** the PendingIntent is explicit, targets LYRA's own non-exported receiver, uses `FLAG_MUTABLE` (Termux must add the result), and has a unique request code and correlation ID per command. Parse the result bundle (`stdout`, `stderr`, `exitCode`, `err`, `errmsg`). The 30 second timeout really cancels the waiting coroutine. Output is capped at about 20 KB. No receiver is leaked. It works while the app is in the background.
5. **Error mapping:** each case below has its own guided fix card with the right button (Install, Open settings, Copy setup command, Open Termux). No generic "failed".
   - Termux not installed
   - Termux:API not installed
   - Permission denied (`SecurityException`)
   - `allow-external-apps` not enabled (the Termux error text mentions it)
   - Termux never opened
   - Timeout
   - Non-zero exit code
6. **`selfTest()`:** runs `echo lyra-check` and requires stdout `lyra-check` with exit code 0. It also runs `termux-battery-status` with an 8 second timeout to prove Termux:API works. The four checks (Termux installed, Termux:API installed, RUN_COMMAND granted, `allow-external-apps` working) show their real live state on the Terminal screen and in the wizard. Nothing is hardcoded green.
7. **"Copy setup command":** the exact line below, copied to the clipboard with a confirmation. Running it twice must not duplicate the line in `termux.properties`.

```
mkdir -p ~/.termux && (grep -qxF 'allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties); pkg install -y termux-api; termux-reload-settings
```

8. **Command safety, enforced in code (not only in the prompt):**
   - Blocked: `su`, `rm -rf` on broad paths, deleting or writing outside `~/lyra-workspace`, piping a downloaded script into a shell.
   - Workspace paths are canonicalized so `..` and symlinks cannot escape.
   - Every command goes through `SafetyGate` unless it is on the in-workspace allowlist and "Trust workspace commands" is on.
   - Every command and result is in the action log.
   - Text found on the screen, on a web page or in a file can never start a Termux command without my approval.
9. Give me a short table of the four Termux checks and exactly how each one is determined.

## Section 3 — Shizuku

1. The provider and `<queries>` entry are declared as in the Shizuku README.
2. Permission request and result listener work. Binder death and reconnect are handled. The `UserService` is bound and unbound correctly. No crash when Shizuku is not installed or not running.
3. Only fixed command templates run, and every grant targets LYRA's own package `com.lyra.ai`. Free-form shell is off by default, and the blocked list (`pm uninstall`, `pm clear`, `rm`, `reboot`, `settings put global`) is enforced in code.
4. The "Give all permissions" helper shows each result honestly (Done or Failed) from the real command output, and falls back to the manual step when a grant fails.

## Section 4 — Feature-by-feature audit

For every feature built so far, trace the real path from the button to the real result (UI → ViewModel → dispatcher or service → real API or Android call), and report what you found. Cover at least:

- Onboarding and Gemini key flow, `ApiKeyStore`, Test Connection
- Chat with Gemini (streaming, attachments), Home, Yaadein and `MemoryStore`
- Settings, themes, Backup, action log, Voice engine screen
- Live voice session, `LyraLiveService`, notification actions, language setting
- Rainbow glow overlay and its in-app fallback, Special access rows
- Tool engine: planner, dispatcher, orchestrator, `SafetyGate`, STOP button
- Starter tools: device status, alarm, contacts, open app, draft SMS, memory tools
- OpenAI-compatible providers

Fix every broken path. A button with no real code path is a bug.

## Section 5 — Fake, dummy and unfinished code

Search the whole project for: `TODO`, `FIXME`, stub, mock, dummy, sample, fake, placeholder, "coming soon", hardcoded demo data, `delay()` used to fake loading or a reply, buttons that only show a Toast, status indicators that are always green, and fixed replies.

For each hit, do one of three things: implement it properly, remove it, or hide it behind a feature flag. The wake word engine must honestly report `isReady = false` when the model files are missing, and Settings must say so.

## Section 6 — Security and loopholes

1. **API keys:** stored only encrypted with AndroidKeyStore. Never in logs, crash output, backups, URLs, screenshots or the action log. Sent only in the `x-goog-api-key` header (other providers: the `Authorization` header). Redact in any logging.
2. **Manifest:** `android:allowBackup="false"` or secrets excluded. `exported="false"` on every component that is not needed from outside. No exported receiver or service without a permission. Cleartext traffic off. Nothing debuggable in release.
3. **Prompt injection:** text from the screen, web pages, files, notifications, contacts or messages is untrusted data. It must never start a tool or give an approval. State this in the system prompt and enforce it in code.
4. **`SafetyGate` bypass:** the Live bridge tools (`dispatch_tasks`, `get_task_status`, `stop_all_tasks`, `go_to_sleep`) must use the same `ToolRegistry` and `SafetyGate`. There is no direct tool path. A `SENSITIVE` approval can only come from a real tap on the Approve button, never from the model. STOP works at any time, including mid-task and mid-voice.
5. **Overlay:** the rainbow window is click-through and cannot intercept touches or hide or imitate other UI.
6. **Storage:** memories, journal and backups are encrypted. Backup export files are protected. No world-readable files.
7. **Intents and PendingIntents:** inputs (phone numbers, URIs) are validated before launching. PendingIntents are explicit with the correct mutability flags. No implicit intent carries secrets.
8. **Network:** TLS only, sensible timeouts, retry with backoff, no infinite loops, and clear messages for 401, 403 and 429.
9. **Cost and battery:** the Live session is fully closed on sleep, and nothing keeps running in a loop while idle.
10. **Injection into commands:** every dynamic part of a Termux or Shizuku command is validated or quoted.

## Section 7 — Bugs and stability

1. **Lifecycle:** coroutines are scoped correctly. `AudioRecord`, `AudioTrack`, WebSocket, overlay window and receivers are released on every path, including `onDestroy`, task removal and errors. No leaks.
2. **Service:** starts as a foreground service in time with the correct types, handles a permission revoked mid-session, restarts sensibly and handles audio focus (incoming call, another app using the mic, headset plug and unplug).
3. **Threading:** no network or disk work on the main thread. State lives in `StateFlow`. State survives rotation and process death where it matters.
4. **UI:** null and empty states, small screens, dark and light themes, back stack, no duplicate screens on double tap.
5. **Android 13:** notification permission, overlay permission, and the restricted-settings behaviour.
6. **Edge cases:** no internet, invalid key, quota exceeded, empty responses, very long responses.

## Section 8 — Verify and report

1. Run the build and fix every real error and warning. Run the lint and tests that exist. Add small unit tests for the command blocklist, path canonicalization, Termux result parsing and the `SafetyGate` rules.
2. Give me a final report with:
   1. A table: Feature | Status (`VERIFIED BY CODE` / `FIXED` / `HIDDEN` / `NEEDS PHONE TEST`) | file | note.
   2. The duplicates you removed.
   3. The fake or unfinished items you removed or hid.
   4. The security fixes you made.
   5. Anything that only a real phone can confirm.
   6. A numbered phone test checklist for me in simple Hinglish, starting with the four Termux checks.

Do not start Phase 3 until I confirm the checklist passes.
