# Install and set up

## 1. Get the APK

For a release, see "Download and updates with ObtainX" in the [README](../README.md#install).

For a test build, open GitHub > Actions > the latest **CI** run and download `jarvis-debug-apk`. Unzip it; it holds one APK, built for `arm64-v8a`.

## 2. First start on the phone

1. Open Jarvis, allow microphone, notifications and phone control (Accessibility).
2. **Downloads**: the wake word, speech recognition and Kokoro voice models (about 175 MB, use Wi-Fi).
3. **A model**: add at least one cloud model with its API key and tap *Test connection*. Add more as fallbacks; they are tried in the saved order, primary first.
4. **Calls**: Settings > Assistant > *Allow contacts and calling* (contacts, calling, and phone state so Jarvis can confirm that a call started).
5. Battery: set Jarvis to *Unrestricted*; on Realme also allow auto-launch / background activity and lock the app in recents.

## 3. Try it

"Hey Jarvis" · "open YouTube and play Despacito" · "call Rahul" · "put that in the background and open WhatsApp" ·
"stop that, open Chrome" · "what are you doing" · "when I say you too, I mean youtube" · "remember that I prefer short answers".

## 4. Logs if something misbehaves

Tags: `JarvisLatency` (stage timings incl. first speech), `JarvisTiming` (model requests, stream first-token time),
`FastAction`, `VoiceInput`, `PhoneAgent`. They contain stage names and timings, not what you said.
