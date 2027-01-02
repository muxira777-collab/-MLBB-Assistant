# MLBB Assistant — Project State

Current version: 0.9.0 (Android capture/OCR repair build; build verification pending)

## Implemented in source
- Android app using Kotlin and Jetpack Compose.
- Bundled offline snapshot: 134 hero records with roles, lanes, specialties, skill text, matchup relations and synergies.
- Bundled 102 item records with price, category, bonuses, passives and best-for context.
- Bundled emblem and talent records, with three-slot starter recommendations for Mage and Tank/Roam.
- Draft scoring uses recorded strong-against, weak-against, counter and synergy relations; it reports evidence count and does not claim a win probability.
- Item filtering uses enemy composition keywords, hero role and early/mid/late price bands.
- In-app data updater checks the upstream snapshot and validates downloads before replacing the local files; offline data remains available.
- User-consented Android MediaProjection + ML Kit OCR reads visible text and matches hero names.
- Floating panel now displays capture status, raw OCR text and detected names.
- Android 14+ MediaProjection callback registration order corrected: callback is registered exactly once before createVirtualDisplay().
- Capture errors are written to persistent status rather than silently swallowed.
- OCR-detected names are not silently assigned to the enemy team; user can explicitly assign them to enemy or ally side to avoid false team classification.
- Custom launcher and in-app logo.
- Android-only GitHub Actions APK workflow; unrelated Azure Node deployment workflow removed.

## Important limits — do not claim these are complete
- Portrait-based hero recognition is NOT implemented yet. OCR only reads visible text.
- Automatic ally/enemy slot detection is NOT implemented yet. OCR text does not provide reliable team-side coordinates.
- Bundled meta snapshot is dated 2026-12-22, patch 2.2.38; ranked statistics are not live.
- Matchup scoring is based on curated relationship fields, not a validated ML model or complete rank-tier matchup statistics. Scores are ranking points, not win chances.
- Item filtering is a rules-based suggestion, not a verified six-slot professional build for every hero and patch.
- Emblem/talent combinations are starter recommendations and must be checked against current in-game talent availability.
- Runtime updater depends on the public upstream GitHub data being reachable and updated; bundled snapshot works offline.
- No game input automation, memory reading, game-file modification or taps are performed.
- Physical-device tests are still required for screen-capture permission, overlay behavior, OCR readability and compatibility with the user's Android/MLBB version.

## Next engineering milestone
1. Integrate a licensed on-device MLBB draft portrait classifier (ONNX candidate: sansaks/mlbb-hero-vision; verify license, model files, input/output contract and phone memory/performance before shipping).
2. Implement robust draft-slot region detection for landscape and supported phone aspect ratios, then classify each slot with confidence/unknown handling.
3. Map slot coordinates to enemy/ally teams and draft pick/ban states; never silently add low-confidence guesses.
4. Connect confirmed draft state to matchup scoring and show top counters with reasons.
5. Improve item builds into six-slot, phase-aware recommendations and validate emblem plus all three talent tiers against the current patch.
6. Run Gradle build, inspect APK artifact, then test on the user's phone before calling any feature working.

## Data provenance
See DATA_ATTRIBUTION.md. The bundled dataset comes from the public MLBB Codex project, which documents MLBBDex and Mobile Legends Wiki/Fandom sources.

Never describe OCR as portrait recognition, heuristic scores as win rates, or an untested APK as device-verified.
