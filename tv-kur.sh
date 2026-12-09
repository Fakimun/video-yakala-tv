#!/bin/bash
# Video Yakala TV'yi Mac'ten TV kutusuna kurar.
# Kullanım:  bash tv-kur.sh 192.168.1.X   (TV kutusunun IP adresi: TV Ayarlar > Ağ)
# Önce TV'de: Ayarlar > Geliştirici seçenekleri > ADB / ağ hata ayıklaması AÇIK olmalı.
# adb yoksa:  brew install android-platform-tools
# Bu Mac'te adb ~/Android/sdk/platform-tools içinde
[ -d "$HOME/Android/sdk/platform-tools" ] && export PATH="$HOME/Android/sdk/platform-tools:$PATH"
IP="$1"
[ -n "$IP" ] || { echo "Kullanım: bash tv-kur.sh <TV IP adresi>   örn. bash tv-kur.sh 192.168.1.20"; exit 1; }
D="$IP:5555"
APK="$(cd "$(dirname "$0")"; pwd)/VideoYakala-TV.apk"

command -v adb >/dev/null || { echo "adb bulunamadı. Kurmak için: brew install android-platform-tools"; exit 1; }
[ -f "$APK" ] || { echo "APK bulunamadı: $APK"; exit 1; }

adb connect "$D"
echo "TV ekranında 'USB hata ayıklamasına izin ver' sorusu çıkarsa onaylayın."
adb -s "$D" install -r "$APK" || exit 1
# Uygulamayı önceden derle: kumandayla gezinme akıcı olsun
adb -s "$D" shell cmd package compile -m speed -f tr.linkoynatici
adb -s "$D" shell am start -n tr.linkoynatici/.MainActivity

read -r -p "İş bitti. TV'de ADB kapatılsın mı? (e/h) " c
if [ "$c" = "e" ]; then adb -s "$D" shell settings put global adb_enabled 0; echo "ADB kapatıldı."; fi
adb disconnect "$D" >/dev/null
