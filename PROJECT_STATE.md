# MLBB Assistant — Project State

Current source version: **1.3.0** (`versionCode = 18`)

## Critical bugs fixed in v1.3.0
1. **Portrait-to-Landscape capture lock (root cause #1):** Launching capture inside portrait `MainActivity` permanently locked `ImageReader` and `VirtualDisplay` to portrait (`w < h`). Then `classifySide()` hit `if (w <= h) return emptyList()`, returning zero heroes 100% of the time in MLBB. Now `ScreenCaptureService` listens to `DisplayManager.DisplayListener`, checks dimensions per frame, resizes `VirtualDisplay` + recreates `ImageReader` dynamically (capped at 1600px wide), and detects/trims dark letterbox bars.
2. **Dead AI readiness check (root cause #2):** `OfflineHeroVision` published `"Draft portret AI tayyor..."`, while `ScreenCaptureService` and `FloatingAssistantService` checked `startsWith("Offline portret AI tayyor")` — and also overwrote `ai_status` after one frame. Replaced with typed `AssistantPrefs.KEY_AI_READY` boolean + `OfflineHeroVision.isReady`.
3. **`X.Borg` label normalization bug:** Stripping `.` now matches `x-borg` to `X.Borg` (133/133 model heroes matched).
4. **Missing lanes & broken item/anti-heal matching:** Expanded Draft, Build, Overlay, Emblem, and Talent logic from 2 roles (`Tank`, `Mage`) to **all 5 lanes** (`Roam`, `Mid`, `Gold`, `EXP`, `Jungle` + `Barchasi`). Integrated `meta.json` tiers/win rates (`S+`, `S`, `A`, `B`, `C`), bidirectional counter/weak/synergy scoring, threat analysis, real `Lifebane` anti-heal (`Dominance Ice`, `Glowing Wand`, `Sea Halberd`), and structured `Boots + Early / Mid / Late` build plans.
5. **Non-interactive overlay:** Upgraded `FloatingAssistantService` to be draggable, collapsible into a compact bubble, with live lane/side switchers, Draft/Build tabs, counter badges, and reset/open buttons.
6. **AI startup & UX:** Added runtime `POST_NOTIFICATIONS` request on Android 13+, automatic 6.6 MB ONNX model preload with retry button, 3-step readiness checklist, live capture diagnostics, and a `Mobile Legends ni ochish` button (`<queries>` added for Android 11+).

## Known limitations
- Draft-slot portrait coordinates remain a fast multi-offset heuristic tuned for common landscape MLBB layouts; custom aspect ratios, unusual skins, or future UI redesigns may miss picks. Manual selection in the Draft tab syncs instantly to the floating overlay as a fallback.
- On-device portrait model is downloaded once (~6.6 MB from Hugging Face, CC BY 4.0) with SHA-256 verification, then runs completely offline.
- Meta stats snapshot: `2026-12-22` / patch `2.2.38`.
- No memory reading, game-file modification, or automated taps.
