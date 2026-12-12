package com.sara.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Asli native Android app (Kotlin + Views, jaise video editor) banana:
 *   plan -> research -> contract -> har file ki poori coding -> free static check (R.id / R.layout ... ) ->
 *   Termux mein gradle build (background + log) -> compile errors khud parh kar file theek -> dobara build -> APK Downloads mein.
 * fix_native_app: naya feature / bug / crash (app ki crash file Downloads se parhi jati hai) usi project mein theek.
 */
object NativeApps {
    private val baseDeps = listOf(
        "androidx.core:core-ktx:1.13.1", "androidx.appcompat:appcompat:1.7.0", "com.google.android.material:material:1.12.0",
        "androidx.constraintlayout:constraintlayout:2.1.4", "androidx.recyclerview:recyclerview:1.3.2")
    private val depRe = Regex("[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+")
    private const val MAXROUNDS = 8

    private val CODER = """You are a senior Android engineer. You write COMPLETE Kotlin / XML code that COMPILES on the first try with: AGP 8.5.2, Kotlin 1.9.24, compileSdk 34, minSdk 26, plain Android Views.
HARD RULES:
- Output ONLY the requested file, raw text, no markdown fences, no explanation.
- Never write placeholders, TODO, "...", "implement later". Every function has a real working body. Every button/menu really works.
- NO Jetpack Compose, NO kapt/ksp/Room/Hilt/DataBinding/ViewBinding/Navigation-safeargs. Use findViewById, AppCompatActivity, RecyclerView, SharedPreferences/JSON files/SQLiteOpenHelper.
- The Kotlin package line must exactly match the folder (given in the file path). Import everything you use (R is in the app package: import PKG.R is NOT needed because same package; for other packages import explicitly).
- Resources: every R.id.x / R.layout.x / R.string.x / R.drawable.x / R.color.x you use must be defined in a file of this project (see CONTRACT). Use android:id="@+id/name" in layouts. Never use ids not defined.
- The theme @style/SaraTheme (parent Theme.MaterialComponents.DayNight.NoActionBar), colours @color/sara_primary @color/sara_bg @color/sara_text, string @string/app_name and drawable @drawable/sara_icon ALREADY exist. Never define a style named SaraTheme, any colour starting with sara_, or the string app_name. Use them freely.
- Manifest: android:icon="@drawable/sara_icon", android:label="@string/app_name", android:theme="@style/SaraTheme", launcher activity with android:exported="true", declare every activity/service and every permission used. Use android:requestLegacyExternalStorage="true" only if needed.
- Runtime permissions and file pickers: use ActivityResultContracts (registerForActivityResult), never startActivityForResult. Media: MediaStore / SAF Uris; copy picked Uris to cacheDir when a file path is needed.
- Long work (export, encode, convert) runs on a background thread/executor, UI updates via runOnUiThread; show progress.
- Libraries only from the dependency list given in the contract; use their APIs exactly as in that version (androidx.media3 1.3.1: ExoPlayer, PlayerView, Transformer, EditedMediaItem, Effects, Presentation, ...).
- NEVER set showText on Switch/SwitchCompat/SwitchMaterial (app:showText / android:showText / .showText = true) and never leave text null on any widget: that crashes at startup with a StaticLayout NullPointerException. Give every TextView/Button/Switch a real non-null text. - Handle null/empty/error cases with Toast or dialog; never let the app crash on normal use. NEVER use `!!` or lateinit for views/players; use findViewById<T> into nullable/`val` fields in onCreate AFTER setContentView; wrap risky startup work (player/codec/permission-dependent init) in try/catch and show a Toast on failure; every id in findViewById must exist in the layout that this Activity sets with setContentView. The launcher Activity must start without needing any permission or file.
- DESIGN KIT (already in the project, never redefine): colours @color/sara_primary sara_bg sara_text sara_surface sara_muted sara_accent sara_danger sara_stroke; drawables @drawable/sara_card (rounded surface card), sara_input (rounded input background), sara_chip, sara_circle; styles Sara.Title, Sara.Subtitle, Sara.Body, Sara.Caption (style="@style/Sara.Title" on TextView), Sara.Button (filled, on com.google.android.material.button.MaterialButton), Sara.ButtonOutline; dimens @dimen/sara_pad (16dp), @dimen/sara_gap (8dp), @dimen/sara_radius (16dp).
- LOOK: every screen has root background @color/sara_bg, 16dp padding, one title row (Sara.Title), content in cards (android:background="@drawable/sara_card", 16dp inner padding, 12dp margin), one clear primary action (MaterialButton with Sara.Button), inputs with @drawable/sara_input and 48dp height, lists in RecyclerView whose item layout is a card, an empty-state TextView ("nothing here yet" + what to do) for every list, progress indicator for slow work. Same spacing and style on all screens. Touch targets at least 48dp. For icons use emoji or text on buttons; do NOT hand-write vector drawables (invalid pathData breaks the build).
- Wire everything: every view that matters has a click listener or is read in code; every Activity you start is declared in the manifest; every screen is reachable from the launcher screen; RecyclerView always gets layoutManager + adapter; register ActivityResult launchers as class properties (before STARTED)."""

    // ---------------- paths / ids ----------------
    fun idOf(name: String): String {
        var c = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(20)
        if (c.isEmpty()) c = "app"
        if (c[0].isDigit()) c = "a$c"
        return c
    }
    private fun pkg(id: String) = "com.sara.gen.nat_$id"
    private fun pkgPath(id: String) = pkg(id).replace('.', '/')
    private fun dir(ctx: Context, id: String) = File(File(ctx.filesDir, "native_apps"), id)
    private fun home() = "/data/data/com.termux/files/home"

    private fun pathOk(p: String, id: String): Boolean =
        p == "app/src/main/AndroidManifest.xml" ||
            Regex("app/src/main/java/${Regex.escape(pkgPath(id))}/[A-Za-z0-9_/]+\\.kt").matches(p) ||
            Regex("app/src/main/res/(layout|values|drawable|menu|xml|anim|color)/[a-z0-9_]+\\.xml").matches(p)

