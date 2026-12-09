package tr.linkoynatici

import java.util.Locale

/**
 * Uygulama iki dillidir: cihaz dili Türkçeyse Türkçe, değilse İngilizce.
 * Yazılar kodun içinde yan yana durur: L("Oynat", "Play").
 */
object Lang {
    val isTr: Boolean get() = Locale.getDefault().language == "tr"
    /** Telefon sayfasına ve dil adlarına verilen kod. */
    val code: String get() = if (isTr) "tr" else "en"
}

fun L(tr: String, en: String): String = if (Lang.isTr) tr else en
