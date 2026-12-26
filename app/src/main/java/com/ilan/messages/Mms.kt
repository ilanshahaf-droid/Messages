package com.ilan.messages

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Telephony
import android.telephony.SmsManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.ilan.mms.pdu.CharacterSets
import com.ilan.mms.pdu.EncodedStringValue
import com.ilan.mms.pdu.NotificationInd
import com.ilan.mms.pdu.NotifyRespInd
import com.ilan.mms.pdu.PduBody
import com.ilan.mms.pdu.PduComposer
import com.ilan.mms.pdu.PduHeaders
import com.ilan.mms.pdu.PduParser
import com.ilan.mms.pdu.PduPart
import com.ilan.mms.pdu.RetrieveConf
import com.ilan.mms.pdu.SendReq
import java.io.File

/** A part of an MMS stored in the phone's message database. */
data class MmsPart(val id: Long, val type: String, val name: String?) {
    val uri: Uri get() = Uri.parse("content://mms/part/$id")
    val isImage get() = type.startsWith("image/")
    val isVideo get() = type.startsWith("video/")
    val isAudio get() = type.startsWith("audio/")
}

/** Something the user picked to send. */
data class Attachment(val uri: Uri, val type: String, val name: String, val size: Long)

object Mms {
    const val AUTH = "com.ilan.messages.files"
    // Israeli carriers accept roughly 300KB–1MB; stay on the safe side
    const val MAX_BYTES = 600 * 1024
    private const val IMAGE_TARGET = 290 * 1024

