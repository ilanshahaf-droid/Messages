package com.ilan.messages

import android.Manifest
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat

data class ThreadInfo(
    val id: Long,
    val address: String,
    val name: String?,
    val snippet: String,
    val date: Long,
    val lastType: Int,
    val unread: Int,
    val lastIncomingBody: String?,
    val lastIncomingDate: Long,
    val hasOutgoing: Boolean,
    val category: Category,
    val recipients: List<String> = listOf(address),
    val names: List<String> = emptyList(),     // display names of a group's members
    val photo: String? = null                  // contact photo uri
) {
    val isGroup get() = recipients.size > 1
    val title: String get() = if (isGroup) names.joinToString(", ") else name ?: address
}

/** One message (SMS or MMS). For MMS, [parts] holds images/files and [from] the sender in group chats. */
data class Msg(val id: Long, val body: String, val date: Long, val type: Int,
               val isMms: Boolean = false, val parts: List<MmsPart> = emptyList(), val from: String? = null,
               val status: Int = -1) {
    /** the carrier confirmed the SMS reached the other phone (delivery report) */
    val delivered get() = !isMms && status == Telephony.Sms.STATUS_COMPLETE && type == Telephony.Sms.MESSAGE_TYPE_SENT
    val key get() = (if (isMms) "m" else "s") + id
    val incoming get() = type == Telephony.Sms.MESSAGE_TYPE_INBOX
    val failed get() = type == Telephony.Sms.MESSAGE_TYPE_FAILED
    val pending get() = type == Telephony.Sms.MESSAGE_TYPE_OUTBOX || type == Telephony.Sms.MESSAGE_TYPE_QUEUED
}

data class Contact(val name: String, val number: String)

object SmsRepo {
    // all contacts, loaded in ONE query (much faster than a lookup per conversation)
    @Volatile private var contacts: Map<String, String> = emptyMap()
    @Volatile private var photos: Map<String, String> = emptyMap()
    @Volatile private var contactsAt = 0L

    private fun key(a: String): String {
        if (Classifier.isAlphaSender(a)) return a.trim().lowercase()
        val d = a.filter { it.isDigit() }
        return if (d.length > 9) d.takeLast(9) else d
    }

