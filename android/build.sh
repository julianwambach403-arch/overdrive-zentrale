#!/bin/bash
# Baut die APK ohne Gradle. Aufruf: build.sh <android.jar> <keystore> <passwort-datei> <ausgabe.apk>
# Pakete (Ubuntu): aapt apksigner zipalign dalvik-exchange, dazu ein JDK
set -euo pipefail
JAR=$(realpath "$1"); KEY=$(realpath "$2"); PW=$(realpath "$3"); OUT=$(realpath -m "$4")
cd "$(dirname "$0")"; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
CODE=${CODE:-1}; NAME=${NAME:-1.0}
mkdir -p "$W/assets/www" "$W/cls"
cp -r ../index.html ../lib ../snd ../bg web/bridge.js web/fonts "$W/assets/www/"
python3 - "$W/assets/www/index.html" <<'PY'
import re,sys
p=sys.argv[1];s=open(p,encoding='utf-8').read()
s,n=re.subn(r'<link rel="stylesheet" href="https://fonts\.googleapis\.com[^>]*>','<link rel="stylesheet" href="fonts/fonts.css"><script src="bridge.js"></script>',s)
assert n==1
open(p,'w',encoding='utf-8').write(s)
PY
javac -nowarn --release 8 -encoding UTF-8 -cp "$JAR" -d "$W/cls" $(find src -name '*.java') 2>&1 | grep -v -E "^(Picked up|warning|[0-9]+ warning|Note)" || true
[ -f "$W/cls/app/overdrive/zentrale/MainActivity.class" ]
dalvik-exchange --dex --min-sdk-version=26 --output="$W/classes.dex" "$W/cls"
aapt package -f -M AndroidManifest.xml -S res -A "$W/assets" -I "$JAR" --min-sdk-version 26 --target-sdk-version 34 --version-code "$CODE" --version-name "$NAME" -F "$W/a.apk"
(cd "$W" && aapt add a.apk classes.dex >/dev/null)
zipalign -f 4 "$W/a.apk" "$W/b.apk"
apksigner sign --ks "$KEY" --ks-pass "file:$PW" --out "$OUT" "$W/b.apk"
rm -f "$OUT.idsig"; ls -l "$OUT"
