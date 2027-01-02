# MLBB Assistant — Project State

Current source version: 1.1.0 (portrait AI integration build; Android build/device validation pending)

## Implemented in source
- Kotlin + Jetpack Compose Android app.
- Offline bundled database: 134 hero records, 102 items, emblem and talent starter recommendations.
- OCR via ML Kit reads visible text and exposes raw OCR status/text.
- User-consented MediaProjection screen capture.
- ONNX Runtime Android dependency.
- Added OfflineHeroVision: one-time download of MIT-licensed quantized ONNX classifier + labels from Hugging Face, then local on-device inference with no image upload.
- Classifier uses 136 output classes (135 heroes + EMPTY_OR_UNKNOWN) and rejects low-confidence results.
- Added first-pass five-crop-per-side draft slot proposal (outer left/right columns), stores detections separately, and lets user choose which side is their team before importing ally/enemy picks.
- OCR and portrait detections are shown separately.
- Counter-pick, item and emblem/talent rules-based recommendations remain in place.
- Android-only GitHub Actions build workflow.

## Critical limitations
- The 5-slot geometry is a heuristic for one common landscape draft layout, not a universal MLBB layout detector. It can miss picks or classify UI/background crops on other resolutions, game versions or draft stages.
- Model is downloaded on first AI use; initial setup needs internet and about 47 MB. After download, inference runs locally/offline. It is not bundled in APK.
- The model README's reported benchmark is from its own evaluation environment, not this Android app or user's phone. No accuracy guarantee on this device.
- Need validate Hugging Face artifact availability and ONNX output contract in Android build/runtime. Need physical-device test of capture, crops, memory and inference latency.
- OCR is still text recognition, not portrait recognition.
- Team-side assignment requires user to select whether left or right is their team; no universal automatic local-side detection yet.
- Matchup scores are curated ranking points, not win probabilities. Item recommendations and emblem/talent combinations are rules-based snapshots, not live patch-verified professional builds.
- Bundled MLBB snapshot dated 2026-12-22 / patch 2.2.38.
- No game input automation, memory reading, game-file modification or taps.

## Next validation
1. Verify GitHub Actions build completes and APK artifact exists.
2. Confirm Hugging Face int8 model + labels URLs return valid files.
3. Install on physical Android phone, grant screen capture, test draft screenshots at actual resolution.
4. Tune crop regions based on captured screenshots; do not call 5v5 automatic detection complete until this passes.
5. Validate predictions and memory/performance on device.

## Data provenance
See DATA_ATTRIBUTION.md. The bundled snapshot comes from public MLBB Codex project data. The portrait model source is sansaks-jpg/mlbb-hero-vision, MIT license.

## 2027-01-02 crop geometry correction
- Fixed the portrait classifier input geometry: previous crops were wide rectangles (22% screen width by ~13.6% height) despite the classifier being trained on square 224x224 hero portraits.
- New first-pass crops are square and centered in left/right outer draft columns, with five vertical slot centers.
- This is a real code correction, but remains a heuristic for a common landscape layout. It has not yet been validated against the user's phone screenshot or device runtime.
- Build run triggered by commit ed45b56bc6b04b1adb8313182350700459d7521e; verify Actions and APK artifact before installation.
