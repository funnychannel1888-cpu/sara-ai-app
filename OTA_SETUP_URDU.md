# SARA AI - Cloud Build + OTA Update (Urdu guide)

**Maqsad:** code badlo -> GitHub par button dabao -> cloud APK banaye aur sign kare -> SARA ke andar *Settings > Update Center* mein "Update" dikhe -> ek tap par update.

> **Sach:** ye sab files aur code taiyar hain, lekin mere paas yahan Android SDK, Kotlin compiler, GitHub aur phone nahi tha. Isliye **cloud build, download, install aur data-retention ka asli test abhi nahi hua**. Neeche `TEST_CHECKLIST.md` mein wo tests hain jo aap pehli release par karenge. Jo fail ho, mujhe error bhej dena.

## Sabse zaroori baat: signing key (purani app ka data bachane ke liye)
Aapki mojooda SARA Termux ke `gradle assembleDebug` se bani hai, yaani Termux ki **debug.keystore** se sign hai.
Android sirf **usi key** se sign hui APK ko update maanta hai. Agar cloud nayi key bana de to update install nahi hoga (sirf uninstall karke, aur **chat/memory/settings sab mit jayengi**).
Isliye cloud ko wahi purani key deni hai. Cloud kabhi nayi key nahi banata: agar secrets na hon to build ruk jati hai.

## Step 1: GitHub repo
1. github.com par account banao.
2. **Public** repo banao, naam `sara-ai` (release files public honi chahiye taake app bina password ke download kar sake).
   - Agar source code private rakhna ho: ek private repo `sara-source` (code) aur ek **public** repo `sara-releases` (sirf releases). Phir:
     - Source repo > Settings > Secrets and variables > Actions > **Variables**: `RELEASE_REPO` = `aapka-naam/sara-releases`
     - GitHub > Settings > Developer settings > Fine-grained token: sirf `sara-releases` repo, **Contents: Read and write**. Usay source repo ke **Secrets** mein `RELEASES_TOKEN` naam se rakho.

## Step 2: Project GitHub par daalo (Termux se)
```
pkg install git -y
cd ~/storage/downloads/SaraAI
git init -b main && git add . && git commit -m "SARA AI v9.7"
git remote add origin https://github.com/APKA_NAAM/sara-ai.git
git push -u origin main
```
(Password ki jagah GitHub Personal Access Token paste karo: Settings > Developer settings > Tokens, scope `repo` + `workflow`.)
Push ke baad GitHub > Actions mein **"Compile check"** khud chalega aur compile errors Summary mein dikhayega, Termux mein 4 minute intezar nahi.

## Step 3: Purani signing key cloud ko do
Termux mein:
```
find ~ -name debug.keystore 2>/dev/null
keytool -list -v -keystore ~/.android/debug.keystore -storepass android | grep SHA256
base64 -w0 ~/.android/debug.keystore > ~/storage/downloads/keystore_b64.txt
```
Repo > Settings > Secrets and variables > Actions:
- **Secrets**: `SARA_KEYSTORE_B64` = keystore_b64.txt ka poora text; `SARA_KEYSTORE_PASSWORD` = `android`; `SARA_KEY_ALIAS` = `androiddebugkey`; `SARA_KEY_PASSWORD` = `android`
- **Variable** (bachao): `EXPECTED_CERT_SHA256` = upar wala SHA256 fingerprint. Agar cloud ki key is se alag hui to release **ruk jayegi**.
- `debug.keystore` ki copy kisi mehfooz jagah (private Drive) rakho. Ye key kho gayi to purani app ko kabhi update nahi kar sakte.
- Agar `keytool` na mile ya keystore na mile (kisi aur device par build hoti thi) to **ruk jao** aur mujhe batao, naya key mat banao.

## Step 4: Pehli release
GitHub > Actions > **SARA AI Build and Release** > Run workflow > `version_name` = `9.8` > Run.
Cloud: JDK 17 + SDK + Gradle 8.9, compile, APK build, purani key se sign, `apksigner verify`, package/version check, SHA-256, `update.json`, aur Release publish.
Release page se `SaraAI-9.8.apk` phone par download karke **ek baar haath se install** karo (purani app ke upar, data bachta hai). Is version mein Update Center hai; ab se updates app ke andar se.

## Step 5: Har agli update
1. Code badlo, `RELEASE_NOTES.md` mein likho kya naya hai.
2. `git add . && git commit -m "..." && git push`
3. GitHub > Actions > Run workflow > naya `version_name` (jaise 9.9). (Ya `git tag v9.9 && git push origin v9.9`.)
4. Phone: SARA > Settings > **Update Center** > Check for Updates > Download > Install > Android ka "Update" confirm.
versionCode khud badhta hai (pichli release se +1). Non-increasing code par build fail ho jati hai.

## App ka update link
App mein link `https://github.com/<RELEASE_REPO>/releases/latest/download/update.json` build ke waqt khud bhar jata hai. Ye public HTTPS hai, koi token app mein nahi.

## Kya hota hai download ke baad (app ke andar)
Size check, SHA-256, package name, versionCode, aur **signing certificate purani app se match** (warna install roka jata hai). Phir Android PackageInstaller confirm screen dikhata hai. SARA chup-chaap install nahi karti. Agar "apps install karne ki ijazat" nahi hai to Settings ki sahi screen khulti hai.

## Termux build abhi bhi chalti hai
`bash build.sh` pehle jaisa hi hai (apni debug key se). Ab fail par sirf error lines dikhata hai aur `Downloads/build_errors.txt` mein bhi rakhta hai.
