package com.sara.assistant

import android.os.Build
import android.os.PowerManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Phone ka PIN/password Android Keystore (AES-GCM) se encrypt karke rakhta hai. Plain text kahin save nahi hota,
 *  aur AI model ko kabhi nahi bheja jata. Sirf unlock karte waqt decrypt hota hai. */
object PinVault {
    private const val ALIAS = "sara_lock_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return g.generateKey()
    }

    fun save(secret: String): Boolean = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val enc = c.doFinal(secret.toByteArray(Charsets.UTF_8))
        Store.put("lock_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
        Store.put("lock_iv", Base64.encodeToString(c.iv, Base64.NO_WRAP))
        true
    } catch (e: Exception) { false }

    fun has(): Boolean = Store.s("lock_enc").isNotEmpty() && Store.s("lock_iv").isNotEmpty()

    fun clear() { Store.put("lock_enc", ""); Store.put("lock_iv", "") }

    private fun read(): String? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(Store.s("lock_iv"), Base64.NO_WRAP)))
        String(c.doFinal(Base64.decode(Store.s("lock_enc"), Base64.NO_WRAP)), Charsets.UTF_8)
    } catch (e: Exception) { null }

    /** Screen jagana, upar swipe, phir PIN ya password daalna. Result: kya hua. */
    @Suppress("DEPRECATION")
    fun unlock(ctx: Context): String {
        if (!Store.b("unlockon", false)) return "Voice Phone Unlock band hai. Settings > Phone & Messaging > Phone Unlock mein ON karo."
        if (!has()) return "Phone ka lock (PIN/password) abhi save nahi hai. Phone Unlock screen mein save karo."
        val svc = SaraAccessibilityService.inst ?: return "Accessibility OFF hai"
        val pin = read() ?: return "Saved lock padh nahi saki, dobara save karo."
        try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) {
                pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "sara:unlock").acquire(4000)
                Thread.sleep(1200)
            }
        } catch (e: Exception) { }
        svc.swipe("up")                 // keyguard ko upar kheenchna
        Thread.sleep(1000)
        val kind = Store.s("locktype", "PIN")
        if (kind == "PIN") {
            for (d in pin) {
                if (!svc.clickText(d.toString(), true)) {
                    svc.swipe("up"); Thread.sleep(600)
                    if (!svc.clickText(d.toString(), true)) return "Lock screen par number buttons nahi mile. Screen ko haath se upar kheench kar dobara bolo."
                }
                Thread.sleep(180)
            }
            Thread.sleep(300)
            svc.clickText("Enter", true) || svc.clickText("OK", true) || svc.clickText("Done", true)
        } else {
            if (!svc.typeText(pin, true)) return "Password box nahi mila. Screen ko haath se upar kheench kar dobara bolo."
            Thread.sleep(300)
            svc.pressKey("enter")
        }
        Thread.sleep(1200)
        Memory.journal("kaam", "phone unlock koshish")
        return "unlock ki koshish kar di. read_screen se check karo ke home aaya ya nahi."
    }
}
