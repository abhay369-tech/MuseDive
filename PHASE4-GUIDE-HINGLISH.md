# MuseDive V12 — Skydive Session (lagatar voice + AI aankh)

## Pehle ye samjho
V12 ka sabse bada badlav **voice** hai. Ek baar session chalu karo, phir
step-by-step bolte jao — app lagatar sunega, har command chalega, aur jab
tak tum "session band karo" nahi bologe, sunna band nahi hoga.
Purane 318 commands bhi hain, upar se 10 naye V12 commands (kul 328).

## Install
1. `MuseDive-V12.apk` install karo (purane par hi install ho jayega).
2. App kholo — **mic permission** maangega, **Allow** karo.
3. Accessibility me MuseDive V12 **OFF → ON** karo (update ke baad zaroori).
4. App me bada **V12** dikhe tabhi naya hai.
5. **🧪 MIC TEST** dabao, beep ke baad bolo "youtube kholo" —
   suna hua text screen par bada dikhega. Pass likha aaye to voice sahi hai.
6. **🎙 VOICE SESSION CHALU** dabao, phir bolte jao:
   "youtube kholo" → "scroll down" → "volume badhao" → "session band karo"

## Voice kaise kaam karta hai (V11 se fark)
- Laal **🔴 SUN RAHA HU** indicator + beep = mic chalu hai, ab bolo.
- Bolte time suna hua shabd **live** dikhta hai (partial results).
- Command sunte hi bada banner: `🎤 Suna: "यूट्यूब खोलो" → ✅ Samjha: youtube kholo`
  aur awaaz me bhi "Samjha, youtube kholo" bolega.
- Suna hua text **seedha command engine** me jata hai, STOP khud hat jata hai.
- App bol raha ho (TTS) to mic band rehta hai, bolna khatm hote hi khud chalu.
- Error aaye to **asli wajah** Hinglish me dikhegi: permission / kuch suna nahi /
  shabd samjha nahi / network / mic busy — code ke saath.
- Hindi voice pack na mile to khud **English (en-IN)** par gir jayega.
- Error ke baad bhi session khud phir sunna shuru kar deta hai.

## Fuzzy samajh (galat bolo, phir bhi chalega)
- Devanagari: "यूट्यूब खोलो", "सेटिंग खोलो", "वॉल्यूम बढ़ाओ" — sab chalega.
- Galat suna shabd: yutub / you tube / seting / volyum — khud theek karega.
- Ulta order: "kholo youtube" bhi chalega.
- Extra shabd ignore: "please bhai jara youtube kholo" chalega.
- Na samjhe to akela "samajh nahi aaya" **kabhi nahi** bolega — suna hua
  dikha kar sabse paas wala command khud chalayega, ya ek tap (ALLOW) me
  sujhayega.

## AI Brain — Skydive jaisa kaam (free key)
Bina key ke saare local commands chalte hain. AI kaam ke liye:
1. App me **🆓 Gemini Free preset** dabao (ya OpenRouter Free).
2. Browser me `aistudio.google.com/apikey` (Gemini) ya `openrouter.ai/keys`
   se **free key** banao.
3. Key **app ke box me** dalo, **AI Key Save** dabao.
   **Key chat me kabhi mat bhejo** — sirf tumhare phone me rehti hai.
4. Bolo: `ai youtube me lofi search karo` — AI screenshot + screen list
   dekh kar ek-ek step karega (15 step tak).
5. Beech me **naya kaam** bolo to purana ruk kar naya shuru hoga.
   `ruk jao` = turant stop. Session phir bhi sunta rahega.
6. Free limit: roz kuch hi AI kaam milte hain, khatm ho to agle din phir.
   Local commands hamesha free aur bina limit.

## Naye V12 commands
`voice session chalu` · `lagatar suno` · `session shuru karo` ·
`session band karo` · `sunna band karo` · `ruk jao` ·
`ai youtube me lofi search karo` · `naya kaam settings kholo` ·
`screen dekho` · `session status` · `mic test`

Orb ko **long-press** karne se bhi voice session chalu ho jata hai.

## Vivo par voice na sune to ye check karo
1. Settings > Apps > MuseDive V12 > Permissions > **Microphone = Allow**.
2. Settings > Apps > Default apps > **Voice input / Digital assistant**
   me Google wala chuno (speech service yahi se aati hai).
3. Gboard settings > Voice typing **ON**, Hindi language add karo.
4. Internet ON rakho — Hindi voice pehchan aksar network maangti hai.
5. Battery: MuseDive ko **Unrestricted** karo (app me button hai),
   warna vivo background me mic/service band kar deta hai.
6. Koi aur app (recorder/call) mic use kar raha ho to use band karo.
7. Phir bhi na ho to 🧪 MIC TEST ka error screenshot bhejo — code se
   asli wajah pata chalegi.

## Safety (wahi purani, pakki)
Bank/UPI/WhatsApp/authenticator apps blocked — wahan na padhega, na
screenshot lega, na AI ko bhejega. Send/delete/pay/call/uninstall par
CONFIRM popup. OTP/PIN/password BLOCK. AI screenshot sirf tab jata hai
jab tum AI kaam bolo, aur sirf tumhare chune provider ko.

## Sach baat
Ye Skydive ka **phone version** hai: continuous voice, screen dekh kar
AI loop, tap/type/scroll/app kholna, interrupt/steer — sab hai.
Desktop apps (Photoshop/Blender) phone se nahi chalenge.
APK yahan compile nahi hua (Java/Android SDK nahi hai) — GitHub Actions
par banega, asli test tumhare vivo par hoga. Size halka rakha hai
(code-drawn animation + sound, faltu file nahi) — 50 MB se bahut kam.
