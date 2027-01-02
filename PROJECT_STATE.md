# MLBB Assistant — Project State

Current version: 0.6.0 (integrated development build)

## Implemented in source
- Android app using Kotlin and Jetpack Compose.
- Bundled offline snapshot: 134 hero records with roles, lanes, specialties, skill text, matchup relations and synergies.
- Bundled 102 item records with price, category, bonuses, passives and best-for context.
- Bundled emblem and talent records, with three-slot starter recommendations for Mage and Tank/Roam.
- Draft scoring uses recorded strong-against, weak-against, counter and synergy relations; it reports evidence count and does not claim a win probability.
- Item filtering uses enemy composition keywords, hero role and early/mid/late price bands.
- In-app data updater checks the upstream snapshot and validates downloads before replacing the local files; offline data remains available.
- User-consented Android MediaProjection + ML Kit OCR reads visible text and matches hero names; results are shown in the floating panel and can be imported into the enemy list.
- Floating panel polls the OCR result store.
- GitHub Actions debug APK workflow.

## Important limits
- Bundled meta snapshot is dated 2026-12-22, patch 2.2.38; these ranked statistics are not live.
- OCR reads visible text only. It does not yet recognize hero portraits when no name text is visible. OCR results need user confirmation.
- Matchup scoring is based on curated relationship fields, not a validated ML model or complete rank-tier matchup statistics. Scores are ranking points, not win chances.
- Item filtering is a rules-based suggestion, not a verified six-slot professional build for every hero and patch.
- Emblem/talent combinations are starter recommendations and must be checked against the current in-game talent availability.
- Runtime updater depends on the public upstream GitHub data being reachable and updated; the bundled snapshot works offline.
- No game input automation, memory reading, game-file modification or taps are performed.
- Physical-device tests are still required for screen-capture permission, overlay behavior, OCR readability and compatibility with the user's Android/MLBB version.

## Data provenance
See DATA_ATTRIBUTION.md. The bundled dataset comes from the public MLBB Codex project, which documents MLBBDex and Mobile Legends Wiki/Fandom sources.

Never describe OCR as portrait recognition, heuristic scores as win rates, or an untested APK as device-verified.
