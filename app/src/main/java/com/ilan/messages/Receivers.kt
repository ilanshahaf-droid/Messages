package com.ilan.messages

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Telephony
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput

object Clip {
    private const val CODE_LABEL = "otp-code"
    private const val CLEAR_AFTER_MS = 30_000L
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun copy(ctx: Context, text: String, toast: String? = "הועתק"): Boolean = try {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("text", text))
        // Android 13+ shows its own confirmation
        if (toast != null && Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, toast, Toast.LENGTH_SHORT).show()
        true
    } catch (_: Exception) { false }

    /**
     * A one-time code: marked as sensitive (the keyboard's clipboard preview and the system
     * confirmation hide it) and cleared from the clipboard after 30 seconds if it is still there.
     */
    fun copyCode(ctx: Context, code: String, toast: String? = "הקוד הועתק"): Boolean = try {
        val app = ctx.applicationContext
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(CODE_LABEL, code)
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= 33) android.content.ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        cm.setPrimaryClip(clip)
        if (toast != null && Build.VERSION.SDK_INT < 33) Toast.makeText(app, toast, Toast.LENGTH_SHORT).show()
        main.postDelayed({ clearIfStill(app, code) }, CLEAR_AFTER_MS)
        true
    } catch (_: Exception) { false }

    private fun clearIfStill(ctx: Context, code: String) {
        try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val cur = cm.primaryClip ?: return
            // only remove our own code, never something the user copied since
            if (cur.description?.label?.toString() != CODE_LABEL || cur.itemCount == 0 || cur.getItemAt(0).text?.toString() != code) return
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
        } catch (_: Exception) { }
    }
}

object Notif {
    const val CH_MAIN = "messages"
    const val CH_CODES = "codes"
    const val CH_QUIET = "quiet"
    /** used when our own popup is shown: sound and vibration, but no system banner (so only one window pops up) */
    const val CH_POPUP = "messages_with_popup"
    const val NO_BADGE = "_nobadge"

    /** Unread messages (in the categories chosen in settings) for the number on the app icon. */
    fun badgeCount(extra: Int): Int =
        (SmsRepo.cached ?: emptyList()).filter { Store.settings.badges(it.category) }.sumOf { it.unread } + extra
    const val KEY_REPLY = "reply_text"

