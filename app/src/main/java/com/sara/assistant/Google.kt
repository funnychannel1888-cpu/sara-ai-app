package com.sara.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Tokens / secret Android Keystore (AES-GCM) mein encrypt, plain text kahin nahi. */
object GVault {
    private const val ALIAS = "sara_google_key"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }
    fun save(name: String, v: String): Boolean = try {
        if (v.isEmpty()) { clear(name); true } else {
            val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
            Store.put(name + "_enc", Base64.encodeToString(c.doFinal(v.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
            Store.put(name + "_iv", Base64.encodeToString(c.iv, Base64.NO_WRAP)); true
        }
    } catch (e: Exception) { false }
    fun has(name: String): Boolean = Store.s(name + "_enc").isNotEmpty() && Store.s(name + "_iv").isNotEmpty()
    fun clear(name: String) { Store.put(name + "_enc", ""); Store.put(name + "_iv", "") }
    fun read(name: String): String? = try {
        if (!has(name)) null else {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(Store.s(name + "_iv"), Base64.NO_WRAP)))
            String(c.doFinal(Base64.decode(Store.s(name + "_enc"), Base64.NO_WRAP)), Charsets.UTF_8)
        }
    } catch (e: Exception) { null }
}

/**
 * Google login (OAuth 2.0, Desktop-app client + loopback 127.0.0.1 + PKCE). Password SARA ko kabhi nahi milta.
 * Ek baar Connect: browser mein Google ka apna page, Allow dabao, SARA ko token milta hai (Keystore mein encrypt).
 */
