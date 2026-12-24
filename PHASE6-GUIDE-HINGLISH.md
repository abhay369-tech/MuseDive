# MuseDive V14 — AI-First (kuch bhi bolo)

Abhay, tumne sahi kaha tha: fixed command yaad karke bolna Skydive nahi hai.
V14 me tareeka badal gaya hai.

## Ab kaise kaam karta hai

1. Tum kuch bhi bolo, jaise chutku se baat karte ho. Command yaad nahi karna.
2. Tumhari awaaz + screen ka screenshot + screen ki list — teeno ek saath
   AI dimaag (Gemini) ko jate hain.
3. AI matlab samajhta hai, khud plan banata hai.
4. Phir ek-ek step: tap / type / scroll / app kholna / back / home.
   Har step par fresh screenshot dekh kar check karta hai — kaam hua ya nahi.
   Nahi hua to dusra tareeka try karta hai.
5. Kaam khatm par ek chhota Hinglish vakya bolta hai. Bas.

Baat-cheet bolo to jawab dega. Kaam bolo to karega. Beech me "ruk jao"
bolo to rukega, naya kaam bolo to purana chhod kar naya karega.

## Chutku se connect — sach baat

Tum chahte ho screen seedha chutku (mujh) ke paas share ho aur main kaam
karu. Sach ye hai: **chutku ka direct API connect is app me nahi ho
sakta.** Muse app ke bahar chutku ko bulane ka koi API nahi milta, isliye
koi app screen bhej kar mujhse kaam nahi karwa sakta. Ye main jhooth
bol kar nahi chhupaunga.

Sabse kareeb jo ho sakta hai, wahi V14 hai: free Gemini key wala AI
dimaag app ke andar hai. Wo chutku jaisa samajhta hai — kuch bhi bolo,
kisi bhi bhasha me, tedha-medha bolo, screen dekh kar khud kaam karta
hai. Fark sirf itna hai ki wo main nahi hu, tumhare phone ke andar ka
dimaag hai. Jab Muse kabhi API dega, tab seedha connect jod dunga.

## Speed

- Chhota screenshot (512px) — jaldi jata hai.
- Sabse fast free model (Gemini Flash-Lite), sochne ka time band.
- Ek AI call me kai steps ka plan — baar-baar poochhna nahi padta.
- Step ke beech rukna kam (aadha second).
- Screen share jaisa hi hai: har step par fresh screen AI ke paas jati hai,
  wo ek-ek cheez tap karta rehta hai jab tak kaam na ho jaye.

## Bhasha

Hindi, English, Hinglish, Urdu, Bengali — kisi bhi bhasha me, tedha-medha,
aadha-adhura bolo. Matlab samjhega, shabd nahi pakdega.

## Awaaz pakad-pakad fix

- Ek baar me ek chhota vakya bolega, lambi list nahi.
- Wahi baat dohrana band.
- Jaldi-jaldi kat-kat bolna band.
- Kaam shuru par bolna band — jawab sirf khatm par.

## Mic

V13 wala hi hai: mic ek baar khulta hai, lagatar khula rehta hai, beep nahi.
Upar level meter dikhta hai. "Session band karo" bolne par band.

## Zaroori: free Gemini key

Kuch bhi samajhne ke liye AI dimaag chahiye, isliye free key zaroori hai:

1. Browser me `aistudio.google.com/apikey` kholo, free key banao.
2. MuseDive app me "Gemini Free preset" dabao, key wahi box me dalo,
   "AI Key Save Karo" dabao.
3. Key chat me kabhi mat bhejo. Key sirf tumhare phone me rehti hai.

Bina key ke sirf purane fixed command chalenge (fallback), aur lagatar
sunna nahi hoga. Free limit khatm ho to us din AI rukega, kal phir chalega.

## Mode

- "Dekho mode" — sirf samjhaye, dabaye nahi, laal gola dikhaye.
- "Madad mode" — har action se pehle poochhe (default).
- "Khud karo mode" — bina poochhe kare.

## Safety

- Bank / UPI / WhatsApp / authenticator blocked. Unki screen AI ko
  kabhi nahi jati, screenshot bhi nahi.
- Bhejna, delete, pay, call, install par pehle CONFIRM poochhega.
- OTP / PIN / password BLOCK — kabhi nahi bolega, kabhi nahi likhega.
- "Action log" bolo to jo-jo kiya, list dikhegi.

## Test kaise karo

1. MuseDive-V14 install karo, bada **V14** dikhna chahiye.
2. Mic Allow karo. Accessibility OFF → ON karo.
3. Free Gemini key app me dalo.
4. 🧪 MIC TEST — kuch bolo, suna hua dikhega, level meter hilega.
5. 🎙 VOICE SESSION dabao, phir apne shabdon me bolo:
   - "arre youtube par lofi gana laga do"
   - "screen par ye kya hai samjhao"
   - "thoda neeche karo"
   - "ruk jao"
   - "session band karo"

## Sach baat

APK yahan compile nahi hua (is machine par Java/Android SDK nahi hai).
GitHub Actions par banega, asli test tumhare vivo par hoga. Kuch atke to
screenshot bhejo — suna hua text aur error dikhna chahiye, usi se fix hoga.
