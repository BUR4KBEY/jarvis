# Architecture

New code lives in four packages; the rest of the app keeps its structure.

| Package | What it does |
|---|---|
| `router/` | `Lexicon`, `FastCommandRouter`, `AppMatcher`, `MemoryIntentParser` (pure Kotlin, unit-tested) and `FastActionExecutor` (Android APIs) |
| `ai/` | `ModelGate` (which models a request may use, in which order), `CircuitBreaker` (pure), `Endpoints` (HTTPS-only checks) |
| `memory/` | `MemoryStore` (SQLite), `MemoryPrompt` (pure), `MemoryActivity` |
| `agent/` | `SensitiveActions` (confirmation gate); `PhoneAgent` takes a `ModelGate` |

## 1. Voice pipeline
```mermaid
flowchart LR
  MIC[AudioRecord 16 kHz] --> KWS[Sherpa keyword spotter: Hey Jarvis]
  KWS -->|wake| TR[LatencyTrace begins]
  TR --> ASR[Sherpa Kroko streaming ASR, or Google SpeechRecognizer when the offline model is missing]
  ASR --> EARLY[early accept: short complete command after 0.6-0.8 s of quiet]
  EARLY --> ROUTE
  ROUTE{runTask} -->|teach / remember / forget| MEM[MemoryStore]
  ROUTE -->|simple command| FAST[FastActionExecutor + verification]
  ROUTE -->|anything else| AI[ModelGate: chat or PhoneAgent]
  MEM --> TTS
  FAST --> TTS
  AI --> TTS[Kokoro / cloud voice / system voice]
  TTS --> BACK[afterReply: follow-up or wake word]
```

## 2. Model routing
```mermaid
flowchart TD
  T[Request that needs a model] --> O[Saved order: primary first, then the fallbacks]
  O --> B[Models that just failed moved to the end for a while]
  B --> R[Try each in turn; on an error move to the next. Report success/failure to the breaker]
```
A model that fails is skipped for 30 s, doubling after each further failure up to 5 min; one success clears it. With fallback turned off only the primary is used.

## 3. Phone-control execution
```mermaid
sequenceDiagram
  participant U as User
  participant S as JarvisService
  participant F as FastActionExecutor
  participant P as PhoneAgent
  participant A as AccessibilityService
  U->>S: "open YouTube"
  S->>F: parsed FastCommand (no model)
  F->>A: openPackage, waitForForeground(3 s)
  F-->>S: "Opened YouTube." or "couldn't confirm"
  U->>S: "text Mum I'm on my way"
  S->>P: not a fast command -> agent (saved model order)
  P->>A: type_text, then tap Send
  A-->>P: label "Send" -> BLOCKED until the user says yes
  P->>U: ask_user "Send it to Mum?"
  U-->>P: "yes"
  P->>A: tap Send (gate resets for the next send)
```

## 4. Microphone state machine
```mermaid
stateDiagram-v2
  [*] --> Idle
  Idle --> ListeningCommand: wake word / Talk button
  ListeningCommand --> Working: command heard
  ListeningCommand --> Idle: silence
  Working --> Speaking: result ready
  Speaking --> ListeningCommand: follow-up window
  Speaking --> Idle: done
  state Idle {
    [*] --> MicOpen
    MicOpen --> Reopen: read error / dead object / 5 s of exact zeros
    Reopen --> MicOpen: pause 0.5 s, 1 s ... max 5 s
    Reopen --> MicOpenNoSilenceCheck: blocked 3 times in a row
  }
```

## 5. Memory and learning
```mermaid
flowchart LR
  SAY[User sentence] --> P{MemoryIntentParser: explicit pattern?}
  P -->|no| X[nothing stored]
  P -->|yes| V{valid and unambiguous?}
  V -->|no, e.g. app not found or two matches| Q[spoken reply, nothing saved]
  V -->|yes| DB[(SQLite: alias, fact, FTS4)]
  FAIL[open X failed] --> RETRY[user repeats with the right name within 20 s] --> SIM{names sound alike?}
  SIM -->|yes| DB
  DB --> CTX[promptContext]
  CTX -->|style notes| ALL[any model]
  CTX -->|other notes| CLOUD[cloud models only if you allow it]
```

