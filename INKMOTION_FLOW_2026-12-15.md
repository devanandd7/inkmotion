# InkMotion — Complete Architecture & Flow Guide

**Date:** 2026-12-15  
**Project:** `InkMotion` (`com.primadex.drawingandstory`)  
**Tech Stack:** Kotlin, Jetpack Compose, `sherpa-onnx` (Piper TTS), `jlatexmath-android`, Retrofit/OkHttp, MediaCodec/MediaMuxer

---

## High-Level End-to-End Flow

```mermaid
flowchart TD
    A["User Input (Topic / Script / .txt File / Voice)"] --> B["StoryboardViewModel"]
    B -->|While AI generates| G["WhiteboardMiniGame (Ink Dash)"]
    B -->|deepseek-flash| DS["DeepSeek API (api.deepseek.com)"]
    B -->|spark-4b / gemma-12b / mimo-9b| LH["LLM Hub API (modal.run)"]
    DS --> P["JSON Parser + Truncated Salvage + 30s-180s Duration Clamping"]
    LH --> P
    P --> S["Structured Story (Scenes + Layout + Visual Items)"]
    S -->|Auto-closes Mini-Game| VC["ChatVideoCard (Auto-Play Muted)"]

    VC --> R["WhiteboardSceneBuilder (Vector Compilation)"]
    R --> I1["IconifyRepository (8,167 Offline + API)"]
    R --> I2["DomainAssetsRepository (Maps, Portraits, Bioicons)"]
    R --> I3["ChemAndMathRenderers (Molecules, LaTeX, Timelines)"]
    R --> I4["StrokeFont / Unicode Text"]

    VC --> TTS["TtsManager (Chunked Piper TTS + AudioCache)"]
    TTS -->|Unmuted / Synced| AT["AudioTrack + PlaybackParams + Completion Gate"]
    VC -->|Download / Share| EXP["ExportViewModel -> VideoExporter (H.264 + AAC MP4)"]
```

---

## 1. User Input, Stateful Settings & Local History
- **Files:** `MainActivity.kt`, `story/InkMotionStore.kt`, `story/StoryboardViewModel.kt`
- **UI Composer:** Gemini-inspired bottom pill bar (`+`, text/script input, AI model selector `▾`, Mic speech-to-text / Send `↑`).
- **File Upload (`+` → Files):** Uses `ActivityResultContracts.OpenDocument` (`text/*`, `application/json`) to read up to 12,000 characters from `.txt`, `.md`, `.csv`, `.json` scripts and attach them to the prompt.
- **Local Persistence (`InkMotionStore`):**
  - **`SharedPreferences` (`inkmotion_studio_prefs`):** Persists `selectedModelId`, `selectedVoice`, `selectedDuration` (`30s`–`3m`), `speedMultiplier` (`1x`, `1.5x`, `2x`), and `autoPlayMuted` (`true` by default).
  - **Session History (`filesDir/inkmotion_sessions_v1.json`):** Stores up to 25 recent chat sessions and their generated `Story` objects locally, accessible from the left navigation drawer (`≡`).

---

## 2. AI Storyboard Generation & JSON Parsing
- **Files:** `story/AiService.kt`, `story/StoryboardViewModel.kt`, `app/build.gradle.kts`, `.env`
- **API Routing:**
  - **DeepSeek Flash (`deepseek-flash`):** Calls `https://api.deepseek.com/v1/chat/completions`. The `DEEPSEEK_API_KEY` is read from `.env` (git-ignored) during Gradle build into `BuildConfig.DEEPSEEK_API_KEY`. Uses `reasoning_effort = "low"` and `max_tokens = 10000` so reasoning tokens never truncate the JSON payload.
  - **LLM Hub (`spark-4b`, `gemma-12b`, `mimo-9b`):** Calls `https://devanandutkarsh7--llm-hub-hub-web.us-east.modal.run/v1/chat/completions`.
- **Prompt Structure:** Instructs the AI to return strict JSON following a logical teaching arc (*Hook → Core Idea → Mechanism/Timeline → Key Facts/Equations → Summary*) using airy layouts (`3-col-flow`, `2x2-grid`, `2-panel`, `wide-visual`) and specialized visual tags (`portrait`, `map`, `bioicon`, `molecule`, `formula`, `timeline`, `icon`).
- **Narration Language:** Generates English or Hindi (Devanagari) narration matching the selected Piper voice, while keeping whiteboard headings/captions concise in uppercase English for crisp vector plotting.
- **Resilient Parsing & Duration Bounds:**
  - Strips markdown code fences if any, repairs/combines `visual` + `steps` payloads, splits dual-person portraits (e.g. `"Narendra Modi & Rahul Gandhi"` → left + right), and runs `salvageTruncatedJson()` if an output ever truncates early.
  - `enforceDurationBounds()` keeps the total estimated duration strictly within **30s to 180s**.
