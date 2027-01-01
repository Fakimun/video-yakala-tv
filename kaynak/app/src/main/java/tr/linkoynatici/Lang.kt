package tr.linkoynatici

import java.util.Locale

/**
 * Uygulama iki dillidir: cihaz dili Türkçeyse Türkçe, değilse İngilizce.
 * Yazılar kodun içinde yan yana durur: L("Oynat", "Play").
 */
object Lang {
    val isTr: Boolean get() = (test ?: Locale.getDefault().language) == "tr"
    /** Yalnız deneme kopyasında (-Psahte): cihaz dilini değiştirmeden denemek için  adb shell setprop debug.videoyakala.dil en */
    private val test: String? by lazy { if (BuildConfig.TEST_BASE.isEmpty()) null else Net.sysProp("debug.videoyakala.dil").ifEmpty { null } }
    /** Telefon sayfasına ve dil adlarına verilen kod. */
    val code: String get() = if (isTr) "tr" else "en"
}

fun L(tr: String, en: String): String = if (Lang.isTr) tr else en