## Design decisions

**Why not openWakeWord or another ASR:** no measurement here shows a benefit.

---

# Second round: what was added

| Package | What it does |
|---|---|
| `contacts/` | `ContactMatcher` (pure), `ContactResolver`, `PermissionActivity` |
| `tasks/` | `TaskBoard`, `Interrupt`, `TaskControl` (pure); the service owns the threads |
| `apps/` | `AppAction` framework and `YouTubeAction` |
| `persona/` | `Persona`, `DailyGreeting` |
| `voice/` | `SentenceChunker`, `ReplyStreamer`; adaptive microphone mode in `VoiceInput` |
| `agent/` | `SseParser`; streaming in `OpenAiCompatibleSession`; `SensitiveActions` |

## Tasks and interruption
```mermaid
flowchart TD
  CMD[New command heard] --> CTRL{Task-control phrase?}
  CTRL -->|cancel / stop that| CAN[cancel foreground, say honestly what could not be undone] --> THEN{followed by a command?}
  THEN -->|yes| NEWT
  CTRL -->|put that in the background| BG{foreground is a chat answer?}
  BG -->|yes| BGOK[answer continues; announced when done]
  BG -->|no, uses the screen| BGNO[say so; a new command replaces it]
  CTRL -->|what are you doing| ST[describe running tasks]
  CTRL -->|no| DUP{same words running or started <1.2 s ago?}
  DUP -->|yes| IGN[ignore: heard twice]
  DUP -->|no| NEWT[classify: INSTANT / CHAT / PHONE]
  NEWT -->|INSTANT| ALONG[run alongside, no cancel]
  NEWT -->|CHAT or PHONE| REPL[replace foreground task] --> UI{PHONE?}
  UI -->|yes| LOCK[wait up to 5 s for the screen lock] --> RUN
  UI -->|no| RUN[run on its own thread]
```
A wake word while a task runs only opens the microphone: the task is replaced when a *command* is heard, not by a stray detection. A reply that arrives while the user is speaking is held, then spoken or dropped if a new command follows.

## Streamed speech
`OpenAiCompatibleSession` streams plain chat (`stream: true`); `SseParser` reads each line; `SentenceChunker` forms whole sentences (at least 24 characters, cut at `. ! ?`, not at decimals or "Dr."); `ReplyStreamer` speaks them one after another through the normal `say()`; the text of each sentence is shown as it is spoken. While one sentence is spoken, the streamer hands the next to `Speaker.prepare()`, and Kokoro makes it meanwhile, so it starts without a silence. Replies that use tools (phone control) are not streamed.

## Wake word: what the code audit found
- The keyword tokens in `VoiceInput` (`▁HE Y ▁JA R VI S`) were checked against the model's real `bpe.model`: they are the correct tokenization. No change needed there.
- The microphone was always opened with the *voice call* source and echo cancellation (the setting "interrupt by talking" is on by default). That path applies call-quality noise suppression and gain control to the signal, which commonly weakens quiet or distant speech. It is now used only while Jarvis speaks; idle listening uses the plain recognition source. This is a root-cause hypothesis from the code, **not measured** on your phone.
- The plain recognition source has no gain control, so a normal voice arrives far quieter than a shout, and the app's own gain was too slow and too small to lift a short "Hey Jarvis". `MicGain` now rests at the highest gain the room's noise allows (up to 32 times) and drops at once for loud sound. Measured with the real wake word model on synthetic speech (`RealEngineTestTuning`): 17/18 instead of 11/18 phrases heard at 1/40 volume in a quiet room, no false alarms. **Not measured** on a phone.
- Recovery from read errors, blocked microphone and thread overlap was added in the first round.
