# SARA AI - Audit report (v8.1 -> v9.0)

Honesty note: is workspace mein Android SDK / Gradle nahi hai, isliye **APK compile nahi hua** aur app phone par chalayi nahi gayi.
Jo jaanch ho saki: har .kt file ke brackets, har `Object.member` ka project mein hona (cross-reference), R.* resources aur
manifest ke classes ka hona. In sab mein koi masla nahi mila (sirf `android.R.*` system resources, jo theek hain).
Pehli asli build par kuch compile error aa sakte hain: unki lines bhejo, theek kar dunga.

## Project
38 Kotlin files (~11,000 lines), 3 Gradle scripts, 2 shell scripts, 3 XML. Java/JS/TS files nahi. Sirf OkHttp dependency.
Native Android Views (WebView nahi). Package com.sara.assistant.

## Mile hue masle aur unka haal
| # | Masla | File | Haal |
|---|-------|------|------|
| 1 | API keys SharedPreferences mein plain text | Store.kt | THEEK: ab Android Keystore (AES-GCM), purani keys khud migrate |
| 2 | OpenRouter ke paid models khud chun liye ja sakte the | Router.kt | THEEK: default sirf muft; paid ke liye alag switch (OFF) |
| 3 | 429/402 par saaf paigham nahi | Router.kt | THEEK: "muft quota poora, paid par nahi jaungi" |
| 4 | Yaaddasht mein API key / password / OTP save ho sakta tha | Mind.kt | THEEK: save se pehle chhupa diya jata hai |
| 5 | Click verify 2-3 sec + double-click ka khatra | Actions.kt | THEEK (v7.9) |
| 6 | WhatsApp jawab 12 sec ke andar kho jate the | WaAuto.kt | THEEK (v7.9) |
| 7 | WhatsApp jawab recall mein nahi milte the | WaAuto/Memory | THEEK (v8.0): Mind |
| 8 | Torch: flash na ho to crash | Actions.kt | THEEK (v7.9) |
| 9 | Lambe tool ke peeche stop_task atak jata tha | Brain.kt | THEEK (v7.9) |
| 10 | Theme exact SARA colours nahi | MainActivity.kt | THEEK: "SARA Night" #060913 / #0c1122, default |
| 11 | Permission ki asli halat poochne ka tool nahi | Actions.kt | THEEK: permission_status |
| 12 | Share sheet ka tool nahi | Actions.kt | THEEK: share_text (user khud Send dabata hai) |

## Security jaanch
- JS bridge: `addJavascriptInterface` kahin nahi. WebView sirf SARA ke banaye APK templates mein (ApkBuilder), jo user ki apni site kholte hain.
- Logs mein keys: `logd(...)` mein key/token/secret nahi mila.
- Google tokens Keystore mein; Client Secret bhi encrypted.
- Permissions jo shayad zarurat se zyada hon (verify nahi kar saka, hataye nahi): KILL_BACKGROUND_PROCESSES, READ/WRITE_EXTERNAL_STORAGE (purane Android ke liye).

## Jo abhi POORA NAHI hua (sach)
- **Alag modules mein "Agent core"** (Planner / Executor / Tool Registry / Permission Manager): ye kaam ab bhi Brain.kt, Actions.kt, Tasks.kt, Privacy.kt, Guest.kt mein bata hua hai. Sab chal raha hai; poora refactor kaam karti cheezon ko tod sakta tha, isliye nahi kiya.
- **Task state ka UI banner** (Thinking / Planning / Waiting / Running / Failed): sirf Tasks.statusText aur toasts hain. Naya banner nahi bana.
- **Apna in-app browser (WebView)**: nahi. Browser kaam Chrome + accessibility + web_search tool se hota hai.
- **Mufat offline voice (STT/TTS) fallback**: nahi. Awaaz Gemini Live par hai (Gemini key aur uska quota chahiye). "Hey Sara" Android ki apni speech service se.
- **Settings ke 12 hisse**: aapki pehli darkhwast (chhoti settings) ke mutabiq main page chhota hi rakha. Purani settings "Advanced" mein hain.
- **Retry button / execution history UI**: Tasks aur Mind (Memory) mein record hai, alag screen nahi.
- **Gemini ka paid hona**: SARA ye nahi jaan sakti ke aapki Gemini key par billing on hai ya nahi. Gemini ke liye aapki apni key ka quota chalta hai.

## Zaroori permissions
Mic (awaaz, Hey Sara), Accessibility (phone control), Notification access (WhatsApp assistant), Overlay (edge glow), Notifications, Foreground service (mic/data sync), Contacts (naam se message), Camera (torch/guest photo), Media (gallery tools), Internet.
Bahar ki API: Gemini (zaroori), OpenRouter (optional), Google OAuth (optional).
