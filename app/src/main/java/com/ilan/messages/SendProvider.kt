package com.ilan.messages

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle

/**
 * Lets "אנשי הקשר שלי" send a text through this app (the phone's SMS app), e.g. "decline with a message" on an
 * incoming call — Android blocks SMS permissions for apps installed outside the Play Store, but this app already sends.
 * Only that app may call it. The message is saved in the conversation like any message sent from here.
 */
class SendProvider : ContentProvider() {
    private val allowed = setOf("com.ilan.contacts")

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        val caller = callingPackage
        // the package name alone can be taken by any app: it must also be signed with exactly our signature
        if (caller == null || caller !in allowed ||
            ctx.packageManager.checkSignatures(ctx.packageName, caller) != android.content.pm.PackageManager.SIGNATURE_MATCH)
            throw SecurityException("not allowed")
        if (method != "send") return null
        val to = extras?.getString("to").orEmpty(); val text = extras?.getString("text").orEmpty()
        val ok = to.isNotBlank() && text.isNotBlank() && SmsRepo.send(ctx, to, text)
        return Bundle().apply { putBoolean("ok", ok) }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
