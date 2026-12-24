# MuseDive V8 — zyada apps, zyada commands, Hindi voice (24 Dec 2026)

## Shikayat thi: "bas open youtube, instagram, thode se apps"
V8 me ye sab joda:

### 1. Koi bhi app kholo
- Saari installed apps naam se: `youtube` · `insta kholo` · `termux kholo` ·
  sirf naam bolo to bhi khulega. Hindi naam bhi: yutub, ghadi (clock),
  hisab (calculator), naksha (maps), tasveer (gallery).
- `apps` likho/bolo — phone ki saari apps ki list panel me.
- `help` — saare commands ki list panel me.

### 2. Hindi voice
- Panel me **Bolo** chip: Hindi me bolo — "YouTube kholo", "gana roko",
  "alarm 7 baje". Devanagari me aaye to bhi samjhega.
- Jawab awaaz me bhi bolega (Hindi TTS). `awaaz band` / `awaaz chalu`.
- Pehli baar: MuseDive app kholo -> **Mic Permission** button -> Allow.
  Mic sirf tab sunta hai jab tum Bolo dabao. INTERNET permission ab bhi nahi
  (voice phone ke speech engine se hoti hai).

### 3. Naye commands
- Tap: `Search dabao` · `long press X` · `double tap X` · `tap 5`
- Type: `likho ...` · `saaf karo` · `chipkao` (paste)
- Scroll/swipe: neeche/upar · swipe left/right
- System: screenshot · lock karo · quick settings · notifications
- Volume/gana: volume badhao/kam · mute · gana chalao/roko/agla/pichla
- Alarm/timer: `alarm 7 baje` · `alarm 7:30 sham` · `timer 5 minute`
- Search: `google par ...` · `youtube par ... search karo` ·
  `maps par ...` · `play store par ...`
- `call <number>` — pehle CONFIRM, phir dialer (seedha call nahi)
- Settings: wifi/bluetooth/display/sound settings kholo
- Poocho: `time kya hai` · `date` · `battery kitni hai` · `screen padho`
- `X dhundo` — screen par cheez dhundh kar number batayega
- Multi-step: `youtube kholo phir search dabao`

### 4. APK naam me V8
- GitHub artifact: **MuseDive-V8**, andar file **MuseDive-V8.apk**.
- Phone par app ka naam bhi **MuseDive V8**, panel me bada V8.
  V8 na dikhe to purana APK hai.

## Test
1. MuseDive-V8.apk install (purane par update), Accessibility OFF -> ON.
2. App -> Mic Permission Allow -> ORB DIKHAO -> orb dabao.
3. `apps` likho: saari apps list aani chahiye. Koi ek naam likh kar kholo.
4. Bolo chip dabakar bolo: "YouTube kholo".
5. `help`, `battery kitni hai`, `alarm 7 baje`, `screenshot` try karo.

## Safety wahi
Bank/UPI/WhatsApp blocked (apps list me band nishan), send/delete/pay/call
par CONFIRM popup, OTP/PIN/password BLOCK, INTERNET permission nahi.
APK yahan compile nahi hua (Java/Android SDK nahi) — GitHub Actions par
banega, vivo par pehla test tumhara.
