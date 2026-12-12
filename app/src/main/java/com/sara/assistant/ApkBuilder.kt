package com.sara.assistant

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Website ko asli Android app (APK) banane ka chhota WebView project. Build Termux mein hoti hai (jaise SARA khud). */
object ApkBuilder {
    fun idOf(name: String): String {
        val c = Sites.clean(name).replace('-', '_')
        return if (c.isEmpty() || c[0].isDigit()) "a$c" else c
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** null = site bahut bari (3 MB se zyada) */
    fun buildZip(ctx: Context, siteName: String, label: String): ByteArray? {
        val root = File(Sites.dir(ctx), siteName)
        val files = root.walkTopDown().filter { it.isFile && it.name != "index.prev.html" }.toList()
        if (files.sumOf { it.length() } > 3L * 1024 * 1024) return null
        val id = idOf(siteName)
        val pkg = "com.sara.gen.app_$id"
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            fun put(path: String, text: String) { z.putNextEntry(ZipEntry(path)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            put("settings.gradle.kts", "pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\n" +
                "dependencyResolutionManagement { repositories { google(); mavenCentral() } }\n" +
                "rootProject.name = \"$id\"\ninclude(\":app\")\n")
            put("build.gradle.kts", "plugins {\n    id(\"com.android.application\") version \"8.5.2\" apply false\n" +
                "    id(\"org.jetbrains.kotlin.android\") version \"1.9.24\" apply false\n}\n")
            put("gradle.properties", "org.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8\nandroid.nonTransitiveRClass=true\n")
            put("app/build.gradle.kts", "plugins {\n    id(\"com.android.application\")\n    id(\"org.jetbrains.kotlin.android\")\n}\n" +
                "android {\n    namespace = \"$pkg\"\n    compileSdk = 34\n    defaultConfig {\n        applicationId = \"$pkg\"\n" +
                "        minSdk = 26\n        targetSdk = 34\n        versionCode = 1\n        versionName = \"1.0\"\n    }\n" +
                "    compileOptions {\n        sourceCompatibility = JavaVersion.VERSION_17\n        targetCompatibility = JavaVersion.VERSION_17\n    }\n" +
                "    kotlinOptions { jvmTarget = \"17\" }\n}\n")
            put("app/src/main/AndroidManifest.xml", "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
                "    <uses-permission android:name=\"android.permission.INTERNET\"/>\n" +
                "    <application android:label=\"${esc(label)}\" android:theme=\"@android:style/Theme.Material.NoActionBar\" android:usesCleartextTraffic=\"true\">\n" +
                "        <activity android:name=\".MainActivity\" android:exported=\"true\" android:configChanges=\"orientation|screenSize|keyboardHidden\">\n" +
                "            <intent-filter>\n                <action android:name=\"android.intent.action.MAIN\"/>\n" +
                "                <category android:name=\"android.intent.category.LAUNCHER\"/>\n            </intent-filter>\n" +
                "        </activity>\n    </application>\n</manifest>\n")
            put("app/src/main/java/com/sara/gen/app_$id/MainActivity.kt", "package $pkg\n\n" +
                "import android.app.Activity\nimport android.os.Bundle\nimport android.webkit.WebChromeClient\nimport android.webkit.WebView\nimport android.webkit.WebViewClient\n\n" +
                "class MainActivity : Activity() {\n    private lateinit var w: WebView\n" +
                "    override fun onCreate(b: Bundle?) {\n        super.onCreate(b)\n        w = WebView(this)\n" +
                "        w.settings.javaScriptEnabled = true\n        w.settings.domStorageEnabled = true\n        w.settings.allowFileAccess = true\n" +
                "        w.settings.mediaPlaybackRequiresUserGesture = false\n        w.webViewClient = WebViewClient()\n        w.webChromeClient = WebChromeClient()\n" +
                "        setContentView(w)\n        w.loadUrl(\"file:///android_asset/index.html\")\n    }\n" +
                "    override fun onBackPressed() { if (w.canGoBack()) w.goBack() else super.onBackPressed() }\n}\n")
            val script = "#!/data/data/com.termux/files/usr/bin/bash\nset -e\n" +
                "if [ -f @@HOME/.sara_env ]; then . @@HOME/.sara_env; else echo \"Build environment nahi mila. SaraAI folder mein ek baar 'bash setup.sh' chalao.\"; exit 1; fi\n" +
                "cd \"@@(dirname \"@@0\")\"\n" +
                "echo \"sdk.dir=@@ANDROID_HOME\" > local.properties\n" +
                "grep -q aapt2FromMavenOverride gradle.properties 2>/dev/null || echo \"android.aapt2FromMavenOverride=@@PREFIX/bin/aapt2\" >> gradle.properties\n" +
                "G=\"@@HOME/gradle-8.9/bin/gradle\"\n[ -x \"@@G\" ] || G=\"@@(command -v gradle)\"\n" +
                "\"@@G\" assembleDebug --no-daemon\n" +
                "OUT=\"@@HOME/storage/downloads\"\n[ -d \"@@OUT\" ] || OUT=\"@@HOME\"\n" +
                "cp app/build/outputs/apk/debug/app-debug.apk \"@@OUT/$id.apk\"\n" +
                "echo\necho \"APK READY: @@OUT/$id.apk  (Files app > Downloads se install karo)\"\n"
            put("build_app.sh", script.replace("@@", "$"))
            for (f in files) {
                val rel = f.relativeTo(root).path.replace(File.separatorChar, '/')
                z.putNextEntry(ZipEntry("app/src/main/assets/$rel"))
                z.write(f.readBytes())
                z.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