object GoogleAuth {
    private val http = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).build()
    const val SCOPES = "openid email https://www.googleapis.com/auth/gmail.modify https://www.googleapis.com/auth/calendar https://www.googleapis.com/auth/drive.readonly"
    @Volatile private var access = ""
    @Volatile private var accessExp = 0L
    @Volatile var lastError = ""
    private var server: ServerSocket? = null

    fun configured(): Boolean = Store.s("g_cid").isNotBlank() && GVault.has("g_secret")
    fun connected(): Boolean = GVault.has("g_refresh")
    fun email(): String = Store.s("g_email")

    private fun rnd(n: Int): String { val b = ByteArray(n); SecureRandom().nextBytes(b); return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }

    /** null = browser khul gaya aur intezaar shuru; warna wajah. onDone background thread se bulata hai. */
    fun startLogin(ctx: Context, onDone: (String) -> Unit): String? {
        if (!configured()) return "Pehle Client ID aur Client Secret daalo (Google Account > Setup guide)."
        val cid = Store.s("g_cid").trim(); val secret = GVault.read("g_secret") ?: return "Client Secret padh nahi saki, dobara daalo."
        val verifier = rnd(48)
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val state = rnd(16)
        val ss = try { ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")) } catch (e: Exception) { return "Local port nahi khul saka: ${e.message}" }
        try { server?.close() } catch (_: Exception) { }
        server = ss
        val redirect = "http://127.0.0.1:${ss.localPort}"
        val url = Uri.Builder().scheme("https").authority("accounts.google.com").path("/o/oauth2/v2/auth")
            .appendQueryParameter("client_id", cid).appendQueryParameter("redirect_uri", redirect).appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPES).appendQueryParameter("code_challenge", challenge).appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state).appendQueryParameter("access_type", "offline").appendQueryParameter("prompt", "consent").build()
        Thread {
            var msg: String
            try {
                ss.soTimeout = 240_000
                var code = ""; var err = ""
                for (i in 0 until 6) {
                    val c = ss.accept()
                    c.soTimeout = 10_000
                    val line = try { c.getInputStream().bufferedReader().readLine() ?: "" } catch (e: Exception) { "" }
                    val q = Uri.parse("http://127.0.0.1" + line.substringAfter("GET ", "/").substringBefore(" HTTP"))
                    val gotCode = q.getQueryParameter("code"); val gotErr = q.getQueryParameter("error"); val st = q.getQueryParameter("state")
                    val page = if (gotCode != null && st == state) "SARA: Google connect ho gaya. Ab SARA app mein wapas jao." else if (gotErr != null) "SARA: Google ne mana kar diya ($gotErr)." else "SARA"
                    val bytes = ("<html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'></head><body style='font-family:sans-serif;padding:32px;text-align:center'><h2>$page</h2></body></html>").toByteArray()
                    try {
                        c.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
                        c.getOutputStream().write(bytes); c.getOutputStream().flush()
                    } catch (_: Exception) { }
                    try { c.close() } catch (_: Exception) { }
                    if (gotCode != null && st == state) { code = gotCode; break }
                    if (gotErr != null) { err = gotErr; break }
                }
                try { ss.close() } catch (_: Exception) { }
                if (code.isEmpty()) { onDone(if (err.isNotEmpty()) "Google ne mana kiya: $err" else "Login mukammal nahi hua"); return@Thread }
                val body = FormBody.Builder().add("client_id", cid).add("client_secret", secret).add("code", code).add("code_verifier", verifier)
                    .add("redirect_uri", redirect).add("grant_type", "authorization_code").build()
                http.newCall(Request.Builder().url("https://oauth2.googleapis.com/token").post(body).build()).execute().use { r ->
                    val s = r.body?.string() ?: ""
                    if (!r.isSuccessful) { msg = "Token nahi mila (${r.code}): " + (try { JSONObject(s).optString("error_description", JSONObject(s).optString("error")) } catch (_: Exception) { s.take(120) }); onDone(msg); return@Thread }
                    val j = JSONObject(s)
                    val rt = j.optString("refresh_token")
                    if (rt.isEmpty()) { onDone("Refresh token nahi mila: Google Account > Security > Third-party access se SARA hata kar dobara Connect karo."); return@Thread }
                    GVault.save("g_refresh", rt)
                    access = j.optString("access_token"); accessExp = System.currentTimeMillis() + j.optLong("expires_in", 3000L) * 1000L
                }
                val em = try { JSONObject(getRaw("https://openidconnect.googleapis.com/v1/userinfo")).optString("email") } catch (_: Exception) { "" }
                Store.put("g_email", em)
                lastError = ""
                Mind.record("action", "", "Google account connect hua: $em")
                onDone("Connect ho gaya${if (em.isNotEmpty()) ": $em" else ""}. Ab Gmail, Calendar, Drive chalte hain.")
            } catch (e: Exception) {
                try { ss.close() } catch (_: Exception) { }
                onDone(if (e is java.net.SocketTimeoutException) "4 minute guzar gaye, login nahi hua. Dobara Connect dabao." else "Login error: ${e.message}")
            }
        }.start()
        return try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null
        } catch (e: Exception) { try { ss.close() } catch (_: Exception) { }; "Browser nahi khul saka: ${e.message}" }
    }

    fun disconnect() {
        val rt = GVault.read("g_refresh")
        if (rt != null) Thread { try { http.newCall(Request.Builder().url("https://oauth2.googleapis.com/revoke").post(FormBody.Builder().add("token", rt).build()).build()).execute().close() } catch (_: Exception) { } }.start()
        GVault.clear("g_refresh"); Store.put("g_email", ""); access = ""; accessExp = 0L
    }

    @Synchronized fun token(force: Boolean = false): String? {
        if (!force && access.isNotEmpty() && System.currentTimeMillis() < accessExp - 60_000L) return access
        val rt = GVault.read("g_refresh") ?: run { lastError = "Google connect nahi hai"; return null }
        val secret = GVault.read("g_secret") ?: return null
        return try {
            val body = FormBody.Builder().add("client_id", Store.s("g_cid").trim()).add("client_secret", secret).add("refresh_token", rt).add("grant_type", "refresh_token").build()
            http.newCall(Request.Builder().url("https://oauth2.googleapis.com/token").post(body).build()).execute().use { r ->
                val s = r.body?.string() ?: ""
                if (!r.isSuccessful) {
                    lastError = if (s.contains("invalid_grant")) "Google login khatam ho gaya (Testing app ka token 7 din mein, ya access hata di gayi). Settings > Google Account mein dobara Connect karo."
                                else "Google token error ${r.code}"
                    null
                } else {
                    val j = JSONObject(s)
                    access = j.optString("access_token"); accessExp = System.currentTimeMillis() + j.optLong("expires_in", 3000L) * 1000L
                    lastError = ""; access
                }
            }
        } catch (e: Exception) { lastError = "Google network masla: ${e.message}"; null }
    }

    private fun getRaw(url: String): String {
        val t = token() ?: return ""
        http.newCall(Request.Builder().url(url).header("Authorization", "Bearer $t").build()).execute().use { return it.body?.string() ?: "" }
    }

    /** (code, body). 401 par ek baar naya token le kar dobara. */
    fun api(method: String, url: String, json: JSONObject? = null): Pair<Int, String> {
        for (attempt in 0 until 2) {
            val t = token(attempt == 1) ?: return Pair(0, lastError)
            val rb = if (json != null) json.toString().toRequestBody("application/json".toMediaType()) else if (method == "GET") null else "".toRequestBody()
            try {
                http.newCall(Request.Builder().url(url).header("Authorization", "Bearer $t").method(method, rb).build()).execute().use { r ->
                    val s = r.body?.string() ?: ""
                    if (r.code == 401 && attempt == 0) return@use
                    return Pair(r.code, s)
                }
            } catch (e: Exception) { return Pair(0, "Network masla: ${e.message}") }
        }
        return Pair(401, "Google ne access nahi di")
    }
}

