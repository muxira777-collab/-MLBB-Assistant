# MLBB Assistant v1.3.0

Mobile Legends: Bang Bang (MLBB) Ranked draft va build yordamchisi (Kotlin + Jetpack Compose + ONNX Runtime + ML Kit OCR).

## Imkoniyatlar
- **Barcha 5 lina:** Roam / Tank, Mid / Mage, Gold / MM, EXP / Fighter, Jungle / Assassin (va Barchasi).
- **Suzuvchi panel (Floating Overlay):**
  - Ekranda istalgan joyga suriladi (drag) va ixcham tugmaga yig‘iladi (collapse).
  - Draft paytida `★ TOP`, `▲ KUCHLI`, `🔥 S+`, `◆ MOS` ishoralari bilan qaysi raqibga qarshi kuchli ekanini ko‘rsatadi.
  - O‘yin ichida **Early → Mid → Late** itemlar (Boots bilan), **Lifebane (Anti-heal)** va **Emblem + 3 talent** ni ko‘rsatadi.
- **Portret AI (Offline ONNX):**
  - `SHAYYZ MLBB Draft Classifier` (MobileNetV3-Small, 6.6 MB, CC BY 4.0) ilova ochilganda bir marta yuklanadi, keyin telefonda offline ishlaydi.
  - Portrait (ilova) → Landscape (MLBB) o‘tganda ekran o‘lchamini avtomatik qayta moslashtiradi va qora chetlarni qirqadi.
- **Offline baza:** 134 ta qahramon (meta tier va WR bilan, patch 2.2.38), 102 ta item, 7 emblem va 26 talent.

## Ishlatish tartibi
1. Ilovani oching, **Overlay ruxsati** va **Ekran tahlili** ni yoqing.
2. **Portret AI** holati `TAYYOR` bo‘lishini kuting (birinchi marta ~6.6 MB).
3. Linangizni va jamoa tomonini (`Chap = biz` / `O‘ng = biz`) tanlang.
4. **Mobile Legends ni ochish** tugmasini bosing va Ranked ga kiring.
5. Agar biron skin/rezolyutsiya sababli hero ko‘rinmay qolsa, `Draft` bo‘limidan qo‘lda belgilang — suzuvchi panel darhol yangilanadi.

## Build (APK)
GitHub Actions: `Actions` → `Build Android APK` → `MLBB-Assistant-v1.3.0-debug`.
