# SARA AI v9.5 - Phone par APK banane ka tareeqa (Termux)

PC ki zaroorat nahi. Sirf Android phone, Termux aur internet.

## Pehli baar (ek hi baar)
1. Termux (F-Droid wala) install karo. Phir Termux kholo.
2. Storage ki ijazat do:  `termux-setup-storage`  (Allow dabao)
3. Zip ko phone ke Downloads folder mein rakho: `SaraAI_v9_5.zip`
4. Ye chalao:
```
cd ~/storage/downloads && rm -rf SaraAI && unzip SaraAI_v9_5.zip && cd SaraAI && bash setup.sh
```
`setup.sh` Java, Android SDK aur Gradle download karta hai. Ye 10-20 minute le sakta hai aur kaafi data. Ek hi baar chalana hai.

## Har baar APK banane ke liye
```
cd ~/storage/downloads && rm -rf SaraAI && unzip SaraAI_v9_5.zip && cd SaraAI && bash build.sh
```
Khatam hone par APK ka rasta screen par likha aata hai. APK ko phone ke file manager se kholo aur Install karo
(pehli baar "Unknown sources" ki ijazat do).

## Agar build fail ho
Termux mein jo aakhri laal ERROR ki lines hain unhe copy karke mujhe bhejo. Mujhe poori screen ki zaroorat nahi, sirf `error:` wali lines.

## Install ke baad SARA mein ye karo
1. Settings > Gemini API Key daalo (aistudio.google.com se mufat key).
2. Settings > Permissions: Mic, Notification, Overlay, Battery "Unrestricted".
3. Phone Control ke liye: Accessibility mein SARA ON karo.
4. (Optional) Hey Sara: Settings mein switch ON.
5. (Optional) Google Account: Settings > Google Account > Setup guide.
6. (Optional) WhatsApp Assistant: Settings > WhatsApp Assistant. Default OFF hai. "Ask" mein SARA sirf draft banati hai; "Auto" ke liye alag tasdeeq poochi jati hai.

## Mufat models ka usool
SARA OpenRouter ke paid models khud kabhi use nahi karti. Muft quota (HTTP 429) khatam ho to saaf paigham deti hai aur ruk jati hai.
Paid ki ijazat sirf tab jab aap khud Advanced mein "Paid models ki ijazat" ON karen.