/** Gmail / Calendar / Drive ke tools (Gemini Live ke tool calls yahin aate hain). Sab network kaam worker thread par. */
object Google {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private val dfmt = SimpleDateFormat("EEE d MMM HH:mm", Locale.getDefault())
    private fun guard(): String? = if (!GoogleAuth.connected()) "Google connect nahi hai. Settings > Google Account mein ek baar Connect karo." else null
    private fun fail(code: Int, body: String): String {
        val msg = try { JSONObject(body).optJSONObject("error")?.optString("message") ?: body } catch (_: Exception) { body }
        return when (code) {
            0 -> msg
            403 -> "Google ne mana kiya (403): ${msg.take(120)}. Shayad us API ko Google Cloud mein Enable karna baaqi hai."
            404 -> "Nahi mila (404)"
            429 -> "Google ki limit poori (429), thodi der baad"
            else -> "Google error $code: ${msg.take(140)}"
        }
    }

    fun status(): String =
        if (!GoogleAuth.configured()) "Google abhi set nahi: Settings > Google Account mein Client ID aur Secret daalo."
        else if (!GoogleAuth.connected()) "Client ID set hai par login nahi hua: Settings > Google Account > Connect."
        else "Google connected: ${GoogleAuth.email()}. Gmail, Calendar, Drive tools chal rahe hain."

    // ---------------- Gmail ----------------
    private fun hdr(h: JSONArray?, name: String): String {
        if (h == null) return ""
        for (i in 0 until h.length()) { val o = h.optJSONObject(i) ?: continue; if (o.optString("name").equals(name, true)) return o.optString("value") }
        return ""
    }

    fun gmailSearch(q: String, max: Int): String {
        guard()?.let { return it }
        val n = max.coerceIn(1, 10)
        val (c, b) = GoogleAuth.api("GET", "https://gmail.googleapis.com/gmail/v1/users/me/messages?maxResults=$n&q=${enc(q.ifBlank { "in:inbox" })}")
        if (c != 200) return fail(c, b)
        val ids = JSONObject(b).optJSONArray("messages") ?: return "Koi email nahi mili ('${q.ifBlank { "in:inbox" }}')"
        GoogleAuth.token()            // token pehle taza, taake thread ek hi baar refresh na karein
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        try {
            val jobs = (0 until minOf(n, ids.length())).map { i ->
                val id = ids.getJSONObject(i).optString("id")
                pool.submit(java.util.concurrent.Callable<String> {
                    val (c2, b2) = GoogleAuth.api("GET", "https://gmail.googleapis.com/gmail/v1/users/me/messages/$id?format=metadata&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date")
                    if (c2 != 200) "" else {
                        val m = JSONObject(b2)
                        val h = m.optJSONObject("payload")?.optJSONArray("headers")
                        val unread = m.optJSONArray("labelIds")?.toString()?.contains("UNREAD") == true
                        "id=$id" + (if (unread) " [NAYI] " else " ") + hdr(h, "From").take(50) + " | " + hdr(h, "Subject").take(80) + " | " + hdr(h, "Date").take(25) + " | " + m.optString("snippet").take(110)
                    }
                })
            }
            val sb = StringBuilder()
            var k = 0
            for (j in jobs) { val l = try { j.get(25, java.util.concurrent.TimeUnit.SECONDS) } catch (_: Exception) { "" }; if (l.isNotEmpty()) { k++; sb.append(k).append(". ").append(l).append('\n') } }
            return sb.toString().ifBlank { "Koi email nahi mili" }
        } finally { pool.shutdown() }
    }

