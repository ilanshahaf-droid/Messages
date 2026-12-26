package com.ilan.messages

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

val avatarColors = listOf(0xFF3D63FF, 0xFF00A884, 0xFFE8614D, 0xFF8E5CF7, 0xFFF2A31B, 0xFF1E9BD7, 0xFFD6487E, 0xFF4F8A3C)

fun avatarColor(key: String) = Color(avatarColors[(key.hashCode() and 0x7fffffff) % avatarColors.size])

fun fmtTime(t: Long): String {
    val now = Calendar.getInstance(); val c = Calendar.getInstance().apply { timeInMillis = t }
    val sameDay = now.get(Calendar.YEAR) == c.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
    val pattern = when {
        sameDay -> "HH:mm"
        now.get(Calendar.YEAR) == c.get(Calendar.YEAR) -> "d/M"
        else -> "d/M/yy"
    }
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(t))
}

/** Tab keys: all, cat:<CATEGORY>, f:<folderId> */
fun filterThreads(threads: List<ThreadInfo>, tab: String, q: String): List<ThreadInfo> {
    var l = when {
        tab == "all" -> threads.filter { it.category != Category.SPAM }
        tab == "unread" -> threads.filter { it.unread > 0 && it.category != Category.SPAM }
        tab.startsWith("cat:") -> threads.filter { it.category.name == tab.removePrefix("cat:") }
        tab.startsWith("f:") -> tab.removePrefix("f:").let { f -> threads.filter { f in Store.foldersOf(it.id) } }
        else -> threads
    }
    if (q.isNotBlank()) {
        val ql = q.lowercase()
        l = l.filter { it.title.lowercase().contains(ql) || it.address.contains(ql) || it.snippet.lowercase().contains(ql) }
    }
    // pinned conversations first (most recently pinned on top), then the rest by date
    val pins = Store.pinnedThreads
    if (pins.isNotEmpty()) {
        val (p, rest) = l.partition { it.id in pins }
        l = p.sortedBy { pins.indexOf(it.id) } + rest
    }
    return l
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ListScreen(
    threads: List<ThreadInfo>, loaded: Boolean, isDefault: Boolean,
    onRequestDefault: () -> Unit, onOpen: (List<Long>, Int) -> Unit, onNew: () -> Unit, onSettings: () -> Unit
,
    ui: ListUi = remember { ListUi() }
) {
    val ctx = LocalContext.current
    // kept in AppRoot, so the list returns to the same place (and filter) after leaving a chat
    var tab by ui.tab
    var q by ui.q
    var menuFor by remember { mutableStateOf<ThreadInfo?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var topMenu by remember { mutableStateOf(false) }
    val s = Store.settings
    val shown = filterThreads(threads, tab, q)
    var starredMsgs by remember { mutableStateOf(listOf<Pair<MsgRef, Msg?>>()) }
    val starredMap = Store.starred
    LaunchedEffect(tab, starredMap, Store.version) {
        if (tab == "starred") starredMsgs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            starredMap.values.sortedByDescending { it.date }.map { it to SmsRepo.loadOne(ctx, it.key) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ההודעות שלי", fontWeight = FontWeight.Bold, fontSize = 26.sp, color = MaterialTheme.colorScheme.primary) },
                actions = {
                    IconButton(onClick = { topMenu = true }) { Icon(Icons.Filled.MoreVert, "תפריט") }
                    DropdownMenu(topMenu, { topMenu = false }) {
                        DropdownMenuItem(text = { Text("סמן הכול כנקרא") }, onClick = { topMenu = false; SmsRepo.markAllRead(ctx); Store.bump() })
                        DropdownMenuItem(text = { Text("תיקייה חדשה") }, onClick = { topMenu = false; newFolder = true })
                        DropdownMenuItem(text = { Text("הגדרות ועיצוב") }, leadingIcon = { Icon(Icons.Filled.Settings, null) },
                            onClick = { topMenu = false; onSettings() })
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onNew, shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Icon(Icons.Filled.Edit, "הודעה חדשה")
            }
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), state = ui.list, contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                // WhatsApp-style search pill
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                        if (q.isEmpty()) Text("חיפוש...", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp)
                        androidx.compose.foundation.text.BasicTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary))
                    }
                    if (q.isNotEmpty()) IconButton(onClick = { q = "" }, Modifier.size(32.dp)) { Icon(Icons.Filled.Close, "נקה") }
                }
            }
            if (!isDefault) item {
                Card(Modifier.fillMaxWidth().padding(12.dp, 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("האפליקציה עדיין לא מוגדרת כאפליקציית ההודעות הראשית", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = onRequestDefault) { Text("הגדר כברירת מחדל") }
                    }
                }
            }
            item { CodeBanner() }
            item { TabsRow(threads, tab, onTab = { tab = it }, onAddFolder = { newFolder = true }) }
            if (tab == "starred") {
                if (starredMsgs.isEmpty()) item {
                    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                        Text("אין הודעות מסומנות בכוכב.\nלחיצה ארוכה על הודעה ← ⭐ סמן בכוכב", color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                items(starredMsgs, key = { "st" + it.first.key }) { (ref, m) ->
                    val t = threads.firstOrNull { it.id == ref.threadId }
                    StarredRow(ref, m, t, q) {
                        ScrollTo.map[ref.threadId] = ref.key
                        val ids = threads.map { it.id }.let { if (ref.threadId in it) it else listOf(ref.threadId) + it }
                        onOpen(ids, ids.indexOf(ref.threadId))
                    }
                }
            } else if (loaded && shown.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    Text(if (q.isNotBlank()) "לא נמצאו שיחות" else "אין כאן שיחות", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (tab != "starred") items(shown, key = { it.id }) { t ->
                ThreadRow(t, s, onClick = { onOpen(shown.map { it.id }, shown.indexOf(t)) }, onLong = { menuFor = t })
            }
        }
    }

    menuFor?.let { t -> ThreadMenu(t, onDismiss = { menuFor = null }) }
    if (newFolder) FolderDialog(null, onDismiss = { newFolder = false })
}

@Composable
fun CodeBanner() {
    val ctx = LocalContext.current
    Store.version // recompose on new messages
    val lc = Store.lastCode() ?: return
    if (System.currentTimeMillis() - lc.second > 15 * 60_000) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp))
        .background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("🔑", fontSize = 20.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("הקוד הועתק ללוח · " + fmtTime(lc.second), color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 12.sp)
            Text(lc.first, color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        }
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable { Clip.copyCode(ctx, lc.first) }) {
            Text("העתק שוב", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 8.dp))
        }
    }
}

