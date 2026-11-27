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
    return l
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ListScreen(
    threads: List<ThreadInfo>, loaded: Boolean, isDefault: Boolean,
    onRequestDefault: () -> Unit, onOpen: (List<Long>, Int) -> Unit, onNew: () -> Unit, onSettings: () -> Unit
) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableStateOf("all") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<ThreadInfo?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var topMenu by remember { mutableStateOf(false) }
    val s = Store.settings
    val shown = filterThreads(threads, tab, q)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (searching) OutlinedTextField(q, { q = it }, placeholder = { Text("חיפוש בשיחות") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp), shape = RoundedCornerShape(24.dp))
                    else Text("הודעות", fontWeight = FontWeight.Bold, fontSize = 24.sp)
                },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) q = "" }) {
                        Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search, "חיפוש")
                    }
                    IconButton(onClick = { topMenu = true }) { Icon(Icons.Filled.MoreVert, "תפריט") }
                    DropdownMenu(topMenu, { topMenu = false }) {
                        DropdownMenuItem(text = { Text("סמן הכול כנקרא") }, onClick = { topMenu = false; SmsRepo.markAllRead(ctx); Store.bump() })
                        DropdownMenuItem(text = { Text("תיקייה חדשה") }, onClick = { topMenu = false; newFolder = true })
                        DropdownMenuItem(text = { Text("הגדרות ועיצוב") }, leadingIcon = { Icon(Icons.Filled.Settings, null) },
                            onClick = { topMenu = false; onSettings() })
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onNew, icon = { Icon(Icons.Filled.Edit, null) }, text = { Text("הודעה חדשה") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = Color.White)
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (!isDefault) {
                Card(Modifier.fillMaxWidth().padding(12.dp, 4.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("האפליקציה עדיין לא מוגדרת כאפליקציית ההודעות הראשית", fontWeight = FontWeight.SemiBold)
                        Text("כדי לקבל, לשלוח ולסמן הודעות צריך להגדיר אותה כברירת מחדל.", fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = onRequestDefault) { Text("הגדר כברירת מחדל") }
                    }
                }
            }
            CodeBanner()
            TabsRow(threads, tab, onTab = { tab = it }, onAddFolder = { newFolder = true })
            if (loaded && shown.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(if (q.isNotBlank()) "לא נמצאו שיחות" else "אין כאן שיחות", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                items(shown, key = { it.id }) { t ->
                    ThreadRow(t, s, onClick = { onOpen(shown.map { it.id }, shown.indexOf(t)) }, onLong = { menuFor = t })
                }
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
    Card(Modifier.fillMaxWidth().padding(12.dp, 4.dp), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🔑", fontSize = 20.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("קוד אחרון · " + fmtTime(lc.second), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                Text(lc.first, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            }
            Surface(shape = RoundedCornerShape(20.dp), color = Color.White, modifier = Modifier.clickable { Clip.copy(ctx, lc.first) }) {
                Text("העתק", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 8.dp))
            }
        }
    }
}

@Composable
fun TabsRow(threads: List<ThreadInfo>, tab: String, onTab: (String) -> Unit, onAddFolder: () -> Unit) {
    data class T(val key: String, val label: String, val count: Int)
    val tabs = buildList {
        add(T("all", "הכל", threads.count { it.category != Category.SPAM && it.unread > 0 }))
        add(T("unread", "לא נקראו", 0))
        Category.entries.forEach { c -> add(T("cat:" + c.name, c.emoji + " " + c.label, threads.count { it.category == c && it.unread > 0 })) }
        Store.folders.forEach { f -> add(T("f:" + f.id, f.emoji + " " + f.name, threads.count { f.id in Store.foldersOf(it.id) })) }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(tabs, key = { it.key }) { t ->
            val sel = t.key == tab
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable { onTab(t.key) }
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.label, color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface, fontSize = 14.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                    if (t.count > 0) {
                        Spacer(Modifier.width(6.dp))
                        Text(t.count.toString(), fontSize = 12.sp, color = if (sel) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clip(CircleShape).clickable { onAddFolder() }) {
                Icon(Icons.Filled.Add, "תיקייה חדשה", Modifier.padding(8.dp).size(20.dp))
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
    Box(Modifier.size(size.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        val label = when {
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
    val vPad = if (s.compactList) 8.dp else 12.dp
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 16.dp, vertical = vPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (s.showAvatars) { Avatar(t, if (s.compactList) 40 else 50); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium)
                Store.foldersOf(t.id).mapNotNull { id -> Store.folders.find { it.id == id }?.emoji }.forEach { Text(it, fontSize = 13.sp) }
                Spacer(Modifier.width(6.dp))
                Text(fmtTime(t.date), fontSize = 12.sp,
                    color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal)
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (s.showCategoryChips && t.category != Category.PERSONAL) {
                    Text(t.category.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                    Spacer(Modifier.width(6.dp))
                }
                val prefix = if (t.lastType != android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX) "את/ה: " else ""
                Text(prefix + t.snippet.replace('\n', ' '), Modifier.weight(1f), maxLines = if (s.compactList) 1 else 2, overflow = TextOverflow.Ellipsis,
                    fontSize = 14.sp, color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                if (unread) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                        Text(if (t.unread > 99) "99" else t.unread.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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
