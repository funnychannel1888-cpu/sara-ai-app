package com.sara.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Point
import android.os.Looper
import android.view.WindowManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.ByteArrayOutputStream

class SaraAccessibilityService : AccessibilityService() {
    companion object { @Volatile var inst: SaraAccessibilityService? = null }

    /** read_screen ki list ka ek item (click_index ke liye) */
    private class El(val node: AccessibilityNodeInfo, val r: Rect)
    @Volatile private var els: List<El> = emptyList()
    @Volatile private var elsPkg = ""
    @Volatile private var elsAt = 0L
    @Volatile var lastClickNote = ""
    @Volatile var lastClickPath = ""

    /** Asli screen ka size (navigation bar samet). Pehle bina nav-bar ki unchai li ja rahi thi, isliye neeche ke tap upar lagte the. */
    @Suppress("DEPRECATION")
    fun realSize(): Point {
        val p = Point()
        try { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealSize(p) } catch (e: Exception) { }
        if (p.x <= 0 || p.y <= 0) { val dm = resources.displayMetrics; p.set(dm.widthPixels, dm.heightPixels) }
        return p
    }

    /** Screen mein koi badlav aaya? (click ke baad foran pata chalne ke liye, systemui ke events ginti mein nahi) */
    @Volatile var evCount = 0L
    @Volatile var lastClickLabel = ""
    @Volatile var lastClickCheckable = false

    private var watchDepth = 0
    private fun setWatch(on: Boolean) {
        try {
            val i = serviceInfo ?: return
            i.eventTypes = if (on) (AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED or AccessibilityEvent.TYPE_VIEW_CLICKED)
                           else AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            serviceInfo = i
        } catch (_: Exception) { }
    }

    /** Click/scroll ke dauran badlav ke events chalu, baqi waqt band: bina is ke feed/video wale apps mein hazaron events phone sust kar dete the */
    fun <T> watching(block: () -> T): T {
        synchronized(this) { watchDepth++; if (watchDepth == 1) setWatch(true) }
        try { return block() } finally { synchronized(this) { watchDepth--; if (watchDepth <= 0) { watchDepth = 0; setWatch(false) } } }
    }