@Composable
fun TabsRow(threads: List<ThreadInfo>, tab: String, onTab: (String) -> Unit, onAddFolder: () -> Unit) {
    data class T(val key: String, val label: String, val count: Int)
    val chat = LocalChat.current
    val tabs = buildList {
        add(T("all", "הכל", 0))
        add(T("unread", "לא נקראו", threads.count { it.category != Category.SPAM && it.unread > 0 }))
        Category.entries.forEach { c -> add(T("cat:" + c.name, c.label, threads.count { it.category == c && it.unread > 0 })) }
        add(T("starred", "⭐ מסומנות בכוכב", 0))
        Store.folders.forEach { f -> add(T("f:" + f.id, f.emoji + " " + f.name, 0)) }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(tabs, key = { it.key }) { t ->
            val sel = t.key == tab
            Row(Modifier.clip(RoundedCornerShape(20.dp))
                .background(if (sel) chat.chipSelected else MaterialTheme.colorScheme.surface)
                .border(1.dp, if (sel) chat.chipSelected else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                .clickable { onTab(t.key) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(t.label, color = if (sel) chat.onChipSelected else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp,
                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                if (t.count > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text(t.count.toString(), fontSize = 13.sp, color = if (sel) chat.onChipSelected else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        }
        item {
            Box(Modifier.clip(CircleShape).border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f), CircleShape)
                .clickable { onAddFolder() }.padding(7.dp)) {
                Icon(Icons.Filled.Add, "תיקייה חדשה", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun Avatar(t: ThreadInfo, size: Int) {
    val bg = when (t.category) {
        Category.PROMO -> Color(0xFF9AA0AC)
        Category.SPAM -> Color(0xFFB0473F)
        else -> avatarColor(t.address)
    }
    val ctx = LocalContext.current
    var photo by remember(t.photo) { mutableStateOf(t.photo?.let { SmsRepo.cachedAvatar(it) }) }
    if (t.photo != null && photo == null) LaunchedEffect(t.photo) {
        photo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SmsRepo.avatarBitmap(ctx, t.photo) }
    }
    val bmp = photo
    if (bmp != null) {
        // contact photo in the circle, like WhatsApp
        androidx.compose.foundation.Image(bmp.asImageBitmap(), t.title, Modifier.size(size.dp).clip(CircleShape),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        return
    }
    Box(Modifier.size(size.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        val label = when {
            t.isGroup -> "👥"
            t.category == Category.CODE -> "🔑"
            t.name != null -> t.name.trim().take(1)
            Classifier.isAlphaSender(t.address) -> t.address.trim().take(1).uppercase()
            else -> "#"
        }
        Text(label, color = Color.White, fontSize = (size * 0.42).sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ThreadRow(t: ThreadInfo, s: Settings, onClick: () -> Unit, onLong: () -> Unit) {
    val unread = t.unread > 0
    val vPad = if (s.compactList) 9.dp else 15.dp
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 16.dp, vertical = vPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (s.showAvatars) { Avatar(t, if (s.compactList) 46 else 56); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 17.sp,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal, color = MaterialTheme.colorScheme.onSurface)
                Store.foldersOf(t.id).mapNotNull { id -> Store.folders.find { it.id == id }?.emoji }.forEach { Text(" $it", fontSize = 14.sp) }
                if (t.id in Store.pinnedThreads) Text(" 📌", fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                Text(fmtTime(t.date), fontSize = 12.sp,
                    color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal)
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (t.lastType != android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX) {
                    Text("✓ ", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(t.snippet.replace('\n', ' '), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.showCategoryChips && t.category != Category.PERSONAL) {
                    Spacer(Modifier.width(6.dp))
                    Text(t.category.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                }
                if (unread) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                        Text(if (t.unread > 99) "99" else t.unread.toString(), color = MaterialTheme.colorScheme.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun ThreadMenu(t: ThreadInfo, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        AlertDialog(onDismissRequest = onDismiss,
            title = { Text("למחוק את השיחה?") },
            text = { Text("כל ההודעות עם ${t.title} יימחקו מהטלפון. אי אפשר לבטל.") },
            confirmButton = { TextButton(onClick = { SmsRepo.deleteThread(ctx, t.id); Store.bump(); onDismiss() }) { Text("מחק", color = Color(0xFFD03B32)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("ביטול") } })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text("תיקיות", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Store.folders.forEach { f ->
                    val on = f.id in Store.foldersOf(t.id)
                    Row(Modifier.fillMaxWidth().clickable { Store.toggleFolder(t.id, f.id) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, { Store.toggleFolder(t.id, f.id) })
                        Text(f.emoji + "  " + f.name)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("סוג השולח", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Text("ההגדרה תחול על כל ההודעות מ-${t.address}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Category.entries.forEach { c ->
                        val sel = t.category == c
                        Surface(shape = RoundedCornerShape(14.dp),
                            color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { Store.setOverride(t.address, c); onDismiss() }) {
                            Text(c.emoji + "\n" + c.label, Modifier.padding(horizontal = 8.dp, vertical = 6.dp), fontSize = 12.sp,
                                color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                if (Store.overrides.containsKey(Classifier.norm(t.address))) {
                    TextButton(onClick = { Store.setOverride(t.address, null); onDismiss() }) { Text("חזרה לזיהוי אוטומטי") }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                val pinnedT = t.id in Store.pinnedThreads
                TextButton(onClick = { Store.togglePinThread(t.id); onDismiss() }) {
                    Text(if (pinnedT) "📌  בטל הצמדה מראש הרשימה" else "📌  הצמד לראש הרשימה")
                }
                if (t.unread > 0) TextButton(onClick = { SmsRepo.markRead(ctx, t.id); Store.bump(); onDismiss() }) { Text("סמן כנקרא") }
                TextButton(onClick = { confirmDelete = true }) { Text("מחק שיחה", color = Color(0xFFD03B32)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("סגור") } }
    )
}

val folderEmojis = listOf("⭐", "⏰", "📁", "❤️", "💼", "🏠", "👨‍👩‍👧", "🏦", "🛒", "🎓", "🏥", "📌", "✈️", "⚽", "🔔", "💡")

@Composable
fun FolderDialog(folder: Folder?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(folder?.name ?: "") }
    var emoji by remember { mutableStateOf(folder?.emoji ?: "📁") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (folder == null) "תיקייה חדשה" else "עריכת תיקייה") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("שם התיקייה") }, singleLine = true)
                Spacer(Modifier.height(10.dp))
                Text("סמל", fontSize = 13.sp)
                folderEmojis.chunked(8).forEach { row ->
                    Row {
                        row.forEach { e ->
                            Box(Modifier.size(34.dp).clip(CircleShape)
                                .background(if (e == emoji) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                .clickable { emoji = e }, contentAlignment = Alignment.Center) { Text(e, fontSize = 18.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                if (folder == null) Store.addFolder(name.trim(), emoji) else Store.renameFolder(folder.id, name.trim(), emoji)
                onDismiss()
            }) { Text("שמור") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ביטול") } }
    )
}

/** List-screen state that must survive opening a conversation. */
class ListUi {
    val list = androidx.compose.foundation.lazy.LazyListState()
    val tab = mutableStateOf(Store.settings.defaultTab.let { t ->
        if (t.startsWith("f:") && Store.folders.none { "f:" + it.id == t }) "all" else t })
    val q = mutableStateOf("")
}

@Composable
fun StarredRow(ref: MsgRef, m: Msg?, t: ThreadInfo?, q: String, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val text = m?.body?.ifBlank { if (m.parts.any { it.isImage }) "📷 תמונה" else if (m.parts.isNotEmpty()) "📎 קובץ" else "" } ?: "(ההודעה נמחקה)"
    if (q.isNotBlank() && !text.contains(q, true) && t?.title?.contains(q, true) != true) return
    val who = when {
        m == null -> t?.title ?: ""
        !m.incoming -> "אני ← " + (t?.title ?: "")
        m.from != null -> SmsRepo.contactName(ctx, m.from) ?: m.from
        else -> t?.title ?: ""
    }
    Row(Modifier.fillMaxWidth().clickable(enabled = m != null) { onClick() }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top) {
        if (t != null) Avatar(t, 44) else Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(who, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("⭐ " + fmtTime(ref.date), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Text(text, fontSize = 15.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(LocalChat.current.chipSelected.copy(alpha = 0.5f)).padding(10.dp, 6.dp))
        }
    }
}
