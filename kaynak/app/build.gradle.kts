import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "tr.linkoynatici"
    compileSdk = 35

    defaultConfig {
        applicationId = "tr.linkoynatici"
        minSdk = 24
        targetSdk = 35
        versionCode = 11
        versionName = "2.5.1"
        // İsteğe bağlı: kendi derlemenize ücretsiz katalog/altyazı anahtarı gömmek için kaynak/anahtarlar.properties (GitHub'a gönderilmez)
        val keys = Properties().apply { rootProject.file("anahtarlar.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        // Trakt kimliği: GitHub'daki kaynakta yoktur; yoksa katalog telefondan kimlik girilene dek kapalıdır
        buildConfigField("String", "TRAKT_KEY", "\"${keys.getProperty("trakt", "").trim()}\"")
        buildConfigField("String", "SUBDL_KEY", "\"${keys.getProperty("altyazi", "").trim()}\"")
        // Yalnız deneme: -Psahte=http://10.0.2.2:8798 katalog ve altyazı isteklerini örnek sunucuya yollar. Normal derlemede boştur.
        buildConfigField("String", "TEST_BASE", "\"${findProperty("sahte") ?: ""}\"")
        // Örnek katalogla derlenen kopya ayrı bir uygulama olarak kurulur: asıl uygulamanın verisine ve önbelleğine dokunmaz
        if (findProperty("sahte") != null) { applicationIdSuffix = ".ornek"; versionNameSuffix = "-ornek" }
        ndk {
            // TV kutuları 32-bit ARM kullanıcı alanı çalıştırıyor; APK'yı küçük tutmak için sadece bu ABI
            // Sanal cihazda deneme için: -Pabi=x86
            abiFilters += listOf((findProperty("abi") as String?) ?: "armeabi-v7a")
        }
    }

    // İmza bilgileri koda yazılmaz: kaynak/keystore.properties dosyasından okunur (GitHub'a gönderilmez).
    // Dosya yoksa (başkası derliyorsa) sürüm, Android'in hata ayıklama anahtarıyla imzalanır.
    val signProps = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    signingConfigs {
        if (signProps.getProperty("storeFile") != null) create("tv") {
            storeFile = file(signProps.getProperty("storeFile"))
            storePassword = signProps.getProperty("storePassword")
            keyAlias = signProps.getProperty("keyAlias")
            keyPassword = signProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            // R8: Compose kodunu derleyip sadeleştirir, kumandayla gezinme belirgin hızlanır
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("tv") ?: signingConfigs.getByName("debug")
        }
        debug {
            signingConfigs.findByName("tv")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = true; buildConfig = true }

    packaging {
        // youtubedl-android Python çalışma ortamını native kütüphanelerden çıkarır
        jniLibs { useLegacyPackaging = true }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.tv:tv-material:1.0.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource:$media3")
    // Chrome ağ motoru: video sunucuları istekleri tarayıcınınki gibi görsün (Cloudflare 403)
    implementation("androidx.media3:media3-datasource-cronet:$media3")
    implementation("org.chromium.net:cronet-embedded:143.7445.0")

    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("androidx.webkit:webkit:1.12.1")
    // Telefonla okutulacak QR kodu için (yalnızca çekirdek kütüphane)
    implementation("com.google.zxing:core:3.5.3")
}