    private fun readAll(ctx: Context, id: String): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        val r = dir(ctx, id)
        r.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach { f ->
            val rel = f.relativeTo(r).path.replace('\\', '/')
            if (rel.startsWith("app/src/") && (rel.endsWith(".kt") || rel.endsWith(".xml"))) out[rel] = f.readText(Charsets.UTF_8)
        }
        return out
    }

    private fun write(ctx: Context, id: String, rel: String, text: String) {
        val f = File(dir(ctx, id), rel); f.parentFile?.mkdirs(); f.writeText(text, Charsets.UTF_8)
        Work.add("code", "$id/$rel", text.take(1200))
    }

    // ---------------- skeleton (hum khud likhte hain, LLM nahi) ----------------
    private fun skeleton(ctx: Context, id: String, title: String, deps: List<String>, palette: JSONObject? = null) {
        val p = pkg(id)
        write(ctx, id, "settings.gradle.kts", "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\n" +
            "dependencyResolutionManagement { repositories { google(); mavenCentral() } }\nrootProject.name = \"$id\"\ninclude(\":app\")\n")
        write(ctx, id, "build.gradle.kts", "plugins {\n    id(\"com.android.application\") version \"8.5.2\" apply false\n" +
            "    id(\"org.jetbrains.kotlin.android\") version \"1.9.24\" apply false\n}\n")
        write(ctx, id, "gradle.properties", "org.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8\nandroid.useAndroidX=true\nandroid.nonTransitiveRClass=true\nkotlin.code.style=official\n")
        val all = (baseDeps + deps).distinct()
        write(ctx, id, "app/build.gradle.kts", "plugins {\n    id(\"com.android.application\")\n    id(\"org.jetbrains.kotlin.android\")\n}\n" +
            "android {\n    namespace = \"$p\"\n    compileSdk = 34\n    defaultConfig {\n        applicationId = \"$p\"\n        minSdk = 26\n        targetSdk = 34\n        versionCode = 1\n        versionName = \"1.0\"\n    }\n" +
            "    compileOptions {\n        sourceCompatibility = JavaVersion.VERSION_17\n        targetCompatibility = JavaVersion.VERSION_17\n    }\n" +
            "    kotlinOptions { jvmTarget = \"17\" }\n    packaging { resources { excludes += \"/META-INF/{AL2.0,LGPL2.1}\" } }\n}\n" +
            "dependencies {\n" + all.joinToString("\n") { "    implementation(\"$it\")" } + "\n}\n")
        designKit(ctx, id, title, palette)
        write(ctx, id, "app/src/main/java/${pkgPath(id)}/SaraCrash.kt", crashKt(id))
        write(ctx, id, "app/src/main/java/${pkgPath(id)}/SaraApp.kt", appKt(id))
    }

    // ---------------- design kit (hum khud likhte hain: sab apps ek jaise khoobsurat aur build-safe) ----------------
    private fun hex(pal: JSONObject?, key: String, def: String): String {
        val v = pal?.optString(key, "")?.trim() ?: ""
        return if (Regex("#[0-9A-Fa-f]{6}").matches(v)) v.uppercase() else def
    }

    private fun lum(h: String): Double {
        val r = h.substring(1, 3).toInt(16) / 255.0; val g = h.substring(3, 5).toInt(16) / 255.0; val b = h.substring(5, 7).toInt(16) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun designKit(ctx: Context, id: String, title: String, pal: JSONObject?) {
        val primary = hex(pal, "primary", "#7C5CFF"); val bg = hex(pal, "bg", "#0F0C1D"); val surface = hex(pal, "surface", "#1A1630")
        val text = hex(pal, "text", "#F2F0FF"); val muted = hex(pal, "muted", "#9A94B8"); val accent = hex(pal, "accent", "#22D3EE"); val danger = hex(pal, "danger", "#EF4444")
        // padhne layak: text aur bg ka farq kam ho to default dark
        val ok = Math.abs(lum(bg) - lum(text)) > 0.4 && Math.abs(lum(surface) - lum(text)) > 0.3
        val cols = if (ok) listOf(bg, surface, text, muted) else listOf("#0F0C1D", "#1A1630", "#F2F0FF", "#9A94B8")
        val b2 = cols[0]; val s2 = cols[1]; val t2 = cols[2]; val m2 = cols[3]
        val lightBg = lum(b2) > 0.6
        val onPrimary = if (lum(primary) > 0.6) "#111111" else "#FFFFFF"
        val stroke = if (lightBg) "#1F000000" else "#33FFFFFF"
        val name = title.replace("&", "&amp;").replace("<", "").replace("'", "\\'")
        write(ctx, id, "app/src/main/res/values/sara_theme.xml", """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="sara_primary">$primary</color>
    <color name="sara_bg">$b2</color>
    <color name="sara_text">$t2</color>
    <color name="sara_surface">$s2</color>
    <color name="sara_muted">$m2</color>
    <color name="sara_accent">$accent</color>
    <color name="sara_danger">$danger</color>
    <color name="sara_stroke">$stroke</color>
    <color name="sara_on_primary">$onPrimary</color>
    <string name="app_name">$name</string>
    <dimen name="sara_pad">16dp</dimen>
    <dimen name="sara_gap">8dp</dimen>
    <dimen name="sara_radius">16dp</dimen>
    <style name="SaraTheme" parent="Theme.MaterialComponents.DayNight.NoActionBar">
        <item name="colorPrimary">@color/sara_primary</item>
        <item name="colorOnPrimary">@color/sara_on_primary</item>
        <item name="colorSecondary">@color/sara_accent</item>
        <item name="colorSurface">@color/sara_surface</item>
        <item name="colorOnSurface">@color/sara_text</item>
        <item name="colorError">@color/sara_danger</item>
        <item name="android:colorBackground">@color/sara_bg</item>
        <item name="android:windowBackground">@color/sara_bg</item>
        <item name="android:textColorPrimary">@color/sara_text</item>
        <item name="android:textColorSecondary">@color/sara_muted</item>
        <item name="android:textColorHint">@color/sara_muted</item>
        <item name="android:statusBarColor">@color/sara_bg</item>
        <item name="android:navigationBarColor">@color/sara_bg</item>
        <item name="android:windowLightStatusBar">$lightBg</item>
    </style>
    <style name="Sara.Title">
        <item name="android:textSize">24sp</item>
        <item name="android:textStyle">bold</item>
        <item name="android:textColor">@color/sara_text</item>
    </style>
    <style name="Sara.Subtitle">
        <item name="android:textSize">17sp</item>
        <item name="android:textStyle">bold</item>
        <item name="android:textColor">@color/sara_text</item>
    </style>
    <style name="Sara.Body">
        <item name="android:textSize">15sp</item>
        <item name="android:textColor">@color/sara_text</item>
        <item name="android:lineSpacingExtra">3dp</item>
    </style>
    <style name="Sara.Caption">
        <item name="android:textSize">12sp</item>
        <item name="android:textColor">@color/sara_muted</item>
    </style>
    <style name="Sara.Button" parent="Widget.MaterialComponents.Button">
        <item name="backgroundTint">@color/sara_primary</item>
        <item name="android:textColor">@color/sara_on_primary</item>
        <item name="cornerRadius">14dp</item>
        <item name="android:textAllCaps">false</item>
        <item name="android:textSize">15sp</item>
        <item name="android:minHeight">48dp</item>
    </style>
    <style name="Sara.ButtonOutline" parent="Widget.MaterialComponents.Button.OutlinedButton">
        <item name="strokeColor">@color/sara_primary</item>
        <item name="android:textColor">@color/sara_primary</item>
        <item name="cornerRadius">14dp</item>
        <item name="android:textAllCaps">false</item>
        <item name="android:minHeight">48dp</item>
    </style>
</resources>
""")
        fun shape(nm: String, fill: String, r: Int, strokeW: Int, strokeC: String) = write(ctx, id, "app/src/main/res/drawable/$nm.xml",
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"rectangle\">\n" +
                "    <solid android:color=\"$fill\"/>\n    <corners android:radius=\"${r}dp\"/>\n" + (if (strokeW > 0) "    <stroke android:width=\"${strokeW}dp\" android:color=\"$strokeC\"/>\n" else "") + "</shape>\n")
        shape("sara_card", "@color/sara_surface", 16, 1, "@color/sara_stroke")
        shape("sara_input", "@color/sara_surface", 12, 1, "@color/sara_stroke")
        shape("sara_chip", "@color/sara_surface", 20, 1, "@color/sara_stroke")
        write(ctx, id, "app/src/main/res/drawable/sara_circle.xml", "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<shape xmlns:android=\"http://schemas.android.com/apk/res/android\" android:shape=\"oval\">\n    <solid android:color=\"@color/sara_primary\"/>\n</shape>\n")
        write(ctx, id, "app/src/main/res/drawable/sara_icon.xml", "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\" android:width=\"108dp\" android:height=\"108dp\" android:viewportWidth=\"108\" android:viewportHeight=\"108\">\n" +
            "    <path android:fillColor=\"$primary\" android:pathData=\"M0,0h108v108h-108z\"/>\n    <path android:fillColor=\"$onPrimary\" android:pathData=\"M42,32L42,76L78,54z\"/>\n</vector>\n")
    }

    private fun crashKt(id: String) = "package ${pkg(id)}\n\n" +
        "import android.content.ContentValues\nimport android.content.Context\nimport android.os.Build\nimport android.provider.MediaStore\n\n" +
        "/** Crash hone par stack trace Downloads/$id-crash-<time>.txt mein likhta hai (SARA isse parh kar bug theek karti hai). */\n" +
        "object SaraCrash {\n    private var done = false\n    fun install(ctx: Context) {\n        if (done) return\n        done = true\n        val app = ctx.applicationContext\n        val old = Thread.getDefaultUncaughtExceptionHandler()\n" +
        "        Thread.setDefaultUncaughtExceptionHandler { t, e ->\n" +
        "            val txt = \"Crash in thread \" + t.name + \" at \" + java.util.Date() + \"\\n\" + android.util.Log.getStackTraceString(e)\n" +
        "            try { java.io.File(app.filesDir, \"last_crash.txt\").writeText(txt) } catch (x: Throwable) { }\n" +
        "            try {\n                if (Build.VERSION.SDK_INT >= 29) {\n" +
        "                    val cv = ContentValues()\n                    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, \"$id-crash-\" + System.currentTimeMillis() + \".txt\")\n" +
        "                    cv.put(MediaStore.MediaColumns.MIME_TYPE, \"text/plain\")\n                    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, \"Download\")\n" +
        "                    val u = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)\n" +
        "                    if (u != null) app.contentResolver.openOutputStream(u, \"wt\")?.use { it.write(txt.toByteArray()) }\n                }\n" +
        "            } catch (x: Throwable) { }\n            old?.uncaughtException(t, e)\n        }\n    }\n}\n"

    private fun appKt(id: String) = "package ${pkg(id)}\n\nclass SaraApp : android.app.Application() {\n    override fun onCreate() {\n        super.onCreate()\n        SaraCrash.install(this)\n    }\n}\n"

    // ---------------- sanitize / checks ----------------
    private fun expectedPackage(path: String): String? =
        if (path.startsWith("app/src/main/java/") && path.endsWith(".kt")) path.removePrefix("app/src/main/java/").substringBeforeLast('/').replace('/', '.') else null

    private fun sanitize(path: String, text0: String, mainPath: String): String {
        var t = text0.trimStart('\uFEFF')
        if (path.startsWith("app/src/main/res/values/") && path != "app/src/main/res/values/sara_theme.xml") {
            t = t.replace(Regex("[ \\t]*<string\\s+name=\"app_name\"[^>]*>[\\s\\S]*?</string>[ \\t]*\\n?"), "")
            t = t.replace(Regex("[ \\t]*<color\\s+name=\"sara_[^\"]*\"[^>]*>[\\s\\S]*?</color>[ \\t]*\\n?"), "")
            t = t.replace(Regex("[ \\t]*<style\\s+name=\"SaraTheme\"[\\s\\S]*?</style>[ \\t]*\\n?"), "")
            t = t.replace(Regex("[ \\t]*<style\\s+name=\"Sara\\.[\\w.]*\"[\\s\\S]*?</style>[ \\t]*\\n?"), "")
            t = t.replace(Regex("[ \\t]*<dimen\\s+name=\"sara_[^\"]*\"[^>]*>[\\s\\S]*?</dimen>[ \\t]*\\n?"), "")
        }
        // SwitchCompat/Switch par showText=true bina textOn/textOff = StaticLayout null NullPointerException (app kholte hi crash)
        if (path.startsWith("app/src/main/res/layout") && path.endsWith(".xml"))
            t = t.replace(Regex("\\s+(app|android):showText=\"[^\"]*\""), "")
        if (path.endsWith(".kt"))
            t = t.replace(Regex("[\\w.?!]+\\.showText\\s*=\\s*(true|false)"), "Unit")
        if (path == "app/src/main/AndroidManifest.xml") t = fixManifest(t)
        val ep = expectedPackage(path)
        if (ep != null) {
            val m = Regex("^\\s*package\\s+([\\w.]+)", RegexOption.MULTILINE).find(t)
            t = if (m == null) "package $ep\n\n$t" else if (m.groupValues[1] != ep) t.replaceFirst(Regex("^\\s*package\\s+[\\w.]+", RegexOption.MULTILINE), "package $ep") else t
            if (path == mainPath && !t.contains("SaraCrash.install")) {
                t = t.replaceFirst(Regex("super\\.onCreate\\(([^)]*)\\)"), "super.onCreate($1)\n        SaraCrash.install(this)")
            }
        }
        return if (t.endsWith("\n")) t else t + "\n"
    }

    /** Manifest ki wo ghaltiyan jo app ko install ke baad kholte hi band kar deti hain. */
    private fun fixManifest(m0: String): String {
        var m = m0
        // sirf SaraTheme (AppCompat/Material theme chahiye warna AppCompatActivity crash hoti hai)
        m = m.replace(Regex("android:theme=\"[^\"]*\""), "android:theme=\"@style/SaraTheme\"")
        val app = Regex("<application\\b[^>]*>", RegexOption.DOT_MATCHES_ALL).find(m)
        if (app != null) {
            var tag = app.value
            if (!tag.contains("android:theme=")) tag = tag.replaceFirst("<application", "<application android:theme=\"@style/SaraTheme\"")
            if (!tag.contains("android:name=")) tag = tag.replaceFirst("<application", "<application android:name=\".SaraApp\"")
            if (!tag.contains("android:icon=")) tag = tag.replaceFirst("<application", "<application android:icon=\"@drawable/sara_icon\"")
            if (!tag.contains("android:label=")) tag = tag.replaceFirst("<application", "<application android:label=\"@string/app_name\"")
            m = m.replaceFirst(app.value, tag)
        }
        // intent-filter wali activity ko exported=true
        m = Regex("<activity\\b([^>]*)>(\\s*<intent-filter)").replace(m) { r ->
            if (r.groupValues[1].contains("android:exported")) r.value else "<activity android:exported=\"true\"" + r.groupValues[1] + ">" + r.groupValues[2]
        }
        return m
    }

    private fun complete(path: String, t: String): Boolean = when {
        path.endsWith(".kt") -> Builder.braceBalance(t) <= 0
        else -> t.trimEnd().endsWith(">")
    }

    private fun summaryOf(path: String, t: String): String = when {
        path.endsWith(".kt") -> "declares: " + Regex("(?:class|object|interface|enum class)\\s+(\\w+)|fun\\s+(?:\\w+\\.)?(\\w+)\\s*\\(").findAll(t)
            .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.distinct().take(60).joinToString(" ")
        path.contains("/layout/") -> "ids: " + Regex("@\\+id/(\\w+)").findAll(t).map { it.groupValues[1] }.distinct().take(60).joinToString(" ")
        else -> "defines: " + Regex("<(?:string|color|style|dimen|item)\\s+name=\"([\\w.]+)\"").findAll(t).map { it.groupValues[1] }.distinct().take(60).joinToString(" ")
    }

    private val libPrefix = listOf("material_", "mtrl_", "design_", "abc_", "appbar_", "m3_", "exo_", "Widget.", "Theme.", "TextAppearance.", "ThemeOverlay.", "Base.", "Animation.", "Shape", "Platform.", "ic_media", "common_")
    private fun libRes(n: String) = n.contains('.') || libPrefix.any { n.startsWith(it) }

    /** Build se pehle ka muft check: R.id / R.layout / R.string / R.drawable / @string/ ... sab maujood hain? */
    private fun staticCheck(files: Map<String, String>): List<Builder.Issue> {
        val out = ArrayList<Builder.Issue>()
        val ids = HashSet<String>(); val layouts = HashSet<String>(); val strings = HashSet<String>(listOf("app_name"))
        val drawables = HashSet<String>(listOf("sara_icon", "sara_card", "sara_input", "sara_chip", "sara_circle")); val colors = HashSet<String>(listOf("sara_primary", "sara_bg", "sara_text", "sara_surface", "sara_muted", "sara_accent", "sara_danger", "sara_stroke", "sara_on_primary"))
        val styles = HashSet<String>(listOf("SaraTheme")); val menus = HashSet<String>()
        for ((p, t) in files) {
            if (!p.endsWith(".xml")) continue
            Regex("@\\+id/(\\w+)").findAll(t).forEach { ids.add(it.groupValues[1]) }
            Regex("name=\"([\\w.]+)\"").findAll(t).forEach { m ->
                val nm = m.groupValues[1]
                if (p.contains("/values/")) { strings.add(nm); colors.add(nm); styles.add(nm); ids.add(nm) }
            }
            val base = p.substringAfterLast('/').removeSuffix(".xml")
            if (p.contains("/layout/")) layouts.add(base)
            if (p.contains("/drawable/")) drawables.add(base)
            if (p.contains("/color/")) colors.add(base)
            if (p.contains("/menu/")) menus.add(base)
        }
        for ((p, t) in files) {
            val miss = LinkedHashSet<String>()
            if (p.endsWith(".kt")) {
                Regex("(?<![\\w.])R\\.(id|layout|string|drawable|color|menu)\\.(\\w+)").findAll(t).forEach { m ->
                    val n = m.groupValues[2]
                    val ok = when (m.groupValues[1]) { "id" -> n in ids; "layout" -> n in layouts; "string" -> n in strings
                        "drawable" -> n in drawables; "color" -> n in colors; else -> n in menus }
                    if (!ok) miss.add("R.${m.groupValues[1]}.$n")
                }
                if (Builder.braceBalance(t) != 0) out.add(Builder.Issue(p, "{ } barabar nahi (file adhoori ya syntax ghalat)"))
            } else if (p.endsWith(".xml")) {
                Regex("@(string|drawable|color|layout|style|menu)/([\\w.]+)").findAll(t).forEach { m ->
                    val n = m.groupValues[2]
                    if (libRes(n)) return@forEach
                    val ok = when (m.groupValues[1]) { "string" -> n in strings; "drawable" -> n in drawables || n in colors; "color" -> n in colors || n in drawables
                        "layout" -> n in layouts; "style" -> n in styles; else -> n in menus }
                    if (!ok) miss.add("@${m.groupValues[1]}/$n")
                }
                Regex("@id/(\\w+)").findAll(t).forEach { if (it.groupValues[1] !in ids && !libRes(it.groupValues[1])) miss.add("@id/${it.groupValues[1]}") }
            }
            if (miss.isNotEmpty()) out.add(Builder.Issue(p, "ye resources project mein define nahi hain: " + miss.take(10).joinToString(", ") + " (unhe define karo ya naam sahi karo)"))
        }
        out.addAll(launchCheck(files))
        out.addAll(extraChecks(files))
        return out
    }

    /** Startup crash ke aam sabab (manifest ka class na milna, activity declare na hona, findViewById ka id us layout mein na hona). */
    private fun launchCheck(files: Map<String, String>): List<Builder.Issue> {
        val out = ArrayList<Builder.Issue>()
        val mp = "app/src/main/AndroidManifest.xml"
        val man = files[mp] ?: return out
        val classes = HashSet<String>()
        for ((p, t) in files) {
            if (!p.endsWith(".kt")) continue
            val pk = Regex("^\\s*package\\s+([\\w.]+)", RegexOption.MULTILINE).find(t)?.groupValues?.get(1) ?: continue
            Regex("(?:class|object)\\s+(\\w+)").findAll(t).forEach { classes.add(pk + "." + it.groupValues[1]) }
        }
        val basePkg = files.entries.firstOrNull { it.key.endsWith("SaraCrash.kt") }?.value?.let { Regex("package\\s+([\\w.]+)").find(it)?.groupValues?.get(1) } ?: ""
        val declared = HashSet<String>()
        Regex("<(activity|service|receiver|provider)\\b[^>]*android:name=\"([^\"]+)\"").findAll(man).forEach { m ->
            val n = m.groupValues[2]
            val full = if (n.startsWith(".")) basePkg + n else if (!n.contains('.')) "$basePkg.$n" else n
            declared.add(full.substringAfterLast('.'))
            if (basePkg.isNotEmpty() && full !in classes && !full.startsWith("androidx.") && !full.startsWith("com.google.") && !full.startsWith("android."))
                out.add(Builder.Issue(mp, "manifest mein ${m.groupValues[1]} '$n' ka class project mein nahi mila (ya package ghalat): '$full'. Class ka naam aur package manifest se match karo (app crash isi se hoti hai)"))
        }
        val launchers = Regex("android.intent.category.LAUNCHER").findAll(man).count()
        if (launchers != 1) out.add(Builder.Issue(mp, "launcher activity ($launchers mili) exactly ek honi chahiye (MAIN + LAUNCHER intent-filter)"))
        val used = LinkedHashSet<String>()
        for ((p, t) in files) if (p.endsWith(".kt")) Regex("(\\w+)::class\\.java").findAll(t).forEach { if (it.groupValues[1].endsWith("Activity") || it.groupValues[1].endsWith("Service")) used.add(it.groupValues[1]) }
        val undeclared = used.filter { it !in declared && "." + it !in man && "$it\"" !in man }
        if (undeclared.isNotEmpty()) out.add(Builder.Issue(mp, "ye Activity/Service Kotlin mein use hui par manifest mein declare nahi: ${undeclared.joinToString()} (ActivityNotFoundException crash)"))
        // findViewById: id us file ke layouts mein hona chahiye
        val layoutIds = HashMap<String, Set<String>>()
        val layoutText = HashMap<String, String>()
        for ((p, t) in files) if (p.contains("/res/layout/") && p.endsWith(".xml")) layoutText[p.substringAfterLast('/').removeSuffix(".xml")] = t
        fun idsOf(n: String, depth: Int = 0): Set<String> {
            val t = layoutText[n] ?: return emptySet()
            val r = HashSet<String>(Regex("@\\+id/(\\w+)").findAll(t).map { it.groupValues[1] }.toList())
            if (depth < 3) Regex("layout=\"@layout/(\\w+)\"").findAll(t).forEach { r.addAll(idsOf(it.groupValues[1], depth + 1)) }
            return r
        }
        for (n in layoutText.keys) layoutIds[n] = idsOf(n)
        for ((p, t) in files) {
            if (!p.endsWith(".kt")) continue
            val lays = Regex("R\\.layout\\.(\\w+)").findAll(t).map { it.groupValues[1] }.toSet()
            if (lays.isEmpty()) continue
            val allowed = HashSet<String>(); lays.forEach { allowed.addAll(layoutIds[it] ?: emptySet()) }
            val missing = LinkedHashSet<String>()
            Regex("findViewById(?:<[^>]*>)?\\(\\s*R\\.id\\.(\\w+)\\s*\\)").findAll(t).forEach { if (it.groupValues[1] !in allowed) missing.add(it.groupValues[1]) }
            if (missing.isNotEmpty() && lays.size <= 2) out.add(Builder.Issue(p, "findViewById ke ye ids us layout (${lays.joinToString()}) mein nahi jo ye file use karti hai: ${missing.take(8).joinToString()} (null crash). Layout mein id lagao ya sahi layout use karo"))
        }
        return out
    }

    private val parentOf = mapOf("Button" to "TextView", "AppCompatButton" to "Button", "MaterialButton" to "Button", "CompoundButton" to "Button",
        "Switch" to "CompoundButton", "SwitchCompat" to "CompoundButton", "SwitchMaterial" to "SwitchCompat", "CheckBox" to "CompoundButton", "RadioButton" to "CompoundButton",
        "ToggleButton" to "CompoundButton", "Chip" to "CompoundButton", "MaterialCheckBox" to "CheckBox", "MaterialRadioButton" to "RadioButton",
        "ImageButton" to "ImageView", "AppCompatImageView" to "ImageView", "ImageView" to "View", "TextView" to "View", "EditText" to "TextView",
        "AppCompatEditText" to "EditText", "TextInputEditText" to "EditText", "AutoCompleteTextView" to "EditText", "AppCompatTextView" to "TextView", "MaterialTextView" to "TextView",
        "ProgressBar" to "View", "SeekBar" to "ProgressBar", "LinearLayout" to "ViewGroup", "FrameLayout" to "ViewGroup", "RelativeLayout" to "ViewGroup",
        "ConstraintLayout" to "ViewGroup", "CardView" to "FrameLayout", "MaterialCardView" to "CardView", "RecyclerView" to "ViewGroup", "ScrollView" to "FrameLayout",
        "NestedScrollView" to "FrameLayout", "HorizontalScrollView" to "FrameLayout", "ViewGroup" to "View", "TextInputLayout" to "LinearLayout", "Toolbar" to "ViewGroup",
        "MaterialToolbar" to "Toolbar", "BottomNavigationView" to "FrameLayout", "TabLayout" to "HorizontalScrollView", "ViewPager2" to "ViewGroup", "Spinner" to "ViewGroup",
        "ListView" to "ViewGroup", "GridLayout" to "ViewGroup", "CoordinatorLayout" to "ViewGroup", "SearchView" to "ViewGroup", "VideoView" to "View", "SurfaceView" to "View", "TextureView" to "View")

    private fun lineage(t: String): Set<String> {
        val out = HashSet<String>(); var c: String? = t; var n = 0
        while (c != null && n < 10) { out.add(c); c = parentOf[c]; n++ }
        return out
    }

    /** Aam runtime crash ke wo sabab jo build paas hone ke baad bhi app kholte/chalate hi crash karte hain */
    private fun extraChecks(files: Map<String, String>): List<Builder.Issue> {
        val out = ArrayList<Builder.Issue>()
        val tagOf = HashMap<String, MutableSet<String>>()
        for ((p, t) in files) if (p.contains("/res/layout/") && p.endsWith(".xml"))
            Regex("<([\\w.]+)\\b[^<>]*?android:id=\"@\\+id/(\\w+)\"", RegexOption.DOT_MATCHES_ALL).findAll(t).forEach { tagOf.getOrPut(it.groupValues[2]) { HashSet() }.add(it.groupValues[1].substringAfterLast('.')) }
        val man = files["app/src/main/AndroidManifest.xml"] ?: ""
        for ((p, t) in files) {
            if (!p.endsWith(".kt")) continue
            // 1) findViewById ka type layout ke asli view se mel khata hai? (ClassCastException)
            val bad = LinkedHashSet<String>()
            val pairs = ArrayList<Pair<String, String>>()
            Regex("findViewById<([\\w.]+)>\\(\\s*R\\.id\\.(\\w+)\\s*\\)").findAll(t).forEach { pairs.add(Pair(it.groupValues[1].substringAfterLast('.'), it.groupValues[2])) }
            Regex("findViewById\\(\\s*R\\.id\\.(\\w+)\\s*\\)\\s*as\\??\\s+([\\w.]+)").findAll(t).forEach { pairs.add(Pair(it.groupValues[2].substringAfterLast('.'), it.groupValues[1])) }
            Regex(":\\s*([\\w.]+)\\??\\s*=\\s*findViewById\\(\\s*R\\.id\\.(\\w+)\\s*\\)").findAll(t).forEach { pairs.add(Pair(it.groupValues[1].substringAfterLast('.'), it.groupValues[2])) }
            for ((kt, idn) in pairs) {
                val tags = tagOf[idn] ?: continue
                if (tags.size != 1) continue
                val tag = tags.first()
                if (tag !in parentOf) continue
                if (kt == "View" || kt !in parentOf) continue
                if (kt !in lineage(tag)) bad.add("R.id.$idn ek $tag hai par Kotlin mein $kt bana rakha (ClassCastException crash)")
            }
            if (bad.isNotEmpty()) out.add(Builder.Issue(p, bad.take(6).joinToString("; ") + ". Kotlin ka type layout ke view se milao (ya parent type: View/TextView use karo)"))
            // 2) permission jo code mein hai par manifest mein nahi
            val perms = LinkedHashSet<String>()
            Regex("Manifest\\.permission\\.(\\w+)").findAll(t).forEach { perms.add(it.groupValues[1]) }
            Regex("\"android\\.permission\\.(\\w+)\"").findAll(t).forEach { perms.add(it.groupValues[1]) }
            val noPerm = perms.filter { !man.contains("android.permission.$it") }
            if (noPerm.isNotEmpty()) out.add(Builder.Issue("app/src/main/AndroidManifest.xml", "code in permissions use karta hai par manifest mein <uses-permission> nahi: ${noPerm.joinToString()} ($p)"))
            // 3) build mein na hone wali cheezein
            if (Regex("\\.databinding\\.|ViewBinding|\\w+Binding\\.inflate").containsMatchIn(t)) out.add(Builder.Issue(p, "ViewBinding/DataBinding is project mein band hai (build fail): findViewById use karo"))
            if (t.contains("startActivityForResult") || t.contains("onActivityResult(")) out.add(Builder.Issue(p, "startActivityForResult/onActivityResult mat use karo: registerForActivityResult (ActivityResultContracts) use karo"))
            if (Regex("^\\s*(import\\s+androidx\\.compose|@Composable)", RegexOption.MULTILINE).containsMatchIn(t)) out.add(Builder.Issue(p, "Jetpack Compose is project mein nahi hai: plain Views use karo"))
            val bangs = Regex("[\\w)\\]]!!").findAll(t).count()
            if (bangs > 3) out.add(Builder.Issue(p, "'!!' $bangs jagah hai (NullPointerException crash ka bada sabab): ?. , ?: , let ya null-check use karo"))
            // 4) Activity jisme setContentView hi nahi
            if (Regex("class\\s+\\w+\\s*:\\s*(AppCompatActivity|Activity|ComponentActivity)").containsMatchIn(t) && !t.contains("setContentView(") && !t.contains("setContent {"))
                out.add(Builder.Issue(p, "is Activity mein setContentView(R.layout...) nahi: screen khali rahegi"))
        }
        return out
    }

    // ---------------- file generation ----------------
    private fun contextFor(goal: String, title: String, features: String, notes: String, contract: String,
                           plan: List<Pair<String, String>>, written: Map<String, String>, id: String): String {
        val sb = StringBuilder("APP: $title\nPACKAGE: ${pkg(id)}\nUSER GOAL: $goal\nFEATURES (build ONLY these, each complete and working end to end):\n$features\n")
        if (notes.isNotBlank()) sb.append("\nRESEARCH NOTES:\n").append(notes.take(6000)).append('\n')
        sb.append("\nCONTRACT (follow exactly):\n").append(contract.take(10000)).append('\n')
        sb.append("\nALL PROJECT FILES:\n").append(plan.joinToString("\n") { "- ${it.first}: ${it.second}" }).append('\n')
        if (written.isNotEmpty()) sb.append("\nALREADY WRITTEN (names you may rely on):\n").append(written.entries.joinToString("\n") { "- ${it.key}: ${summaryOf(it.key, it.value)}" }).append('\n')
        sb.append("\nAlso present: SaraCrash.kt and SaraApp.kt (Application class, registered automatically in the manifest if you do not set android:name on <application>; do NOT write your own Application class unless really needed) - do not rewrite them.\n")
        return sb.toString()
    }

    private fun nameSetN(path: String, t: String): Set<String> {
        val out = LinkedHashSet<String>()
        when {
            path.endsWith(".kt") -> Regex("(?:class|object|interface)\\s+(\\w+)|fun\\s+(?:\\w+\\.)?(\\w+)\\s*\\(").findAll(t).forEach { out.add(it.groupValues[1].ifEmpty { it.groupValues[2] }) }
            path.contains("/res/layout/") -> Regex("@\\+id/(\\w+)").findAll(t).forEach { out.add(it.groupValues[1]) }
            path.contains("/res/values/") -> Regex("name=\"([\\w.]+)\"").findAll(t).forEach { out.add(it.groupValues[1]) }
        }
        out.remove("")
        return out
    }

    private fun gen(st: Builder.State, path: String, purpose: String, ctxText: String, current: String?, issues: String, avoid: String = ""): String? {
        val sb = StringBuilder(ctxText)
        if (current != null) sb.append("\nCURRENT CONTENT OF $path:\n").append(current.take(120_000)).append('\n')
        if (issues.isNotEmpty()) sb.append("\nPROBLEMS TO FIX / CHANGE FOR THIS FILE (keep everything else working):\n").append(issues).append('\n')
        sb.append("\nNOW WRITE THE COMPLETE FILE: $path\nPurpose: $purpose\nOutput ONLY the full file, first line to last line. Do not stop early.")
        var text = Builder.ask(CODER, sb.toString(), 40000, role = "code", avoid = avoid)?.let { Builder.strip(it) } ?: return null
        var tries = 0
        while (!complete(path, text) && tries < 2 && !Builder.stopped(st)) {
            tries++
            Builder.say(st, "$path adhoori mili, aage likh rahi hoon...")
            val more = Builder.ask(CODER, "The file $path was cut off. Its ending:\n" + text.takeLast(3500) +
                "\nContinue EXACTLY from the last character; output ONLY the remaining text.", 40000)?.trim('\n') ?: break
            text = text.trimEnd() + "\n" + Builder.strip(more)
        }
        // edit mein purani classes / functions / ids na mitne dena
        if (current != null) {
            val old = nameSetN(path, current)
            val lim = maxOf(3, old.size * 15 / 100)
            var miss = old.filter { it !in nameSetN(path, text) }
            if (miss.size > lim) {
                Builder.say(st, "$path mein ${miss.size} purani cheezein gum ho gayin, dobara likh rahi hoon...")
                val again = Builder.ask(CODER, sb.toString() + "\nYOUR PREVIOUS ANSWER DELETED THESE EXISTING NAMES: ${miss.take(30).joinToString()}. Keep every one (same name and behaviour); add the new work, do not remove old work. Output the complete file again.", 40000)?.let { Builder.strip(it) }
                if (again != null && complete(path, again)) { text = again; val nn = nameSetN(path, text); miss = old.filter { it !in nn } }
                if (miss.size > lim) { Builder.say(st, "$path badli nahi: purana kaam toot raha tha"); return null }
            }
        }
        return text
    }

    private val NREVIEW = "You are a strict senior Android QA engineer. Find REAL defects that make the app crash or a listed feature not work for the user: a button/menu with no click handling; a view in a layout that the code never reads when it must; findViewById ids or types that do not match the layout; an Activity started but not declared in the manifest, or unreachable from the launcher screen; RecyclerView without adapter/layoutManager or item layout missing; permission used without being requested at runtime or missing in the manifest; ActivityResult launcher registered too late; heavy work on the main thread; saved data never loaded back; a listed FEATURE that is missing or half built; screens that do not use the Sara design kit consistently (hard-coded random colours, no spacing, no empty state). Files are shown truncated for length: NEVER report truncation. At most 8 defects, most severe first; empty list if fine. JSON only."

    private fun reviewNative(title: String, features: String, files: Map<String, String>, focus: String, avoid: String): List<Builder.Issue> {
        val sb = StringBuilder(); var total = 0
        for ((p, t) in files) { if (total > 90_000) break; val cut = t.take(8500); sb.append("=== $p ===\n").append(cut).append('\n'); total += cut.length }
        val r = Builder.ask(NREVIEW, "APP: $title\nFEATURES (each must work end to end):\n$features\n" + (if (focus.isNotBlank()) "FOCUS (must be fully implemented and wired): $focus\n" else "") +
            "FILES:\n$sb\nReturn JSON {\"defects\":[{\"path\":\"existing file path\",\"problem\":\"exact problem and exact fix\"}]}", 3500, json = true, role = "review", avoid = avoid)
        val a = Builder.jsonOf(r)?.optJSONArray("defects") ?: return emptyList()
        val out = ArrayList<Builder.Issue>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val p = o.optString("path"); val pr = o.optString("problem")
            if (files.containsKey(p) && pr.isNotBlank() && !p.endsWith("SaraCrash.kt") && !p.endsWith("SaraApp.kt") && !p.endsWith("sara_theme.xml")) out.add(Builder.Issue(p, "REVIEW: " + pr.take(400)))
        }
        return out.take(8)
    }

    // ---------------- entry points ----------------
    fun start(ctx: Context, goal: String, name: String): String {
        if (goal.trim().length < 10) return "App ka goal detail mein batao (kya app hai, kaun kaun se features/screens)."
        if (Store.s("key").isBlank() && Store.s("or_key").isBlank()) return "Pehle Gemini ya OpenRouter API key daalo."
        if (Builder.running) return "Ek build pehle se chal rahi hai (${Builder.cur?.name}). project_status se dekho ya stop_project se roko."
        if (!Builder.termuxOk(ctx)) return "APK banane ke liye Termux ready hona chahiye (Settings > Phone & Messaging > Termux, aur ek baar bash setup.sh). Pehle wo theek karo."
        val id0 = if (name.isBlank()) "" else idOf(name)
        if (id0.isNotEmpty() && dir(ctx, id0).exists()) return "'$id0' naam ka app pehle se hai. Usme badlav/bug ke liye fix_native_app(name='$id0', request=...) use karo."
        return Builder.launch(ctx, Builder.State(id0.ifEmpty { "app" }, goal.trim())) { app, st -> createFlow(app, st) }
            .replace("Project build", "Native app build").replace("10-30 minute", "30-90 minute (build phone par chalti hai)")
    }

    fun fix(ctx: Context, name: String, request: String): String {
        if (Store.s("key").isBlank() && Store.s("or_key").isBlank()) return "Pehle Gemini ya OpenRouter API key daalo."
        if (Builder.running) return "Ek build pehle se chal rahi hai (${Builder.cur?.name}). Khatam hone do ya stop_project karo."
        if (!Builder.termuxOk(ctx)) return "Termux ready nahi hai."
        val id = idOf(name)
        if (!dir(ctx, id).exists()) {
            val any = File(ctx.filesDir, "native_apps").list()?.joinToString(", ") ?: ""
            return "Is naam ka native app nahi mila. Maujooda apps: " + if (any.isEmpty()) "koi nahi" else any
        }
        return Builder.launch(ctx, Builder.State(id, if (request.isBlank()) "check + crash/errors theek karo" else request)) { app, st -> fixFlow(app, st, request) }
    }

    // ---------------- flows ----------------
    private fun createFlow(ctx: Context, st0: Builder.State) {
        Builder.say(st0, "App ka plan bana rahi hoon...")
        val planRaw = Builder.ask("You are a principal Android product designer and architect. You first understand the real purpose and the real user, then design a SIMPLE, COMPLETE, BEAUTIFUL app. Output JSON only.",
            "Analyse and plan a COMPLETE native Android app (Kotlin, plain Views, AGP 8.5, minSdk 26). Version 1 must COMPILE and not crash: choose only the features the app truly needs (max 7), each one a complete flow (screen -> action -> logic -> saved data -> visible feedback). Fewer solid features beat many fragile ones; never add unrelated extras.\n" +
                "REQUEST: ${st0.goal}\nReturn JSON: {\"title\":str, \"id\":\"short_slug\", \"summary\":str, " +
                "\"style\":{\"mood\":str,\"palette\":{\"primary\":\"#hex\",\"bg\":\"#hex\",\"surface\":\"#hex\",\"text\":\"#hex\",\"muted\":\"#hex\",\"accent\":\"#hex\",\"danger\":\"#hex\"},\"fonts\":str,\"radius\":str,\"layout\":str,\"signature\":str}, " +
                "\"features\":[{\"name\":str,\"why\":str,\"flow\":str,\"done_when\":str}], \"screens\":[{\"name\":str,\"purpose\":str}], " +
                "\"deps\":[\"group:artifact:version\" only if truly needed; e.g. androidx.media3:media3-exoplayer:1.3.1, androidx.media3:media3-ui:1.3.1, androidx.media3:media3-transformer:1.3.1, androidx.media3:media3-effect:1.3.1, androidx.media3:media3-common:1.3.1], " +
                "\"research\":[\"0-3 APIs you are unsure about and must look up\"], \"main_activity\":\"MainActivity\", " +
                "\"files\":[{\"path\":\"relative path\",\"purpose\":str}]}\n" +
                "PATH RULES: app/src/main/AndroidManifest.xml ; app/src/main/java/com/sara/gen/nat_<id>/<n>.kt (any sub-folders allowed) ; app/src/main/res/layout/<n>.xml ; res/values/strings.xml (NOT app_name) ; res/menu, res/drawable, res/xml. " +
                "8 to 20 files. Exactly one launcher activity. Every Activity needs its layout. Every screen reachable from the launcher. Do NOT list SaraCrash.kt, SaraApp.kt, sara_theme.xml, build files or the design kit drawables (they exist).", 9000, json = true, role = "plan")
        val plan = Builder.jsonOf(planRaw)
        if (plan == null) { Builder.finish(ctx, st0, "failed", "plan nahi ban saka: ${Llm.lastError}"); return }
        val title = plan.optString("title", "App").ifBlank { "App" }
        val base = idOf(if (st0.name != "app") st0.name else plan.optString("id", title))
        var id = base; var k = 2
        while (dir(ctx, id).exists()) { id = (base.take(17) + "_" + k); k++ }
        val st = Builder.State(id, st0.goal); Builder.cur = st
        val features = Builder.featuresText(plan)
        val palette = plan.optJSONObject("style")?.optJSONObject("palette")
        val deps = ArrayList<String>()
        plan.optJSONArray("deps")?.let { a -> for (i in 0 until a.length()) { val d = a.optString(i).trim(); if (depRe.matches(d)) deps.add(d) } }
        val mainName = plan.optString("main_activity", "MainActivity").replace(Regex("[^A-Za-z0-9_]"), "").ifEmpty { "MainActivity" }
        val mainPath = "app/src/main/java/${pkgPath(id)}/$mainName.kt"
        val files = ArrayList<Pair<String, String>>()
        plan.optJSONArray("files")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val p = o.optString("path").trim()
                if (p.endsWith("SaraCrash.kt") || p.endsWith("SaraApp.kt") || p.endsWith("sara_theme.xml") || !pathOk(p, id)) continue
                if (files.none { it.first == p } && files.size < 22) files.add(Pair(p, o.optString("purpose", p)))
            }
        }
        if (files.none { it.first == "app/src/main/AndroidManifest.xml" }) files.add(Pair("app/src/main/AndroidManifest.xml", "manifest with permissions and activities"))
        if (files.none { it.first == mainPath }) files.add(Pair(mainPath, "main launcher activity"))
        val order = { p: String -> when {
            p.endsWith("AndroidManifest.xml") -> 0; p.contains("/res/values/") -> 1; p.contains("/res/drawable/") || p.contains("/res/color/") || p.contains("/res/anim/") || p.contains("/res/xml/") -> 2
            p.contains("/res/layout/") || p.contains("/res/menu/") -> 3; p == mainPath -> 5; else -> 4 } }
        val sorted = files.sortedBy { order(it.first) }
        Builder.say(st, "Plan: ${sorted.size} files. ${plan.optString("summary").take(100)}")

        // research
        val notes = StringBuilder()
        val topics = plan.optJSONArray("research") ?: JSONArray()
        for (i in 0 until minOf(3, topics.length())) {
            if (Builder.stopped(st)) { Builder.finish(ctx, st, "stopped", "user ne roka"); return }
            val tp = topics.optString(i); if (tp.isBlank()) continue
            Builder.say(st, "Research: ${tp.take(60)}")
            Builder.ask("You are a research assistant for an Android developer. Use web search for current, exact API facts.",
                "App: ${st.goal}\nGive exact Kotlin API usage (imports, class and method names, versions, pitfalls, short snippets) in under 450 words for: $tp (AndroidX Media3 1.3.1 / Android 14 if relevant)", 3500, search = true, role = "fast")
                ?.let { notes.append("## $tp\n").append(it.take(2800)).append("\n\n") }
        }

        // contract
        Builder.say(st, "Contract bana rahi hoon (classes, ids, functions)...")
        val contract = Builder.ask("You are a lead Android engineer writing a precise contract so each file can be written separately and still compile together. Plain text.",
            "APP: $title\nPACKAGE: ${pkg(id)}\nGOAL: ${st.goal}\nFEATURES:\n$features\nDEPENDENCIES: ${(baseDeps + deps).joinToString(", ")}\nNOTES:\n${notes.toString().take(3000)}\nFILES:\n" +
                sorted.joinToString("\n") { "- ${it.first}: ${it.second}" } +
                "\n\nWrite the CONTRACT (max 1300 words): 1) every Kotlin class/object with its public functions and exact signatures and which file owns it. 2) every layout file with ALL view ids (id name + view type). " +
                "3) every string/colour/style name defined in res/values files (never app_name, never sara_*). 4) Intent extras / request codes / SharedPreferences keys. 5) navigation between activities. " +
                "6) permissions needed in the manifest. 7) for EACH feature: which screen/layout, which Kotlin class owns its logic and which holds its data. 8) the screens and how the user moves between them.", 6000, role = "plan")
        if (contract == null) { Builder.finish(ctx, st, "failed", "contract nahi ban saka: ${Llm.lastError}"); return }
        skeleton(ctx, id, title, deps, palette)
        val meta = JSONObject().put("goal", st.goal).put("palette", palette ?: JSONObject()).put("style", Builder.styleText(plan)).put("title", title).put("features", features).put("contract", contract)
            .put("notes", notes.toString().take(6000)).put("deps", JSONArray(deps)).put("main", mainPath)
            .put("files", JSONArray(sorted.map { JSONObject().put("path", it.first).put("purpose", it.second) }))
        Builder.saveMeta(ctx, "native-$id", meta)
        Memory.journal("kaam", "native app plan: $title ($id)")

        // code
        val written = LinkedHashMap<String, String>()
        for ((i, f) in sorted.withIndex()) {
            if (Builder.stopped(st)) { Builder.finish(ctx, st, "stopped", "user ne roka (${written.size} files ban chuki thin, project app storage mein hai)"); return }
            Builder.say(st, "Likh rahi hoon (${i + 1}/${sorted.size}): ${f.first.substringAfterLast('/')}")
            val c = contextFor(st.goal, title, features, notes.toString(), contract, sorted, written, id)
            var t = gen(st, f.first, f.second, c, null, "")
            if (t == null) { Builder.say(st, "dobara try (${Llm.lastError})"); Thread.sleep(3000); t = gen(st, f.first, f.second, c, null, "") }
            if (t == null) { Builder.finish(ctx, st, "failed", "${f.first} nahi ban saki: ${Llm.lastError}"); return }
            val clean = sanitize(f.first, t, mainPath)
            write(ctx, id, f.first, clean); written[f.first] = clean
        }
        buildLoop(ctx, st, id, title, sorted, features, contract, notes.toString(), mainPath)
    }

    private fun fixFlow(ctx: Context, st: Builder.State, request: String) {
        val id = st.name
        val meta = Builder.loadMeta(ctx, "native-$id")
        val files = readAll(ctx, id)
        if (files.isEmpty()) { Builder.finish(ctx, st, "failed", "project ki files nahi mili"); return }
        val title = meta.optString("title", id); val goal = meta.optString("goal", id); var features = meta.optString("features")
        var contract = meta.optString("contract").ifBlank { "(Contract nahi mila: maujooda code ke naam mat tordo.)" }
        val mainPath = meta.optString("main")
        val plan = ArrayList<Pair<String, String>>(); for (p in files.keys) plan.add(Pair(p, p))
        // backup
        try {
            val dst = File(File(ctx.filesDir, "native_backups"), "$id/${System.currentTimeMillis()}")
            dir(ctx, id).copyRecursively(dst, true)
            dst.parentFile?.listFiles()?.sortedBy { it.name }?.dropLast(3)?.forEach { it.deleteRecursively() }
        } catch (e: Exception) { }
        // crash report (app ne Downloads mein likhi)
        val crash = Termux.run(ctx, "D=~/storage/downloads; [ -d \"\$D\" ] || D=/sdcard/Download; f=\$(ls -t \"\$D\"/$id-crash-*.txt 2>/dev/null | head -1); if [ -n \"\$f\" ]; then head -c 3500 \"\$f\"; rm -f \"\$D\"/$id-crash-*.txt; fi").trim()
        val hasCrash = crash.contains("Exception") || crash.contains("Error") || crash.contains("Crash in thread")
        if (hasCrash) Builder.say(st, "App ki crash report mili, parh rahi hoon")
        var audit = ""
        val crashy = Regex("crash|band ho|close|khul|stopp|keeps|open nahi|nahi chal|bar bar", RegexOption.IGNORE_CASE).containsMatchIn(request)
        if (!hasCrash && (crashy || request.isBlank())) {
            Builder.say(st, "Crash report nahi mili: startup ka audit kar rahi hoon (manifest, main activity, layouts)")
            val mf = files["app/src/main/AndroidManifest.xml"] ?: ""
            val mainSrc = files[mainPath] ?: files.entries.firstOrNull { it.key.endsWith("MainActivity.kt") }?.value ?: ""
            val lays = Regex("R\\.layout\\.(\\w+)").findAll(mainSrc).map { it.groupValues[1] }.toSet()
            val laySrc = lays.joinToString("\n") { n -> "LAYOUT $n:\n" + (files["app/src/main/res/layout/$n.xml"] ?: "").take(7000) }
            audit = Builder.ask("You are an Android crash investigator. Be concrete.",
                "This app installs but closes immediately when opened ('keeps stopping'). Find EVERY likely cause of a crash at startup in the files below: manifest class names/package, missing activity declarations, theme problems, " +
                    "findViewById ids missing in the layout (null), wrong casts (e.g. Button vs ImageButton), missing permissions, code run on the main thread that fails, uninitialised lateinit, unsafe !!, Media3/library API misuse, missing resources.\n" +
                    "MANIFEST:\n${mf.take(5000)}\n\nMAIN ACTIVITY ($mainPath):\n${mainSrc.take(14000)}\n\n$laySrc\n\nAnswer as a short list: file path - exact problem - exact fix.", 2500, role = "plan")?.take(3500) ?: ""
        }
        val req = buildString {
            append(request.trim())
            if (audit.isNotBlank()) append("\n\nSTARTUP CRASH AUDIT (no crash report was available; fix these causes, and make the whole launch path defensive):\n").append(audit)
            if (hasCrash) append("\n\nCRASH REPORT from the running app (fix the root cause):\n").append(crash.take(3500))
        }.trim()
        var changed = false
        if (req.isNotBlank()) {
            var notes = ""
            val need = Builder.ask("You are a senior Android engineer. Plain short text.", "Does this change need exact API facts you may not know? Request: ${req.take(800)}\nAnswer with ONE short search topic or NONE.", 200, role = "fast")
            if (need != null && !need.trim().equals("NONE", true) && need.length < 160) {
                Builder.say(st, "Research: ${need.trim().take(60)}")
                notes = Builder.ask("Research assistant for an Android developer. Use web search.", "Exact Kotlin API facts (<350 words) for: ${need.trim()}", 2500, search = true, role = "fast")?.take(2500) ?: ""
            }
            val sum = files.entries.joinToString("\n") { "- ${it.key} (${it.value.length} chars): ${summaryOf(it.key, it.value)}" }
            val sel = Builder.jsonOf(Builder.ask("You are a senior Android engineer. Output JSON only.",
                "APP: $title\nCONTRACT:\n${contract.take(6000)}\nFILES:\n$sum\n\nREQUEST / BUG:\n${req.take(5000)}\n" +
                    "First UNDERSTAND the request: what must the user see and be able to do afterwards? If it is about look/design, restyle through the Sara design kit (colours, styles, card/input drawables, layouts) without breaking ids. " +
                    "Return JSON {\"understanding\":str, \"feature\":{\"name\":str,\"why\":str,\"flow\":str,\"done_when\":str}, \"edit\":[existing file paths to change], \"new\":[{\"path\":str,\"purpose\":str}], \"contract_update\":\"new/changed classes, ids, strings other files must know\"}. Minimal, but include EVERY file needing a matching change (layout + Kotlin + strings + manifest) so the feature works end to end.", 3500, json = true, role = "plan"))
            if (sel == null) { Builder.finish(ctx, st, "failed", "badlav ka plan nahi ban saka: ${Llm.lastError}"); return }
            Builder.say(st, "Samjha: ${sel.optString("understanding").take(130)}")
            sel.optJSONObject("feature")?.let { fo ->
                if (fo.optString("name").isNotBlank()) {
                    val f2 = meta.optString("features") + "- ${fo.optString("name")}: ${fo.optString("why")} | flow: ${fo.optString("flow")} | DONE WHEN: ${fo.optString("done_when")}\n"
                    features = f2; meta.put("features", f2); Builder.saveMeta(ctx, "native-$id", meta)
                }
            }
            val upd = sel.optString("contract_update")
            if (upd.isNotBlank()) { contract += "\nCHANGE: $upd"; meta.put("contract", contract); Builder.saveMeta(ctx, "native-$id", meta) }
            val edits = ArrayList<Triple<String, String, Boolean>>()
            sel.optJSONArray("edit")?.let { a -> for (i in 0 until a.length()) { val p = a.optString(i); if (files.containsKey(p) && !p.endsWith("SaraCrash.kt") && !p.endsWith("SaraApp.kt") && !p.endsWith("sara_theme.xml")) edits.add(Triple(p, "apply the change/bug fix", true)) } }
            sel.optJSONArray("new")?.let { a -> for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; val p = o.optString("path"); if (pathOk(p, id) && !files.containsKey(p)) { edits.add(Triple(p, o.optString("purpose", p), false)); plan.add(Pair(p, o.optString("purpose", p))) } } }
            for ((i, e) in edits.withIndex()) {
                if (Builder.stopped(st)) { Builder.finish(ctx, st, "stopped", "user ne roka"); return }
                Builder.say(st, "Badal rahi hoon (${i + 1}/${edits.size}): ${e.first.substringAfterLast('/')}")
                val c = contextFor(goal, title, features, notes, contract, plan, files.filterKeys { it != e.first }, id) + "\nCHANGE REQUEST / BUG:\n${req.take(4000)}\nKeep everything that already works; output the WHOLE file."
                val t = gen(st, e.first, e.second, c, if (e.third) files[e.first] else null, "") ?: continue
                val clean = sanitize(e.first, t, mainPath)
                write(ctx, id, e.first, clean); files[e.first] = clean; changed = true
            }
            if (!changed) { Builder.finish(ctx, st, "failed", "koi file badli nahi (${Llm.lastError}). Request aur saaf likho."); return }
            Builder.saveMeta(ctx, "native-$id", meta.put("files", JSONArray(files.keys.map { JSONObject().put("path", it) })))
        }
        buildLoop(ctx, st, id, title, plan, features, contract, "", mainPath, request)
    }

    // ---------------- build loop ----------------
    private fun buildScript(id: String) = "#!/data/data/com.termux/files/usr/bin/bash\ncd \"\$(dirname \"\$0\")\"\nrm -f build.status build.log\n" +
        "if [ -f \"\$HOME/.sara_env\" ]; then . \"\$HOME/.sara_env\"; else echo 'NOENV: SaraAI folder mein ek baar bash setup.sh chalao' > build.log; echo 90 > build.status; exit 90; fi\n" +
        "echo \"sdk.dir=\$ANDROID_HOME\" > local.properties\n" +
        "grep -q aapt2FromMavenOverride gradle.properties || echo \"android.aapt2FromMavenOverride=\$PREFIX/bin/aapt2\" >> gradle.properties\n" +
        "G=\"\$HOME/gradle-8.9/bin/gradle\"; [ -x \"\$G\" ] || G=\"\$(command -v gradle)\"\n" +
        "\"\$G\" assembleDebug --no-daemon --console=plain > build.log 2>&1\nS=\$?\necho \$S > build.status\n" +
        "if [ \$S -eq 0 ]; then OUT=\"\$HOME/storage/downloads\"; [ -d \"\$OUT\" ] || OUT=\"\$HOME\"; cp app/build/outputs/apk/debug/app-debug.apk \"\$OUT/$id.apk\"; fi\n"

    private fun syncTermux(ctx: Context, id: String, paths: Collection<String>): String {
        for (p in paths) {
            val f = File(dir(ctx, id), p)
            if (!f.isFile) continue
            val r = Termux.putFile(ctx, "${home()}/sara_native/$id/$p", f.readBytes())
            if (r.isNotEmpty()) return r
        }
        return ""
    }

    private fun relPath(abs: String, id: String): String? {
        val i = abs.indexOf("/sara_native/$id/")
        return if (i >= 0) abs.substring(i + "/sara_native/$id/".length) else null
    }

    private class Digest(val byFile: LinkedHashMap<String, MutableList<String>>, val badDeps: List<String>, val raw: String)

    private fun parse(raw: String, id: String): Digest {
        val by = LinkedHashMap<String, MutableList<String>>()
        val bad = ArrayList<String>()
        for (line in raw.lines()) {
            Regex("^e: (?:file://)?(/\\S+?\\.kt):(\\d+):(\\d+)\\s*:?\\s*(.*)").find(line)?.let { m ->
                relPath(m.groupValues[1], id)?.let { by.getOrPut(it) { ArrayList() }.add("line ${m.groupValues[2]}: ${m.groupValues[4].take(220)}") }
                return@let
            }
            Regex("(/\\S+?/app/src/main/\\S+?\\.xml):(\\d+)(?::\\d+)?:?\\s*(?:AAPT: )?(?:error: )?(.*)").find(line)?.let { m ->
                relPath(m.groupValues[1], id)?.let { by.getOrPut(it) { ArrayList() }.add("line ${m.groupValues[2]}: ${m.groupValues[3].take(220)}") }
            }
            Regex("Could not (?:resolve|find) ([\\w.-]+:[\\w.-]+:[\\w.+-]+)").find(line)?.let { bad.add(it.groupValues[1]) }
        }
        by.values.forEach { l -> val d = l.distinct(); l.clear(); l.addAll(d.take(12)) }
        return Digest(by, bad.distinct(), raw)
    }

    /** Switch showText = startup NullPointerException; layout xml aur kotlin se hata do. */
    private fun stripShow(path: String, t: String): String =
        if (path.endsWith(".xml") && path.contains("/res/layout")) t.replace(Regex("\\s+(app|android):showText=\"[^\"]*\""), "")
        else if (path.endsWith(".kt")) t.replace(Regex("[\\w.?!]+\\.showText\\s*=\\s*(true|false)"), "Unit")
        else t

    private fun runBuild(ctx: Context, st: Builder.State, id: String): Pair<Boolean, String> {
        Termux.run(ctx, "cd ~/sara_native/$id && (nohup bash sara_build.sh > /dev/null 2>&1 &); echo started")
        val t0 = System.currentTimeMillis()
        var tick = 0
        while (System.currentTimeMillis() - t0 < 40 * 60 * 1000L) {
            if (Builder.stopped(st)) { Termux.run(ctx, "pkill -f gradle; pkill -f kotlin"); return Pair(false, "STOPPED") }
            try { Thread.sleep(20_000) } catch (e: InterruptedException) { }
            tick++
            val r = Termux.run(ctx, "cat ~/sara_native/$id/build.status 2>/dev/null || echo RUNNING").trim().lines().lastOrNull { it.isNotBlank() }?.trim() ?: "RUNNING"
            if (r.matches(Regex("\\d+"))) {
                if (r == "0") return Pair(true, "")
                val dg = Termux.run(ctx, "cd ~/sara_native/$id && grep -E '^e: |error:|ERROR:|\\.xml:[0-9]+|Could not (resolve|find)|What went wrong|Execution failed|NOENV|Duplicate|not found' build.log | head -70; echo '---TAIL---'; tail -15 build.log")
                return Pair(false, dg)
            }
            if (tick % 6 == 0) Builder.say(st, "Gradle build chal rahi hai (${(System.currentTimeMillis() - t0) / 60000} min)...")
        }
        return Pair(false, "TIMEOUT: build 40 minute mein khatam nahi hui")
    }

    private fun buildLoop(ctx: Context, st: Builder.State, id: String, title: String, plan: List<Pair<String, String>>, features: String,
                          contract: String, notes: String, mainPath: String, focus: String = "") {
        val meta = Builder.loadMeta(ctx, "native-$id")
        val deps = ArrayList<String>(); meta.optJSONArray("deps")?.let { a -> for (i in 0 until a.length()) deps.add(a.optString(i)) }
        val goal = meta.optString("goal", id)
        val files = readAll(ctx, id)
        val dirty = LinkedHashSet<String>(); dirty.addAll(files.keys); dirty.addAll(listOf("settings.gradle.kts", "build.gradle.kts", "gradle.properties", "app/build.gradle.kts"))
        val seen = HashMap<String, Int>()
        // build script
        write(ctx, id, "sara_build.sh", buildScript(id)); dirty.add("sara_build.sh")
        // Purane project (jo is version se pehle bane) mein SaraApp.kt / SaraCrash.kt nahi hoti jabke manifest unhe maangta hai
        // => app khulte hi ClassNotFoundException se band. Isliye har build se pehle ye ensure karo.
        run {
            val base = "app/src/main/java/${pkgPath(id)}"
            for ((n, txt) in listOf("SaraCrash.kt" to crashKt(id), "SaraApp.kt" to appKt(id))) {
                write(ctx, id, "$base/$n", txt); files["$base/$n"] = txt; dirty.add("$base/$n")
            }
            val mp = "app/src/main/AndroidManifest.xml"
            files[mp]?.let { m -> val fx = fixManifest(m); if (fx != m) { files[mp] = fx; write(ctx, id, mp, fx); dirty.add(mp) } }
            // purane project mein naya design kit (colours, styles, card/input drawables) nahi hota: jod do
            if (files["app/src/main/res/values/sara_theme.xml"]?.contains("sara_surface") != true) {
                designKit(ctx, id, title, meta.optJSONObject("palette"))
                files.putAll(readAll(ctx, id)); dirty.addAll(files.keys)
            }
        }
        for (round in 1..MAXROUNDS) {
            if (Builder.stopped(st)) { Builder.finish(ctx, st, "stopped", "user ne roka"); return }
            // free static check + fix (build se pehle)
            for (pass in 1..3) {
                val issues = staticCheck(files)
                if (issues.isEmpty()) break
                Builder.say(st, "Static check: ${issues.size} masle, theek kar rahi hoon (pass $pass)")
                for (e in issues.groupBy { it.path }.entries.take(5)) {
                    val cur = files[e.key] ?: continue
                    val c = contextFor(goal, title, features, notes, contract, plan, files.filterKeys { it != e.key }, id)
                    val fx = gen(st, e.key, plan.firstOrNull { it.first == e.key }?.second ?: e.key, c, cur, e.value.joinToString("\n") { "- " + it.text }) ?: continue
                    val clean = sanitize(e.key, fx, mainPath)
                    if (clean.length < cur.length / 3) continue
                    write(ctx, id, e.key, clean); files[e.key] = clean; dirty.add(e.key)
                }
            }
            if (round == 1 && !Builder.stopped(st) && Store.b("buildreview", true)) {
                st.phase = "review"; Builder.say(st, "Doosra AI model app ko parakh raha hai (har feature end-to-end)...")
                val defects = try { reviewNative(title, features, files, focus, Router.last) } catch (e: Exception) { emptyList() }
                if (defects.isEmpty()) Builder.say(st, "Reviewer ko koi asli kami nahi mili.")
                else {
                    Builder.say(st, "Reviewer ne ${defects.size} kamiyan pakdin, theek kar rahi hoon")
                    for (e in defects.groupBy { it.path }.entries.take(5)) {
                        if (Builder.stopped(st)) break
                        val cur = files[e.key] ?: continue
                        val c = contextFor(goal, title, features, notes, contract, plan, files.filterKeys { it != e.key }, id)
                        val fx = gen(st, e.key, plan.firstOrNull { it.first == e.key }?.second ?: e.key, c, cur, e.value.joinToString("\n") { "- " + it.text }, Router.last) ?: continue
                        val clean = sanitize(e.key, fx, mainPath)
                        if (clean.length < cur.length / 3) continue
                        write(ctx, id, e.key, clean); files[e.key] = clean; dirty.add(e.key)
                    }
                }
            }
            for ((k, v) in files.entries.toList()) {
                val n = stripShow(k, v)
                if (n != v) { write(ctx, id, k, n); files[k] = n; dirty.add(k); Work.add("code", "Crash fix: $k", "Switch showText hata diya (null text crash)") }
            }
            st.phase = "build"
            Builder.say(st, "Termux mein files bhej rahi hoon (round $round)...")
            val err = syncTermux(ctx, id, dirty)
            if (err.isNotEmpty()) { Builder.finish(ctx, st, "failed", "Termux ko files nahi bhej saki: ${err.take(150)}"); return }
            dirty.clear()
            Builder.say(st, "Gradle build shuru (round $round/$MAXROUNDS). Pehli baar libraries download hoti hain, 5-15 min.")
            val (ok, digest) = runBuild(ctx, st, id)
            if (digest == "STOPPED") { Builder.finish(ctx, st, "stopped", "user ne roka"); return }
            if (ok) {
                Memory.journal("kaam", "native app APK bani: $id")
                Builder.finish(ctx, st, "done", "APK READY: Downloads/$id.apk (Files app se kholo, install karo; 'unknown apps' ki ijazat deni pad sakti hai). Round $round mein build ho gayi. " +
                    "Bug ya naya feature ho to bolo: fix_native_app(name='$id'). App crash ho to dobara kholo ke baad fix_native_app bulao, main crash report khud parh lungi.")
                return
            }
            if (digest.startsWith("TIMEOUT")) { Builder.finish(ctx, st, "failed", digest); return }
            if (digest.contains("NOENV")) { Builder.finish(ctx, st, "failed", "Build environment nahi mila. SaraAI folder mein Termux par ek baar 'bash setup.sh' chalao, phir fix_native_app(name='$id') bulao."); return }
            val dg = parse(digest, id)
            val key = dg.byFile.entries.joinToString("|") { it.key + it.value.firstOrNull() }.ifEmpty { digest.take(200) }
            val n = (seen[key] ?: 0) + 1; seen[key] = n
            Builder.say(st, "Build fail: ${dg.byFile.values.sumOf { it.size }} errors, ${dg.byFile.size} files")
            if (n >= 3) { Builder.finish(ctx, st, "failed", "Wahi error 3 baar aaya, loop rok diya. Aakhri error: " + digest.lines().firstOrNull { it.startsWith("e:") || it.contains("error") }.orEmpty().take(200) + ". fix_native_app se request likho ya naya tareeqa batao."); return }
            if (dg.badDeps.isNotEmpty()) {
                val gone = dg.badDeps.filter { d -> deps.any { it == d } }
                if (gone.isNotEmpty()) {
                    deps.removeAll(gone.toSet()); Builder.say(st, "Library nahi mili/download nahi hui: ${gone.joinToString()}")
                    skeleton(ctx, id, title, deps, meta.optJSONObject("palette")); dirty.addAll(listOf("app/build.gradle.kts", "app/src/main/res/values/sara_theme.xml"))
                    Builder.saveMeta(ctx, "native-$id", meta.put("deps", JSONArray(deps)))
                    if (dg.byFile.isEmpty()) { Builder.finish(ctx, st, "failed", "Library ${gone.joinToString()} download nahi hui (internet?). Internet theek karke fix_native_app bulao."); return }
                } else if (dg.byFile.isEmpty()) { Builder.finish(ctx, st, "failed", "Library download nahi hui: ${dg.badDeps.joinToString()}. Internet check karo."); return }
            }
            var targets = dg.byFile
            if (targets.isEmpty()) {
                val pick = Builder.jsonOf(Builder.ask("Android build doctor. Output JSON only.",
                    "Gradle build failed. Log:\n${digest.take(5000)}\nFILES:\n" + files.keys.joinToString("\n") +
                        "\nReturn JSON {\"files\":[paths that must be changed], \"problem\":\"what is wrong\"}", 1500, json = true, role = "plan"))
                val lm = LinkedHashMap<String, MutableList<String>>()
                pick?.optJSONArray("files")?.let { a -> for (i in 0 until a.length()) { val p = a.optString(i); if (files.containsKey(p)) lm[p] = mutableListOf(pick.optString("problem", "build error") + " | log: " + digest.take(600)) } }
                if (lm.isEmpty()) { Builder.finish(ctx, st, "failed", "Build fail hui aur error samajh nahi aaya: " + digest.lines().firstOrNull { it.isNotBlank() }.orEmpty().take(200)); return }
                targets = lm
            }
            st.phase = "fix"
            for (e in targets.entries.take(5)) {
                if (Builder.stopped(st)) { Builder.finish(ctx, st, "stopped", "user ne roka"); return }
                val cur = files[e.key] ?: continue
                Builder.say(st, "Compile error theek: ${e.key.substringAfterLast('/')}")
                val c = contextFor(goal, title, features, notes, contract, plan, files.filterKeys { it != e.key }, id)
                val fx = gen(st, e.key, plan.firstOrNull { it.first == e.key }?.second ?: e.key, c, cur, e.value.joinToString("\n") { "- " + it }) ?: continue
                val clean = sanitize(e.key, fx, mainPath)
                if (clean.length < cur.length / 3) continue
                write(ctx, id, e.key, clean); files[e.key] = clean; dirty.add(e.key)
            }
        }
        Builder.finish(ctx, st, "failed", "$MAXROUNDS round mein bhi build nahi hui. Project app storage mein hai; fix_native_app(name='$id') dobara bulao ya request likho.")
    }
}
