package com.ilan.messages

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

enum class Category(val label: String, val emoji: String) {
    PERSONAL("נחוצות", "💬"),
    CODE("קודים", "🔑"),
    PROMO("פרסום", "📢"),
    SPAM("ספאם", "🚫")
}

data class Folder(val id: String, val name: String, val emoji: String)

/** A starred message: its key ("s123" = SMS, "m45" = MMS), conversation and time. */
data class MsgRef(val key: String, val threadId: Long, val date: Long)

data class Settings(
    val themeMode: Int = 0,            // 0 system, 1 light, 2 dark
    val accent: Long = 0xFF1DAA61L,      // WhatsApp green
    val fontScale: Float = 1f,
    val bubbleRadius: Int = 10,
    val chatBg: Long = 0L,             // 0 = theme default
    val compactList: Boolean = false,
    val showAvatars: Boolean = true,
    val showCategoryChips: Boolean = true,
    val autoCopyCodes: Boolean = true,
    val notifyPromo: Boolean = false,  // promotional messages arrive silently by default
    val notifySpam: Boolean = false,
    val swipeHint: Boolean = true,
    val myBubble: Long = 0L,           // 0 = light tint of the accent colour (WhatsApp style)
    val pattern: Boolean = true,       // doodle wallpaper in conversations
    val defaultTab: String = "all",    // folder/filter shown when the app opens
    val popupEnabled: Boolean = true,  // our own WhatsApp-style popup window
    val popupFor: Int = 0,             // 0 = all important messages, 1 = only contacts and codes
    val popupSeconds: Int = 15,
    val quickReplies: String = "👍|כן, אני בדרך|אחזור אליך בהקדם|❤️|תודה!",
    val badgeCats: String = "PERSONAL,CODE"   // categories whose new messages show on the app icon
) {
    fun badges(c: Category) = c.name in badgeCats.split(",")
}

/** App-wide state (folders, category overrides, design settings), persisted in SharedPreferences. */
object Store {
    private lateinit var sp: SharedPreferences