    fun ensure(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_MAIN, "הודעות", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_CODES, "קודי אימות", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_QUIET, "פרסום וספאם (שקט)", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_POPUP, "הודעות עם חלון קופץ (בלי באנר מערכת)", NotificationManager.IMPORTANCE_DEFAULT))
        // the same channels without a mark on the app icon (badge on/off cannot change after a channel is created)
        listOf(Triple(CH_MAIN, "הודעות", NotificationManager.IMPORTANCE_HIGH),
            Triple(CH_CODES, "קודי אימות", NotificationManager.IMPORTANCE_HIGH),
            Triple(CH_QUIET, "פרסום וספאם (שקט)", NotificationManager.IMPORTANCE_LOW),
            Triple(CH_POPUP, "הודעות עם חלון קופץ (בלי באנר מערכת)", NotificationManager.IMPORTANCE_DEFAULT)).forEach { (id, name, imp) ->
            nm.createNotificationChannel(NotificationChannel(id + NO_BADGE, "$name – בלי סימון על הסמל", imp).apply { setShowBadge(false) })
        }
    }

    private fun circle(b: android.graphics.Bitmap): android.graphics.Bitmap {
        val n = minOf(b.width, b.height)
        val out = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        c.drawCircle(n / 2f, n / 2f, n / 2f, p)
        p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        c.drawBitmap(b, ((n - b.width) / 2).toFloat(), ((n - b.height) / 2).toFloat(), p)
        return out
    }

    private fun nid(threadId: Long) = (threadId % 1_000_000).toInt() + 1000

    @SuppressLint("MissingPermission")
    fun show(ctx: Context, threadId: Long, address: String, title: String, body: String, cat: Category, code: String?, copied: Boolean = false) {
        val avatar = SmsRepo.photoFor(ctx, address)?.let { SmsRepo.avatarBitmap(ctx, it) }
        ensure(ctx)
        val s = Store.settings
        if (cat == Category.SPAM && !s.notifySpam) return
        val quiet = cat == Category.PROMO && !s.notifyPromo
        val muted = Store.isMuted(threadId)
        val popup = !quiet && !muted && Popup.shouldShow(ctx, threadId, cat, code)
        val badge = s.badges(if (code != null) Category.CODE else cat)
        val ch = when { muted -> CH_QUIET; popup -> CH_POPUP; code != null -> CH_CODES; quiet -> CH_QUIET; else -> CH_MAIN } +
            (if (badge) "" else NO_BADGE)
        if (popup) Popup.show(ctx, PopupData(threadId, address, title, body, code, copied))
        val req = nid(threadId)
        val open = PendingIntent.getActivity(ctx, req,
            Intent(ctx, MainActivity::class.java).putExtra("thread", threadId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(ctx, ch)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(when { code != null && copied -> "🔑 הקוד הועתק – אפשר להדביק"; code != null -> "$title · קוד אימות"; else -> title })
            .setSubText(if (code != null && copied) title else null)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setNumber(if (badge) badgeCount(1) else 0)
            .setBadgeIconType(if (badge) NotificationCompat.BADGE_ICON_SMALL else NotificationCompat.BADGE_ICON_NONE)
            .setLargeIcon(avatar?.let { circle(it) })
            .setColor(s.accent.toInt())
            .setPriority(when { quiet || muted -> NotificationCompat.PRIORITY_LOW; popup -> NotificationCompat.PRIORITY_DEFAULT; else -> NotificationCompat.PRIORITY_HIGH })
        if (code != null) {
            val copy = PendingIntent.getBroadcast(ctx, req + 1,
                Intent(ctx, ActionReceiver::class.java).setAction("copy").putExtra("code", code).putExtra("thread", threadId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            b.addAction(0, "📋 העתק את הקוד", copy)
            // on the lock screen show only that a code arrived, never the code itself
            b.setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            b.setPublicVersion(NotificationCompat.Builder(ctx, ch).setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("🔑 קוד אימות חדש").setContentText("פתח את הטלפון כדי לראות").setColor(s.accent.toInt()).build())
        }
        if (cat == Category.PERSONAL || code == null) {
            val ri = RemoteInput.Builder(KEY_REPLY).setLabel("תשובה").build()
            val reply = PendingIntent.getBroadcast(ctx, req + 2,
                Intent(ctx, ActionReceiver::class.java).setAction("reply").putExtra("thread", threadId).putExtra("address", address),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
            b.addAction(NotificationCompat.Action.Builder(0, "השב", reply).addRemoteInput(ri).setAllowGeneratedReplies(true).build())
        }
        val read = PendingIntent.getBroadcast(ctx, req + 3,
            Intent(ctx, ActionReceiver::class.java).setAction("read").putExtra("thread", threadId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        b.addAction(0, "סמן כנקרא", read)
        try { NotificationManagerCompat.from(ctx).notify(req, b.build()) } catch (_: SecurityException) { }
    }

    @SuppressLint("MissingPermission")
    fun simple(ctx: Context, title: String, text: String) {
        ensure(ctx)
        val b = NotificationCompat.Builder(ctx, CH_MAIN).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, 7, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        try { NotificationManagerCompat.from(ctx).notify((System.currentTimeMillis() % 100000).toInt(), b.build()) } catch (_: SecurityException) { }
    }

    fun cancel(ctx: Context, threadId: Long) {
        try { NotificationManagerCompat.from(ctx).cancel(nid(threadId)) } catch (_: Exception) { }
    }
}

/** Incoming SMS — delivered only to the default SMS app. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        Store.init(ctx)
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (msgs.isEmpty()) return
        val address = msgs[0].displayOriginatingAddress ?: msgs[0].originatingAddress ?: ""
        val body = msgs.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
        val subId = intent.getIntExtra("subscription", intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1))
        val tid = SmsRepo.insertIncoming(ctx, address, body, msgs[0].timestampMillis, subId)

        val name = SmsRepo.contactName(ctx, address)
        val code = Otp.find(body)
        ContactsBridge.ensure(ctx)
        val cat = Classifier.classify(address, body, name != null, false).let {
            // a contact who sends a code is still a code message for the notification
            if (code != null && it != Category.SPAM) Category.CODE else it
        }
        var copied = false
        if (code != null) {
            Store.setLastCode(code)
            if (Store.settings.autoCopyCodes) copied = Clip.copyCode(ctx, code, "הקוד הועתק")
        }
        Notif.show(ctx, tid, address, name ?: address, body, cat, code, copied)
        Store.bump()
        // Isracard card texts -> the budget app's inbox (network, so off the receiver's thread)
        if (!CardSync.enabled(ctx) && CardSync.looksLikeCardSms(body)) CardSync.warnNoKey(ctx)
        if (CardSync.enabled(ctx) && CardSync.looksLikeCardSms(body)) {
            val pr = goAsync()
            val sent = msgs[0].timestampMillis
            Thread { try { CardSync.onIncoming(ctx.applicationContext, body, sent) } catch (_: Exception) { } finally { pr.finish() } }.start()
        }
    }
}

class SentReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val u = intent.getStringExtra("uri") ?: return
        val ok = resultCode == Activity.RESULT_OK
        SmsRepo.setType(ctx, Uri.parse(u), if (ok) Telephony.Sms.MESSAGE_TYPE_SENT else Telephony.Sms.MESSAGE_TYPE_FAILED)
        Store.init(ctx); Store.bump()
        if (!ok) Toast.makeText(ctx, "שליחת ההודעה נכשלה", Toast.LENGTH_LONG).show()
    }
}

/** Delivery report for a sent SMS: marks it delivered (✓✓) or failed delivery. */
class DeliveredReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val u = intent.getStringExtra("uri") ?: return
        val pdu = intent.getByteArrayExtra("pdu") ?: return
        val st = try {
            val msg = if (Build.VERSION.SDK_INT >= 23) android.telephony.SmsMessage.createFromPdu(pdu, intent.getStringExtra("format"))
                      else @Suppress("DEPRECATION") android.telephony.SmsMessage.createFromPdu(pdu)
            msg?.status ?: return
        } catch (_: Exception) { return }
        // GSM TP-Status: below 0x20 delivered, 0x20–0x3F still trying, 0x40 and up gave up
        val status = when {
            st < 0x20 -> android.provider.Telephony.Sms.STATUS_COMPLETE
            st < 0x40 -> android.provider.Telephony.Sms.STATUS_PENDING
            else -> android.provider.Telephony.Sms.STATUS_FAILED
        }
        SmsRepo.setStatus(ctx, Uri.parse(u), status)
        Store.init(ctx); Store.bump()
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        val tid = intent.getLongExtra("thread", -1)
        when (intent.action) {
            "copy" -> {
                Clip.copyCode(ctx, intent.getStringExtra("code") ?: return, "הקוד הועתק")
                if (tid >= 0) SmsRepo.markRead(ctx, tid)
            }
            "read" -> if (tid >= 0) SmsRepo.markRead(ctx, tid)
            "reply" -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notif.KEY_REPLY)?.toString()
                val addr = intent.getStringExtra("address")
                if (!text.isNullOrBlank() && addr != null) {
                    SmsRepo.send(ctx, addr, text)
                    if (tid >= 0) SmsRepo.markRead(ctx, tid)
                }
            }
        }
        Store.bump()
    }
}

/** "Reply with a message" when declining a call. */
class RespondService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "android.intent.action.RESPOND_VIA_MESSAGE") {
            val addr = intent.data?.schemeSpecificPart?.substringBefore('?')
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!addr.isNullOrBlank() && !text.isNullOrBlank()) { Store.init(this); SmsRepo.send(this, addr, text) }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