    private fun bodyText(p: JSONObject?, depth: Int = 0): String {
        if (p == null || depth > 6) return ""
        val mime = p.optString("mimeType")
        val data = p.optJSONObject("body")?.optString("data") ?: ""
        if (mime == "text/plain" && data.isNotEmpty()) return String(Base64.decode(data, Base64.URL_SAFE), Charsets.UTF_8)
        val parts = p.optJSONArray("parts")
        var html = ""
        if (parts != null) for (i in 0 until parts.length()) {
            val t = bodyText(parts.optJSONObject(i), depth + 1)
            if (t.isNotBlank()) return t
        }
        if (mime == "text/html" && data.isNotEmpty()) html = String(Base64.decode(data, Base64.URL_SAFE), Charsets.UTF_8)
        return if (html.isNotEmpty()) html.replace(Regex("(?is)<(script|style).*?</\\1>"), " ").replace(Regex("<[^>]+>"), " ").replace(Regex("&nbsp;"), " ").replace(Regex("\\s+"), " ").trim() else ""
    }

    fun gmailRead(id: String): String {
        guard()?.let { return it }
        if (id.isBlank()) return "email ka id do (gmail_search se milta hai)"
        val (c, b) = GoogleAuth.api("GET", "https://gmail.googleapis.com/gmail/v1/users/me/messages/${enc(id)}?format=full")
        if (c != 200) return fail(c, b)
        val m = JSONObject(b)
        val p = m.optJSONObject("payload")
        val h = p?.optJSONArray("headers")
        val files = ArrayList<String>()
        fun walk(x: JSONObject?, d: Int) { if (x == null || d > 6) return; if (x.optString("filename").isNotEmpty()) files.add(x.optString("filename")); val ps = x.optJSONArray("parts"); if (ps != null) for (i in 0 until ps.length()) walk(ps.optJSONObject(i), d + 1) }
        walk(p, 0)
        return "From: ${hdr(h, "From")}\nTo: ${hdr(h, "To")}\nDate: ${hdr(h, "Date")}\nSubject: ${hdr(h, "Subject")}\nthread_id: ${m.optString("threadId")}\n" +
            (if (files.isNotEmpty()) "Attachments: ${files.take(8).joinToString()}\n" else "") + "\n" + bodyText(p).trim().take(4500)
    }

