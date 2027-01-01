# MLBB Assistant — PROJECT STATE
Current version: 0.4.0
Current milestone: M1 — Android MVP skeleton

## Project identity
- App: MLBB Assistant
- Android package: com.mlbbassistant
- Repository intended by user: `muxira777-collab/-MLBB-Assistant`
- Main language: Uzbek
- Build route: GitHub Actions -> debug APK

## Implemented in this source package
- Kotlin Android project using Jetpack Compose
- Four tabs: Home, Draft, Build, About
- Local sample hero list embedded in app
- Draft selection (up to five enemy heroes)
- Demonstration recommendation score based on sample tags
- Build page placeholder for Early/Mid/Late
- Emblem page placeholder for three talents
- GitHub Actions workflow to build and upload debug APK

## Important limitations — do not claim these are finished
- Hero list is only a small demonstration dataset, not the full MLBB roster.
- Counter-pick scores are demo tag matching, not verified competitive statistics.
- Item builds are not populated with verified current patch items.
- Emblem talent names/combinations are placeholders, not current verified game data.
- No OCR, screen capture, floating overlay, automatic enemy detection, or match analysis yet.
- Offline mode currently applies only to the embedded demo data.

## Next steps
1. Upload all files from this project to the root of the GitHub repository.
2. Run GitHub Actions workflow and download the APK artifact.
3. Install and test on Android.
4. Fix any build/runtime issues.
5. Build a verified MLBB data schema and populate current heroes, roles, skills, items, emblems and talents.
6. Implement recommendation rules for counter-picks, item adaptation and emblem talent selection.
7. Add downloadable offline database updates.
8. Research Android screen capture/OCR and floating overlay permissions; implement only with explicit user consent.

## Continuation instruction for a new chat
Continue the MLBB Assistant project from this file. First inspect the current repository/source files and the latest user-reported build/test errors. Do not pretend unfinished features are implemented. Work in complete, testable milestones and update this file after each milestone.