    /**
     * The biggest MMS the carrier accepts, from the phone's own carrier settings
     * (the same number Samsung/Google Messages use). Capped at 600KB; 300KB if the phone does not say.
     */
    fun carrierMax(ctx: Context): Int = try {
        val v = sm(ctx).carrierConfigValues.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 0)
        if (v in 50 * 1024..MAX_BYTES) v else if (v > MAX_BYTES) MAX_BYTES else 300 * 1024
    } catch (_: Exception) { 300 * 1024 }

    private fun dir(ctx: Context) = File(ctx.cacheDir, "mms").apply { mkdirs() }
    fun fileUri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, AUTH, f)

    @Suppress("DEPRECATION")
    private fun sm(ctx: Context, subId: Int = -1): SmsManager =
        if (subId >= 0) SmsManager.getSmsManagerForSubscriptionId(subId)
        else if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()

    private fun mutableFlag() = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0

    // ---------- receiving ----------

    /** Called with the WAP push "notification" PDU: asks the system to download the full message. */
    fun onPush(ctx: Context, data: ByteArray, subId: Int) {
        val pdu = try { PduParser(data, true).parse() } catch (_: Exception) { null }
        if (pdu !is NotificationInd) return
        val loc = pdu.contentLocation?.let { String(it) } ?: return
        val f = File(dir(ctx), "in_" + System.currentTimeMillis() + ".pdu")
        try { f.createNewFile() } catch (_: Exception) { }
        val uri = fileUri(ctx, f)
        val i = Intent(ctx, MmsDownloadedReceiver::class.java)
            .putExtra("file", f.absolutePath).putExtra("loc", loc).putExtra("sub", subId)
            .putExtra("tr", pdu.transactionId).putExtra("from", pdu.from?.string)
        val pi = PendingIntent.getBroadcast(ctx, (System.currentTimeMillis() and 0x7fffffffL).toInt(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag())
        try {
            ctx.grantUriPermission("com.android.phone", uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) { }
        try { sm(ctx, subId).downloadMultimediaMessage(ctx, loc, uri, null, pi) }
        catch (e: Exception) { Notif.simple(ctx, "התקבלה הודעת MMS", "ההורדה נכשלה: " + (e.message ?: "")) }
    }

    /** Download finished: parse, save to the database, notify. */
    fun onDownloaded(ctx: Context, intent: Intent, resultCode: Int) {
        val path = intent.getStringExtra("file") ?: return
        val f = File(path)
        val from0 = intent.getStringExtra("from")
        if (resultCode != Activity.RESULT_OK || !f.exists() || f.length() == 0L) {
            Notif.simple(ctx, "הודעת MMS" + (from0?.let { " מ-" + (SmsRepo.contactName(ctx, it) ?: it) } ?: ""),
                "לא ניתן היה להוריד את ההודעה (בדוק שהנתונים הסלולריים פעילים)")
            f.delete(); return
        }
        val bytes = f.readBytes(); f.delete()
        val conf = (try { PduParser(bytes, true).parse() as? RetrieveConf } catch (_: Exception) { null }) ?: return
        val subId = intent.getIntExtra("sub", -1)
        val from = conf.from?.string ?: from0 ?: ""
        val to = conf.to?.mapNotNull { it?.string } ?: emptyList()
        val cc = conf.cc?.mapNotNull { it?.string } ?: emptyList()
        val mine = myNumbers(ctx)
        val others = (to + cc).filter { a -> mine.none { m -> sameNumber(a, m) } && !sameNumber(a, from) }
        val recipients = (listOf(from) + others).filter { it.isNotBlank() }.distinct()
        val tid = try { Telephony.Threads.getOrCreateThreadId(ctx, recipients.toSet()) } catch (_: Exception) { -1L }

        val v = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, tid)
            put(Telephony.Mms.DATE, System.currentTimeMillis() / 1000)
            put(Telephony.Mms.DATE_SENT, if (conf.date > 0) conf.date else System.currentTimeMillis() / 1000)
            put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_INBOX)
            put(Telephony.Mms.READ, 0); put(Telephony.Mms.SEEN, 0)
            put(Telephony.Mms.MESSAGE_TYPE, PduHeaders.MESSAGE_TYPE_RETRIEVE_CONF)
            put(Telephony.Mms.MMS_VERSION, PduHeaders.CURRENT_MMS_VERSION)
            put(Telephony.Mms.CONTENT_TYPE, conf.contentType?.let { String(it) } ?: "application/vnd.wap.multipart.related")
            conf.messageId?.let { put(Telephony.Mms.MESSAGE_ID, String(it)) }
            conf.transactionId?.let { put(Telephony.Mms.TRANSACTION_ID, String(it)) }
            conf.subject?.let { put(Telephony.Mms.SUBJECT, it.string); put(Telephony.Mms.SUBJECT_CHARSET, it.characterSet) }
            put(Telephony.Mms.MESSAGE_SIZE, bytes.size)
            if (subId >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, subId)
        }
        val msgUri = (try { ctx.contentResolver.insert(Telephony.Mms.CONTENT_URI, v) } catch (_: Exception) { null }) ?: return
        val mid = msgUri.lastPathSegment ?: return
        var text = ""; var hasImage = false; var hasOther = false
        val body = conf.body
        if (body != null) for (i in 0 until body.partsNum) {
            val p = body.getPart(i)
            val ct = p.contentType?.let { String(it) }?.lowercase() ?: "application/octet-stream"
            if (ct == "application/smil") continue
            savePart(ctx, mid, p, ct)?.let { t -> text += (if (text.isEmpty()) "" else "\n") + t }
            if (ct.startsWith("image/")) hasImage = true else if (ct != "text/plain") hasOther = true
        }
        // addresses
        addAddr(ctx, mid, from, PduHeaders.FROM)
        to.forEach { addAddr(ctx, mid, it, PduHeaders.TO) }
        cc.forEach { addAddr(ctx, mid, it, PduHeaders.CC) }

        // tell the carrier we got it (otherwise some send the notification again)
        conf.transactionId?.let { sendNotifyResp(ctx, it, subId) }

        Store.init(ctx)
        val name = SmsRepo.contactName(ctx, from)
        val shown = listOfNotNull(if (hasImage) "📷 תמונה" else null, if (hasOther) "📎 קובץ" else null, text.ifBlank { null }).joinToString(" · ")
        val code = Otp.find(text)
        if (code != null) { Store.setLastCode(code); if (Store.settings.autoCopyCodes) Clip.copyCode(ctx, code, null) }
        val title = if (recipients.size > 1) (name ?: from) + " (קבוצה)" else name ?: from
        Notif.show(ctx, tid, from, title, shown.ifBlank { "הודעת MMS" },
            Classifier.classify(from, text, name != null, false).let { if (code != null) Category.CODE else it }, code)
        Store.bump()
    }

    /** Saves one part; returns its text if it is a text part. */
    private fun savePart(ctx: Context, mid: String, p: PduPart, ct: String): String? {
        val data = p.data ?: return null
        val pv = ContentValues().apply {
            put(Telephony.Mms.Part.MSG_ID, mid.toLong())
            put(Telephony.Mms.Part.CONTENT_TYPE, ct)
            p.name?.let { put(Telephony.Mms.Part.NAME, String(it)) }
            p.filename?.let { put(Telephony.Mms.Part.FILENAME, String(it)) }
            p.contentId?.let { put(Telephony.Mms.Part.CONTENT_ID, String(it)) }
            p.contentLocation?.let { put(Telephony.Mms.Part.CONTENT_LOCATION, String(it)) }
            if (p.charset != 0) put(Telephony.Mms.Part.CHARSET, p.charset)
        }
        var text: String? = null
        if (ct.startsWith("text/")) {
            text = try { String(data, charset(CharacterSets.getMimeName(if (p.charset == 0) CharacterSets.UTF_8 else p.charset))) }
            catch (_: Exception) { String(data) }
            pv.put(Telephony.Mms.Part.TEXT, text)
            if (ct != "text/plain") text = null
        }
        val partUri = try { ctx.contentResolver.insert(Uri.parse("content://mms/$mid/part"), pv) } catch (_: Exception) { null }
        if (partUri != null && !ct.startsWith("text/")) {
            try { ctx.contentResolver.openOutputStream(partUri)?.use { it.write(data) } } catch (_: Exception) { }
        }
        return text
    }

    private fun addAddr(ctx: Context, mid: String, address: String, type: Int) {
        if (address.isBlank()) return
        val v = ContentValues().apply {
            put(Telephony.Mms.Addr.ADDRESS, address)
            put(Telephony.Mms.Addr.TYPE, type)
            put(Telephony.Mms.Addr.CHARSET, CharacterSets.UTF_8)
        }
        try { ctx.contentResolver.insert(Uri.parse("content://mms/$mid/addr"), v) } catch (_: Exception) { }
    }

    private fun sendNotifyResp(ctx: Context, tr: ByteArray, subId: Int) {
        try {
            val ind = NotifyRespInd(PduHeaders.CURRENT_MMS_VERSION, tr, PduHeaders.STATUS_RETRIEVED)
            val bytes = PduComposer(ctx, ind).make() ?: return
            val f = File(dir(ctx), "resp_" + System.currentTimeMillis() + ".pdu"); f.writeBytes(bytes)
            sm(ctx, subId).sendMultimediaMessage(ctx, fileUri(ctx, f), null, null, null)
        } catch (_: Exception) { }
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun myNumbers(ctx: Context): List<String> = try {
        val sm = ctx.getSystemService(android.telephony.SubscriptionManager::class.java)
        sm?.activeSubscriptionInfoList?.mapNotNull { it.number?.takeIf { n -> n.isNotBlank() } } ?: emptyList()
    } catch (_: Exception) { emptyList() }

    fun sameNumber(a: String, b: String): Boolean {
        val x = a.filter { it.isDigit() }; val y = b.filter { it.isDigit() }
        if (x.length < 7 || y.length < 7) return a.equals(b, true)
        return x.takeLast(9) == y.takeLast(9)
    }

    // ---------- sending ----------

    fun describe(ctx: Context, uri: Uri, hint: String? = null): Attachment? = try {
        var name = "file"; var size = -1L
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) { it.getString(0)?.let { n -> name = n }; if (!it.isNull(1)) size = it.getLong(1) }
        }
        val type = hint ?: ctx.contentResolver.getType(uri)
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        Attachment(uri, type, name, size)
    } catch (_: Exception) { null }

    /** Reads an image, rotates it upright, scales and compresses it to fit an MMS. */
    private fun compressImage(ctx: Context, uri: Uri): ByteArray? {
        val target = minOf(IMAGE_TARGET, carrierMax(ctx) - 24 * 1024)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0) return null
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > 2000) sample *= 2
        var bmp = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val rot = try {
            ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        } catch (_: Exception) { 0 }
        if (rot != 0) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
        var maxSide = 1280; var q = 85
        while (true) {
            val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
            val b = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
            val out = java.io.ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, q, out)
            if (out.size() <= target || (maxSide <= 480 && q <= 40)) return out.toByteArray()
            if (q > 55) q -= 15 else { maxSide = (maxSide * 0.75).toInt(); q = 75 }
        }
    }

    /**
     * Sends an MMS (text and/or attachments, one or more recipients).
     * Returns null on success, or an error message in Hebrew.
     */
    fun send(ctx: Context, recipients: List<String>, text: String, atts: List<Attachment>): String? {
        if (recipients.isEmpty()) return "אין נמען"
        val body = PduBody()
        val smil = StringBuilder("<smil><head><layout><root-layout/>" +
            "<region id=\"Image\" fit=\"meet\" top=\"0\" left=\"0\" height=\"80%\" width=\"100%\"/>" +
            "<region id=\"Text\" top=\"80%\" left=\"0\" height=\"20%\" width=\"100%\"/></layout></head><body>")
        var total = 0
        // room for the attachments: the carrier's limit minus space for headers, text and layout
        val limit = carrierMax(ctx) - 12 * 1024 - text.toByteArray().size
        atts.forEachIndexed { i, a ->
            var isImg = a.type.startsWith("image/") && a.type != "image/gif"
            var data = (try {
                if (isImg) compressImage(ctx, a.uri) else ctx.contentResolver.openInputStream(a.uri)?.use { it.readBytes() }
            } catch (_: Exception) { null }) ?: return "לא ניתן לקרוא את הקובץ ${a.name}"
            // an animated GIF that is too big: make it smaller but keep it moving; if even that fails, send a still picture
            if (a.type == "image/gif" && total + data.size > limit) {
                val budget = limit - total
                val small = try { com.ilan.gif.GifShrink.shrink(data, budget) } catch (_: Throwable) { null }
                if (small != null) data = small
                else (try { compressImage(ctx, a.uri) } catch (_: Throwable) { null })?.let { data = it; isImg = true }
            }
            total += data.size
            if (total > limit) return "הקבצים גדולים מדי ל-MMS (עד כ-${(limit + 12 * 1024) / 1024}KB בהודעה אצל הספק שלך). נסה קובץ קטן יותר."
            val ct = if (isImg) "image/jpeg" else a.type
            val ext = if (isImg) "jpg" else a.name.substringAfterLast('.', "bin")
            val loc = (if (isImg) "image$i" else "file$i") + "." + ext
            body.addPart(PduPart().apply {
                setContentType(ct.toByteArray()); setContentLocation(loc.toByteArray()); setContentId("<$loc>".toByteArray())
                setName((if (isImg) loc else a.name).toByteArray()); setData(data)
            })
            smil.append(when {
                ct.startsWith("image/") -> "<par dur=\"5000ms\"><img src=\"$loc\" region=\"Image\"/></par>"
                ct.startsWith("video/") -> "<par dur=\"10000ms\"><video src=\"$loc\" region=\"Image\"/></par>"
                ct.startsWith("audio/") -> "<par dur=\"10000ms\"><audio src=\"$loc\"/></par>"
                else -> "<par dur=\"5000ms\"><ref src=\"$loc\"/></par>"
            })
        }
        if (text.isNotBlank()) {
            body.addPart(PduPart().apply {
                setCharset(CharacterSets.UTF_8); setContentType("text/plain".toByteArray())
                setContentLocation("text0.txt".toByteArray()); setContentId("<text0>".toByteArray())
                setName("text0.txt".toByteArray()); setData(text.toByteArray(Charsets.UTF_8))
            })
            smil.append("<par dur=\"5000ms\"><text src=\"text0.txt\" region=\"Text\"/></par>")
        }
        smil.append("</body></smil>")
        body.addPart(0, PduPart().apply {
            setContentType("application/smil".toByteArray()); setContentId("<smil>".toByteArray())
            setContentLocation("smil.xml".toByteArray()); setData(smil.toString().toByteArray())
        })

        val req = SendReq()
        req.setFrom(EncodedStringValue(PduHeaders.FROM_INSERT_ADDRESS_TOKEN_STR))
        recipients.forEach { req.addTo(EncodedStringValue(it)) }
        req.date = System.currentTimeMillis() / 1000
        req.body = body
        req.messageSize = (total + text.length).toLong()
        req.messageClass = PduHeaders.MESSAGE_CLASS_PERSONAL_STR.toByteArray()
        req.expiry = 7 * 24 * 60 * 60L
        try {
            req.priority = PduHeaders.PRIORITY_NORMAL
            req.deliveryReport = PduHeaders.VALUE_NO
            req.readReport = PduHeaders.VALUE_NO
        } catch (_: Exception) { }
        val bytes = (try { PduComposer(ctx, req).make() } catch (_: Exception) { null }) ?: return "יצירת ההודעה נכשלה"

        // save in the outbox so it appears in the conversation right away
        val tid = try { Telephony.Threads.getOrCreateThreadId(ctx, recipients.toSet()) } catch (_: Exception) { -1L }
        val v = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, tid)
            put(Telephony.Mms.DATE, System.currentTimeMillis() / 1000)
            put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_OUTBOX)
            put(Telephony.Mms.READ, 1); put(Telephony.Mms.SEEN, 1)
            put(Telephony.Mms.MESSAGE_TYPE, PduHeaders.MESSAGE_TYPE_SEND_REQ)
            put(Telephony.Mms.MMS_VERSION, PduHeaders.CURRENT_MMS_VERSION)
            put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
            put(Telephony.Mms.MESSAGE_CLASS, PduHeaders.MESSAGE_CLASS_PERSONAL_STR)
            put(Telephony.Mms.MESSAGE_SIZE, bytes.size)
        }
        val msgUri = try { ctx.contentResolver.insert(Telephony.Mms.CONTENT_URI, v) } catch (_: Exception) { null }
        val mid = msgUri?.lastPathSegment
        if (mid != null) {
            for (i in 0 until body.partsNum) {
                val p = body.getPart(i); val ct = String(p.contentType)
                if (ct != "application/smil") savePart(ctx, mid, p, ct)
            }
            addAddr(ctx, mid, PduHeaders.FROM_INSERT_ADDRESS_TOKEN_STR, PduHeaders.FROM)
            recipients.forEach { addAddr(ctx, mid, it, PduHeaders.TO) }
        }

        val f = File(dir(ctx), "out_" + System.currentTimeMillis() + ".pdu")
        f.writeBytes(bytes)
        val pi = PendingIntent.getBroadcast(ctx, (System.currentTimeMillis() and 0x7fffffffL).toInt(),
            Intent(ctx, MmsSentReceiver::class.java).putExtra("uri", msgUri?.toString()).putExtra("file", f.absolutePath),
            PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag())
        return try {
            val uri = fileUri(ctx, f)
            try { ctx.grantUriPermission("com.android.phone", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            sm(ctx).sendMultimediaMessage(ctx, uri, null, null, pi)
            Store.bump(); null
        } catch (e: Exception) {
            msgUri?.let { setBox(ctx, it, Telephony.Mms.MESSAGE_BOX_FAILED) }
            Store.bump(); "שליחת ה-MMS נכשלה"
        }
    }

    fun setBox(ctx: Context, uri: Uri, box: Int) {
        try { ctx.contentResolver.update(uri, ContentValues().apply { put(Telephony.Mms.MESSAGE_BOX, box) }, null, null) } catch (_: Exception) { }
    }

    // ---------- reading (for the conversation screen) ----------

    fun parts(ctx: Context, mid: Long): Pair<String, List<MmsPart>> {
        var text = ""; val list = ArrayList<MmsPart>()
        try {
            ctx.contentResolver.query(Uri.parse("content://mms/part"),
                arrayOf(Telephony.Mms.Part._ID, Telephony.Mms.Part.CONTENT_TYPE, Telephony.Mms.Part.TEXT, Telephony.Mms.Part.NAME, Telephony.Mms.Part.FILENAME),
                Telephony.Mms.Part.MSG_ID + "=?", arrayOf(mid.toString()), null)?.use { c ->
                while (c.moveToNext()) {
                    val ct = (c.getString(1) ?: "").lowercase()
                    when {
                        ct == "application/smil" -> {}
                        ct == "text/plain" -> c.getString(2)?.let { t -> text += (if (text.isEmpty()) "" else "\n") + t }
                        else -> list.add(MmsPart(c.getLong(0), ct, c.getString(3) ?: c.getString(4)))
                    }
                }
            }
        } catch (_: Exception) { }
        return text to list
    }

    fun sender(ctx: Context, mid: Long): String? = try {
        ctx.contentResolver.query(Uri.parse("content://mms/$mid/addr"), arrayOf(Telephony.Mms.Addr.ADDRESS),
            Telephony.Mms.Addr.TYPE + "=" + PduHeaders.FROM, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (_: Exception) { null }

    private val thumbs = android.util.LruCache<Long, Bitmap>(40)

    fun thumbnail(ctx: Context, p: MmsPart, maxPx: Int = 900): Bitmap? {
        thumbs.get(p.id)?.let { return it }
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(p.uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > maxPx) s *= 2
            ctx.contentResolver.openInputStream(p.uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
            }?.also { thumbs.put(p.id, it) }
        } catch (_: Exception) { null }
    }

    /** A file name from a message, reduced to a harmless plain name (or null). */
    fun safeFileName(name: String?): String? {
        val base = name?.replace('\\', '/')?.substringAfterLast('/') ?: return null
        val clean = base.filter { it.isLetterOrDigit() || it in "._- " }.trim().trimStart('.').take(80)
        return clean.takeIf { it.isNotEmpty() && it != "." && it != ".." }
    }

    // types we hand to other apps as-is; anything else is opened as a generic file
    private val VIEW_TYPES = Regex("^(image|video|audio)/[a-z0-9.+-]+$|^text/(plain|x-vcard|vcard|x-vcalendar|calendar)$|^application/pdf$")
    private fun viewType(t: String): String = t.lowercase().trim().let { if (VIEW_TYPES.matches(it)) it else "application/octet-stream" }

    /** Copies a part to a shareable file and opens it in another app. */
    fun open(ctx: Context, p: MmsPart, share: Boolean = false) {
        try {
            // the file name comes from the sender: keep only a plain name (no folders, no "..", no odd characters)
            val safeName = safeFileName(p.name)
            val type = viewType(p.type)
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.let { safeFileName(it) }
                ?: safeName?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() } ?: "bin"
            val f = File(dir(ctx), "view_" + p.id + "_" + (safeName?.substringBeforeLast('.') ?: "part") + "." + ext)
            if (f.canonicalFile.parentFile != dir(ctx).canonicalFile) return
            ctx.contentResolver.openInputStream(p.uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
            val u = fileUri(ctx, f)
            val i = if (share) Intent.createChooser(Intent(Intent.ACTION_SEND).setType(viewType(p.type)).putExtra(Intent.EXTRA_STREAM, u)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "שיתוף")
            else Intent(Intent.ACTION_VIEW).setDataAndType(u, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { Toast.makeText(ctx, "אין אפליקציה שיכולה לפתוח את הקובץ", Toast.LENGTH_SHORT).show() }
    }

    /** Saves an image/video from a message into the phone's gallery (Pictures/Messages). */
    fun saveToGallery(ctx: Context, p: MmsPart): Boolean = try {
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(p.type) ?: "jpg"
        val v = ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "MMS_" + System.currentTimeMillis() + "." + ext)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, p.type)
            if (Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                (if (p.isVideo) "Movies" else "Pictures") + "/Messages")
        }
        val col = if (p.isVideo) android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI else android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val out = ctx.contentResolver.insert(col, v)!!
        ctx.contentResolver.openInputStream(p.uri)?.use { i -> ctx.contentResolver.openOutputStream(out)?.use { i.copyTo(it) } }
        true
    } catch (_: Exception) { false }

    fun cameraFile(ctx: Context): Pair<File, Uri> {
        val f = File(dir(ctx), "cam_" + System.currentTimeMillis() + ".jpg")
        return f to fileUri(ctx, f)
    }
}

