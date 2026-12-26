package com.ilan.messages

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONObject

/**
 * Settings backup to a file the user keeps (e.g. in Drive): design, folders and which conversations are in them,
 * sender types, stars, pins, popup and quick replies, recent emoji.
 * Deliberately NOT included: the budget (CardSync) key and its queue, and codes.
 * Conversations are matched by the phone's own conversation ids, which stay the same after reinstalling the app.
 */
object Backup {
    private const val FORMAT = "messages-settings-v1"
    private val FILES = listOf("store", "emoji")

    private fun dump(sp: SharedPreferences): JSONObject {
        val o = JSONObject()
        sp.all.forEach { (k, v) ->
            if (k.startsWith("mute_")) return@forEach       // temporary
            val t = when (v) {
                is String -> JSONObject().put("t", "s").put("v", v)
                is Boolean -> JSONObject().put("t", "b").put("v", v)
                is Int -> JSONObject().put("t", "i").put("v", v)
                is Long -> JSONObject().put("t", "l").put("v", v)
                is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                else -> null
            }
            if (t != null) o.put(k, t)
        }
        return o
    }

    fun export(ctx: Context, uri: Uri): Boolean = try {
        val root = JSONObject().put("format", FORMAT).put("app_version", BuildConfigVersion.name(ctx))
            .put("created", System.currentTimeMillis())
        val files = JSONObject()
        FILES.forEach { files.put(it, dump(ctx.getSharedPreferences(it, Context.MODE_PRIVATE))) }
        root.put("files", files)
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(root.toString(2).toByteArray(Charsets.UTF_8)) }
        true
    } catch (_: Exception) { false }

    /** Returns null on success, or an error message in Hebrew. */
    fun import(ctx: Context, uri: Uri): String? { return try {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return "לא ניתן לקרוא את הקובץ"
        val root = JSONObject(text)
        if (root.optString("format") != FORMAT) return "זה לא קובץ גיבוי של ההודעות שלי"
        val files = root.getJSONObject("files")
        FILES.forEach { name ->
            val o = files.optJSONObject(name) ?: return@forEach
            val e = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            o.keys().forEach { k ->
                val t = o.getJSONObject(k)
                when (t.optString("t")) {
                    "s" -> e.putString(k, t.getString("v"))
                    "b" -> e.putBoolean(k, t.getBoolean("v"))
                    "i" -> e.putInt(k, t.getInt("v"))
                    "l" -> e.putLong(k, t.getLong("v"))
                    "f" -> e.putFloat(k, t.getDouble("v").toFloat())
                }
            }
            e.commit()
        }
        Store.reload()
        null
    } catch (e: Exception) { "הייבוא נכשל: " + (e.message ?: "") } }
}

object BuildConfigVersion {
    fun name(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) { "" }
}