- **Mini-Game During Wait (`ui/WhiteboardMiniGame.kt`):** While `isLoading` is true, *Ink Dash* renders inside the chat video slot and automatically closes as soon as the storyboard is ready.

---

## 3. Asset Search, Mapping & Vector Conversion

Every scene item is compiled by `WhiteboardSceneBuilder` (`export/WhiteboardRenderer.kt`) into drawable `InkStroke`s (hand-drawn vector paths) plus optional fill/bitmap reveal layers.

### A. General Icons (`type = "icon"`)
- **Files:** `story/IconifyRepository.kt`, `story/IconifySvgParser.kt`
- **Offline First (`app/src/main/assets/iconify/`):**
  1. Searches **8,167 bundled multicolor icons/aliases** (`openmoji`, `fluent-emoji-flat`, `flat-color-icons`) listed in `catalog.txt`.
  2. Checks curated `SYNONYMS` first (e.g. `heart` → `anatomical-heart`, `solar` → `sun`), then exact slug, then keyword-overlap scoring across all 8,167 entries.
  3. Loads only the matching hash bucket (`chunks/<prefix>_<hash % 32>.json`) in <3 ms.
- **Online Fallback:** Queries `https://api.iconify.design/search` and caches downloaded SVGs in `cacheDir/iconify_cache/`.
- **Outline-Then-Fill (`IconifySvgParser`):** Parses `<path>`, `<circle>`, `<ellipse>`, `<rect>`, `<polygon>`, `<polyline>`, `<line>` + nested `<g transform=...>` into outline `InkStroke`s (capped at 26 longest strokes per icon) and `SvgFillLayer`s. Packs without explicit strokes automatically derive dark sketch outlines from their largest shapes.

### B. Historical & Political Portraits (`type = "portrait"`)
- **File:** `story/DomainAssetsRepository.kt` (`buildPortraitStrokes`)
- **Lookup Order:**
  1. **Offline Bundled Portraits (`assets/portraits/`):** `abraham_lincoln.jpg`, `narendra_modi.jpg`, `rahul_gandhi.png`, `lalu_yadav.jpg`, `arvind_kejriwal.jpg`.
  2. **Disk Cache (`cacheDir/portrait_cache/`).**
  3. **Live Wikipedia REST + Search API:** Queries `https://en.wikipedia.org/api/rest_v1/page/summary/<Title>` (with `en.wikipedia.org/w/api.php?action=query&list=search` fallback for fuzzy names) to download the portrait thumbnail.
- **Photo-to-Whiteboard Sketch Engine:** Crops the portrait around the head/shoulders, runs a `112×112` **Sobel edge gradient** detector inside a circular mask, traces connected edge chains into facial/contour `InkStroke`s (top 24 strokes), and attaches a circular-masked `bitmapReveal` so the writing hand sketches the face before the portrait wipes in.

### C. World & Country Maps (`type = "map"`)
- **File:** `story/DomainAssetsRepository.kt` (`buildMapStrokes`)
- **Source:** `assets/maps/world_countries.json` (437 simplified country/region SVG paths derived from `stephanwagner/world-map-data`).
- **Rendering:** Resolves country names/aliases (`US`, `IN`, `WORLD`, etc.), auto-zooms the viewport to the highlighted countries (+28% padding for neighboring borders), emits border outline `InkStroke`s, and reveals highlighted countries in accent color vs. light slate `#E2E8F0` context countries.

### D. Biology & Scientific Diagrams (`type = "bioicon"`)
- **File:** `story/DomainAssetsRepository.kt` (`resolveBioiconSvg`)
- **Source:** Offline bundled SVGs in `assets/bioicons/svgs/` (`chloroplast.svg`, `leaf.svg`, `dicotseedling.svg`, `mitochondria.svg`, `dna_double_helix.svg`, `simple_cell1.svg`, `pyramidal_neuron.svg`) + `assets/bioicons/index.json` (**2,804 entries** from `duerrsimon/bioicons`) fetched live from GitHub and cached in `cacheDir/bio_cache/`.