    private fun mime(to: String, subject: String, body: String): String {
        val subj = "=?UTF-8?B?" + Base64.encodeToString(subject.toByteArray(Charsets.UTF_8), Base64.NO_WRAP) + "?="
        val raw = "To: $to\r\nSubject: $subj\r\nMIME-Version: 1.0\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n" +
            Base64.encodeToString(body.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        return Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    /** Sirf draft banta hai (bheja nahi jata). Bhejne ke liye alag gmail_send(user_confirmed=true). */
    fun gmailDraft(to: String, subject: String, body: String, threadId: String): String {
        guard()?.let { return it }
        if (!Regex("[^@\\s]+@[^@\\s]+\\.[^@\\s]+").containsMatchIn(to)) return "Sahi email address do (to)"
        val msg = JSONObject().put("raw", mime(to, subject, body))
        if (threadId.isNotBlank()) msg.put("threadId", threadId)
        val (c, b) = GoogleAuth.api("POST", "https://gmail.googleapis.com/gmail/v1/users/me/drafts", JSONObject().put("message", msg))
        if (c != 200) return fail(c, b)
        val id = JSONObject(b).optString("id")
        return "DRAFT BANA (bheja nahi gaya). draft_id=$id\nTo: $to\nSubject: $subject\n---\n${body.take(600)}\n---\nUser ko ye draft padh kar sunao. Wo saaf 'haan bhej do' kahe tabhi gmail_send(draft_id=$id, user_confirmed=true) bulao."
    }

    fun gmailSend(draftId: String, confirmed: Boolean): String {
        guard()?.let { return it }
        if (!confirmed) return "Bheja nahi: user ki saaf 'haan' ke baghair email nahi jati. User se poochho, phir user_confirmed=true ke saath bulao."
        if (draftId.isBlank()) return "draft_id do (gmail_draft se milta hai)"
        val (c, b) = GoogleAuth.api("POST", "https://gmail.googleapis.com/gmail/v1/users/me/drafts/send", JSONObject().put("id", draftId))
        if (c != 200) return fail(c, b)
        Mind.record("action", "", "Gmail bheji (draft $draftId)")
        return "Email bhej di gayi."
    }

    // ---------------- Calendar ----------------
    private val rfc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)

    fun calList(days: Int): String {
        guard()?.let { return it }
        val d = days.coerceIn(1, 60)
        val now = Date(); val end = Date(now.time + d * 86_400_000L)
        val (c, b) = GoogleAuth.api("GET", "https://www.googleapis.com/calendar/v3/calendars/primary/events?singleEvents=true&orderBy=startTime&maxResults=25&timeMin=${enc(rfc.format(now))}&timeMax=${enc(rfc.format(end))}")
        if (c != 200) return fail(c, b)
        val a = JSONObject(b).optJSONArray("items") ?: return "Agle $d din mein koi event nahi"
        if (a.length() == 0) return "Agle $d din mein koi event nahi"
        val sb = StringBuilder()
        for (i in 0 until a.length()) {
            val e = a.getJSONObject(i)
            val st = e.optJSONObject("start"); val en = e.optJSONObject("end")
            val s0 = st?.optString("dateTime").orEmpty().ifEmpty { st?.optString("date").orEmpty() }
            val label = try { if (s0.length > 10) dfmt.format(rfc.parse(s0)!!) else s0 + " (poora din)" } catch (_: Exception) { s0 }
            sb.append("- ").append(label).append(": ").append(e.optString("summary", "(bina naam)"))
            if (e.optString("location").isNotBlank()) sb.append(" @ ").append(e.optString("location").take(60))
            sb.append(" (id=").append(e.optString("id")).append(")\n")
        }
        return sb.toString()
    }

    /** start/end: "2026-12-08T15:00" (local waqt) ya "2026-12-08" (poora din). end khali = 1 ghanta. */
    fun calCreate(title: String, start: String, end: String, desc: String, loc: String): String {
        guard()?.let { return it }
        if (title.isBlank() || start.isBlank()) return "title aur start (jaise 2026-12-08T15:00) do"
        val tz = TimeZone.getDefault().id
        val ev = JSONObject().put("summary", title)
        if (desc.isNotBlank()) ev.put("description", desc)
        if (loc.isNotBlank()) ev.put("location", loc)
        try {
            if (start.length <= 10) {
                ev.put("start", JSONObject().put("date", start))
                ev.put("end", JSONObject().put("date", if (end.isBlank()) start else end))
            } else {
                val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US)
                val s = f.parse(start.take(16)) ?: return "start samajh nahi aaya"
                val e = if (end.isBlank()) Date(s.time + 3_600_000L) else (f.parse(end.take(16)) ?: Date(s.time + 3_600_000L))
                val g = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:00", Locale.US)
                ev.put("start", JSONObject().put("dateTime", g.format(s)).put("timeZone", tz))
                ev.put("end", JSONObject().put("dateTime", g.format(e)).put("timeZone", tz))
            }
        } catch (e: Exception) { return "Waqt samajh nahi aaya: $start" }
        val (c, b) = GoogleAuth.api("POST", "https://www.googleapis.com/calendar/v3/calendars/primary/events", ev)
        if (c != 200) return fail(c, b)
        Mind.record("action", "", "Calendar event bana: $title ($start)")
        return "Event ban gaya: $title, $start. ${JSONObject(b).optString("htmlLink")}"
    }

    // ---------------- Drive ----------------
    fun driveSearch(q: String): String {
        guard()?.let { return it }
        val s = q.trim().replace("\\", "\\\\").replace("'", "\\'")
        val query = if (q.contains("mimeType") || q.contains(" contains ")) q else if (s.isEmpty()) "trashed=false" else "(name contains '$s' or fullText contains '$s') and trashed=false"
        val (c, b) = GoogleAuth.api("GET", "https://www.googleapis.com/drive/v3/files?pageSize=10&orderBy=modifiedTime%20desc&fields=files(id,name,mimeType,modifiedTime,webViewLink)&q=${enc(query)}")
        if (c != 200) return fail(c, b)
        val a = JSONObject(b).optJSONArray("files") ?: return "Koi file nahi mili"
        if (a.length() == 0) return "Koi file nahi mili"
        val sb = StringBuilder()
        for (i in 0 until a.length()) { val f = a.getJSONObject(i); sb.append("- ").append(f.optString("name")).append(" | ").append(f.optString("mimeType").substringAfterLast('.').substringAfterLast('/')).append(" | ").append(f.optString("modifiedTime").take(10)).append(" | ").append(f.optString("webViewLink")).append('\n') }
        return sb.toString()
    }
}
