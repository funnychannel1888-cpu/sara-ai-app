#!/data/data/com.termux/files/usr/bin/bash
# Naya SARA AI version ek command se: bash release.sh 9.9 ~/storage/downloads/SaraAI_naya.zip
# (zip na do to sirf wahi tabdeeliyan jati hain jo ~/SaraAI mein pehle se kar chuke ho)
set -e
VER="$1"; ZIP="${2:-}"
[ -n "$VER" ] || { echo "Istemal: bash release.sh <version> [zip]   misal: bash release.sh 9.9 ~/storage/downloads/SaraAI_naya.zip"; exit 1; }
cd ~/SaraAI
if [ -n "$ZIP" ]; then unzip -o "$ZIP" -d ~ > /dev/null; echo "Zip ki files lag gayin"; fi
git add -A
git commit -m "SARA AI v$VER" || echo "(koi nayi tabdeeli nahi)"
git push
PREV=$(gh run list --workflow=android-build.yml --limit 1 --json databaseId -q '.[0].databaseId' 2>/dev/null || echo 0)
gh workflow run "SARA AI Build and Release" -f version_name="$VER"
echo "Cloud build shuru... (2-6 minute)"
for i in $(seq 1 60); do
  sleep 15
  ID=$(gh run list --workflow=android-build.yml --limit 1 --json databaseId -q '.[0].databaseId')
  [ "$ID" != "$PREV" ] || continue
  ST=$(gh run view "$ID" --json status,conclusion -q '.status+" "+.conclusion')
  echo "$ST"
  case "$ST" in
    "completed success") echo "TAYYAR! Ab SARA > Settings > Update Center > Check for Updates"; exit 0;;
    completed*) echo "Build fail hui. Dekho: gh run view $ID --log-failed | tail -40"; exit 1;;
  esac
done
echo "Intezar khatam, 'gh run list --limit 1' se dekho"