    private fun ensureContacts(ctx: Context, force: Boolean = false) {
        if (!force && contacts.isNotEmpty() && System.currentTimeMillis() - contactsAt < 10 * 60_000) return
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return
        val m = HashMap<String, String>()
        val ph = HashMap<String, String>()
        try {
            ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.PHOTO_URI, ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI),
                null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val k = key(n); if (k.length >= 3 && !m.containsKey(k)) m[k] = name
                    val photo = c.getString(2) ?: c.getString(3)
                    if (k.length >= 3 && photo != null && !ph.containsKey(k)) ph[k] = photo
                }
            }
        } catch (_: Exception) { }
        contacts = m; photos = ph; contactsAt = System.currentTimeMillis()
    }

    fun has(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    /** Uses the system role (reliable on Samsung) rather than getDefaultSmsPackage. */
    fun isDefault(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 29) try {
            val rm = ctx.getSystemService(android.app.role.RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_SMS)) return rm.isRoleHeld(android.app.role.RoleManager.ROLE_SMS)
        } catch (_: Exception) { }
        return Telephony.Sms.getDefaultSmsPackage(ctx) == ctx.packageName
    }

    fun contactName(ctx: Context, address: String): String? {
        if (address.isBlank() || Classifier.isAlphaSender(address)) return null
        ensureContacts(ctx)
        return contacts[key(address)]
    }

    fun clearNameCache() { contactsAt = 0L }

    fun photoFor(ctx: Context, address: String): String? {
        if (Classifier.isAlphaSender(address)) return null
        ensureContacts(ctx); return photos[key(address)]
    }

    private val avatarCache = android.util.LruCache<String, android.graphics.Bitmap>(120)

    fun cachedAvatar(uri: String): android.graphics.Bitmap? = avatarCache.get(uri)

    /** Loads a contact photo, scaled down to about [px] pixels. */
    fun avatarBitmap(ctx: Context, uri: String, px: Int = 192): android.graphics.Bitmap? {
        avatarCache.get(uri)?.let { return it }
        return try {
            val u = Uri.parse(uri)
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
            var sample = 1; while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= px) sample *= 2
            ctx.contentResolver.openInputStream(u)?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            }?.also { avatarCache.put(uri, it) }
        } catch (_: Exception) { null }
    }

    private fun contactNameCached(address: String): String? =
        if (Classifier.isAlphaSender(address)) null else contacts[key(address)]

    fun searchContacts(ctx: Context, q: String): List<Contact> {
        if (q.isBlank() || !has(ctx, Manifest.permission.READ_CONTACTS)) return emptyList()
        val out = ArrayList<Contact>()
        try {
            val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(q))
            ctx.contentResolver.query(uri, arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                val seen = HashSet<String>()
                while (c.moveToNext() && out.size < 20) {
                    val num = c.getString(1) ?: continue
                    if (seen.add(Classifier.norm(num))) out.add(Contact(c.getString(0) ?: num, num))
                }
            }
        } catch (_: Exception) { }
        return out
    }

    private class B(val id: Long, val address: String, val snippet: String, val date: Long, val type: Int) {
        var unread = 0; var inBody: String? = null; var inDate = 0L; var out = false
    }

    /** last loaded list, kept in memory and on disk so the app opens instantly */
    @Volatile var cached: List<ThreadInfo>? = null

    fun cachedThreads(ctx: Context): List<ThreadInfo> {
        cached?.let { return it }
        val f = java.io.File(ctx.filesDir, "threads.json")
        if (!f.exists()) return emptyList()
        return try {
            val a = org.json.JSONArray(f.readText())
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val addr = o.getString("a"); val name = o.optString("n").ifEmpty { null }
                val inBody = if (o.has("ib")) o.getString("ib") else null; val out = o.optBoolean("o")
                val rec = o.optString("r").split(";").filter { it.isNotBlank() }.ifEmpty { listOf(addr) }
                ThreadInfo(o.getLong("id"), addr, name, o.optString("s"), o.getLong("d"), o.optInt("t"), o.optInt("u"),
                    inBody, o.optLong("id2"), out, Classifier.classify(addr, inBody, name != null, out),
                    rec, rec.map { contactNameCached(it) ?: it }, o.optString("p").ifEmpty { null })
            }.also { cached = it }
        } catch (_: Exception) { emptyList() }
    }

    private fun saveCache(ctx: Context, l: List<ThreadInfo>) {
        cached = l
        try {
            val a = org.json.JSONArray()
            l.forEach { t ->
                val o = org.json.JSONObject().put("id", t.id).put("a", t.address).put("s", t.snippet.take(200)).put("d", t.date)
                    .put("t", t.lastType).put("u", t.unread).put("id2", t.lastIncomingDate).put("o", t.hasOutgoing)
                if (t.name != null) o.put("n", t.name)
                if (t.isGroup) o.put("r", t.recipients.joinToString(";"))
                if (t.photo != null) o.put("p", t.photo)
                if (t.lastIncomingBody != null) o.put("ib", t.lastIncomingBody.take(600))
                a.put(o)
            }
            java.io.File(ctx.filesDir, "threads.json").writeText(a.toString())
        } catch (_: Exception) { }
    }

    /**
     * Fast update: reads only messages newer than the saved list and merges them in
     * (takes a fraction of a second, so a new message shows up right away when the app opens).
     */
    fun quickRefresh(ctx: Context): List<ThreadInfo>? {
        val base = cachedThreads(ctx).takeIf { it.isNotEmpty() } ?: return null
        if (!has(ctx, Manifest.permission.READ_SMS)) return null
        val since = base.maxOf { it.date }
        val map = LinkedHashMap<Long, ThreadInfo>().apply { base.forEach { put(it.id, it) } }
        var changed = false
        fun merge(tid: Long, address: String?, text: String, date: Long, incoming: Boolean, unread: Boolean) {
            val old = map[tid]
            val addr = old?.address ?: address ?: return
            val name = old?.name ?: contactName(ctx, addr)
            val inBody = if (incoming && (old == null || date >= old.lastIncomingDate)) text else old?.lastIncomingBody
            val out = (old?.hasOutgoing ?: false) || !incoming
            val newer = old == null || date >= old.date
            map[tid] = ThreadInfo(tid, addr, name,
                if (newer) text else old!!.snippet, if (newer) date else old!!.date,
                if (newer) (if (incoming) Telephony.Sms.MESSAGE_TYPE_INBOX else Telephony.Sms.MESSAGE_TYPE_SENT) else old!!.lastType,
                (old?.unread ?: 0) + (if (unread) 1 else 0), inBody,
                if (incoming && (old == null || date >= old.lastIncomingDate)) date else old?.lastIncomingDate ?: 0L, out,
                if ((old?.recipients?.size ?: 1) > 1) Category.PERSONAL else Classifier.classify(addr, inBody, name != null, out),
                old?.recipients ?: listOf(addr), old?.names ?: listOf(name ?: addr), old?.photo ?: photoFor(ctx, addr))
            changed = true
        }
        try {
            ctx.contentResolver.query(Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.READ, Telephony.Sms.TYPE),
                Telephony.Sms.DATE + ">?", arrayOf(since.toString()), Telephony.Sms.DATE + " ASC")?.use { c ->
                while (c.moveToNext()) {
                    val inc = c.getInt(5) == Telephony.Sms.MESSAGE_TYPE_INBOX
                    merge(c.getLong(0), c.getString(1), c.getString(2) ?: "", c.getLong(3), inc, inc && c.getInt(4) == 0)
                }
            }
        } catch (_: Exception) { }
        try {
            ctx.contentResolver.query(Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID, Telephony.Mms.THREAD_ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.READ),
                Telephony.Mms.DATE + ">? AND " + Telephony.Mms.MESSAGE_BOX + "!=" + Telephony.Mms.MESSAGE_BOX_DRAFTS,
                arrayOf((since / 1000).toString()), Telephony.Mms.DATE + " ASC")?.use { c ->
                while (c.moveToNext()) {
                    val date = c.getLong(2) * 1000
                    if (date <= since) continue
                    val (text, parts) = Mms.parts(ctx, c.getLong(0))
                    val snip = listOfNotNull(if (parts.any { it.isImage }) "📷 תמונה" else if (parts.isNotEmpty()) "📎 קובץ" else null,
                        text.ifBlank { null }).joinToString(" ").ifBlank { "MMS" }
                    val inc = c.getInt(3) == Telephony.Mms.MESSAGE_BOX_INBOX
                    merge(c.getLong(1), if (inc) Mms.sender(ctx, c.getLong(0)) else null, snip, date, inc, inc && c.getInt(4) == 0)
                }
            }
        } catch (_: Exception) { }
        if (!changed) return null
        return map.values.sortedByDescending { it.date }.also { cached = it }
    }

    fun loadThreads(ctx: Context): List<ThreadInfo> {
        if (!has(ctx, Manifest.permission.READ_SMS)) return emptyList()
        ensureContacts(ctx)
        val map = LinkedHashMap<Long, B>()
        try {
            ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.READ, Telephony.Sms.TYPE),
                null, null, Telephony.Sms.DATE + " DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val tid = c.getLong(0)
                    val type = c.getInt(5)
                    var b = map[tid]
                    if (b == null) {
                        b = B(tid, c.getString(1) ?: "", c.getString(2) ?: "", c.getLong(3), type)
                        map[tid] = b
                    }
                    if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) {
                        if (c.getInt(4) == 0) b.unread++
                        if (b.inBody == null) { b.inBody = c.getString(2); b.inDate = c.getLong(3) }
                    } else b.out = true
                }
            }
        } catch (_: Exception) { }
        // ---- MMS: newest per conversation, unread counts ----
        class M(val id: Long, val date: Long, val box: Int) { var unread = 0 }
        val mms = HashMap<Long, M>()
        try {
            ctx.contentResolver.query(Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID, Telephony.Mms.THREAD_ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX, Telephony.Mms.READ),
                Telephony.Mms.MESSAGE_BOX + "!=" + Telephony.Mms.MESSAGE_BOX_DRAFTS, null, Telephony.Mms.DATE + " DESC")?.use { c ->
                while (c.moveToNext()) {
                    val tid = c.getLong(1)
                    var m = mms[tid]
                    if (m == null) { m = M(c.getLong(0), c.getLong(2) * 1000, c.getInt(3)); mms[tid] = m }
                    if (c.getInt(3) == Telephony.Mms.MESSAGE_BOX_INBOX && c.getInt(4) == 0) m.unread++
                }
            }
        } catch (_: Exception) { }
        val recipients = if (mms.isEmpty()) emptyMap() else threadRecipients(ctx)
        for ((tid, m) in mms) {
            val b = map[tid]
            val rec = recipients[tid] ?: emptyList()
            if (b == null || m.date > b.date) {
                val (text, parts) = Mms.parts(ctx, m.id)
                val snip = listOfNotNull(
                    if (parts.any { it.isImage }) "📷 תמונה" else if (parts.any { it.isVideo }) "🎬 סרטון" else if (parts.isNotEmpty()) "📎 קובץ" else null,
                    text.ifBlank { null }).joinToString(" ")
                val type = if (m.box == Telephony.Mms.MESSAGE_BOX_INBOX) Telephony.Sms.MESSAGE_TYPE_INBOX else Telephony.Sms.MESSAGE_TYPE_SENT
                val nb = B(tid, b?.address ?: rec.firstOrNull() ?: "", snip.ifBlank { "MMS" }, m.date, type)
                if (b != null) { nb.unread = b.unread; nb.inBody = b.inBody; nb.inDate = b.inDate; nb.out = b.out }
                if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) { if (nb.inBody == null || m.date > nb.inDate) { nb.inBody = text; nb.inDate = m.date } }
                else nb.out = true
                map[tid] = nb
            }
            map[tid]!!.unread += m.unread
        }
        val result = map.values.sortedByDescending { it.date }.map { b ->
            val rec = recipients[b.id]?.takeIf { it.size > 1 } ?: listOf(b.address)
            val name = contactName(ctx, b.address)
            ThreadInfo(b.id, b.address, name, b.snippet, b.date, b.type, b.unread, b.inBody, b.inDate, b.out,
                if (rec.size > 1) Category.PERSONAL else Classifier.classify(b.address, b.inBody, name != null, b.out),
                rec, rec.map { contactName(ctx, it) ?: it }, if (rec.size > 1) null else photoFor(ctx, b.address))
        }
        saveCache(ctx, result)
        return result
    }

    /** thread id -> member addresses, from the system's conversation table (needed for MMS/group chats) */
    fun threadRecipients(ctx: Context): Map<Long, List<String>> {
        val canon = HashMap<String, String>()
        try {
            ctx.contentResolver.query(Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address"), null, null, null)?.use { c ->
                while (c.moveToNext()) canon[c.getLong(0).toString()] = c.getString(1) ?: ""
            }
        } catch (_: Exception) { }
        val out = HashMap<Long, List<String>>()
        try {
            ctx.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "recipient_ids"), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val ids = (c.getString(1) ?: "").split(" ").filter { it.isNotBlank() }
                    out[c.getLong(0)] = ids.mapNotNull { canon[it] }.filter { it.isNotBlank() }
                }
            }
        } catch (_: Exception) { }
        return out
    }

    fun loadMessages(ctx: Context, threadId: Long, limit: Int = 800): List<Msg> {
        val out = ArrayList<Msg>()
        try {
            ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.STATUS),
                Telephony.Sms.THREAD_ID + "=?", arrayOf(threadId.toString()),
                Telephony.Sms.DATE + " DESC LIMIT " + limit
            )?.use { c -> while (c.moveToNext()) out.add(Msg(c.getLong(0), c.getString(1) ?: "", c.getLong(2), c.getInt(3), status = c.getInt(4))) }
        } catch (_: Exception) { }
        try {
            ctx.contentResolver.query(Telephony.Mms.CONTENT_URI,
                arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX),
                Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.MESSAGE_BOX + "!=" + Telephony.Mms.MESSAGE_BOX_DRAFTS,
                arrayOf(threadId.toString()), Telephony.Mms.DATE + " DESC LIMIT 200")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0); val box = c.getInt(2)
                    val (text, parts) = Mms.parts(ctx, id)
                    val type = when (box) {
                        Telephony.Mms.MESSAGE_BOX_INBOX -> Telephony.Sms.MESSAGE_TYPE_INBOX
                        Telephony.Mms.MESSAGE_BOX_OUTBOX -> Telephony.Sms.MESSAGE_TYPE_OUTBOX
                        Telephony.Mms.MESSAGE_BOX_FAILED -> Telephony.Sms.MESSAGE_TYPE_FAILED
                        else -> Telephony.Sms.MESSAGE_TYPE_SENT
                    }
                    val from = if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) Mms.sender(ctx, id) else null
                    out.add(Msg(id, text, c.getLong(1) * 1000, type, true, parts, from))
                }
            }
        } catch (_: Exception) { }
        out.sortBy { it.date }
        return if (out.size > limit) out.subList(out.size - limit, out.size).toList() else out
    }

    /** Loads one message by its key ("s123" / "m45"); used for the starred list. */
    fun loadOne(ctx: Context, key: String): Msg? = try {
        val id = key.drop(1).toLong()
        if (key.startsWith("s")) ctx.contentResolver.query(Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, id.toString()),
            arrayOf(Telephony.Sms._ID, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.ADDRESS), null, null, null)?.use { c ->
            if (c.moveToFirst()) Msg(c.getLong(0), c.getString(1) ?: "", c.getLong(2), c.getInt(3), from = c.getString(4)) else null
        } else ctx.contentResolver.query(Uri.withAppendedPath(Telephony.Mms.CONTENT_URI, id.toString()),
            arrayOf(Telephony.Mms._ID, Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX), null, null, null)?.use { c ->
            if (!c.moveToFirst()) null else {
                val (text, parts) = Mms.parts(ctx, id)
                val inbox = c.getInt(2) == Telephony.Mms.MESSAGE_BOX_INBOX
                Msg(id, text, c.getLong(1) * 1000, if (inbox) Telephony.Sms.MESSAGE_TYPE_INBOX else Telephony.Sms.MESSAGE_TYPE_SENT,
                    true, parts, if (inbox) Mms.sender(ctx, id) else null)
            }
        }
    } catch (_: Exception) { null }

    fun markRead(ctx: Context, threadId: Long) {
        if (!isDefault(ctx)) return
        try {
            val v = ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) }
            ctx.contentResolver.update(Telephony.Sms.CONTENT_URI, v,
                Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.READ + "=0", arrayOf(threadId.toString()))
        } catch (_: Exception) { }
        try {
            val v = ContentValues().apply { put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1) }
            ctx.contentResolver.update(Telephony.Mms.CONTENT_URI, v,
                Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.READ + "=0", arrayOf(threadId.toString()))
        } catch (_: Exception) { }
        Notif.cancel(ctx, threadId)
    }

    fun markAllRead(ctx: Context) {
        if (!isDefault(ctx)) return
        try {
            val v = ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) }
            ctx.contentResolver.update(Telephony.Sms.CONTENT_URI, v, Telephony.Sms.READ + "=0", null)
            val m = ContentValues().apply { put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1) }
            ctx.contentResolver.update(Telephony.Mms.CONTENT_URI, m, Telephony.Mms.READ + "=0", null)
        } catch (_: Exception) { }
    }

    fun deleteThread(ctx: Context, threadId: Long): Boolean = try {
        // removes both SMS and MMS of the conversation
        ctx.contentResolver.delete(Uri.parse("content://mms-sms/conversations/$threadId"), null, null) > 0
    } catch (_: Exception) {
        try { ctx.contentResolver.delete(Telephony.Sms.CONTENT_URI, Telephony.Sms.THREAD_ID + "=?", arrayOf(threadId.toString())) > 0 }
        catch (_: Exception) { false }
    }

    fun deleteMessage(ctx: Context, m: Msg): Boolean = try {
        val base = if (m.isMms) Telephony.Mms.CONTENT_URI else Telephony.Sms.CONTENT_URI
        ctx.contentResolver.delete(Uri.withAppendedPath(base, m.id.toString()), null, null) > 0
    } catch (_: Exception) { false }

    fun threadIdFor(ctx: Context, address: String): Long =
        try { Telephony.Threads.getOrCreateThreadId(ctx, address) } catch (_: Exception) { -1L }

    /** Saves an incoming SMS (the default SMS app must do it itself). Returns the thread id. */
    fun insertIncoming(ctx: Context, address: String, body: String, sentAt: Long, subId: Int): Long {
        val v = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.DATE_SENT, sentAt)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            if (subId >= 0) put(Telephony.Sms.SUBSCRIPTION_ID, subId)
        }
        val uri = try { ctx.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, v) } catch (_: Exception) { null }
        var tid = -1L
        if (uri != null) try {
            ctx.contentResolver.query(uri, arrayOf(Telephony.Sms.THREAD_ID), null, null, null)?.use { if (it.moveToFirst()) tid = it.getLong(0) }
        } catch (_: Exception) { }
        if (tid < 0) tid = threadIdFor(ctx, address)
        return tid
    }

    @Suppress("DEPRECATION")
    private fun smsManager(ctx: Context): SmsManager =
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()

    /** Sends an SMS and records it in the SMS database. */
    fun send(ctx: Context, address: String, text: String): Boolean {
        if (text.isBlank() || address.isBlank()) return false
        val v = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, text)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.READ, 1)
            put(Telephony.Sms.SEEN, 1)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
            put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_PENDING) // a delivery report is requested
        }
        val uri = try { ctx.contentResolver.insert(Telephony.Sms.CONTENT_URI, v) } catch (_: Exception) { null }
        return try {
            val sm = smsManager(ctx)
            val parts = sm.divideMessage(text)
            val req = (System.currentTimeMillis() and 0x7fffffffL).toInt()
            val sentPi = PendingIntent.getBroadcast(ctx, req,
                Intent(ctx, SentReceiver::class.java).putExtra("uri", uri?.toString()),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            // delivery report: the carrier tells us when the message reached the other phone (✓✓)
            val delPi = PendingIntent.getBroadcast(ctx, req,
                Intent(ctx, DeliveredReceiver::class.java).putExtra("uri", uri?.toString()),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
            val sentList = ArrayList<PendingIntent?>().apply { repeat(parts.size) { add(if (it == parts.size - 1) sentPi else null) } }
            val delList = ArrayList<PendingIntent?>().apply { repeat(parts.size) { add(if (it == parts.size - 1) delPi else null) } }
            if (parts.size > 1) sm.sendMultipartTextMessage(address, null, parts, sentList, delList)
            else sm.sendTextMessage(address, null, text, sentPi, delPi)
            Store.bump()
            true
        } catch (e: Exception) {
            if (uri != null) setType(ctx, uri, Telephony.Sms.MESSAGE_TYPE_FAILED)
            Store.bump()
            false
        }
    }

    fun setStatus(ctx: Context, uri: Uri, status: Int) {
        try { ctx.contentResolver.update(uri, ContentValues().apply { put(Telephony.Sms.STATUS, status) }, null, null) } catch (_: Exception) { }
    }

    fun setType(ctx: Context, uri: Uri, type: Int) {
        try { ctx.contentResolver.update(uri, ContentValues().apply { put(Telephony.Sms.TYPE, type) }, null, null) } catch (_: Exception) { }
    }
}
