# MuseDive Phase 1 v3 — screenshot wale 4 bugs sudhare (24 Dec 2026)

Purane zip chhue nahi gaye; ye naya folder/zip hai: `musedive-phase1-v3.zip`
Version 0.3-phase1-v3.

## Screenshot ke 4 bugs aur unka fix
1. **SafetyGate "upi" false positive** (stupid/cupid/groupie bhi block
   hote) → dot-segment exact match: `pkg.split('.')` ka koi poora
   segment bank/upi/paytm/phonepe/wallet ho tabhi block.
2. **currentPackage leak + foregroundRoot** → `rootInActiveWindow`
   dobara bulana band (har call naya node banata tha, recycle nahi
   hota tha); foregroundRoot ab sirf `isActive || isFocused` window
   chunta hai, split-screen/PiP me galat window nahi padhegi.
3. **Icon solid white** → `android:fillType="evenOdd"` joda, pupil
   cutout dikhega; aankh 18..90 se ghata kar safe zone 24..84 me,
   circular mask me kinare nahi katega.
4. **gradle-wrapper.jar / SDK nahi** → sach wahi hai: yahan/phone par
   Java+Android SDK nahi, nakli jar nahi joda, APK yahan compile
   nahi hua. Hal joda hai: `.github/workflows/build-apk.yml` —
   folder GitHub repo me push karo, Actions se "Build MuseDive APK"
   chalao, cloud par APK banega, artifact download kar lo. Ya
   AntiGem/Android Studio me kholo, wrapper wahi banega.

---

# MuseDive Phase 1 FIXED — AntiGem ki kamiyan sudhari (24 Dec 2026)

Purana zip chhua nahi gaya; ye naya folder/zip hai: `musedive-phase1-fixed.zip`
Phase 1 ka niyam wahi: **sirf screen padhna, tap/type nahi**
(`canPerformGestures=false`), INTERNET permission ab bhi nahi, STOP se shuru.

## AntiGem ne jo kamiyan batayi, unka fix
1. **Sirf apni screen padhti thi** → Floating bubble 👁 joda
   (`TYPE_ACCESSIBILITY_OVERLAY`, koi extra permission nahi). Dusri app
   kholo, bubble dabao, usi app ki screen panel me dikhegi. Bubble drag
   hota hai, panel dabane se band. STOP dabane par bubble bhi band.
2. **Hidden nodes ka junk** → `isVisibleToUser` filter + dedupe +
   compact format: `[0] btn "Search" (x,y) id:search`
3. **Unused flags / lastPackage leak** → `viewIdResourceName` aur `windows`
   list ab use hote hain (apni overlay chhodkar asli app ka root);
   keyboard/SystemUI/apni app `lastPackage` overwrite nahi karte;
   API <33 par `node.recycle()`.
4. **SafetyGate bugs** → `check()` ab padhne se pehle call hota hai;
   word-boundary regex (shopping/display ab galti se block nahi);
   blocklist me banks, CRED, Zerodha/Groww, DigiLocker, authenticator,
   password managers bhi.
5. **UI/Vivo polish** → log aakhri 50 line tak, service ON/OFF par live
   status, Battery Unrestricted ka direct button.
6. **Build files** → `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`,
   app icon (adaptive, aankh wala) aur `app_name` joda.
   **Sach:** `gradle-wrapper.jar` binary yahan nahi ban sakta (Java/SDK
   nahi hai) — nakli jar nahi joda. AntiGem/Android Studio me project
   khulte hi wrapper ban jayega; `gradlew` script ye baat saaf kehta hai.

## SkyDive-speed wali baat (AntiGem ki salah, abhi jodi nahi)
Fast control ke liye 4-layer plan Phase 2+ me aayega: local router
(open/back/scroll bina AI), compact UI tree (ye fix usi ki taiyaari hai),
screenshot sirf zaroorat par, event-driven wait. Phase 1 me jaan-bujh kar
haath (tap) nahi joda — pehle aankh test pass ho.

## Phone par test (ek-ek kadam)
1. Zip unzip karke AntiGem me folder kholo, bolo:
   "Is Android project ko build karke APK banao aur install karo."
2. MuseDive kholo → **1) Accessibility** se ON karo
   (Vivo Restricted setting aaye to Apps → MuseDive → ⋮ → Allow).
3. **2) Battery Unrestricted** dabakar allow karo.
4. **3) Chalu karo** → **4) Floating bubble** dikhao.
5. YouTube/Settings kholo → 👁 dabao → usi app ke button/text ki
   compact list panel me aani chahiye. Panel dabao = band.
6. STOP test: MuseDive me STOP dabao — bubble gayab, padhna band.
7. Block test: koi bank/UPI app kholkar bubble dabao — ⛔ mana kare.
   (Paytm se pehle: Shizuku band, debugging band.)

## Test pass matlab
- [ ] APK bana, install hua, icon dikha
- [ ] Bubble dusri app ke upar aaya aur wahi screen padhi
- [ ] Hidden junk nahi, list chhoti/compact hai
- [ ] STOP par bubble + padhna band
- [ ] Bank/UPI app par mana kiya

Build error aaye to poora error screenshot bhejna. Ye code abhi asal vivo
par test nahi hua — pehla test tumhare phone par hoga.

## V4 (24 Dec 2026) — Bubble tap fix
Video me dikha: bubble tap karne par panel nahi khulta tha, bubble drag ho jata tha.
Wajah: tap/drag threshold sirf 24px tha. V4 me system touch-slop use hota hai,
panel me Refresh / Copy / Close button bhi hain, aur settings.gradle.kts ka
include(":app") fix bhi zip me hi hai (GitHub build seedha chalega).
Test: bubble ko bina ghisaye halka tap karo — panel khulna chahiye;
ghisakar chhodo to sirf jagah badlegi, panel nahi khulega.
