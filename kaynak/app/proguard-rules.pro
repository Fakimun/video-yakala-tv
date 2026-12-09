# R8 kodu küçültür ve hızlandırır (Compose için büyük fark yaratır).
# Yansıma (reflection) kullanan kütüphaneler olduğu gibi korunur; ad gizleme kapalı (hata ayıklama kolay olsun).
-dontobfuscate

# yt-dlp (gömülü Python) ve kullandığı JSON / arşiv kütüphaneleri
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.apache.commons.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**

# HTML ayrıştırıcı
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**

# Tarayıcıya eklenen JavaScript köprüleri
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Chrome ağ motoru (Cronet): yerel kod yansıma ile çağırır
-keep class org.chromium.** { *; }
-dontwarn org.chromium.**
