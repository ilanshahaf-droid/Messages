package com.ilan.messages

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ChatPager(threads: List<ThreadInfo>, ids: List<Long>, start: Int, isDefault: Boolean, onBack: () -> Unit) {
    val pager = rememberPagerState(initialPage = start.coerceIn(0, (ids.size - 1).coerceAtLeast(0))) { ids.size }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val byId = threads.associateBy { it.id }
    val curId = ids.getOrNull(pager.currentPage)
    val cur = curId?.let { byId[it] }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(curId) { if (curId != null) withContext(Dispatchers.IO) { SmsRepo.markRead(ctx, curId) } }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "חזרה") } },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (cur != null) { Avatar(cur, 38); Spacer(Modifier.width(10.dp)) }
                        Column {
                            Text(cur?.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            val sub = buildString {
                                if (cur?.name != null) append(cur.address)
                                if (ids.size > 1) { if (isNotEmpty()) append(" · "); append("${pager.currentPage + 1} מתוך ${ids.size}") }
                            }
                            if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    if (cur != null && !Classifier.isAlphaSender(cur.address)) IconButton(onClick = {
                        try { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + cur.address))) } catch (_: Exception) { }
                    }) { Icon(Icons.Filled.Call, "חיוג") }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "אפשרויות") }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (Store.settings.swipeHint && ids.size > 1) SwipeHint(pager.currentPage, ids.size, byId[ids.getOrNull(pager.currentPage - 1)], byId[ids.getOrNull(pager.currentPage + 1)],
                onPrev = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                onNext = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } })
            HorizontalPager(state = pager, modifier = Modifier.weight(1f), key = { ids[it] }) { page ->
                val id = ids[page]
                ConversationPage(id, byId[id]?.address, isDefault)
            }
        }
    }
    if (menu && cur != null) ThreadMenu(cur, onDismiss = { menu = false })
}

@Composable
fun SwipeHint(page: Int, count: Int, prev: ThreadInfo?, next: ThreadInfo?, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // in RTL the previous conversation is on the right side
        Text(if (prev != null) "› " + prev.title else "", Modifier.weight(1f).clickable(enabled = prev != null) { onPrev() },
            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val dots = minOf(count, 7); val first = (page - 3).coerceIn(0, (count - dots).coerceAtLeast(0))
            for (i in first until first + dots) Box(Modifier.size(if (i == page) 8.dp else 6.dp).clip(CircleShape)
                .background(if (i == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)))
        }
        Text(if (next != null) next.title + " ‹" else "", Modifier.weight(1f).clickable(enabled = next != null) { onNext() },
            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ConversationPage(threadId: Long, address: String?, isDefault: Boolean) {
    val ctx = LocalContext.current
    var msgs by remember(threadId) { mutableStateOf(listOf<Msg>()) }
    var addr by remember(threadId) { mutableStateOf(address) }
    var text by rememberSaveable(threadId) { mutableStateOf("") }
    var msgMenu by remember { mutableStateOf<Msg?>(null) }
    val ver = Store.version
    val list = rememberLazyListState()
    val s = Store.settings

    LaunchedEffect(threadId, ver) {
        msgs = withContext(Dispatchers.IO) { SmsRepo.loadMessages(ctx, threadId) }
        if (addr == null) addr = withContext(Dispatchers.IO) {
            (SmsRepo.cached ?: SmsRepo.loadThreads(ctx)).find { it.id == threadId }?.address
        }
    }
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) list.scrollToItem(0) }

    val bg = if (s.chatBg != 0L) Color(s.chatBg) else MaterialTheme.colorScheme.background
    Column(Modifier.fillMaxSize().background(bg)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val rev = msgs.asReversed()
            items(rev.size, key = { rev[it].id }) { i ->
                val m = rev[i]
                val older = rev.getOrNull(i + 1)
                val showDay = older == null || !sameDay(older.date, m.date)
                Column {
                    if (showDay) DayChip(m.date)
                    Bubble(m, s, onLong = { msgMenu = m })
                }
            }
        }
        // input
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding().imePadding()
            .padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text(if (isDefault) "הודעה" else "הגדר כברירת מחדל כדי לשלוח") },
                maxLines = 6, shape = RoundedCornerShape(24.dp), enabled = isDefault,
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent))
            Spacer(Modifier.width(6.dp))
            val can = text.isNotBlank() && addr != null && isDefault
            Box(Modifier.size(52.dp).clip(CircleShape).background(if (can) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = can) {
                    val t = text; text = ""
                    SmsRepo.send(ctx, addr!!, t)
                }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.Send, "שלח", tint = if (can) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    msgMenu?.let { m ->
        AlertDialog(onDismissRequest = { msgMenu = null },
            title = { Text("הודעה") },
            text = {
                Column {
                    TextButton(onClick = { Clip.copy(ctx, m.body); msgMenu = null }) { Text("העתק את כל הטקסט") }
                    Otp.find(m.body)?.let { c -> TextButton(onClick = { Clip.copy(ctx, c); msgMenu = null }) { Text("העתק קוד $c") } }
                    TextButton(onClick = {
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.body), "שיתוף"))
                        msgMenu = null
                    }) { Text("שתף") }
                    if (m.failed && addr != null) TextButton(onClick = {
                        SmsRepo.deleteMessage(ctx, m.id); SmsRepo.send(ctx, addr!!, m.body); msgMenu = null
                    }) { Text("שלח שוב") }
                    if (isDefault) TextButton(onClick = { SmsRepo.deleteMessage(ctx, m.id); Store.bump(); msgMenu = null }) {
                        Text("מחק הודעה", color = Color(0xFFD03B32))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { msgMenu = null }) { Text("סגור") } })
    }
}