    var folders by mutableStateOf(listOf<Folder>())
    var threadFolders by mutableStateOf(mapOf<Long, Set<String>>())
    var overrides by mutableStateOf(mapOf<String, Category>())
    var settings by mutableStateOf(Settings())
    var starred by mutableStateOf(mapOf<String, MsgRef>())
    var pinned by mutableStateOf(mapOf<Long, String>())    // conversation -> pinned message key
    var pinnedThreads by mutableStateOf(listOf<Long>())     // conversations pinned to the top of the list, in pin order
    /** bumped whenever the SMS database changes, so screens reload */
    var version by mutableIntStateOf(0)

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        sp = ctx.applicationContext.getSharedPreferences("store", Context.MODE_PRIVATE)
        load()
    }

    fun bump() { version++ }

    private fun loadMarks() {
        starred = sp.getString("starred", null)?.let { j ->
            val a = JSONArray(j); (0 until a.length()).map { a.getJSONObject(it) }
                .map { MsgRef(it.getString("k"), it.getLong("t"), it.getLong("d")) }.associateBy { it.key }
        } ?: emptyMap()
        pinnedThreads = sp.getString("pinnedThreads", "")!!.split(",").mapNotNull { it.toLongOrNull() }
        pinned = sp.getString("pinned", null)?.let { j ->
            val o = JSONObject(j); o.keys().asSequence().associate { it.toLong() to o.getString(it) }
        } ?: emptyMap()
    }

    // conversations muted until a time (from the popup's "mute for an hour")
    private val muted = HashMap<Long, Long>()
    fun mute(threadId: Long, ms: Long) { muted[threadId] = System.currentTimeMillis() + ms; sp.edit().putLong("mute_$threadId", muted[threadId]!!).apply() }
    fun isMuted(threadId: Long): Boolean {
        val until = muted[threadId] ?: sp.getLong("mute_$threadId", 0L).also { muted[threadId] = it }
        return until > System.currentTimeMillis()
    }

    fun togglePinThread(threadId: Long) {
        pinnedThreads = if (threadId in pinnedThreads) pinnedThreads - threadId else listOf(threadId) + pinnedThreads
        sp.edit().putString("pinnedThreads", pinnedThreads.joinToString(",")).apply()
    }

    fun toggleStar(key: String, threadId: Long, date: Long) {
        starred = if (key in starred) starred - key else starred + (key to MsgRef(key, threadId, date))
        val a = JSONArray(); starred.values.forEach { a.put(JSONObject().put("k", it.key).put("t", it.threadId).put("d", it.date)) }
        sp.edit().putString("starred", a.toString()).apply()
    }

    fun setPinned(threadId: Long, key: String?) {
        pinned = if (key == null) pinned - threadId else pinned + (threadId to key)
        val o = JSONObject(); pinned.forEach { (t, k) -> o.put(t.toString(), k) }
        sp.edit().putString("pinned", o.toString()).apply()
    }

    /** Re-reads everything from storage (after a settings import). */
    fun reload() { load(); bump() }

    private fun load() {
        if (sp.contains("lastCode")) sp.edit().remove("lastCode").remove("lastCodeAt").apply()
        loadMarks()
        val fj = sp.getString("folders", null)
        folders = if (fj == null) listOf(
            Folder("fav", "מועדפים", "⭐"),
            Folder("later", "להגיב אחר כך", "⏰")
        ) else JSONArray(fj).let { a ->
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Folder(it.getString("id"), it.getString("name"), it.optString("emoji", "📁")) } }
        }
        threadFolders = sp.getString("tf", null)?.let { s ->
            val o = JSONObject(s); val m = HashMap<Long, Set<String>>()
            o.keys().forEach { k -> val a = o.getJSONArray(k); m[k.toLong()] = (0 until a.length()).map { a.getString(it) }.toSet() }
            m
        } ?: emptyMap()
        overrides = sp.getString("ov", null)?.let { s ->
            val o = JSONObject(s); val m = HashMap<String, Category>()
            o.keys().forEach { k -> runCatching { m[k] = Category.valueOf(o.getString(k)) } }
            m
        } ?: emptyMap()
        settings = sp.getString("settings", null)?.let { s ->
            val o = JSONObject(s); val d = Settings()
            Settings(
                themeMode = o.optInt("themeMode", d.themeMode),
                accent = o.optLong("accent", d.accent),
                fontScale = o.optDouble("fontScale", d.fontScale.toDouble()).toFloat(),
                bubbleRadius = o.optInt("bubbleRadius", d.bubbleRadius),
                chatBg = o.optLong("chatBg", d.chatBg),
                compactList = o.optBoolean("compactList", d.compactList),
                showAvatars = o.optBoolean("showAvatars", d.showAvatars),
                showCategoryChips = o.optBoolean("showCategoryChips", d.showCategoryChips),
                autoCopyCodes = o.optBoolean("autoCopyCodes", d.autoCopyCodes),
                notifyPromo = o.optBoolean("notifyPromo", d.notifyPromo),
                notifySpam = o.optBoolean("notifySpam", d.notifySpam),
                swipeHint = o.optBoolean("swipeHint", d.swipeHint),
                myBubble = o.optLong("myBubble", d.myBubble),
                pattern = o.optBoolean("pattern", d.pattern),
                defaultTab = o.optString("defaultTab", d.defaultTab),
                popupEnabled = o.optBoolean("popupEnabled", d.popupEnabled),
                popupFor = o.optInt("popupFor", d.popupFor),
                popupSeconds = o.optInt("popupSeconds", d.popupSeconds),
                quickReplies = o.optString("quickReplies", d.quickReplies),
                badgeCats = o.optString("badgeCats", d.badgeCats)
            ).let { st ->
                // v1.2: switch from the old blue look to the WhatsApp look once
                if (o.optInt("uiVer", 1) < 2) st.copy(accent = d.accent, myBubble = 0L, chatBg = 0L, bubbleRadius = d.bubbleRadius) else st
            }
        } ?: Settings()
    }

    private fun saveFolders() {
        val a = JSONArray()
        folders.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("emoji", it.emoji)) }
        val o = JSONObject()
        threadFolders.forEach { (k, v) -> if (v.isNotEmpty()) o.put(k.toString(), JSONArray(v.toList())) }
        sp.edit().putString("folders", a.toString()).putString("tf", o.toString()).apply()
    }

    fun updateSettings(s: Settings) {
        settings = s
        sp.edit().putString("settings", JSONObject()
            .put("themeMode", s.themeMode).put("accent", s.accent).put("fontScale", s.fontScale.toDouble())
            .put("bubbleRadius", s.bubbleRadius).put("chatBg", s.chatBg).put("compactList", s.compactList)
            .put("showAvatars", s.showAvatars).put("showCategoryChips", s.showCategoryChips)
            .put("autoCopyCodes", s.autoCopyCodes).put("notifyPromo", s.notifyPromo).put("notifySpam", s.notifySpam)
            .put("swipeHint", s.swipeHint).put("myBubble", s.myBubble).put("pattern", s.pattern).put("defaultTab", s.defaultTab).put("popupEnabled", s.popupEnabled).put("popupFor", s.popupFor)
            .put("popupSeconds", s.popupSeconds).put("quickReplies", s.quickReplies).put("badgeCats", s.badgeCats).put("uiVer", 2).toString()).apply()
    }

    fun addFolder(name: String, emoji: String) {
        folders = folders + Folder("f" + System.currentTimeMillis(), name, emoji); saveFolders()
    }
    fun renameFolder(id: String, name: String, emoji: String) {
        folders = folders.map { if (it.id == id) it.copy(name = name, emoji = emoji) else it }; saveFolders()
    }
    fun deleteFolder(id: String) {
        folders = folders.filter { it.id != id }
        if (settings.defaultTab == "f:$id") updateSettings(settings.copy(defaultTab = "all"))
        threadFolders = threadFolders.mapValues { it.value - id }; saveFolders()
    }
    fun moveFolder(id: String, delta: Int) {
        val l = folders.toMutableList(); val i = l.indexOfFirst { it.id == id }; val j = i + delta
        if (i < 0 || j < 0 || j >= l.size) return
        val t = l[i]; l[i] = l[j]; l[j] = t; folders = l; saveFolders()
    }
    fun toggleFolder(threadId: Long, folderId: String) {
        val cur = threadFolders[threadId] ?: emptySet()
        threadFolders = threadFolders + (threadId to (if (folderId in cur) cur - folderId else cur + folderId))
        saveFolders()
    }
    fun foldersOf(threadId: Long): Set<String> = threadFolders[threadId] ?: emptySet()

    fun setOverride(address: String, cat: Category?) {
        val k = Classifier.norm(address)
        val prev = overrides[k]
        // one spam list with "אנשי הקשר שלי" (phone numbers only)
        if (cat == Category.SPAM) ContactsBridge.setSpam(address, true)
        else if (prev == Category.SPAM || ContactsBridge.isSpam(address)) ContactsBridge.setSpam(address, false)
        overrides = if (cat == null) overrides - k else overrides + (k to cat)
        val o = JSONObject(); overrides.forEach { (a, c) -> o.put(a, c.name) }
        sp.edit().putString("ov", o.toString()).apply()
    }

    // most recent code, for the banner at the top of the list — kept in memory only, never written to storage
    @Volatile private var lastCodeMem: Pair<String, Long>? = null
    fun lastCode(): Pair<String, Long>? = lastCodeMem
    fun setLastCode(code: String) { lastCodeMem = code to System.currentTimeMillis() }
}