    override fun onServiceConnected() { inst = this; setWatch(false) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null) return
        if (e.packageName?.toString() == "com.android.systemui") return
        evCount++
    }
    override fun onInterrupt() {}
    override fun onDestroy() { inst = null; super.onDestroy() }

    fun home() { performGlobalAction(GLOBAL_ACTION_HOME) }

    /** Active window ka root. Kabhi kabhi thodi der null rehta hai, isliye dobara try. */
    private fun root(): AccessibilityNodeInfo? {
        for (i in 0 until 4) {
            val r = if (Build.VERSION.SDK_INT >= 33) getRootInActiveWindow(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID) else rootInActiveWindow
            if (r != null) return r
            try { Thread.sleep(80) } catch (e: Exception) { }
        }
        return null
    }

    fun activePkg(): String = rootInActiveWindow?.packageName?.toString() ?: ""

    /** Screen par lafz dhoondo (system khud dhoondta hai: ek hi IPC): sirf milte items, poori screen nahi. click_index inhi ke numbers se chalta hai. */
    fun find(q: String): String {
        val root = root() ?: return "screen padh nahi paa rahi"
        val rs = realSize()
        val nodes = try { root.findAccessibilityNodeInfosByText(q) } catch (e: Exception) { null } ?: emptyList<AccessibilityNodeInfo>()
        val found = ArrayList<El>()
        val sb = StringBuilder()
        fun add(n: AccessibilityNodeInfo) {
            if (found.size >= 12) return
            if (!n.isVisibleToUser) return
            val r = Rect(); n.getBoundsInScreen(r)
            if (r.width() <= 0 || r.height() <= 0) return
            found.add(El(n, r))
            val kind = when { n.isEditable -> "input"; n.isCheckable -> if (n.isChecked) "chk:ON" else "chk:OFF"; n.isClickable -> "btn"; else -> "" }
            val label = (n.text?.toString() ?: n.contentDescription?.toString() ?: "").take(70).replace('\n', ' ')
            sb.append('#').append(found.size).append(' ').append(if (kind.isNotEmpty()) "[$kind] " else "").append(label)
                .append(" @").append(r.centerX() * 100 / rs.x).append(',').append(r.centerY() * 100 / rs.y).append('\n')
        }
        for (n in nodes) add(n)
        if (found.isEmpty()) {
            // hint / contentDescription / text wali walk fallback (findAccessibilityNodeInfosByText sab jagah nahi dhoondta)
            val ql = q.lowercase()
            var visitedF = 0
            val end = System.currentTimeMillis() + 700L
            fun walk(n: AccessibilityNodeInfo, depth: Int) {
                if (found.size >= 12 || visitedF > 700 || depth > 40 || System.currentTimeMillis() > end) return
                visitedF++
                if (n.isVisibleToUser) {
                    val hint = if (n.isEditable && Build.VERSION.SDK_INT >= 26) n.hintText?.toString() else null
                    val lab = listOfNotNull(n.text?.toString(), n.contentDescription?.toString(), hint).joinToString(" ")
                    if (lab.contains(ql, true)) add(n)
                }
                for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1) }
            }
            try { walk(root, 0) } catch (_: Exception) { }
        }
        els = found
        return if (found.isEmpty()) "'$q' screen par nahi mila (read_screen ya scroll_read se dekho)" else "'$q' ke ${found.size} nateeje:\n$sb"
    }

    /** Label / hint se input field dhoondo aur focus do (ek hi qadam mein, poori screen padhe baghair) */
    fun focusField(field: String): Boolean {
        val root = root() ?: return false
        if (field.isBlank()) return true
        val fl = field.lowercase()
        val list = try { root.findAccessibilityNodeInfosByText(field) } catch (e: Exception) { null } ?: emptyList<AccessibilityNodeInfo>()
        fun tryNode(n: AccessibilityNodeInfo?): Boolean {
            var c: AccessibilityNodeInfo? = n
            var up = 0
            while (up < 4) {
                val cur = c ?: break
                if (cur.isEditable && cur.isVisibleToUser) {
                    cur.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    if (!cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        val r = Rect(); cur.getBoundsInScreen(r)
                        if (r.width() > 0 && r.height() > 0) tapPx(r.centerX().toFloat(), r.centerY().toFloat())
                    }
                    try { Thread.sleep(120) } catch (_: Exception) { }
                    return true
                }
                c = cur.parent; up++
            }
            return false
        }
        for (n in list) if (tryNode(n)) return true
        // label ke bagal mein field (jaise "Email" likha ho aur neeche input): label dabao
        for (n in list) { if (n.isVisibleToUser) { val r = Rect(); n.getBoundsInScreen(r); if (clickNode(n, r, false, false)) return true } }
        // Fallback: poora tree ek baar walk (editable ka hint / contentDescription / text ya uske qareebi label)
        var hit: AccessibilityNodeInfo? = null
        var visitedH = 0
        val end = System.currentTimeMillis() + 700L
        fun walk(x: AccessibilityNodeInfo, depth: Int) {
            if (hit != null || visitedH > 700 || depth > 40 || System.currentTimeMillis() > end) return
            visitedH++
            if (x.isEditable && x.isVisibleToUser && !x.isPassword) {
                val hint = if (Build.VERSION.SDK_INT >= 26) x.hintText?.toString() else null
                val lab = listOfNotNull(x.text?.toString(), x.contentDescription?.toString(), hint).joinToString(" ")
                if (lab.isBlank() || lab.lowercase().contains(fl)) { hit = x; return }
            }
            val lab = listOfNotNull(x.text?.toString(), x.contentDescription?.toString()).joinToString(" ")
            if (lab.contains(fl, true)) {
                var c: AccessibilityNodeInfo? = x
                var up = 0
                while (up < 4) {
                    val cur = c ?: break
                    if (cur.isEditable && cur.isVisibleToUser) { hit = cur; return }
                    c = cur.parent; up++
                }
            }
            for (i in 0 until x.childCount) x.getChild(i)?.let { walk(it, depth + 1) }
        }
        try { walk(root, 0) } catch (_: Exception) { }
        val h = hit
        return h != null && tryNode(h)
    }

    /** Pichli read_screen mein kitne items mile (kam = custom-drawn app) */
    fun elementCount(): Int = els.size

    fun pressKey(k: String): Boolean = when (k.lowercase()) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "lock" -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        "screenshot" -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        "enter" -> submit()
        else -> false
    }

    /** LIVE SCREEN: kuch second tak intezaar karo jab tak screen badle (ya wahi rahe), phir taza screen list (bina screenshot). */
    fun watchScreen(seconds: Int): String {
        val before = snap()
        val ev = evCount
        val ms = seconds.coerceIn(1, 12) * 1000L
        val changed = watching { waitChange(before, ev, ms) }
        val head = if (changed) "(screen badal gayi)\n" else "(screen ${ms / 1000}s tak waisi hi rahi)\n"
        return head + readScreen()
    }

    /** Keyboard ka Enter/Send/Search: pehle IME action, warna screen ka button. */
    fun submit(): Boolean {
        val r = root() ?: return false
        val f = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (f != null && Build.VERSION.SDK_INT >= 30 &&
            f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return true
        for (s in listOf("Send", "Search", "Go", "Done", "Submit")) if (clickText(s, true)) return true
        return false
    }

    // ---- screen reading: numbered list ----
    /** Tez padhai: har node ek binder call hai, bade apps (Chrome, TikTok, WebView) mein hazaron nodes hote hain aur pehle ek minute lag jata tha. Ab nodes aur waqt ki had hai. */
    @Volatile private var visited = 0
    @Volatile private var deadline = 0L
    private fun collect(n: AccessibilityNodeInfo, out: ArrayList<El>, sb: StringBuilder, sw: Int, sh: Int, depth: Int) {
        if (out.size >= 110 || sb.length > 5600 || depth > 45) return
        if (++visited > 1100 || System.currentTimeMillis() > deadline) return
        if (!n.isVisibleToUser) return
        val r = Rect()
        n.getBoundsInScreen(r)
        val onScreen = r.width() > 0 && r.height() > 0 && r.right > 0 && r.bottom > 0 &&
            r.left < sw && r.top < sh
        // poora screen se bahar wala hissa (aur uske bachche) chhod do: tez padhai
        if (!r.isEmpty && (r.right <= 0 || r.bottom <= 0 || r.left >= sw || r.top >= sh)) return
        if (onScreen) {
            val secure = n.isPassword
            val txt = if (secure) null else n.text?.toString()
            val desc = n.contentDescription?.toString()
            val hint = if (n.isEditable && Build.VERSION.SDK_INT >= 26) n.hintText?.toString() else null
            var label: String? = null
            var kind = ""
            if (secure) {
                kind = "input"
                label = "(secure field, type nahi karungi)"
            } else if (n.isEditable) {
                kind = if (n.isFocused) "input:FOCUS" else "input"
                label = if (!txt.isNullOrBlank() && !n.isShowingHintText) txt else "(khali) " + (hint ?: desc ?: "")
            } else if (!txt.isNullOrBlank()) label = txt
            else if (!desc.isNullOrBlank()) label = desc
            if (label != null) {
                if (kind.isEmpty()) kind = when {
                    n.isCheckable -> if (n.isChecked) "chk:ON" else "chk:OFF"
                    n.isClickable -> "btn"
                    n.isScrollable -> "scroll"
                    else -> ""
                }
                out.add(El(n, r))
                val cx = ((r.centerX().toFloat() / sw) * 100).toInt()
                val cy = ((r.centerY().toFloat() / sh) * 100).toInt()
                sb.append('#').append(out.size).append(' ')
                if (kind.isNotEmpty()) sb.append('[').append(kind).append("] ")
                sb.append(label.take(85).replace('\n', ' ')).append(" @").append(cx).append(',').append(cy).append('\n')
            } else if (n.isClickable && n.childCount == 0) {
                out.add(El(n, r))
                val id = n.viewIdResourceName?.substringAfterLast('/') ?: "item"
                val cx = ((r.centerX().toFloat() / sw) * 100).toInt()
                val cy = ((r.centerY().toFloat() / sh) * 100).toInt()
                sb.append('#').append(out.size).append(" [btn] ").append(id).append(" @").append(cx).append(',').append(cy).append('\n')
            }
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { collect(it, out, sb, sw, sh, depth + 1) }
    }

    fun readScreen(): String {
        val root = root() ?: return "screen padh nahi paa rahi (koi window active nahi, phone lock to nahi?)"
        val pkg = root.packageName?.toString() ?: ""
        if (Privacy.blocked(pkg)) {
            els = emptyList()
            Privacy.log("blocked", pkg)
            return "Ye app ($pkg) protected hai (bank / payment / password). SARA ise nahi padhegi. User khud kare."
        }
        Privacy.log("read_screen", pkg)
        val rs = realSize()
        val out = ArrayList<El>()
        val sb = StringBuilder("app: $pkg\n(@x,y = screen par jagah, percent mein; [input:FOCUS] = abhi likha ja raha field)\n")
        visited = 0
        deadline = System.currentTimeMillis() + 1800L
        collect(root, out, sb, rs.x, rs.y, 0)
        if (visited > 1100 || System.currentTimeMillis() > deadline || out.size >= 110) sb.append("(screen bahut bari thi, upar ka hissa padha; baqi ke liye find_on_screen(text) ya scroll_read use karo)\n")
        els = out
        elsPkg = pkg
        elsAt = System.currentTimeMillis()
        if (out.size < 4) sb.append("(bahut kam items mile: ye app custom-drawn lagti hai. Button chunne ke liye click_visual(description) use karo)\n")
        return sb.toString().take(7200)
    }

    // ---- typing (tez: focus ke baad foran, lambe text ke liye paste, aur sach mein check) ----
    @Volatile var lastTypeNote = ""

    fun typeText(t: String, replace: Boolean = false): Boolean {
        lastTypeNote = ""
        val startRoot = root()
        if (startRoot == null) { lastTypeNote = "screen root nahi mila (app band ya phone lock?)"; return false }
        var n: AccessibilityNodeInfo? = startRoot.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (n == null || !n.isEditable) n = bestEditable(startRoot)
        if (n == null) { lastTypeNote = "koi editable input field nahi mila"; return false }
        if (n.isPassword) { lastTypeNote = "ye password field hai — yahan type nahi karungi"; return false }
        if (!n.isFocused) {
            n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            // focus milte hi aage barho (pehle hamesha 300ms ruk jati thi)
            var w = 0
            while (w < 6) {
                try { Thread.sleep(45) } catch (_: Exception) { }
                n.refresh()
                if (n.isFocused) break
                w++
            }
            if (!n.isFocused) {
                // focus nahi mila: field ke beech mein asli tap, phir refresh
                val r = Rect(); n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) {
                    tapPx(r.centerX().toFloat(), r.centerY().toFloat())
                    try { Thread.sleep(150) } catch (_: Exception) { }
                }
                val r2 = root()
                val f2 = r2?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (f2 != null && f2.isEditable && !f2.isPassword) n = f2 else n?.refresh()
            }
        }
        val node: AccessibilityNodeInfo = n ?: return false
        val showing = node.isShowingHintText
        val cur = if (!replace && node.text != null && !showing) node.text.toString() else ""
        val wanted = cur + t
        val probeTxt = t.take(24)
        // bahut lamba text: paste ek jhatke mein hota hai, SET_TEXT kai apps mein atak jata hai
        if (t.length > 700 && pasteInto(node, t, replace, showing)) {
            try { Thread.sleep(90) } catch (_: Exception) { }
            node.refresh()
            val now = if (node.isShowingHintText) "" else (node.text?.toString() ?: "")
            if (now.contains(probeTxt) || now == wanted || node.text == null) { lastTypeNote = "paste se likha"; return true }
        }
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, wanted)
        val set = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
        if (set) {
            try { Thread.sleep(70) } catch (_: Exception) { }
            node.refresh()
            val now = if (node.isShowingHintText) "" else (node.text?.toString() ?: "")
            if (now.contains(probeTxt) || now == wanted) { lastTypeNote = "SET_TEXT se likha"; return true }
            try { Thread.sleep(140) } catch (_: Exception) { }
            node.refresh()
            val now2 = if (node.isShowingHintText) "" else (node.text?.toString() ?: "")
            if (now2.contains(probeTxt) || now2 == wanted) { lastTypeNote = "SET_TEXT se likha (thoda late)"; return true }
        }
        if (pasteInto(node, t, replace, showing)) {
            try { Thread.sleep(110) } catch (_: Exception) { }
            node.refresh()
            val now3 = if (node.isShowingHintText) "" else (node.text?.toString() ?: "")
            if (now3.contains(probeTxt) || now3 == wanted || node.text == null) { lastTypeNote = "paste se likha"; return true }
            lastTypeNote = "paste bheja par field mein text nazar nahi aaya"
            return false
        }
        lastTypeNote = "app ne text nahi liya (SET_TEXT aur paste dono fail)"
        return false
    }

    private fun pasteInto(n: AccessibilityNodeInfo, t: String, replace: Boolean, showing: Boolean): Boolean = try {
        val len = if (showing) 0 else (n.text?.length ?: 0)
        val sel = Bundle()
        sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, if (replace) 0 else len)
        sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("sara", t))
        n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    } catch (e: Exception) { false }

    private fun bestEditable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestTop = -1
        fun walk(x: AccessibilityNodeInfo) {
            if (x.isEditable && x.isVisibleToUser && !x.isPassword) {
                val r = Rect(); x.getBoundsInScreen(r)
                if (r.top > bestTop) { bestTop = r.top; best = x }
            }
            for (i in 0 until x.childCount) x.getChild(i)?.let { walk(it) }
        }
        walk(n)
        return best
    }

    // ---- clicking ----
    private fun matches(n: AccessibilityNodeInfo, t: String): Int {
        val a = n.text?.toString() ?: ""
        val d = n.contentDescription?.toString() ?: ""
        return when {
            a.equals(t, true) || d.equals(t, true) -> 2
            a.contains(t, true) || d.contains(t, true) -> 1
            else -> 0
        }
    }

    private fun findText(n: AccessibilityNodeInfo, t: String, skipEditable: Boolean, depth: Int,
                         best: Array<AccessibilityNodeInfo?>, score: IntArray) {
        if (depth > 40) return
        if (n.isVisibleToUser && !(skipEditable && n.isEditable)) {
            val m = matches(n, t)
            if (m > score[0]) { score[0] = m; best[0] = n }
        }
        if (score[0] == 2) return
        for (i in 0 until n.childCount) n.getChild(i)?.let { findText(it, t, skipEditable, depth + 1, best, score) }
    }

    private fun locate(t: String, skipEditable: Boolean): AccessibilityNodeInfo? {
        val root = root() ?: return null
        val best = arrayOfNulls<AccessibilityNodeInfo>(1)
        val score = intArrayOf(0)
        findText(root, t, skipEditable, 0, best, score)
        return best[0]
    }

    fun clickText(t: String, skipEditable: Boolean = false, force: Boolean = false): Boolean {
        val n = locate(t, skipEditable)
        if (n == null) { lastClickNote = "'$t' naam ka item screen par nahi mila (read_screen se sahi naam dekho)"; return false }
        if (Privacy.blocked(activePkg())) { lastClickNote = "protected app"; return false }
        val r = Rect(); n.getBoundsInScreen(r)
        lastClickLabel = (n.text?.toString() ?: n.contentDescription?.toString() ?: t)
        lastClickCheckable = n.isCheckable
        return clickNode(n, r, false, force)
    }

    fun clickFirstText(vararg labels: String): Boolean {
        for (l in labels) if (clickText(l, true)) return true
        return false
    }

    /** Search results mein naam wala item (search field ko dobara nahi dabata). */
    fun clickSearchResult(q: String): Boolean {
        val root = root() ?: return false
        fun find(n: AccessibilityNodeInfo, d: Int): AccessibilityNodeInfo? {
            if (d > 40 || !n.isVisibleToUser) return null
            val label = listOfNotNull(n.text, n.contentDescription).joinToString(" ")
            if (!n.isEditable && label.contains(q, true)) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { c -> find(c, d + 1)?.let { return it } }
            return null
        }
        val n = find(root, 0) ?: return false
        val r = Rect(); n.getBoundsInScreen(r)
        return clickNode(n, r, false, false)
    }

    fun longClickText(t: String): Boolean {
        val n = locate(t, false)
        if (n == null) { lastClickNote = "'$t' naam ka item screen par nahi mila"; return false }
        val r = Rect(); n.getBoundsInScreen(r)
        return clickNode(n, r, true, true)
    }

    fun clickIndex(i: Int, force: Boolean = false): Boolean {
        val e = els.getOrNull(i - 1)
        if (e == null) { lastClickNote = "#$i number list mein nahi hai, pehle read_screen karo"; return false }
        if (System.currentTimeMillis() - elsAt > 45_000L) { lastClickNote = "list purani ho gayi, read_screen dobara karo"; return false }
        val cur = activePkg()
        if (cur.isNotEmpty() && elsPkg.isNotEmpty() && cur != elsPkg) { lastClickNote = "app badal gayi ($elsPkg se $cur), read_screen dobara karo"; return false }
        if (Privacy.blocked(cur)) { lastClickNote = "protected app"; return false }
        if (!e.node.refresh()) { lastClickNote = "ye item ab screen par nahi hai, read_screen dobara karo"; return false }
        lastClickLabel = (e.node.text?.toString() ?: e.node.contentDescription?.toString() ?: "")
        lastClickCheckable = e.node.isCheckable
        return clickNode(e.node, e.r, false, force)
    }

    /** Sirf wahi node (ya uska chhota parent) jo sach mein usi button ka hissa ho; warna asli ungli jaisa tap. */
    private fun clickNode(n: AccessibilityNodeInfo, old: Rect, long: Boolean, force: Boolean): Boolean {
        val valid = n.refresh()
        val r = Rect()
        n.getBoundsInScreen(r)
        val u = if (valid && !r.isEmpty) r else old
        val nodeArea = maxOf(1L, u.width().toLong() * u.height())
        val act = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        if (!force) {
            var c: AccessibilityNodeInfo? = n
            var hops = 0
            while (c != null && hops < 4) {
                val ok = if (long) c.isLongClickable else c.isClickable
                if (ok) {
                    val cr = Rect()
                    c.getBoundsInScreen(cr)
                    val area = cr.width().toLong() * cr.height()
                    if (cr.contains(u.centerX(), u.centerY()) && area <= nodeArea * 6L && c.performAction(act)) {
                        lastClickPath = "action"
                        return true
                    }
                    break   // bada container mila: uske click par bharosa nahi
                }
                c = c.parent
                hops++
            }
        }
        lastClickPath = "gesture"
        val x = u.centerX().toFloat()
        val y = u.centerY().toFloat()
        val ok = if (long) gesture(Path().apply { moveTo(x, y) }, 700) else tapPx(x, y)
        if (!ok) lastClickNote = "ungli-tap poora nahi hua"
        return ok
    }

    // ---- gestures ----
    /** Gesture bhej kar uske poore hone ka intezaar (worker thread par). */
    private fun gesture(p: Path, ms: Long): Boolean {
        val latch = CountDownLatch(1)
        var completed = false
        val cb = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { completed = true; latch.countDown() }
            override fun onCancelled(g: GestureDescription?) { latch.countDown() }
        }
        val onMain = Looper.myLooper() == Looper.getMainLooper()
        val sent = dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, ms)).build(), if (onMain) null else cb, null)
        if (!sent) return false
        if (onMain) return true
        latch.await(ms + 1500L, TimeUnit.MILLISECONDS)
        return completed
    }

    fun tapPx(x: Float, y: Float): Boolean = gesture(Path().apply { moveTo(x, y) }, 90)

    fun tap(xp: Float, yp: Float): Boolean {
        if (Privacy.blocked(activePkg())) { lastClickNote = "protected app"; return false }
        val rs = realSize()
        return tapPx(rs.x * xp, rs.y * yp)
    }

    // ---- verification: kya screen sach mein badli? ----
    class Snap(val sig: Int, val thumb: IntArray?)

    fun accSig(): Int {
        val root = rootInActiveWindow ?: return 0
        var h = (root.packageName?.toString() ?: "").hashCode()
        var count = 0
        fun walk(n: AccessibilityNodeInfo, d: Int) {
            if (d > 25 || count > 300 || !n.isVisibleToUser) return
            count++
            h = h * 31 + (n.text?.toString() ?: "").hashCode()
            h = h * 31 + (n.contentDescription?.toString() ?: "").hashCode()
            if (n.isChecked) h += 7
            if (n.isSelected) h += 13
            if (n.isFocused) h += 17
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, d + 1) }
        }
        walk(root, 0)
        return h * 31 + count
    }

    /** 24x48 chhoti tasveer (sirf is baat ki jaanch ke liye ke screen badli; kahin bheji nahi jati). */
    fun thumb(): IntArray? {
        if (Build.VERSION.SDK_INT < 30 || !Store.b("vision", true)) return null
        val latch = CountDownLatch(1)
        val res = arrayOfNulls<IntArray>(1)
        screenshotRaw { bmp ->
            if (bmp != null) {
                try {
                    val sm = Bitmap.createScaledBitmap(bmp, 24, 48, true)
                    val px = IntArray(24 * 48)
                    sm.getPixels(px, 0, 24, 0, 0, 24, 48)
                    res[0] = IntArray(px.size) { val c = px[it]; (((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)) / 3 }
                } catch (e: Exception) { }
            }
            latch.countDown()
        }
        latch.await(3, TimeUnit.SECONDS)
        return res[0]
    }

    fun snap(): Snap = Snap(accSig(), thumb())
    fun snapFast(): Snap = Snap(accSig(), null)

    fun changed(a: Snap, b: Snap): Boolean {
        if (a.sig != b.sig) return true
        val x = a.thumb
        val y = b.thumb
        if (x != null && y != null && x.size == y.size) {
            var d = 0L
            for (i in x.indices) d += Math.abs(x[i] - y[i])
            return d.toDouble() / (x.size * 255.0) > 0.012
        }
        return false
    }

    /**
     * Click ke baad badlav ka intezaar: accessibility event aate hi (aur tree sach mein badli ho to) foran true.
     * Pehle har baar 1 second so kar do screenshot lete the; ab aam taur par 150-300ms mein jawab.
     */
    fun waitChange(before: Snap, evBefore: Long, maxMs: Long): Boolean {
        val end = System.currentTimeMillis() + maxMs
        var seen = evBefore
        while (System.currentTimeMillis() < end) {
            if (evCount != seen) {
                seen = evCount
                try { Thread.sleep(70) } catch (e: Exception) { }   // content thehre
                if (accSig() != before.sig) return true
            }
            try { Thread.sleep(40) } catch (e: Exception) { }
        }
        if (accSig() != before.sig) return true
        // custom-drawn apps: tree nahi badalta, chhoti tasveer se dekho
        if (before.thumb != null) { val a = Snap(0, thumb()); return changed(Snap(0, before.thumb), a) }
        return false
    }

    /** Ungli ki direction: up = neeche ka content / agla reel */
    fun swipe(dir: String): Boolean {
        val rs = realSize()
        val w = rs.x.toFloat()
        val h = rs.y.toFloat()
        val p = Path()
        when (dir.lowercase()) {
            "up" -> { p.moveTo(w / 2f, h * 0.75f); p.lineTo(w / 2f, h * 0.25f) }
            "down" -> { p.moveTo(w / 2f, h * 0.25f); p.lineTo(w / 2f, h * 0.75f) }
            "left" -> { p.moveTo(w * 0.8f, h / 2f); p.lineTo(w * 0.2f, h / 2f) }
            "right" -> { p.moveTo(w * 0.2f, h / 2f); p.lineTo(w * 0.8f, h / 2f) }
            else -> return false
        }
        return gesture(p, 220)
    }

    /** direction = jis taraf ka content dekhna hai (down = neeche ka content) */
    fun scroll(dir: String): Boolean {
        val d = dir.lowercase()
        val n = root()?.let { bigScrollable(it) }
        if (n != null) {
            val ok = when (d) {
                "up" -> n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                "left" -> n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id)
                "right" -> n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id)
                else -> n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            }
            if (ok) return true
        }
        return swipe(when (d) { "up" -> "down"; "left" -> "right"; "right" -> "left"; else -> "up" })
    }

    private fun bigScrollable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        fun walk(x: AccessibilityNodeInfo, depth: Int) {
            if (depth > 40) return
            if (x.isScrollable && x.isVisibleToUser) {
                val r = Rect(); x.getBoundsInScreen(r)
                val a = r.width() * r.height()
                if (a > bestArea) { bestArea = a; best = x }
            }
            for (i in 0 until x.childCount) x.getChild(i)?.let { walk(it, depth + 1) }
        }
        walk(n, 0)
        return best
    }

    /** Poora screenshot (Bitmap). Protected app / Privacy Lock par kabhi nahi. */
    fun screenshotRaw(cb: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30 || Privacy.locked() || Privacy.blocked(activePkg())) { cb(null); return }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    try {
                        val hw = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)!!
                        val bmp = hw.copy(Bitmap.Config.ARGB_8888, false)
                        r.hardwareBuffer.close()
                        cb(bmp)
                    } catch (e: Exception) { cb(null) }
                }
                override fun onFailure(code: Int) { cb(null) }
            })
        } catch (e: Exception) { cb(null) }
    }

    /** Screenshot JPEG bytes (agent / click_visual ke liye). Fail par null. */
    fun screenshotBytes(width: Int = 720, quality: Int = 60, cb: (ByteArray?) -> Unit) {
        screenshotRaw { bmp ->
            if (bmp == null) cb(null)
            else try {
                val sm = Bitmap.createScaledBitmap(bmp, width, bmp.height * width / bmp.width, true)
                val os = ByteArrayOutputStream()
                sm.compress(Bitmap.CompressFormat.JPEG, quality, os)
                cb(os.toByteArray())
            } catch (e: Exception) { cb(null) }
        }
    }

    // ---- screenshot -> Gemini Live ----
    fun screenshot(done: (String) -> Unit) {
        Privacy.log("analyze_screen", activePkg())
        screenshotBytes(900, 70) { b ->
            if (b != null) { Brain.gl?.sendImage(b); done("screenshot bhej diya, ab usse dekhkar batao") }
            else done(readScreen())
        }
    }
}
