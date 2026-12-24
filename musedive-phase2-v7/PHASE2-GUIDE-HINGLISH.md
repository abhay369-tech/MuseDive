# MuseDive Phase 2 V6 — 3 bug fix (24 Dec 2026)

## Kya atka tha (screenshots se)
1. **"App khul nahi sakta"** — Android 11+ package-visibility: manifest me
   `<queries>` nahi tha, isliye YouTube jaisi apps dikhti hi nahi thi.
   V6 me queries + fallback launch intent joda.
2. **Panel khud ko padh raha tha (loop)** — panel focus leta hai, to
   "active window" apna hi panel ban jata tha; list me panel ke andar
   panel ghusta ja raha tha. V6 me apni package hamesha chhod kar
   peeche wali asli app padhta hai.
3. **STOP laga / scroll panel par hi** — orb dabate hi ab CHALU apne aap
   (orb dabana hi tumhari haan hai). Scroll/tap/open se pehle panel band
   hota hai, action asli screen par padta hai; tap/type/scroll ke baad
   panel nayi screen ke saath wapas khulta hai.

## Test
1. V6 APK install karo (purane par update), Accessibility OFF -> ON.
2. App -> ORB DIKHAO -> orb dabao -> **YouTube chip** dabao: YouTube khulna chahiye.
3. YouTube par orb dabao: list me YouTube ke buttons dikhne chahiye, panel ke nahi.
4. `scroll down` RUN: panel band hokar YouTube scroll hoga, phir panel wapas.
5. `tap Search` try karo. STOP dabane par sab band, orb dabane par phir CHALU.

## Safety wahi
Bank/UPI/WhatsApp blocked, send/delete/pay par CONFIRM, INTERNET permission nahi.
APK yahan compile nahi hua (SDK nahi) — GitHub Actions par banega, vivo test tumhara.

## V7 test (24 Dec)
- App kholo: upar **V7** bada dikhna chahiye. Panel me bhi "MUSEDIVE · V7".
- V7 na dikhe to purana APK install hai — naya download karke upar install karo, Accessibility OFF→ON.
- YouTube chip dabao. Khule to fix pakka. Na khule to error me "V7 App nahi khula" ke baad wali line screenshot bhejo.