fun sameDay(a: Long, b: Long): Boolean {
    val f = SimpleDateFormat("yyyyMMdd", Locale.US)
    return f.format(Date(a)) == f.format(Date(b))
}

@Composable
fun DayChip(t: Long) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val label = if (sameDay(t, System.currentTimeMillis())) "היום"
        else if (sameDay(t, System.currentTimeMillis() - 86_400_000)) "אתמול"
        else SimpleDateFormat("EEEE, d בMMMM yyyy", Locale("iw")).format(Date(t))
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 3.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bubble(m: Msg, s: Settings, onLong: () -> Unit) {
    val ctx = LocalContext.current
    val mine = !m.incoming
    val r = s.bubbleRadius.dp
    val shape = if (mine) RoundedCornerShape(topStart = r, topEnd = r, bottomStart = r, bottomEnd = 4.dp)
    else RoundedCornerShape(topStart = r, topEnd = r, bottomStart = 4.dp, bottomEnd = r)
    val myColor = if (s.myBubble != 0L) Color(s.myBubble) else MaterialTheme.colorScheme.primary
    val color = if (mine) (if (m.failed) Color(0xFFD03B32) else myColor) else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (mine) Color.White else MaterialTheme.colorScheme.onSurface
    val code = if (m.incoming) Otp.find(m.body) else null
    // mine on the end side (left in Hebrew), incoming on the start side (right), as in mirrored RTL chat apps
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 310.dp).clip(shape).background(color).combinedClickable(onClick = {}, onLongClick = onLong)
            .padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(m.body, color = fg, fontSize = 16.sp, lineHeight = 22.sp)
            if (code != null) {
                Spacer(Modifier.height(6.dp))
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { Clip.copy(ctx, code) }) {
                    Text("📋  העתק $code", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp, 6.dp))
                }
            }
            Text(
                buildString {
                    append(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(m.date)))
                    if (mine) append(when { m.failed -> " · נכשל"; m.pending -> " · נשלח…"; else -> " ✓" })
                },
                color = fg.copy(alpha = 0.7f), fontSize = 11.sp, modifier = Modifier.align(Alignment.End).padding(top = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMessageScreen(threads: List<ThreadInfo>, to0: String, text0: String, isDefault: Boolean, onBack: () -> Unit, onOpenThread: (Long) -> Unit) {
    val ctx = LocalContext.current
    var to by rememberSaveable { mutableStateOf(to0) }
    var text by rememberSaveable { mutableStateOf(text0) }
    var contacts by remember { mutableStateOf(listOf<Contact>()) }
    LaunchedEffect(to) { contacts = withContext(Dispatchers.IO) { SmsRepo.searchContacts(ctx, to) } }
    val matchesThreads = if (to.isBlank()) threads.filter { it.category == Category.PERSONAL }.take(15)
    else threads.filter { it.title.contains(to, true) || it.address.contains(to) }.take(10)

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "חזרה") } },
            title = { Text("הודעה חדשה", fontWeight = FontWeight.Bold) })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            OutlinedTextField(to, { to = it }, Modifier.fillMaxWidth().padding(12.dp), label = { Text("אל: שם או מספר") }, singleLine = true,
                shape = RoundedCornerShape(16.dp))
            LazyColumn(Modifier.weight(1f)) {
                if (matchesThreads.isNotEmpty()) item { SectionTitle("שיחות") }
                items(matchesThreads, key = { "t" + it.id }) { t ->
                    Row(Modifier.fillMaxWidth().clickable { onOpenThread(t.id) }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(t, 40); Spacer(Modifier.width(12.dp))
                        Column { Text(t.title, fontWeight = FontWeight.Medium); if (t.name != null) Text(t.address, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (contacts.isNotEmpty()) item { SectionTitle("אנשי קשר") }
                items(contacts, key = { "c" + it.number }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { to = c.number }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(CircleShape).background(avatarColor(c.number)), contentAlignment = Alignment.Center) {
                            Text(c.name.take(1), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column { Text(c.name, fontWeight = FontWeight.Medium); Text(c.number, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(8.dp), verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("הודעה") }, maxLines = 6, shape = RoundedCornerShape(24.dp))
                Spacer(Modifier.width(6.dp))
                val can = isDefault && text.isNotBlank() && to.any { it.isDigit() }
                Box(Modifier.size(52.dp).clip(CircleShape).background(if (can) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(enabled = can) {
                        val number = to.trim()
                        SmsRepo.send(ctx, number, text)
                        val tid = SmsRepo.threadIdFor(ctx, number)
                        text = ""
                        if (tid >= 0) onOpenThread(tid) else onBack()
                    }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, "שלח", tint = if (can) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun SectionTitle(t: String) {
    Text(t, Modifier.padding(16.dp, 10.dp, 16.dp, 4.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
}
