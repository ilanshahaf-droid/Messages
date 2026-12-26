package com.ilan.messages

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Telephony
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

/**
 * Isracard / Max card texts -> the budget app ("מנהל התקציב שלי").
 * The text is parsed here; only the parsed fields (+ the original text) go to the user's own Supabase
 * inbox through a key-protected function. The budget app shows them for approval before anything is added.
 */
object CardSync {
    private const val BASE = "https://pznpibrlcbjpcoxagxns.supabase.co"
    private const val ANON = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InB6bnBpYnJsY2JqcGNveGFneG5zIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODY5NjEzMjUsImV4cCI6MjEwMjUzNzMyNX0.dvfKlGyI1U_E7G5POQJkLn28gky7cTyJbQqT3Mie_YU"

    private fun clean(t: String) = t.replace("\u0000", "").filter { it == '\n' || it == '\t' || !it.isISOControl() }

    data class Item(val smsKey: String, val kind: String, val card: String, val date: String,
                    val amount: Double?, val currency: String, val merchant: String, val raw: String, val issuer: String = "isracard") {
        fun toJson(): JSONObject = JSONObject().put("sms_key", clean(smsKey)).put("kind", kind).put("card", clean(card))
            .put("tx_date", date).put("amount", amount ?: JSONObject.NULL).put("currency", currency)
            .put("merchant", clean(merchant)).put("raw", clean(raw)).put("issuer", issuer)
    }

    private val PURCHASE = Regex("""בכרטיסך(?:\s+המסתיים)?\s*(?:ב-?)?\s*-?\s*(\d{4})\s*,?\s*אושרה\s+עסקה\s+ב-?\s*\(?(\d{1,2}/\d{1,2}(?:/\d{2,4})?)\)?\s+בסך\s+\(?([\d,]*\.?\d+)\)?\s*(ש"ח|ש״ח|₪|[A-Za-z]{3})\s+ב([\s\S]+)""")
    private val STANDING = Regex("""הוראת\s+קבע""")
    private val STANDING_CARD = Regex("""בספרות\s+(\d{4})""")
    private val STANDING_MERCHANT = Regex("""מבית\s+עסק\s+([\s\S]+?)\.\s*(?:למידע|\n|$)""")
    private val ANY_CARD = Regex("""(?:בכרטיסך|בספרות)\D{0,20}(\d{4})""")

    // Max: "היי, ביקשת שנעדכן אותך על כל עסקת אינטרנט: היום (19/12) בית עסק <שם> חייב את כרטיסך 7525 בסך 120.50 שח ..."
    private val MAX_PURCHASE = Regex("""היום\s*,?\s*\(?\s*(\d{1,2}[./]\d{1,2}(?:[./]\d{2,4})?)?\s*\)?\s*בית\s+עסק\s+([\s\S]+?)\s+חייב\s+את\s+כרטיסך\s*(?:המסתיים\s*ב-?)?\s*(\d{4})\s+בסך\s+\(?([\d,]*\.?\d+)\)?\s*(ש"ח|ש״ח|שח|₪|[A-Za-z]{3})""")
    private val MAX_CARD = Regex("""כרטיסך\D{0,12}(\d{4})""")
    // Only real transaction notices pass. Promotions ("להסרה שלח הסר"), monthly "amount to be charged / available balance" notices etc. never leave the phone.
    private val NOISE = Regex("""להסרה|הסר|תקנון|הזמינו|מבצע|בלעדי|היתרה הפנויה|הסכום לחיוב|סכום החיוב|פירוט החיובים|קוד אימות|סיסמה""")
    private val REFUND = Regex("""זיכוי|בוטלה עסקה|ביטול עסקה|הוחזר""")
    private fun looksLikeMax(body: String) =
        MAX_PURCHASE.containsMatchIn(body) || body.contains("חייב את כרטיסך") ||
            (body.contains("max.co.il") && REFUND.containsMatchIn(body) && body.contains("כרטיס"))

    private fun ymd(y: Int, m: Int, d: Int) = "%04d-%02d-%02d".format(y, m, d)

    /** The text has no year ("09/12"): take the year of the message, or the year before if that would be in the future. */
    private fun resolveDate(dm: String, sentMs: Long): String {
        val p = dm.split("/")
        val d = p[0].toInt(); val m = p[1].toInt()
        val c = Calendar.getInstance().apply { timeInMillis = sentMs }
        if (p.size >= 3) { val y = p[2].toInt().let { if (it < 100) 2000 + it else it }; return ymd(y, m, d) }
        var y = c.get(Calendar.YEAR)
        val cand = Calendar.getInstance().apply { clear(); set(y, m - 1, d) }
        if (cand.timeInMillis > sentMs + 3L * 86_400_000) y -= 1
        return ymd(y, m, d)
    }