### E. Chemistry Molecules, LaTeX Formulas & Timelines
- **File:** `story/ChemAndMathRenderers.kt`
- **`"molecule"`:** Computes 2D atom coordinates and single/double bond lines for molecules (`glucose` / `C6H12O6`, `CO2`, `H2O`, `O2`, `CH4`, `benzene`, `ethanol`), drawing bonds and `StrokeFont` atom labels stroke-by-stroke.
- **`"formula"`:** Uses `ru.noties:jlatexmath-android:0.2.0` (`JLatexMathAndroid.init` + `JLatexMathDrawable`) to render LaTeX physics, math, and chemistry equations (e.g., `6CO_2 + 6H_2O \xrightarrow{\text{Light}} C_6H_{12}O_6 + 6O_2`) into a crisp bitmap wipe reveal.
- **`"timeline"`:** Parses `YEAR:LABEL|...` strings into a horizontal axis with milestone nodes, stems, and labels.

### F. Whiteboard Text (`type = "text"`)
- **Files:** `story/StrokeFont.kt`, `export/WhiteboardRenderer.kt`
- Uses normalized vector `StrokeFont` glyphs for ASCII text (`marker`, `bold`, `italic`, `handwritten`, `highlight`, `callout`) with auto-wrapping and auto-shrinking; falls back to smooth `Paint.drawText` wipe reveal for non-ASCII/Devanagari captions.

---

## 4. Chunked Offline Piper TTS Engine
- **Files:** `export/TtsManager.kt`, `app/libs/sherpa-onnx-1.13.8.aar`, `app/src/main/assets/piper/`
- **Bundled Voices (`int8` ONNX):**
  - `EN_FEMALE` (`en_US-amy-medium-int8`)
  - `EN_MALE` (`en_US-ryan-medium-int8`)
  - `HI_FEMALE` (`hi_IN-priyamvada-medium-int8`)
  - `HI_MALE` (`hi_IN-pratham-medium-int8`)
  - Shared `espeak-ng-data` copied once into `filesDir/piper/espeak-ng-data/`.
- **Chunking & Caching:**
  - `chunkText()` splits narration along sentence/clause boundaries (`maxChunkChars = 115`) for fast synthesis.
  - Synthesized 16-bit mono PCM is stored in `PiperAudioCache` (28 MB `LruCache`, keyed by `voice + speed + text`) so Replay and MP4 Export reuse cached audio without re-running ONNX inference.
  - Includes automatic fallback to Android system `TextToSpeech` if needed.

---

## 5. Playback Sync, Fast-Draw & Video Card Controls
- **Files:** `story/ChatVideoCard.kt`, `export/WhiteboardRenderer.kt`
- **Auto-Play Muted:** Newly generated videos auto-play immediately with `isMuted = true` (subtle bottom-right mute button).
- **Tap-to-Reveal Controls:** Tapping the video body displays top-right **Download** & **Share**, center **Play/Pause/Replay**, bottom-left **`mm:ss / mm:ss`** timestamp, bottom-right **Mute/Unmute**, and an interactive **Seekbar** (auto-hides after 3.5s during playback).
- **Fast-Draw Sync & Audio-Completion Gate:**
  - Each scene draws briskly within `visualDrawUs = min(currentDrawUs, max(2.2s, 0.58 * currentDrawUs)).coerceAtMost(5.2s)` while keeping the completed illustration on screen as the voice finishes explaining.
  - When unmuted, `TtsManager.playPcm(pcm, speed, startOffsetUs)` plays via `AudioTrack` (`PlaybackParams` synced to `1x / 1.5x / 2x`), and `ChatVideoCard` monitors `playbackHeadPosition` (`tts.isSpeaking`) so it **never** advances to the next scene until both the hold timer and spoken audio finish.

---

## 6. MP4 Video Export Pipeline
- **Files:** `export/ExportViewModel.kt`, `export/VideoExporter.kt`, `export/WavUtils.kt`
- **Pipeline:**
  1. Synthesizes (or retrieves from `PiperAudioCache`) PCM audio for every scene, resamples to a common sample rate/channel layout via `WavUtils`, and appends a `650ms` silence hold tail per scene.
  2. Builds `StoryAnimation` (`1280×720`, `24 fps`) with `drawWritingHand` rendering the realistic marker-holding hand over progressive ink strokes and color fills.
  3. Encodes video (`H.264` via `MediaCodec` YUV420) and audio (`AAC` 128 kbps) simultaneously into an `.mp4` via `MediaMuxer`.
  4. Saves the final MP4 into `Movies/InkMotion/` using `MediaStore` so Download/Share works directly across Android apps.
