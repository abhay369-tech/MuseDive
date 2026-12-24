# MuseDive V13 — Skydive Process (Mic Fix + 3 Mode)

## V12 me kya gadbad thi, V13 me kya theek hua
V12 me mic baar-baar on/off hota tha (SpeechRecognizer restart loop) — har baar beep,
beep ke beech tumhari awaaz gayab, isliye command sunai hi nahi deta tha.

V13 me mic **ek baar khulta hai aur lagatar khula rehta hai** (AudioRecord):
- **Beep bilkul nahi.** Restart loop code se hi hata diya.
- Upar **mic level meter** live hilta hai — tumhe dikhega awaaz ja rahi hai ya nahi.
  Bologe to meter bharega aur "🔴 BOL RAHE HO" aayega.
- Awaaz aane par recording shuru, ~1 second chup hone par baat khatm samajhta hai.
- Phir awaaz **Gemini (free key) ko jati hai — suna + samjha ek saath**, command chalta hai,
  jawab bolta hai, phir sunna jaari. Mic band nahi hota.
- Suna hua text **bada banner** me dikhta hai: `🎤 Suna: "..." → ✅ Samjha: ...`

## Lagatar sunne ke liye free key chahiye (ek baar)
1. App kholo → **🆓 Gemini Free preset** dabao.
2. Browser me `aistudio.google.com/apikey` kholo, free key banao.
3. Key app ke box me dalo → **AI Key Save**. Key sirf tumhare phone me rehti hai,
   **chat me kabhi mat bhejo.**
4. Free limit: roz kuch sau baar tak chal sakta hai; limit khatm ho to agle din phir.

**Key na ho to:** 🎤 Bolo dabane par ek baar sunega (push-to-talk). Restart loop
kabhi nahi chalega. Baaki saare local commands bina key ke chalte hain.

## Skydive wala process
Sunna → screen samajhna (screenshot + screen list) → sochna → tap/type/scroll →
**result check karna** (screen badli ya nahi) → na hua ho to **ek baar sudhaar kar
phir try** → jawab bolna → phir sunna.

## 3 Mode (bolo ya panel ke chip dabao)
- **👀 Dekho mode** — sirf samjhayega, laal gola (pointer) bana kar dikhayega kahan
  dabana hai. Khud kuch nahi dabayega. Seekhne ke liye best.
- **🤝 Madad mode** (default) — har action se pehle poochhega, ALLOW dabao to karega.
- **🚀 Khud karo mode** — bina poochhe karega. Bhejna/delete/pay/call par phir bhi rukega.
- `mode kya hai` — abhi kaun sa mode hai.
- `action log` / `kya kiya` — jo-jo kiya uski list time ke saath.

## Install aur test
1. `MuseDive-V13.apk` install karo (purane ke upar chalega).
2. App kholo — bada **V13** dikhe tabhi naya hai. Mic **Allow** karo.
3. Accessibility me MuseDive **OFF → ON** karo.
4. Free Gemini key dalo (upar wala tareeka).
5. **🧪 MIC TEST** dabao, bolo "youtube kholo" — level meter hilega,
   suna hua dikhega, PASS aayega.
6. **🎙 VOICE SESSION** chalu karo, step by step bolo:
   "youtube kholo" → "scroll down" → "volume badhao" → "session band karo".
   Beech me beep aaye to samjho purana version hai.
7. Mode test: "dekho mode" phir "tap Search" (gola banega, dabega nahi),
   phir "khud karo mode".

## Safety (wahi purani, pakki)
- Bank/UPI/WhatsApp/authenticator apps **blocked** — wahan na padhega, na screenshot
  lega, na AI ko bhejega.
- Send/delete/pay/call/uninstall par **CONFIRM popup**.
- OTP/PIN/password **BLOCK**.
- `ruk jao` = kaam roko, `session band karo` = mic band.
- Awaaz sirf tab bahar jati hai jab session chalu ho aur tum bolo;
  screen sirf tab jab AI kaam bolo.

## Sach baat
APK yahan compile nahi hua (is computer par Java/Android SDK nahi hai) —
GitHub Actions par banega. Asli test tumhare vivo par hoga. Mic test me
level meter na hile to screenshot bhejo, wahi se pakdunga kya atka hai.
Purane saare commands hain — kul **338 commands**, panel me `help` bolo.
