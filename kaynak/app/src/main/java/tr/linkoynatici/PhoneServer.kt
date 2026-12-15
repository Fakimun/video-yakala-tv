package tr.linkoynatici

import android.content.Intent
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Telefonla TV arasındaki yerel web sunucusu (http://<TV-IP>:8765).
 * Telefon arayüzünü sunar; link çözme işleri, videonun telefonda denenmesi için vekil (proxy),
 * TV'de oynatma, kumanda ve favori/geçmiş/hızlı erişim yönetimi buradan yapılır.
 */
class PhoneServer {

    @Volatile private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "telefon").apply { isDaemon = true } }

    fun start() {
        if (server != null) return
        thread(name = "telefon-sunucu", isDaemon = true) {
            while (true) {
                try {
                    val s = ServerSocket(PORT)
                    server = s
                    while (!s.isClosed) {
                        val c = runCatching { s.accept() }.getOrNull() ?: break
                        pool.execute { runCatching { handle(c) }; runCatching { c.close() } }
                    }
                } catch (_: Throwable) {
                } finally {
                    server = null
                }
                Thread.sleep(3000) // bağlantı noktası meşgulse biraz sonra yeniden dene
            }
        }
    }

    // ------------------------------------------------------------------ istek ayrıştırma

    private class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: ByteArray) {
        fun json(): JSONObject = runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrElse { JSONObject() }
    }

    private fun readRequest(input: InputStream): Req? {
        val head = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b < 0) return null
            head.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
            if (head.size() > 32 * 1024) return null
        }
        val lines = head.toString("UTF-8").split("\r\n")
        val first = lines[0].split(" ")
        if (first.size < 2) return null
        val headers = HashMap<String, String>()
        lines.drop(1).forEach { l -> val i = l.indexOf(':'); if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim() }
        val target = first[1]
        val path = target.substringBefore('?')
        // Dosya yükleme gövdesi belleğe alınmaz, doğrudan diske akar (bkz. upload)
        val len = if (path == "/api/upload") 0 else headers["content-length"]?.toLongOrNull()?.coerceIn(0, 512L * 1024)?.toInt() ?: 0
        val body = ByteArray(len)
        var read = 0
        while (read < body.size) { val n = input.read(body, read, body.size - read); if (n < 0) break; read += n }
        val query = if ('?' in target) parseQuery(target.substringAfter('?')) else emptyMap()
        return Req(first[0].uppercase(), path, query, headers, body)
    }

    // ------------------------------------------------------------------ yanıt

    private fun send(out: OutputStream, code: Int, type: String, body: ByteArray, extra: String = "") {
        val status = when (code) { 200 -> "OK"; 206 -> "Partial Content"; 302 -> "Found"; 400 -> "Bad Request"; 404 -> "Not Found"; else -> "Error" }
        out.write(("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n$extra\r\n").toByteArray())
        out.write(body)
        out.flush()
    }

    private fun json(out: OutputStream, o: Any, code: Int = 200) =
        send(out, code, "application/json; charset=utf-8", o.toString().toByteArray(Charsets.UTF_8), "Cache-Control: no-store\r\n")

    private fun ok(out: OutputStream, extra: JSONObject.() -> Unit = {}) = json(out, JSONObject().put("ok", true).apply(extra))
    private fun fail(out: OutputStream, msg: String) = json(out, JSONObject().put("ok", false).put("message", msg))

    private fun asset(out: OutputStream, name: String, type: String, cache: Boolean) {
        val bytes = App.instance.assets.open(name).use { it.readBytes() }
        send(out, 200, type, bytes, if (cache) "Cache-Control: max-age=86400\r\n" else "Cache-Control: no-store\r\n")
    }

    // ------------------------------------------------------------------ yönlendirme

    private fun handle(c: Socket) {
        c.soTimeout = 30_000
        c.tcpNoDelay = true
        val input = BufferedInputStream(c.getInputStream())
        val out = c.getOutputStream()
        val r = readRequest(input) ?: return
        val app = App.instance
        val store = app.store
        // Başka sitelerdeki sayfalar bu API.yi kullanamasın: JSON isteği şart (tarayıcı ön kontrol ister, sunucu izin vermez)
        if (r.method == "POST" && r.path.startsWith("/api/") && r.headers["content-type"]?.contains("application/json") != true
            // Yükleme JSON değil; özel başlık da tarayıcıda ön kontrol gerektirir, başka sitelerden gönderilemez
            && !(r.path == "/api/upload" && r.headers["x-video-yakala"] == "1")) {
            return send(out, 400, "text/plain", "JSON gerekli".toByteArray())
        }
        try {
            if (r.path.startsWith("/kapak/")) {
                val f = Thumbs.file(r.path.removePrefix("/kapak/")) ?: return send(out, 404, "text/plain", ByteArray(0))
                return send(out, 200, "image/jpeg", f.readBytes(), "Cache-Control: max-age=600\r\n")
            }
            when (r.path) {
                "/", "/index.html" -> {
                    asset(out, "telefon.html", "text/html; charset=utf-8", false)
                }
                "/hls.min.js" -> asset(out, "hls.min.js", "application/javascript", true)
                "/simge.png" -> {
                    val bytes = app.resources.openRawResource(R.drawable.ic_launcher).use { it.readBytes() }
                    send(out, 200, "image/png", bytes, "Cache-Control: max-age=86400\r\n")
                }
                "/manifest.json" -> json(out, JSONObject().put("name", "Video Yakala").put("short_name", "Video Yakala")
                    .put("start_url", "/").put("display", "standalone").put("background_color", "#0e0e13").put("theme_color", "#0e0e13")
                    .put("icons", JSONArray().put(JSONObject().put("src", "/simge.png").put("sizes", "512x512").put("type", "image/png"))))

                "/api/state" -> json(out, app.onMain { stateJson(r.query["lite"] == "1") })

                "/api/resolve" -> {
                    val url = extractUrl(r.json().optString("url")) ?: return fail(out, L("Bu bir video linki değil (http:// veya https:// ile başlamalı).", "This is not a video link (it should start with http:// or https://)."))
                    val job = PhoneJobs.start(url)
                    app.post { if (app.foreground) Toast.makeText(app, L("📱 Telefondan link geldi, açılıyor…", "📱 Link received from phone, opening…"), Toast.LENGTH_SHORT).show() }
                    ok(out) { put("id", job.id) }
                }
                "/api/job" -> {
                    val job = PhoneJobs.get(r.query["id"]) ?: return json(out, JSONObject().put("state", "missing"))
                    json(out, job.toJson())
                }
                "/api/upload" -> upload(out, r, input, c)
                "/api/probe" -> json(out, probe(r.query["j"], r.query["o"]?.toIntOrNull() ?: -1))
                "/p" -> proxy(out, r)

                "/api/play" -> {
                    val b = r.json()
                    val job = PhoneJobs.get(b.optString("j"))
                    val cand = job?.candidates?.getOrNull(b.optInt("o", -1)) ?: return fail(out, L("Video bulunamadı, linki yeniden gönderin.", "Video not found, please send the link again."))
                    val resume = b.optBoolean("resume", true)
                    val shown = app.onMain { playOnTv(cand, resume, b.optBoolean("link", true)) }
                    ok(out) { put("foreground", shown) }
                }
                "/api/control" -> {
                    val b = r.json()
                    val done = app.onMain { NowPlaying.command(b.optString("cmd"), b.optDouble("v", 0.0)) }
                    json(out, JSONObject().put("ok", done).put("now", app.onMain { NowPlaying.stateJson() }))
                }

                // Katalog ve altyazı anahtarları: önce denenir, çalışıyorsa saklanır; hiçbir yanıtta geri gösterilmez
                "/api/keys" -> {
                    val b = r.json()
                    val kind = b.optString("kind")
                    val key = b.optString("key").trim().take(1000)
                    if (kind != "katalog" && kind != "altyazi") return fail(out, L("Bilinmeyen anahtar.", "Unknown key."))
                    if (key.isNotEmpty()) {
                        if (!Regex("[A-Za-z0-9._-]+").matches(key)) return fail(out, L("Anahtarda boşluk veya fazladan yazı var. Yalnızca anahtarı yapıştırın.", "The key has spaces or extra text. Paste only the key."))
                        val good = runCatching { if (kind == "katalog") Catalog.checkKey(key) else Subtitles.checkKey(key) }.getOrNull()
                            ?: return fail(out, L("Denenemedi: TV internete bağlanamadı.", "Could not test it: the TV could not connect."))
                        if (!good) return fail(out, L("Bu anahtar çalışmadı. Kopyalarken eksik kalmış olabilir.", "This key did not work. It may have been copied incompletely."))
                    }
                    app.onMain {
                        if (kind == "katalog") {
                            Keys.set(key, null)
                            if (key.isNotEmpty()) { Catalog.reloadAll(); app.ui?.let { if (it.top is Screen.Home) it.home.tab = Tab.HOME } }
                        } else Keys.set(null, key)
                    }
                    ok(out)
                }
                "/api/search" -> {
                    val q = r.json().optString("q").trim().take(100)
                    if (q.isEmpty()) return fail(out, L("Bir ad yazın.", "Type a name."))
                    if (Keys.catalog.isBlank()) return fail(out, L("Bu sürümde katalog kapalı.", "The catalog is off in this build."))
                    app.onMain { withUi { it.goHome(); it.push(Screen.Search(SearchState(q))) } }
                    ok(out)
                }

                "/api/fav" -> {
                    val b = r.json()
                    val url = b.optString("url").takeIf { it.startsWith("http") } ?: return fail(out, L("Link yok.", "No link."))
                    val on = app.onMain { store.toggleFavorite(url, b.optString("title"), b.optString("thumb").ifEmpty { null }) }
                    ok(out) { put("fav", on) }
                }
                "/api/fav/remove" -> { app.onMain { store.removeFavorite(r.json().optString("url")) }; ok(out) }
                "/api/history/remove" -> { app.onMain { store.removeHistory(r.json().optString("url")) }; ok(out) }
                "/api/history/clear" -> { app.onMain { store.clearHistory() }; ok(out) }
                "/api/quick" -> {
                    val a = r.json().optJSONArray("list") ?: JSONArray()
                    val list = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { QuickLink(it.optString("name"), it.optString("url")) } }
                    app.onMain { store.setQuick(list) }
                    ok(out) { put("quick", app.onMain { store.quickJson() }) }
                }
                "/api/quick/reset" -> { app.onMain { store.resetQuick() }; ok(out) { put("quick", app.onMain { store.quickJson() }) } }

                "/api/pad/state" -> json(out, app.onMain {
                    val ui = app.ui
                    val s = ui?.browser
                    val o = JSONObject().put("open", s != null).put("foreground", app.foreground)
                        .put("playing", ui?.top is Screen.Player)
                    if (s != null) {
                        o.put("url", s.url).put("title", s.title).put("progress", s.progress)
                        val list = PageScanner.rank(s.found.toList())
                        o.put("found", JSONArray().also { a ->
                            list.forEachIndexed { i, f -> a.put(JSONObject().put("i", i).put("ext", f.ext).put("host", PageScanner.hostOf(f.url)).put("name", f.name.take(60)).put("ad", PageScanner.looksLikeAd(f.url))) }
                        })
                    }
                    o
                })
                "/api/pad" -> {
                    val b = r.json()
                    val cmd = b.optString("cmd")
                    if (cmd == "type") {
                        // Yazma sonucu sayfadan dönene kadar beklenir
                        val latch = java.util.concurrent.CountDownLatch(1)
                        var res = "yok"
                        app.post { val s = app.ui?.browser; if (s == null) latch.countDown() else s.typeText(b.optString("text")) { res = it; latch.countDown() } }
                        latch.await(4, java.util.concurrent.TimeUnit.SECONDS)
                        return json(out, JSONObject().put("ok", res == "ok" || res == "tus").put("result", res))
                    }
                    val done = app.onMain {
                        val ui = app.ui ?: return@onMain false
                        if (cmd == "open") { val u = b.optString("url"); if (u.startsWith("http")) { withUi { it.openBrowser(u) }; return@onMain true } }
                        val s = ui.browser ?: return@onMain false
                        // Video oynarken gelen gezinme komutları tarayıcıya dönülmeden işlenmez
                        if (ui.top is Screen.Player && cmd != "watch" && cmd != "close") return@onMain false
                        when (cmd) {
                            "move" -> s.moveBy(b.optDouble("dx").toFloat(), b.optDouble("dy").toFloat())
                            "tap" -> s.tapAtCursor()
                            "scroll" -> s.scroll(b.optDouble("v").toFloat())
                            "enter" -> s.pressEnter()
                            "back" -> s.goBack()
                            "reload" -> s.reload()
                            "go" -> b.optString("url").takeIf { it.startsWith("http") }?.let { s.load(it) } ?: return@onMain false
                            "watch" -> ui.playBrowserFound(s, b.optInt("i", 0))
                            "close" -> ui.goHome()
                            else -> return@onMain false
                        }
                        true
                    }
                    json(out, JSONObject().put("ok", done))
                }
                "/api/thumb" -> {
                    val b = r.json()
                    val url = b.optString("url").takeIf { it.startsWith("http") } ?: return fail(out, L("Link yok.", "No link."))
                    val data = b.optString("data").substringAfter("base64,", "")
                    if (data.isNotEmpty() && Thumbs.existing(url) == null && !app.onMain { store.hasRemoteThumb(url) }) {
                        Thumbs.save(url, android.util.Base64.decode(data, android.util.Base64.DEFAULT))
                    }
                    ok(out)
                }
                "/api/open" -> {
                    // Geçmişteki/favorideki videoyu TV'de aç: saklı akış varsa hemen başlar
                    val b = r.json()
                    val url = b.optString("url").takeIf { it.startsWith("http") } ?: return fail(out, L("Link yok.", "No link."))
                    val shown = app.onMain { withUi { it.open(url, b.optBoolean("fromStart")) } }
                    ok(out) { put("foreground", shown) }
                }
                "/api/tv/home" -> { app.onMain { withUi { it.goHome() } }; ok(out) }
                else -> send(out, 404, "text/plain; charset=utf-8", "Not found".toByteArray(Charsets.UTF_8))
            }
        } catch (e: Throwable) {
            runCatching { fail(out, L("Hata: ", "Error: ") + (e.message ?: e.toString()).take(200)) }
        }
    }


    // ------------------------------------------------------------------ telefondan dosya

    /** Telefondan gelen video/fotoğrafı diske yazar, bitince TV'de açar. */
    private fun upload(out: OutputStream, r: Req, input: InputStream, c: Socket) {
        if (r.method != "POST") return send(out, 400, "text/plain", ByteArray(0))
        val len = r.headers["content-length"]?.toLongOrNull() ?: return fail(out, L("Dosyanın boyutu öğrenilemedi.", "Could not read the file size."))
        if (len <= 0) return fail(out, L("Dosya boş.", "The file is empty."))
        val name = runCatching { URLDecoder.decode(r.headers["x-dosya-adi"].orEmpty(), "UTF-8") }.getOrNull().orEmpty().ifBlank { "Telefondan" }
        val image = PhoneFiles.isImage(name, r.headers["x-dosya-turu"].orEmpty())
        PhoneFiles.makeRoom(len)?.let { return fail(out, it) }
        val app = App.instance
        app.post { if (app.foreground) Toast.makeText(app, if (image) L("📱 Telefondan fotoğraf geliyor…", "📱 Photo coming from phone…") else L("📱 Telefondan video geliyor…", "📱 Video coming from phone…"), Toast.LENGTH_SHORT).show() }
        c.soTimeout = 60_000
        val f = runCatching { PhoneFiles.receive(input, len, name) {} }.getOrNull()
        if (f == null) return fail(out, L("Aktarım yarıda kesildi.", "The transfer was interrupted."))
        if (r.headers["x-kucultuldu"] == "1" && name.endsWith(".mp4", true)) PhoneFiles.tidy(f)
        val title = name.substringBeforeLast('.').ifBlank { name }
        val shown = app.onMain { withUi { it.showPhoneFile(f, title, image) } }
        ok(out) { put("kind", if (image) "photo" else "video"); put("foreground", shown) }
    }

    // ------------------------------------------------------------------ TV tarafı

    private fun stateJson(lite: Boolean): JSONObject {
        val app = App.instance
        val ui = app.ui
        val o = JSONObject()
            .put("app", "Video Yakala").put("version", BuildConfig.VERSION_NAME)
            .put("foreground", app.foreground)
            .put("screen", ui?.top?.let { it::class.simpleName } ?: "None")
            .put("now", NowPlaying.stateJson())
            .put("keys", JSONObject().put("katalog", Keys.catalog.isNotBlank()).put("altyazi", Keys.subs.isNotBlank()))
            .put("forTitle", ui?.phoneTag?.label)
        VideoLimit.max?.let { (w, h) -> o.put("maxVideo", JSONObject().put("w", w).put("h", h)) }
        if (!lite) {
            o.put("favorites", app.store.favoritesJson()).put("history", app.store.historyJson()).put("quick", app.store.quickJson())
        }
        return o
    }

    /** Arayüz varsa işi yapar; yoksa (veya arka plandaysa) uygulamayı öne getirip işi sıraya koyar. Ön planda mı döner. */
    private fun withUi(action: (AppState) -> Unit): Boolean {
        val app = App.instance
        val ui = app.ui
        if (ui != null) action(ui) else MainActivity.pending = action
        if (!app.foreground) {
            runCatching {
                app.startActivity(
                    Intent(app, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            }
        }
        return app.foreground
    }

    private fun playOnTv(c: Candidate, resume: Boolean, link: Boolean): Boolean = withUi { ui ->
        val h = App.instance.store.historyFor(c.media.pageUrl)
        ui.playFromPhone(c.media, c.option, if (resume && h != null && h.resumable) h.positionMs else 0, link)
    }

    // ------------------------------------------------------------------ deneme ve vekil

    private fun openConn(url: String, headers: Map<String, String>, range: String?): HttpURLConnection {
        val conn = Net.open(url)
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: PageScanner.UA)
        headers.forEach { (k, v) -> if (!k.equals("User-Agent", true) && !k.equals("Range", true)) conn.setRequestProperty(k, v) }
        if (range != null) conn.setRequestProperty("Range", range)
        return conn
    }

    /** Adayın TV'nin ağından erişilebilir olduğunu hızlıca denetler. */
    private fun probe(jobId: String?, index: Int): JSONObject {
        val cand = PhoneJobs.get(jobId)?.candidates?.getOrNull(index) ?: return JSONObject().put("ok", false).put("message", L("Kaynak yok", "No source"))
        return try {
            val conn = openConn(cand.option.videoUrl, cand.option.headers, if (cand.kind == "file") "bytes=0-4095" else null)
            val code = conn.responseCode
            val type = conn.contentType.orEmpty()
            val head = (if (code < 400) conn.inputStream else conn.errorStream)?.use { readUpTo(it, 4096) } ?: ByteArray(0)
            conn.disconnect()
            val text = String(head, 0, minOf(head.size, 200), Charsets.ISO_8859_1).trimStart('﻿', ' ', '\r', '\n')
            val ok = code in 200..299 && when (cand.kind) {
                "hls" -> text.startsWith("#EXTM3U")
                else -> head.isNotEmpty() && !type.startsWith("text/html")
            }
            JSONObject().put("ok", ok).put("status", code).put("type", type).put("bytes", head.size)
                .put("message", if (ok) L("Çalışıyor", "Works") else if (code >= 400) L("Site izin vermedi", "Site refused") + " ($code)" else L("Video gelmedi", "No video data"))
        } catch (e: Throwable) {
            JSONObject().put("ok", false).put("message", L("Bağlanılamadı", "Could not connect")).put("detail", (e.message ?: e.toString()).take(120))
        }
    }

    /** Telefondaki denemenin akışı TV üzerinden geçer: sitenin istediği başlıklar eklenir, HLS listeleri yeniden yazılır. */
    private fun proxy(out: OutputStream, r: Req) {
        val jobId = r.query["j"].orEmpty()
        val index = r.query["o"]?.toIntOrNull() ?: -1
        val target = r.query["u"]
        val cand = PhoneJobs.get(jobId)?.candidates?.getOrNull(index)
        if (cand == null || target == null || !(target.startsWith("http://") || target.startsWith("https://"))) {
            return send(out, 404, "text/plain", ByteArray(0))
        }
        val range = r.headers["range"]
        val conn = openConn(target, cand.option.headers, range)
        val code = conn.responseCode
        if (code >= 400) {
            conn.disconnect(); return send(out, code, "text/plain", ByteArray(0))
        }
        val type = conn.contentType.orEmpty()
        conn.inputStream.use { input ->
            val head = readUpTo(input, 16 * 1024)
            val start = String(head, 0, minOf(head.size, 16), Charsets.ISO_8859_1).trimStart('﻿', ' ', '\r', '\n')
            if (start.startsWith("#EXTM3U")) {
                val all = ByteArrayOutputStream().apply { write(head); input.copyTo(this) }.toByteArray()
                val text = rewritePlaylist(String(all, Charsets.UTF_8), conn.url, jobId, index)
                return send(out, 200, "application/vnd.apple.mpegurl", text.toByteArray(Charsets.UTF_8), "Cache-Control: no-store\r\n")
            }
            // Resim gibi gösterilen TS parçaları: başlığı atıp gerçek video verisinden başla
            val skip = if (range == null) disguisedTsOffset(head, type) else 0
            val sb = StringBuilder("HTTP/1.1 ${if (code == 206) "206 Partial Content" else "200 OK"}\r\n")
            sb.append("Content-Type: ").append(if (skip > 0) "video/mp2t" else type.ifEmpty { "application/octet-stream" }).append("\r\n")
            if (skip == 0) {
                conn.getHeaderField("Content-Length")?.let { sb.append("Content-Length: ").append(it).append("\r\n") }
                conn.getHeaderField("Content-Range")?.let { sb.append("Content-Range: ").append(it).append("\r\n") }
                sb.append("Accept-Ranges: ").append(conn.getHeaderField("Accept-Ranges") ?: "bytes").append("\r\n")
            }
            sb.append("Connection: close\r\n\r\n")
            out.write(sb.toString().toByteArray())
            out.write(head, skip, head.size - skip)
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf); if (n < 0) break
                out.write(buf, 0, n)
            }
            out.flush()
        }
        conn.disconnect()
    }

    private fun disguisedTsOffset(head: ByteArray, type: String): Int {
        if (head.size < 600 || head[0] == 0x47.toByte()) return 0
        val img = type.startsWith("image/") || (head[0] == 0x89.toByte() && head[1] == 'P'.code.toByte()) ||
            (head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()) || (head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte())
        if (!img) return 0
        for (p in 0 until head.size - 377) {
            if (head[p] == 0x47.toByte() && head[p + 188] == 0x47.toByte() && head[p + 376] == 0x47.toByte()) return p
        }
        return 0
    }

    private val uriAttr = Regex("URI=\"([^\"]+)\"")

    private fun rewritePlaylist(text: String, base: URL, job: String, index: Int): String {
        fun wrap(u: String): String = runCatching { PhoneJob.proxyPath(job, index, URL(base, u.trim()).toString()) }.getOrDefault(u)
        return text.lines().joinToString("\n") { line ->
            val t = line.trim()
            when {
                t.isEmpty() -> line
                t.startsWith("#") -> uriAttr.replace(line) { m -> "URI=\"" + wrap(m.groupValues[1]) + "\"" }
                else -> wrap(t)
            }
        }
    }

    private fun readUpTo(input: InputStream, max: Int): ByteArray {
        val buf = ByteArray(max)
        var n = 0
        while (n < max) { val k = input.read(buf, n, max - n); if (k < 0) break; n += k }
        return buf.copyOf(n)
    }

    companion object {
        const val PORT = 8765

        fun parseQuery(q: String): Map<String, String> = q.split('&').mapNotNull {
            val kv = it.split('=', limit = 2)
            if (kv[0].isEmpty()) null else kv[0] to runCatching { URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8") }.getOrDefault("")
        }.toMap()

        fun localIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
        }.getOrNull()

        fun phoneUrl(): String? = localIp()?.let { "http://$it:$PORT" }

        @Suppress("unused")
        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    }
}
