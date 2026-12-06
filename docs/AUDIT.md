# Audit findings

Evidence: source ZIPs (31 Kotlin files, line counts equal to commit `9ed600d`), CI workflows, timings from the phone, `07/08` evidence. "Confirmed" = visible in source or logs. "Hypothesis" = plausible, not measured.

| # | Finding | Status | Fixed by |
|---|---|---|---|
| 1 | "Open YouTube" went through the full model tool loop; no deterministic layer | Confirmed (source) | `router/` fast path |
| 2 | Date/time was inside the system prompt, changing the cached prefix every minute | Confirmed (source) | moved into the user message |
| 3 | A new OkHttp client per session; 240 s read timeout for every provider | Confirmed (source) | shared client, per-kind timeouts |
| 4 | Microphone loop: read errors only slept; an exception ended the thread; no recovery | Confirmed (source) | watchdog + restart |
| 5 | `stop()` then `start()` could leave an old microphone thread running beside a new one if the 1.5 s join timed out | Hypothesis | generation counter |
| 6 | KWS, ASR and TTS models are English-only; Google recognizer had no language set | Confirmed (model names, source) | speech recognition is English only |
| 7 | Memory was one free-text note; no corrections or aliases | Confirmed (source) | `memory/` |
| 8 | Confirmation before sending/calling existed only as prompt text | Confirmed (source) | `SensitiveActions` gate |
| 9 | CI ran tests and lint before building the APK, so one failing check hid the APK | Confirmed (workflow) | CI order |
| 10 | `RealEngineTest` and the Robolectric tests need the native libraries/Gradle and could not be run here | Limitation | see VERIFICATION.md |

## File ledger (07-git-evidence vs. uploaded ZIPs)

All 31 Kotlin files listed in `07-git-evidence.txt` exist in the ZIPs with identical line counts. Not in the ZIPs and not needed to build: `.gitignore`, `LICENSE`, `CONTRIBUTING.md`, `test-native/` (only for `-Preal` runs), launcher icons (the app uses adaptive vector icons), `app/libs/*.aar` (downloaded by Gradle at build time). Evidence of repository state: clean working tree, HEAD `9ed600d`.

## Second round findings

| # | Finding | Status | Fixed by |
|---|---|---|---|
| 11 | Microphone always used the voice-call source with echo cancellation | Confirmed (source) | adaptive mode; effect on detection is a hypothesis |
| 12 | Wake word keyword tokens | **Verified correct** against the model's BPE | none needed |
| 13 | A wake word while a task ran cancelled it at once; the single worker thread made new commands wait | Confirmed (source) | task board, thread pool, hold/resume |
| 14 | "On it." spoken before every model request | Confirmed (source) | delayed, varied acknowledgement |
| 15 | The whole answer was awaited before any speech | Confirmed (source) | streaming + sentence chunking |
| 16 | Contact calling did not exist as a fast path; the model could claim a call without placing one | Confirmed (source) | `contacts/` + verified call result |
| 17 | App launch used the default launch intent only; "not installed" and sound-alike names were not handled | Confirmed (source) | launcher activity, `notInstalled`, confirmation |
