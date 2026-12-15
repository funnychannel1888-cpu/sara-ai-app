package com.sara.assistant

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Store {
    private lateinit var ctx: Context
    private lateinit var p: SharedPreferences

    fun init(c: Context) { ctx = c.applicationContext; p = ctx.getSharedPreferences("sara", Context.MODE_PRIVATE) }
    /** Ye key-names disk par plain nahi rakhe jate: Android Keystore (AES-GCM) mein encrypt */
    private val secretKeys = setOf("key", "or_key", "x_key", "key_extra")
    private val secretCache = java.util.concurrent.ConcurrentHashMap<String, String>()   // Keystore har baar nahi (dheema), ek baar decrypt phir yaad

    fun s(k: String, d: String = ""): String {
        if (k in secretKeys) {
            secretCache[k]?.let { return it }
            val v = GVault.read("sec_$k")
            if (v != null) { secretCache[k] = v; return v }
            val old = p.getString(k, "") ?: ""
            if (old.isNotEmpty()) {            // purani plain key: ek baar encrypt karke plain mita do
                if (GVault.save("sec_$k", old)) p.edit().remove(k).apply()
                secretCache[k] = old
                return old
            }
            return d
        }
        return p.getString(k, d) ?: d
    }
    fun i(k: String, d: Int = 0): Int = p.getInt(k, d)
    fun b(k: String, d: Boolean = false): Boolean = p.getBoolean(k, d)
    fun put(k: String, v: Any) {
        if (k in secretKeys && v is String) {
            if (GVault.save("sec_$k", v)) { p.edit().remove(k).apply(); if (v.isEmpty()) secretCache.remove(k) else secretCache[k] = v; return }   // Keystore na chale to neeche purana raasta
        }
        val e = p.edit()
        when (v) { is String -> e.putString(k, v); is Int -> e.putInt(k, v); is Boolean -> e.putBoolean(k, v) }
        e.apply()
    }

    fun dir(): File = ctx.filesDir
    private fun file(n: String) = File(ctx.filesDir, n)
    private fun load(n: String): JSONArray = try { JSONArray(file(n).readText()) } catch (e: Exception) { JSONArray() }
    private fun save(n: String, a: JSONArray) { file(n).writeText(a.toString()) }

    fun facts(): List<String> { val a = load("memory.json"); return (0 until a.length()).map { a.getString(it) } }
    fun addFact(t: String) { if (t.isBlank()) return; val a = load("memory.json"); a.put(t.trim()); save("memory.json", a) }
    fun delFact(i: Int) { val l = facts().toMutableList(); if (i in l.indices) l.removeAt(i); save("memory.json", JSONArray(l)) }

    fun chats(): JSONArray = load("chats.json")
    fun chatCount(): Int { val a = chats(); var n = 0; for (i in 0 until a.length()) if (a.getJSONObject(i).getJSONArray("msgs").length() > 0) n++; return n }
    fun newChat(): Int {
        val a = chats()
        a.put(JSONObject().put("time", System.currentTimeMillis()).put("title", "New chat").put("msgs", JSONArray()))
        save("chats.json", a); return a.length() - 1
    }
    fun addMsg(idx: Int, role: String, text: String) {
        val a = chats(); val c = a.optJSONObject(idx) ?: return
        val m = c.getJSONArray("msgs")
        m.put(JSONObject().put("r", role).put("t", text).put("ts", System.currentTimeMillis()))
        if (role == "u" && c.optString("title") == "New chat") c.put("title", text.take(40))
        save("chats.json", a)
    }
    fun delChat(idx: Int) {
        val a = chats(); val n = JSONArray()
        for (i in 0 until a.length()) if (i != idx) n.put(a.get(i))
        save("chats.json", n)
    }
    @Synchronized fun queueIncoming(line: String) {
        if (line.isBlank()) return
        val a = load("inbox.json")
        a.put(line.take(1000))
        while (a.length() > 20) a.remove(0)
        save("inbox.json", a)
    }

    @Synchronized fun drainIncoming(): List<String> {
        val a = load("inbox.json")
        val out = (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
        file("inbox.json").delete()
        return out
    }

    @Synchronized fun clearIncoming() { file("inbox.json").delete() }

    fun clearMemory() {
        file("memory.json").delete()
        file("chats.json").delete()
        file("inbox.json").delete()
        file("journal.json").delete()
        file("wa_hist.json").delete()
        try { WaAuto.clearHistory() } catch (_: Throwable) { }
        try { Mind.clear() } catch (_: Throwable) { }
    }
    fun bytes(): Long = file("memory.json").length() + file("chats.json").length() + file("journal.json").length() + file("tasks.json").length()
    fun resetAll() {
        try { Mind.clear() } catch (_: Throwable) { }
        p.edit().clear().apply()
        listOf("memory.json", "chats.json", "inbox.json", "avatar.png", "chars.json", "wa.json", "wa_hist.json", "mind.db", "crash.log", "journal.json", "tasks.json").forEach { file(it).delete() }
        File(ctx.filesDir, "characters").deleteRecursively()
    }
}
