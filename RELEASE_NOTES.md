# v9.23 - API Keys ka naya manager (ek hi jagah) (NOT tested on phone)
- Keys.kt (naya): Gemini + OpenRouter keys ka ek hi manager — `gem()/or()/gemSet()/orSet()`, `saveGem()/saveOr()` (save karte hi `Router.onKeyChanged()` = saare cooldown/dead/roz-ki-limit/web-search quota flags saaf), `clearGem()/clearOr()` (sirf jab user khud kahe), `clearLimits()`, aur `testAll()`.
- Store ke purane naam bilkul wahi hain: `key` (Gemini) aur `or_key` (OpenRouter). Is liye Router, Llm, Research, Builder, Diag, GeminiLive/Live voice — sab bina kisi tabdeeli ke chalte hain aur user ki mojooda keys safe rehti hain. Koi key delete/rename nahi hui.
- "Key Test (ping)": teen alag chhoti calls — (1) Gemini normal, (2) Gemini + `google_search` grounding, (3) OpenRouter. Har test ka nateeja screen par: model ka naam, CHAL RAHA / FAIL, HTTP code, aur Google/OpenRouter ke message ke pehle 120 characters (quota metric ke saath). Grounding test ye bhi batata hai ke web sources mile ya nahi. Key/token sirf aakhri 4 harf, poori kabhi nahi (`mask()`).
- Router.kt: naya `clearLimits()` (cool/dead/lastDaily/lastSearchBlocked/lastError saaf) aur `health()` — har model ka haal "chal raha / limit / band" + kitna waqt baqi (Health.sub()).
- MainActivity.kt: naya page "API Keys" (`keysPage()`): dono keys (save/badlo/clear), Key Test ke nateeje, "Limit flags saaf karo" button, models ki jadwal, aur privacy note. Page `screenRaw`/`titleOf`/`jGridPages` mein juda; AI Brain ka sirf "API KEYS" section is manager se juda (Gemini key, OpenRouter key, "API Keys manager" row). AI & Accounts ke key cards bhi wahi manager use karte hain.
- Purane key dialogs (`keyDialog()`, `openRouterKeyDialog()`) wahi hain, bas save ab `Keys.saveGem/saveOr` se hota hai. Baqi cards (Models ki list, Paid models switch, Builder mode, apne models, Deep Research, Personality, openRouter page, Advanced) bilkul nahi chhue.
- Compile: dekhein compile-check ka natija. Phone par test baaki.


- Asli wajah (code se saabit): `search = true` calls sirf Gemini models par jate hain aur Gemini ke `google_search` (grounding) tool ke saath. Google Search grounding ka quota Gemini ki aam text limit se ALAG hota hai (free tier par 500 RPD, Pro par nahi, kuch projects par `limit: 0`). Llm.kt us 429 ko "model ki roz ki muft limit" samajh kar `lastDaily = true` kar deta tha, aur Router.kt usi model ko `cool` mein 3 ghante ke liye daal deta tha - aur `cool` ki key sirf model ka naam thi (search aur normal call ka farq nahi). Natija: ek search call fail hote hi wahi model har kaam (normal jawab bhi) ke liye 3 ghante band, is liye nayi key dalne par bhi "API limit poori" aata rehta tha.
- Llm.kt: naya `lastSearchBlocked` (grounding/`google_search` quota ko pehchan kar alag karta hai), aur `mask()` - error text mein key/token/password kabhi nahi aata. Har error ab saaf: kaun sa model + HTTP code + Google ke message ke pehle 120 characters (quota metric ke saath), jaise "gemini-2.5-flash: web search (Google Search) ka muft quota/limit poori (429) — google_search_requests ...".
- Router.kt: cooldown ab `model` aur `model|gs` (search) alag-alag - web search ka quota khatam ho to normal jawab chalta rehta hai. Search wali call limit se fail ho to usi sawal ko bina search ke dobara poochha jata hai (jawab milta hai, bas note ke saath). `cool`/`dead` ab thread-safe (ConcurrentHashMap) hain kyunke Research 3 threads se call karti hai. Naya `Router.onKeyChanged()` + `searchWasSkipped()`.
- MainActivity.kt: Gemini/OpenRouter key save karte waqt ab `Router.onKeyChanged()` bhi chalta hai - purani key ke saare cooldown/dead/roz-ki-limit/search-quota flags (memory) foran saaf (ye flags pehle sirf memory mein the, Store mein nahi).
- Research.kt: har sub-sawal apna retry karta hai (3 koshish, 6 s / 12 s intezaar); ek hissa fail ho to poori research nahi rukti. Jo hisse web se nahi mil sake wo report mein "NOTE (talash adhoori rahi)" ke saath likhe jate hain, aur jis hisse ke liye web search nahi mili uske neeche "(is hisse ke liye web search nahi mili)" likha jata hai. Report likhne ki call bhi 10 s baad ek dafa dobara koshish karti hai. `search_web` (quick) ka jawab bhi wahi note dikhata hai.
- Baqi kuch nahi chheda: package/signing/Mood.kt/Store keys/screens/animations sab waise hi.
- Compile: dekhein neeche compile-check ka natija. Phone par test baaki.

