#!/usr/bin/env bash
# Compila "Lista del Mercado" en un APK firmado, con reconocimiento de voz
# offline (Vosk + modelo es) embebido. No usa Gradle.
set -euo pipefail

cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
BT="$SDK/build-tools/33.0.2"
PLATFORM="$SDK/platforms/android-33/android.jar"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"
export PATH="$JAVA_HOME/bin:$BT:$PATH"

APP_NAME="ListaDelMercado"
VERSION_CODE="4"
VERSION_NAME="1.3"

VOSK_VERSION="0.3.75"
VOSK_URL="https://repo1.maven.org/maven2/com/alphacephei/vosk-android/$VOSK_VERSION/vosk-android-$VOSK_VERSION.aar"
JNA_URL="https://repo1.maven.org/maven2/net/java/dev/jna/jna/5.13.0/jna-5.13.0.aar"
MODEL_URL="https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip"
MODEL_NAME="vosk-model-small-es-0.42"
ABIS="arm64-v8a armeabi-v7a x86_64"

mkdir -p libs/jars libs/jni

echo "==> Dependencias (Vosk $VOSK_VERSION + JNA)"
[ -f libs/vosk-android.aar ] || curl -SL --retry 3 -o libs/vosk-android.aar "$VOSK_URL"
[ -f libs/jna.aar ] || curl -SL --retry 3 -o libs/jna.aar "$JNA_URL"

if [ ! -f libs/jars/vosk.jar ]; then
  unzip -p libs/vosk-android.aar classes.jar > libs/jars/vosk.jar
fi
if [ ! -f libs/jars/jna.jar ]; then
  unzip -p libs/jna.aar classes.jar > libs/jars/jna.jar
fi

for abi in $ABIS; do
  mkdir -p "libs/jni/$abi"
  [ -f "libs/jni/$abi/libvosk.so" ] || unzip -p libs/vosk-android.aar "jni/$abi/libvosk.so" > "libs/jni/$abi/libvosk.so"
  [ -f "libs/jni/$abi/libjnidispatch.so" ] || unzip -p libs/jna.aar "jni/$abi/libjnidispatch.so" > "libs/jni/$abi/libjnidispatch.so"
done

echo "==> Modelo de voz offline"
if [ ! -f assets/model/conf/model.conf ]; then
  [ -f libs/vosk-es.zip ] || curl -SL --retry 3 -o libs/vosk-es.zip "$MODEL_URL"
  rm -rf assets/model libs/model-tmp
  unzip -q libs/vosk-es.zip -d libs/model-tmp
  mv "libs/model-tmp/$MODEL_NAME" assets/model
  rmdir libs/model-tmp 2>/dev/null || true
fi

rm -rf build gen
mkdir -p build/classes build/dex gen

echo "==> Iconos"
python3 make_icons.py

echo "==> Recursos (aapt2 compile)"
aapt2 compile --dir res -o build/res.zip

echo "==> Recursos + manifiesto + assets (aapt2 link)"
aapt2 link \
  -o build/base.apk \
  -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  build/res.zip \
  -A assets \
  --java gen \
  --min-sdk-version 24 \
  --target-sdk-version 33 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME"

echo "==> Java (javac)"
find java gen -name '*.java' > build/sources.txt
javac --release 11 \
  -classpath "$PLATFORM:libs/jars/vosk.jar:libs/jars/jna.jar" \
  -d build/classes \
  @build/sources.txt

echo "==> Dex (d8)"
find build/classes -name '*.class' > build/classes.txt
d8 --release \
  --lib "$PLATFORM" \
  --min-api 24 \
  --output build/dex \
  @build/classes.txt \
  libs/jars/vosk.jar \
  libs/jars/jna.jar

echo "==> Empaquetar classes.dex y bibliotecas nativas"
(cd build/dex && zip -q -X ../base.apk classes.dex)

mkdir -p build/lib
for abi in $ABIS; do
  mkdir -p "build/lib/$abi"
  cp "libs/jni/$abi/"*.so "build/lib/$abi/"
done
(cd build && zip -q -r -X base.apk lib)

echo "==> Alinear (zipalign)"
zipalign -f -p 4 build/base.apk build/aligned.apk

echo "==> Firmar (apksigner)"
if [ ! -f keystore.jks ]; then
  keytool -genkeypair \
    -keystore keystore.jks \
    -alias listamercado \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass listamercado -keypass listamercado \
    -dname "CN=Lista del Mercado, OU=Apps, O=Santydev, L=Caracas, ST=Distrito Capital, C=VE"
fi
apksigner sign \
  --ks keystore.jks \
  --ks-key-alias listamercado \
  --ks-pass pass:listamercado \
  --key-pass pass:listamercado \
  --out "$APP_NAME.apk" \
  build/aligned.apk

apksigner verify --verbose "$APP_NAME.apk"

echo
echo "APK listo: $(pwd)/$APP_NAME.apk"
ls -lh "$APP_NAME.apk"
