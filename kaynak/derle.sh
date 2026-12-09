#!/bin/bash
# Video Yakala TV'yi Mac'te derler. Kullanım: Terminal'de  bash derle.sh
# Gerekenler: Android Studio (bir kez açılıp SDK kurulmuş olmalı). Gradle kendisi iner.
set -e
cd "$(dirname "$0")"
# Bu Mac'te araçlar ~/Android altında (JDK, SDK, Gradle); varsa onları kullan
[ -f "$HOME/Android/ortam.sh" ] && source "$HOME/Android/ortam.sh"
chmod +x gradlew

# Android SDK yeri
if [ -z "$ANDROID_HOME" ]; then
  for d in "$HOME/Library/Android/sdk" "/opt/homebrew/share/android-commandlinetools" "/usr/local/share/android-commandlinetools"; do
    if [ -d "$d" ]; then export ANDROID_HOME="$d"; break; fi
  done
fi
if [ -z "$ANDROID_HOME" ]; then
  echo "Android SDK bulunamadı. Android Studio'yu kurup bir kez açın (SDK kurulumunu tamamlayın), sonra tekrar deneyin."
  exit 1
fi
echo "sdk.dir=$ANDROID_HOME" > local.properties

# Java: Android Studio'nun kendi Java'sı yeterli
if [ -z "$JAVA_HOME" ] && [ -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]; then
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi

./gradlew assembleRelease
cp app/build/outputs/apk/release/app-release.apk ../VideoYakala-TV.apk
echo
echo "TAMAM: $(cd ..; pwd)/VideoYakala-TV.apk"