# v9.21 - Live Workspace mein SARA ka apna browser (NOT tested on phone)
- LiveBrowser.kt (naya): ek hi WebView jo app chalte waqt zinda rehta hai (dobara nahi banta, cookies/login yaad rehte hain). JavaScript ON, cookies ON. Functions: open(url), readText() (evaluateJavascript, ~900 ms ki had), readTextAsync(), currentUrl(), title(), label(), hasPage(). Sab UI thread par; nayi permission nahi (sirf INTERNET, jo pehle se thi).
- MainActivity.kt: Live Workspace card ke upar nayi line "Abhi: ..." (jRefresh ke 1.5 s cycle se, Tasks.current / Work.events / browser se). Card ke andar do tab: "Live status" (purana Agent idle text, sub-lines, BarView, WaveBgView, "sara.local / live" strip - sab waisa hi) aur "SARA browser" (asli WebView). Nayi site khulte hi tab khud browser par chala jata hai. "Poori screen" button wahi WebView bade dialog mein kholta hai; band karne par page wahin ka wahin card mein wapas.
- Settings > Look: naya switch "Live browser (Live Workspace)" (Store key `livebrowser`, default ON). OFF = purani Live Workspace bilkul pehle jaisi (koi tab/browser nahi).
- Actions.kt: open_url / web_search (Tasks/Builder) site kholte waqt wahi URL LiveBrowser.open() se dashboard mein bhi dikhata hai. Chrome pehle ki tarah khulta rehta hai (task ka behaviour nahi badla).
- Baqi kuch nahi chheda: package/signing/Mood.kt/Store keys/screens/animations sab waise.
- Compile: GitHub Actions `compile-check` GREEN (run 49447803945, `gradle assembleDebug` BUILD SUCCESSFUL). Phone par test baaki: Live Workspace mein site dikhna, tab switch, Poori screen se wapas aana, OFF karke purana look, login/cookies yaad rehna.

# v9.20 - API limit fix for Website Studio / Builder (NOT compiled / NOT tested)
- Router.kt: cooldown ab har Gemini model ka alag (pehle ek model par 429 aata to SAARE Gemini models 45 s band ho jate the, aur "pro" sab se pehle chunne ki wajah se flash tak baat pahunchti hi nahi thi). Roz ki limit / "limit: 0" par us model ko 3 ghante chhoda jata hai; sab model aise hon to foran saaf wajah ke saath ruk jata hai (4 s sone aur cool.clear() ka chakkar band).
- Llm.kt: naya Llm.lastDaily (429 PerDay ya "limit: 0" pehchane).
- Builder.kt: roz ki limit par 8 baar 25-100 s intezaar nahi (pehle 7+ minute zaaya hote the): seedha saaf jawab.
- Studio.kt: brief (plan) 24 ghante tak yaad: dobara koshish par sirf code ki call. Fail hone par saaf Urdu wajah + kya karna hai (OpenRouter muft key / kal / 5-10 minute baad).

# v9.19 - Website Studio (NOT compiled / NOT tested)
- Studio.kt (naya): build_website(goal, name?, style?) = sochna (brief) -> poori responsive website ek index.html mein -> local jaanch (adhoori file, { }, getElementById ids) -> zaroorat par sirf theek karne ki call -> save/PWA/Documents/SARA. Sirf 2-4 API calls (pehle 20-60), voice model HTML tool-argument mein nahi likhta. 6 styles (Figma "SARA Website Studio - Style Kit"): aurora, clean, warm, luxe, fresh, pop. User ki pasand/pichli sites Store "studio_prefs" aur remember facts se yaad.
- Actions.kt/GeminiLive.kt/Brain.kt: naya tool build_website, prompt mein "sabse pehle ye"; purana build_project (backend/admin) aur create_website jaise the waise (fallback).