    private fun dateOf(sentMs: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = sentMs }
        return ymd(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    private fun keyOf(body: String, sentMs: Long) = "s$sentMs|" + (body.hashCode().toLong() and 0xffffffffL).toString(16)

    fun looksLikeIsracard(body: String) = body.contains("ישראכרט") &&
        (body.contains("אושרה עסקה") || body.contains("נקלט חיוב") || body.contains("הוראת קבע") || (REFUND.containsMatchIn(body) && (body.contains("בכרטיסך") || body.contains("בספרות"))))
    fun looksLikeCardSms(body: String) =
        PURCHASE.containsMatchIn(body) || MAX_PURCHASE.containsMatchIn(body) ||
            (!NOISE.containsMatchIn(body) && (looksLikeIsracard(body) || looksLikeMax(body)))

    /** null = not an Isracard card message. Unknown wording is still passed on (kind "other") so nothing is lost silently. */
    fun parse(body: String, sentMs: Long): Item? {
        if (!looksLikeCardSms(body)) return null
        val key = keyOf(body, sentMs)
        if (!looksLikeIsracard(body) && looksLikeMax(body)) {
            MAX_PURCHASE.find(body)?.let { m ->
                val (dm, merchantRaw, card, amt, cur) = m.destructured
                val merchant = merchantRaw.replace(Regex("""\s+"""), " ").trim().trimEnd('.').trim()
                val currency = if (cur == "ש\"ח" || cur == "ש״ח" || cur == "שח" || cur == "₪") "ILS" else cur.uppercase()
                val date = if (dm.isBlank()) dateOf(sentMs) else resolveDate(dm.replace('.', '/'), sentMs)
                return Item(key, "purchase", card, date, amt.replace(",", "").toDoubleOrNull(), currency, merchant, body.take(900), "max")
            }
            return Item(key, "other", MAX_CARD.find(body)?.groupValues?.get(1) ?: "", dateOf(sentMs), null, "ILS", "", body.take(900), "max")
        }
        PURCHASE.find(body)?.let { m ->
            val (card, dm, amt, cur, rest) = m.destructured
            val merchant = rest.substringBefore("למידע נוסף").trim().trimEnd('.').trim()
            val currency = if (cur == "ש\"ח" || cur == "ש״ח" || cur == "₪") "ILS" else cur.uppercase()
            return Item(key, "purchase", card, resolveDate(dm, sentMs), amt.replace(",", "").toDoubleOrNull(), currency, merchant, body.take(900))
        }
        if (STANDING.containsMatchIn(body)) {
            val card = STANDING_CARD.find(body)?.groupValues?.get(1) ?: ANY_CARD.find(body)?.groupValues?.get(1) ?: ""
            val merchant = STANDING_MERCHANT.find(body)?.groupValues?.get(1)?.trim() ?: ""
            return Item(key, "standing_order", card, dateOf(sentMs), null, "ILS", merchant, body.take(900))
        }
        val card = ANY_CARD.find(body)?.groupValues?.get(1) ?: ""
        return Item(key, "other", card, dateOf(sentMs), null, "ILS", "", body.take(900))
    }

    // ------------------------------------------------------------------ settings + queue
    private lateinit var sp: SharedPreferences
    private fun prefs(ctx: Context): SharedPreferences {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("cardsync", Context.MODE_PRIVATE)
        return sp
    }
    // the key and the queue are stored encrypted with a key from the Android Keystore (see SecureStore)
    @Volatile private var keyCache: String? = null
    fun key(ctx: Context): String {
        keyCache?.let { return it }
        val stored = prefs(ctx).getString("key", "") ?: ""
        val plain = SecureStore.decrypt(stored) ?: ""
        if (plain.isNotEmpty() && !SecureStore.isEncrypted(stored)) {   // saved by an older version: encrypt it now
            try { prefs(ctx).edit().putString("key", SecureStore.encrypt(plain)).apply() } catch (_: Exception) { }
        }
        keyCache = plain
        return plain
    }
    fun setKey(ctx: Context, k: String) {
        val v = k.trim()
        keyCache = v
        prefs(ctx).edit().putString("key", if (v.isEmpty()) "" else try { SecureStore.encrypt(v) } catch (_: Exception) { v }).apply()
    }

    private fun readQueue(ctx: Context): String = SecureStore.decrypt(prefs(ctx).getString("queue", "[]")) ?: "[]"
    private fun writeQueue(ctx: Context, json: String) {
        prefs(ctx).edit().putString("queue", if (json == "[]") "[]" else try { SecureStore.encrypt(json) } catch (_: Exception) { json }).apply()
    }
    fun enabled(ctx: Context) = key(ctx).length >= 32

    /** A card text arrived but the budget key is missing (e.g. after a reinstall): say so, at most once every 12 hours. */
    fun warnNoKey(ctx: Context) {
        try {
            val app = ctx.applicationContext
            val last = prefs(app).getLong("noKeyWarnAt", 0L)
            if (System.currentTimeMillis() - last < 12 * 3_600_000L) return
            prefs(app).edit().putLong("noKeyWarnAt", System.currentTimeMillis()).apply()
            Notif.ensure(app)
            val open = android.app.PendingIntent.getActivity(app, 7001, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            val n = androidx.core.app.NotificationCompat.Builder(app, Notif.CH_MAIN).setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("💳 הודעת אשראי לא נשלחה לתקציב")
                .setContentText("מפתח החיבור לתקציב חסר. הדבק אותו בהגדרות ← כרטיסי אשראי")
                .setContentIntent(open).setAutoCancel(true).build()
            (app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).notify(7001, n)
        } catch (_: Exception) { }
    }
    fun status(ctx: Context) = prefs(ctx).getString("status", "")!!
    private fun setStatus(ctx: Context, s: String) { prefs(ctx).edit().putString("status", s).apply() }
    fun queued(ctx: Context): Int = try { JSONArray(readQueue(ctx)).length() } catch (_: Exception) { 0 }

    private val lock = Any()
    private fun enqueue(ctx: Context, items: List<Item>) = synchronized(lock) {
        val a = try { JSONArray(readQueue(ctx)) } catch (_: Exception) { JSONArray() }
        val have = (0 until a.length()).map { a.getJSONObject(it).optString("sms_key") }.toSet()
        items.filter { it.smsKey !in have }.forEach { a.put(it.toJson()) }
        writeQueue(ctx, a.toString())
    }

    /** Blocking (network): call from a background thread. Returns how many new rows the server accepted, or -1 on failure. */
    fun flush(ctx: Context): Int {
        if (!enabled(ctx)) return 0
        val items = synchronized(lock) { try { JSONArray(readQueue(ctx)) } catch (_: Exception) { JSONArray() } }
        if (items.length() == 0) return 0
        // items queued by an older version may contain NUL characters, which the database rejects
        for (i in 0 until items.length()) {
            val o = items.getJSONObject(i)
            for (f in listOf("sms_key", "card", "merchant", "raw")) if (o.has(f)) o.put(f, clean(o.optString(f)))
        }
        return try {
            val c = URL("$BASE/rest/v1/rpc/card_push").openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"; c.connectTimeout = 15000; c.readTimeout = 20000
                c.setRequestProperty("apikey", ANON); c.setRequestProperty("Authorization", "Bearer $ANON")
                c.setRequestProperty("Content-Type", "application/json")
                c.doOutput = true
                c.outputStream.use { it.write(JSONObject().put("p_key", key(ctx)).put("p_items", items).toString().toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
                if (code in 200..299) {
                    synchronized(lock) { writeQueue(ctx, "[]") }
                    val n = text.trim().toIntOrNull() ?: 0
                    setStatus(ctx, "נשלח בהצלחה (${items.length()} הודעות, $n חדשות) · " + java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date()))
                    n
                } else {
                    setStatus(ctx, if (text.contains("unknown key") || text.contains("bad key")) "המפתח לא מוכר — העתק אותו מחדש מהגדרות התקציב" else "השליחה נכשלה ($code ${text.take(80)}) — תנסה שוב אוטומטית")
                    -1
                }
            } finally { c.disconnect() }
        } catch (_: Exception) { setStatus(ctx, "אין חיבור — ההודעות ישלחו כשיהיה חיבור"); -1 }
    }

    /** From the SMS receiver (already off the main thread). */
    fun onIncoming(ctx: Context, body: String, sentMs: Long) {
        if (!enabled(ctx)) return
        val it = parse(body, sentMs) ?: return
        enqueue(ctx, listOf(it))
        flush(ctx)
    }

    /** Reads Isracard texts already in the inbox (last [days] days) and queues them. The server ignores ones it already has. */
    fun backfill(ctx: Context, days: Int): Int {
        if (!enabled(ctx)) return 0
        val since = System.currentTimeMillis() - days * 86_400_000L
        val items = ArrayList<Item>()
        try {
            ctx.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.DATE_SENT),
                "${Telephony.Sms.DATE} >= ? AND (${Telephony.Sms.BODY} LIKE ? OR ${Telephony.Sms.BODY} LIKE ? OR ${Telephony.Sms.BODY} LIKE ?)", arrayOf(since.toString(), "%ישראכרט%", "%עסקת אינטרנט%", "%חייב את כרטיסך%"), "${Telephony.Sms.DATE} ASC")?.use { c ->
                while (c.moveToNext()) {
                    val body = c.getString(0) ?: continue
                    val sent = c.getLong(2).takeIf { it > 0 } ?: c.getLong(1)
                    parse(body, sent)?.let { items.add(it) }
                }
            }
        } catch (_: Exception) { }
        enqueue(ctx, items)
        flush(ctx)
        return items.size
    }
}
