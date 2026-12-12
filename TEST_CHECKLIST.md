# Test checklist (ABHI KOI TEST NAHI CHALA - pehli release par karo)

Marker: [ ] baaqi  [x] ho gaya. Test 7 aur 8 ke liye `scripts/make_update_json.py --tamper ...` se kharab update.json bana kar apne repo ki ek test release mein daalo (ya `updateurl` kisi aur HTTPS jagah par set karo).

1. [ ] Cloud build chali: Actions green, APK + .sha256 + update.json release mein hain
2. [ ] `apksigner` step mein certificate SHA-256 == Termux debug.keystore wala (EXPECTED_CERT_SHA256 set karke)
3. [ ] 9.8 purani app ke upar install: chat/memory/settings bache (data retention)
4. [ ] Offline: flight mode mein Check for Updates -> "Internet nahi hai" + Retry
5. [ ] No update: Check -> "latest version par hain"
6. [ ] 9.9 publish karo -> Check -> "Naya version 9.9", release notes dikhen
7. [ ] Download beech mein net band -> "Download beech mein ruk gaya" -> Retry -> resume hota hai
8. [ ] Kharab SHA (`--tamper sha`) -> install ruk jaye. Galat package (`--tamper package`) -> "kisi aur app ka". Galat size (`--tamper size`) -> adhura/size error
9. [ ] Alag key se sign ki hui APK -> "signing key alag hai" aur install roka
10. [ ] Install Update -> Android confirm screen -> Update -> app naye version par khule, chat/settings maujood
11. [ ] Install cancel -> app mein message + Install dobara dabane se chalta hai
12. [ ] "Unknown apps" ijazat na ho -> Settings ki sahi screen khule
13. [ ] Auto-check: switch ON, interval 6 ghante, app khol kar dekho ke har resume par network request na ho
