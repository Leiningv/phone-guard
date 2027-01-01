#!/bin/sh
# Needs: aapt, dalvik-exchange, zipalign, apksigner, javac, Android 10 framework jar
set -e
# Android 10 framework (the newest this aapt reads): org.robolectric:android-all from Maven Central
JAR=${ANDROID_JAR:-$(ls ~/.m2/repository/org/robolectric/android-all/*/*.jar | head -1)}
rm -rf out && mkdir -p out/gen out/classes
aapt package -f -m -J out/gen -M AndroidManifest.xml -S res -I $JAR
javac --release 8 -cp $JAR -d out/classes $(find src out/gen -name '*.java')
dalvik-exchange --dex --output=out/classes.dex out/classes
aapt package -f -M AndroidManifest.xml -S res -I $JAR --min-sdk-version 26 --target-sdk-version 34 --version-code 17 --version-name 5.0 -F out/unsigned.apk
(cd out && aapt add unsigned.apk classes.dex >/dev/null)
zipalign -f 4 out/unsigned.apk out/aligned.apk
[ -f ../phoneguard.keystore ] || keytool -genkeypair -keystore ../phoneguard.keystore -storepass android -keypass android -alias key -keyalg RSA -keysize 2048 -validity 10000 -dname CN=PhoneGuard
apksigner sign --ks ../phoneguard.keystore --ks-pass pass:android --out out/PhoneGuard.apk out/aligned.apk
