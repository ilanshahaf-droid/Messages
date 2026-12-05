package com.ilan.messages

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Talks to "אנשי הקשר שלי": its tags / note for the person, and one shared spam list for calls and messages. */
object ContactsBridge {
    private val INFO = Uri.parse("content://com.ilan.contacts.info")
    data class Info(val name: String, val lookup: String, val tags: List<String>, val note: String, val spam: Boolean)

    @Volatile private var spam: Set<String> = emptySet()
    @Volatile private var loadedAt = 0L
    private var app: Context? = null

    /** same key as "אנשי הקשר שלי": the last 9 digits */
    fun key(a: String): String {
        if (Classifier.isAlphaSender(a)) return ""
        var d = a.filter { it.isDigit() }
        if (d.startsWith("972")) d = "0" + d.substring(3)
        return if (d.length < 3) "" else d.takeLast(9)
    }

    /** loads the shared spam list (at most once a minute unless forced) */
    fun ensure(c: Context, force: Boolean = false) {
        app = c.applicationContext
        if (!force && System.currentTimeMillis() - loadedAt < 60_000) return
        runCatching {
            val s = HashSet<String>()
            c.contentResolver.query(Uri.withAppendedPath(INFO, "spam"), null, null, null, null)?.use { q -> while (q.moveToNext()) s += q.getString(0) }
            spam = s
        }
        loadedAt = System.currentTimeMillis()
    }

    fun isSpam(address: String): Boolean = key(address).let { it.isNotEmpty() && it in spam }

    fun info(c: Context, address: String): Info? = runCatching {
        if (Classifier.isAlphaSender(address)) return null
        c.contentResolver.query(INFO.buildUpon().appendPath("number").appendQueryParameter("n", address).build(), null, null, null, null)?.use { q ->
            if (!q.moveToFirst()) return null
            Info(q.getString(0) ?: "", q.getString(1) ?: "", (q.getString(2) ?: "").split("|").filter { it.isNotBlank() },
                q.getString(3) ?: "", q.getInt(4) == 1)
        }
    }.getOrNull()

    /** marking a conversation as spam (or not) here updates the list in "אנשי הקשר שלי" too */
    fun setSpam(address: String, on: Boolean) {
        val c = app ?: return
        val k = key(address); if (k.isEmpty()) return
        spam = if (on) spam + k else spam - k
        Thread {
            runCatching {
                if (on) c.contentResolver.insert(Uri.withAppendedPath(INFO, "spam"), ContentValues().apply { put("n", address) })
                else c.contentResolver.delete(Uri.withAppendedPath(INFO, "spam"), null, arrayOf(address))
            }
        }.start()
    }

    /** opens the person's page in "אנשי הקשר שלי" */
    fun open(c: Context, address: String, lookup: String?) {
        val i = Intent().setClassName("com.ilan.contacts", "com.ilan.contacts.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!lookup.isNullOrBlank()) i.putExtra("openLookup", lookup) else i.putExtra("openNumber", address)
        runCatching { c.startActivity(i) }
    }
}