# v9.18 - Termux fix, fast screen read, background reliability, khud sochna (NOT compiled / NOT tested)
- Termux.kt: SETUP_CMD ab "# allow-external-apps" comment wali line ko bhi mita kar `allow-external-apps=true` likhti hai (pehle grep comment ko "mil gaya" samajh kar kuch nahi likhta tha = Error Code 2). Error aane par command khud clipboard mein copy aur saaf Urdu hidayat.
- SaraAccessibilityService.kt: read_screen mein nodes (900) aur waqt (1.3 s) ki had: bade apps mein ek minute nahi lagta.
- Vision.kt/Actions.kt/GeminiLive.kt: see_screen ab tez (list kaafi ho to vision call nahi); see_screen(deep=true) par tasveer wala tajziya, 12 s ki had.
- Llm.kt: 429 par Gemini ka retryDelay (max 20 s), roz ki limit (PerDay) par seedha agla model, budgetMs.
- Audio.kt: Player.busy() atak jaye to mic hamesha mute reh jata tha (SARA chup); ab 2.5 s mein khud theek.
- Brain.kt: tool 25 s se zyada atke to watchdog jawab (Gemini chup nahi baithta); reconnect 10 koshishein; naya "KHUD SOCHNA" block (Store key autothink, default ON, Settings > Voice & Character mein switch).
- SaraService.kt + Manifest: Wi-Fi lock (ACCESS_WIFI_STATE) taake background mein connection na toote.
- Tasks.kt: task khatam hone par agla qadam soch kar ijazat maangti hai.

# v9.17 - Settings tabs in-place, sidebar fits, AI Brain tiles readable (NOT compiled / NOT tested)
- Includes everything from v9.16 (dashboard animations, mockup-style Settings, API-limit retry in Builder).
- MainActivity.kt: Settings tabs Messaging / Voice & Character / Phone Control / Google Services now open INSIDE the Settings screen (under the tab bar) like the mockup, instead of jumping to another page; Advanced = old tile grid. Sidebar no longer scrolls: all 11 items + Settings always fit (weighted rows). Settings-style tile pages (AI Brain & Research, Voice, Phone Control ...) use 4 columns up to 16 tiles and allow 3 lines of text, so keys/models/Research reports text is no longer cut. No Store key removed or renamed.

# v9.16 - Dashboard animations, Settings redesign, API-limit retry (NOT compiled / NOT tested)
- Jarvis.kt: NeonBg can animate a travelling light along the border (`animated`), Glass Effects switch (`glassfx`) turns the sheen/glow off; WaveView idle bars are taller and spiky; OrbView has idle ripples + glowing satellites on the orbits; WaveBgView lines are glowing pink->blue gradients; new StarFieldView (twinkling stars + drifting glow dots) behind the orb.
- MainActivity.kt: dashboard frame/panels use the animated border (follows the Animations switch); robot mascot floats; Settings is now a mockup-style page (tabs Profile / Messaging / Voice & Character / Phone Control / Google Services / Advanced, cards Profile / Appearance / Voice / System Preferences, Settings Saved badge, input bar). The old tile grid is the "Advanced" tab, nothing removed. New Store keys: accent, glassfx, boot_start, notif_on, autosave (boot_start / notif_on / autosave only store the choice for now).
- Builder.kt: when the API limit (429 / quota / rush) is hit the website/app builder waits and retries (up to 8 times, 40-100 s) instead of failing, and spaces calls 2.5 s apart.

# v9.15 - Dashboard look upgrade (NOT compiled / NOT tested)
- Jarvis.kt: NeonBg now glass panel (top sheen, stronger neon glow, inner edge); OrbView with spinning meridians, city-light dots, rim light, 3rd orbit ring, dark disc, voice ripples, 4-point sparkles; WaveView with glow + 64 bars; new SpinnerView.
- MainActivity.kt: text no longer touches panel borders (jIn() padding), status pills with marks, friendlier Network thresholds (Good up to 900 ms), bigger centre/input/mic, Live Workspace green dot + spinner, filled Resume/Stop buttons, robot pops out of bottom card, glowing switches, banner (jBanner) also on Voice page.

Naya Jarvis dashboard (landscape 16:9), SARA AI Update Center aur cloud OTA updates.
Poori screen par dashboard (bina scroll ke), Overlay floating icon, naya Settings grid.
Asli jazbaat (roothna, jhagda, manana), bina scroll Settings grid, animations.
Update Center ki signature jaanch theek ki (kuch phones par APK ka certificate nahi padha jata).
Naya neon Jarvis design (dashboard + settings), robot aur ladki ki tasveer, lehron wali animations.
