# MLBB Assistant — Project State

Current version: 0.5.0

## Implemented and buildable
- Android app module using Kotlin and Jetpack Compose.
- 133-name hero directory in Draft and Build selectors.
- Draft selector supports name search and manual selection of up to five enemy heroes.
- Floating overlay permission entry point and foreground floating panel.
- GitHub Actions debug APK workflow.

## Important limitations — not yet implemented
- The 133-name list is a directory only: current patch roles, lanes, skills, counters and statistics are not fully verified or stored.
- Draft recommendation scores are still demonstration logic; do not treat them as reliable counter-picks.
- No automatic game-screen capture/OCR or draft-pick recognition yet.
- Item builds, Battle Spells, Emblem choices and the three exact talents are not yet backed by verified patch data.
- No downloadable offline database/update pipeline yet.

## Next development work
1. Add verified structured hero data with roles, lanes, skills and counters, with patch/source metadata.
2. Implement evidence-based draft recommendations and show reasons/uncertainty.
3. Add verified items, spells, emblems and three talents, with early/mid/late recommendations.
4. Implement user-consented MediaProjection capture and OCR for draft recognition.
5. Connect overlay panel to recognized draft state and recommendations.
6. Add local database and optional versioned offline updates.
7. Test on physical Android devices and validate compatibility with MLBB.

Never describe an unfinished feature as working.
