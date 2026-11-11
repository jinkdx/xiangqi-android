#!/bin/bash
set -e
SDK=/opt/android-sdk
BT=$SDK/build-tools/34.0.0
PLAT=$SDK/platforms/android-34
SRC=/root/proj/xiangqi/src
RES=/root/proj/xiangqi/res
ASSETS=/root/proj/xiangqi/assets
MAN=/root/proj/xiangqi/AndroidManifest.xml
OUT=/root/proj/xiangqi/build
API=11
KEY=/tmp/xiangqi.keystore

rm -rf "$OUT" && mkdir -p "$OUT"

echo "== 1. aapt2 compile =="
"$BT/aapt2" compile --dir "$RES" -o "$OUT/res.zip"

echo "== 2. aapt2 link =="
"$BT/aapt2" link "$OUT/res.zip" -o "$OUT/base.apk" --manifest "$MAN" -A "$ASSETS" -I "$PLAT/android.jar"

echo "== 3. javac =="
javac --release $API -cp "$PLAT/android.jar" -d "$OUT/obj" $(find "$SRC" -name "*.java")

echo "== 3b. jar classes =="
cd "$OUT/obj" && jar cf "$OUT/classes.jar" . && cd -

echo "== 4. d8 =="
mkdir -p "$OUT/dex"
"$BT/d8" --min-api 21 --lib "$PLAT/android.jar" --output "$OUT/dex" "$OUT/classes.jar"

echo "== 5. add dex =="
cd "$OUT" && zip -j base.apk dex/classes.dex && cd -

echo "== 6. zipalign =="
"$BT/zipalign" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"

echo "== 7. sign =="
"$BT/apksigner" sign --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --ks "$KEY" --ks-key-alias chess --ks-pass pass:chess123456 --key-pass pass:chess123456 \
  --out /workspace/xiangqi-pure.apk "$OUT/aligned.apk"

cp /workspace/xiangqi-pure.apk /workspace/apk-download/xiangqi-pure.apk
echo "BUILD DONE -> /workspace/xiangqi-pure.apk"
ls -la /workspace/xiangqi-pure.apk