class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data") ?: return
        val sub = intent.getIntExtra("subscription", -1)
        Store.init(ctx)
        Mms.onPush(ctx, data, sub)
    }
}

class MmsDownloadedReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val code = resultCode
        val pr = goAsync()
        Thread {
            try { Mms.onDownloaded(ctx, intent, code) } finally { pr.finish() }
        }.start()
    }
}

class MmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val ok = resultCode == Activity.RESULT_OK
        val code = resultCode
        val http = intent.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0)
        intent.getStringExtra("uri")?.let { Mms.setBox(ctx, Uri.parse(it), if (ok) Telephony.Mms.MESSAGE_BOX_SENT else Telephony.Mms.MESSAGE_BOX_FAILED) }
        intent.getStringExtra("file")?.let { File(it).delete() }
        Store.init(ctx); Store.bump()
        if (!ok) {
            val why = when (code) {
                SmsManager.MMS_ERROR_HTTP_FAILURE -> if (http == 413) "ההודעה גדולה מדי לספק" else "הספק דחה את ההודעה (HTTP $http)"
                SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS -> "אין חיבור לשרת ה-MMS – בדוק שהנתונים הסלולריים פעילים"
                SmsManager.MMS_ERROR_NO_DATA_NETWORK -> "הנתונים הסלולריים כבויים"
                SmsManager.MMS_ERROR_CONFIGURATION_ERROR -> "הגדרות MMS (APN) חסרות"
                SmsManager.MMS_ERROR_IO_ERROR -> "שגיאת קריאה של ההודעה"
                else -> "בדוק שהנתונים הסלולריים פעילים"
            }
            Toast.makeText(ctx, "שליחת ה-MMS נכשלה: $why (קוד $code${if (http > 0) "/$http" else ""})", Toast.LENGTH_LONG).show()
        }
    }
}
