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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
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
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.graphics.luminance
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
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(curId) { searching = false }
    // a brand-new conversation is not in the list yet: show the recipient's name
    var newTitle by remember(curId) { mutableStateOf<String?>(null) }
    LaunchedEffect(curId, cur == null) {
        if (cur == null && curId != null) newTitle = withContext(Dispatchers.IO) {
            SmsRepo.threadRecipients(ctx)[curId]?.joinToString(", ") { SmsRepo.contactName(ctx, it) ?: it }
        }
    }

    LaunchedEffect(curId) { if (curId != null) withContext(Dispatchers.IO) { SmsRepo.markRead(ctx, curId) } }
    // tags / note from "אנשי הקשר שלי"
    var info by remember(curId) { mutableStateOf<ContactsBridge.Info?>(null) }
    LaunchedEffect(curId, cur?.address) {
        val a = cur?.address
        info = if (a != null && cur?.isGroup != true) withContext(Dispatchers.IO) { ContactsBridge.info(ctx, a) } else null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "חזרה") } },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(enabled = cur != null && !cur.isGroup && !Classifier.isAlphaSender(cur.address)) {
                        cur?.let { ContactsBridge.open(ctx, it.address, info?.lookup) }
                    }) {
                        if (cur != null) { Avatar(cur, 38); Spacer(Modifier.width(10.dp)) }
                        Column {
                            Text(cur?.title ?: newTitle ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            val sub = buildString {
                                if (cur?.isGroup == true) append("${cur.recipients.size} משתתפים")
                                else if (cur?.name != null) append(cur.address)
                                if (ids.size > 1) { if (isNotEmpty()) append(" · "); append("${pager.currentPage + 1} מתוך ${ids.size}") }
                            }
                            if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            info?.let { inf ->
                                val line = listOfNotNull(if (inf.spam) "⚠️ ספאם" else null, inf.tags.takeIf { it.isNotEmpty() }?.joinToString(" · ") { "🏷️ $it" },
                                    inf.note.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }).joinToString("  ")
                                if (line.isNotBlank()) Text(line, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (inf.spam) Color(0xFFE5483E) else MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                },
                actions = {
                    if (cur != null && !cur.isGroup && !Classifier.isAlphaSender(cur.address)) IconButton(onClick = {
                        try { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + cur.address))) } catch (_: Exception) { }
                    }) { Icon(Icons.Filled.Call, "חיוג") }
                    IconButton(onClick = { searching = !searching }) { Icon(Icons.Filled.Search, "חיפוש בשיחה") }
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "אפשרויות") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize()) {
            if (Store.settings.swipeHint && ids.size > 1) SwipeHint(pager.currentPage, ids.size, byId[ids.getOrNull(pager.currentPage - 1)], byId[ids.getOrNull(pager.currentPage + 1)],
                onPrev = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                onNext = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } })
            HorizontalPager(state = pager, modifier = Modifier.weight(1f), key = { ids[it] }, userScrollEnabled = !searching) { page ->
                val id = ids[page]
                ConversationPage(id, byId[id]?.recipients, isDefault, group = byId[id]?.isGroup == true,
                    searchOpen = searching && page == pager.currentPage, onCloseSearch = { searching = false })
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

@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ConversationPage(threadId: Long, recipients0: List<String>?, isDefault: Boolean, group: Boolean = false,
                     searchOpen: Boolean = false, onCloseSearch: () -> Unit = {}) {
    val ctx = LocalContext.current
    var msgs by remember(threadId) { mutableStateOf(listOf<Msg>()) }
    var recips by remember(threadId) { mutableStateOf(recipients0) }
    val addr: String? = recips?.firstOrNull()
    var atts by remember(threadId) { mutableStateOf(listOf<Attachment>()) }
    var attachMenu by remember(threadId) { mutableStateOf(false) }
    var sending by remember(threadId) { mutableStateOf(false) }
    val scopeS = rememberCoroutineScope()
    var camFile by remember { mutableStateOf<android.net.Uri?>(null) }
    fun addAtts(uris: List<android.net.Uri>, hint: String? = null) {
        val new = uris.mapNotNull { Mms.describe(ctx, it, hint) }
        atts = (atts + new).take(5)
    }
    val pickMedia = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(5)) { addAtts(it) }
    val pickFile = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { addAtts(it) }
    val takePhoto = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.TakePicture()) { ok -> camFile?.let { if (ok) addAtts(listOf(it), "image/jpeg") } }
    fun openCamera() {
        val (_, u) = Mms.cameraFile(ctx); camFile = u
        try { takePhoto.launch(u) } catch (_: Exception) { android.widget.Toast.makeText(ctx, "לא נמצאה אפליקציית מצלמה", android.widget.Toast.LENGTH_SHORT).show() }
    }
    fun doSend(text: String, list: List<Attachment>, onDone: () -> Unit = {}) {
        val r = recips ?: return
        if (list.isEmpty() && r.size == 1) { SmsRepo.send(ctx, r[0], text); onDone(); return }
        sending = true
        scopeS.launch {
            val err = withContext(Dispatchers.IO) { Mms.send(ctx, r, text, list) }
            sending = false
            if (err != null) android.widget.Toast.makeText(ctx, err, android.widget.Toast.LENGTH_LONG).show() else onDone()
        }
    }
    var tv by remember(threadId) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(Drafts.map.remove(threadId) ?: "")) }
    var emoji by remember(threadId) { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    LaunchedEffect(pressed) { if (pressed) emoji = false }
    val imeVisible = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) { if (imeVisible) emoji = false }   // tapping the text field brings the keyboard back
    androidx.activity.compose.BackHandler(enabled = emoji) { emoji = false }
    var msgMenu by remember { mutableStateOf<Msg?>(null) }
    val ver = Store.version
    val list = rememberLazyListState()
    val s = Store.settings

    LaunchedEffect(threadId, ver) {
        msgs = withContext(Dispatchers.IO) { SmsRepo.loadMessages(ctx, threadId) }
        if (recips == null) recips = withContext(Dispatchers.IO) {
            (SmsRepo.cached ?: SmsRepo.loadThreads(ctx)).find { it.id == threadId }?.recipients
                ?: SmsRepo.threadRecipients(ctx)[threadId]?.takeIf { it.isNotEmpty() }
        }
    }
    var highlight by remember(threadId) { mutableStateOf<String?>(null) }
    // ---- search inside the conversation ----
    var sq by remember(threadId) { mutableStateOf("") }
    var mi by remember(threadId) { mutableStateOf(0) }
    LaunchedEffect(searchOpen) { if (!searchOpen) sq = "" }
    val dateQ = remember(sq) { ChatSearch.parseDate(sq) }
    val matches = remember(sq, msgs) {
        if (sq.isBlank()) emptyList() else msgs.asReversed().mapIndexedNotNull { i, m -> if (ChatSearch.matches(m, sq, dateQ)) i else null }
    }
    val scrollScope = rememberCoroutineScope()
    fun scrollToKey(k: String) {
        val idx = msgs.asReversed().indexOfFirst { it.key == k }
        if (idx >= 0) scrollScope.launch {
            list.scrollToItem(idx, -200); highlight = k
            kotlinx.coroutines.delay(1800); if (highlight == k) highlight = null
        }
    }
    LaunchedEffect(matches, mi) {
        val i = matches.getOrNull(mi) ?: return@LaunchedEffect
        val k = msgs.asReversed().getOrNull(i)?.key ?: return@LaunchedEffect
        list.animateScrollToItem(i, -250); highlight = k
    }
    LaunchedEffect(msgs.size) {
        if (msgs.isEmpty()) return@LaunchedEffect
        val target = ScrollTo.map.remove(threadId)
        if (target != null && msgs.any { it.key == target }) scrollToKey(target) else list.scrollToItem(0)
    }

    val chat = LocalChat.current
    Column(Modifier.fillMaxSize().background(chat.wallpaper).then(if (s.pattern) Modifier.doodles(chat.doodle) else Modifier)) {
        val pinKey = Store.pinned[threadId]
        val pinMsg = pinKey?.let { k -> msgs.firstOrNull { it.key == k } }
        if (pinMsg != null) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .clickable { scrollToKey(pinMsg.key) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("📌", fontSize = 16.sp); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("הודעה מוצמדת", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                Text(pinMsg.body.ifBlank { if (pinMsg.parts.any { it.isImage }) "📷 תמונה" else "📎 קובץ" }.replace('\n', ' '),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, color = chat.onTheirs)
            }
            IconButton(onClick = { Store.setPinned(threadId, null) }) { Text("✕", color = chat.meta) }
        }
        if (searchOpen) ChatSearchBar(sq, { sq = it; mi = 0 }, if (sq.isBlank()) null else matches.size, mi,
            isDate = dateQ != null,
            onOlder = { if (mi < matches.size - 1) mi++ }, onNewer = { if (mi > 0) mi-- },
            onPickDate = {
                val c = java.util.Calendar.getInstance()
                android.app.DatePickerDialog(ctx, { _, y, mo, d ->
                    val start = java.util.Calendar.getInstance().apply { set(y, mo, d, 0, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
                    val rev = msgs.asReversed()
                    // earliest message on/after the chosen day
                    val idx = rev.indexOfLast { it.date >= start }
                    if (idx >= 0) scrollToKey(rev[idx].key)
                    else android.widget.Toast.makeText(ctx, "אין הודעות מהתאריך הזה והלאה", android.widget.Toast.LENGTH_SHORT).show()
                }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).show()
            },
            onClose = { sq = ""; onCloseSearch() })
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val rev = msgs.asReversed()
            items(rev.size, key = { rev[it].key }) { i ->
                val m = rev[i]
                val older = rev.getOrNull(i + 1)
                val showDay = older == null || !sameDay(older.date, m.date)
                // tail only on the first bubble of a run from the same side
                val tail = showDay || older == null || older.incoming != m.incoming
                Column(Modifier.padding(top = if (tail && !showDay) 6.dp else 0.dp)
                    .background(if (highlight == m.key) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)) {
                    if (showDay) DayChip(m.date)
                    Bubble(m, s, tail = tail, onLong = { msgMenu = m }, query = if (searchOpen && dateQ == null) sq else null,
                        senderName = if (group && m.incoming && tail) m.from?.let { SmsRepo.contactName(ctx, it) ?: it } else null)
                }
            }
        }
        if (atts.isNotEmpty()) AttachmentStrip(atts, onRemove = { a -> atts = atts - a })
        if (attachMenu) AttachMenu(
            onGallery = { attachMenu = false; pickMedia.launch(androidx.activity.result.PickVisualMediaRequest()) },
            onCamera = { attachMenu = false; openCamera() },
            onFile = { attachMenu = false; pickFile.launch(arrayOf("*/*")) },
            onDismiss = { attachMenu = false })
        // WhatsApp-style input: white pill (emoji button + text) + round green send button
        Row(Modifier.fillMaxWidth().then(if (emoji) Modifier else Modifier.navigationBarsPadding().imePadding())
            .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(chat.theirs)
                .padding(start = 6.dp, end = 16.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = isDefault) {
                    if (emoji) { emoji = false; try { focus.requestFocus() } catch (_: Exception) { }; keyboard?.show() }
                    else { keyboard?.hide(); emoji = true }
                }, contentAlignment = Alignment.Center) {
                    if (emoji) Text("⌨", fontSize = 22.sp, color = chat.meta)
                    else Icon(Icons.Filled.Face, "אימוג'י", tint = chat.meta)
                }
                Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                    if (tv.text.isEmpty()) Text(if (isDefault) "הודעה" else "הגדר כברירת מחדל כדי לשלוח", color = chat.meta, fontSize = 17.sp)
                    androidx.compose.foundation.text.BasicTextField(tv, { tv = it }, enabled = isDefault, maxLines = 6,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        interactionSource = press,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 17.sp, color = chat.onTheirs),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary))
                }
                if (isDefault) {
                    Box(Modifier.size(44.dp, 48.dp).clip(CircleShape).clickable { attachMenu = !attachMenu; emoji = false },
                        contentAlignment = Alignment.Center) {
                        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_attach), "צירוף", tint = chat.meta,
                            modifier = Modifier.graphicsLayer(rotationZ = 45f))
                    }
                    if (tv.text.isEmpty() && atts.isEmpty()) Box(Modifier.size(44.dp, 48.dp).clip(CircleShape).clickable { openCamera() },
                        contentAlignment = Alignment.Center) {
                        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_camera), "מצלמה", tint = chat.meta)
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            val can = (tv.text.isNotBlank() || atts.isNotEmpty()) && recips != null && isDefault && !sending
            Box(Modifier.size(50.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (can) 1f else 0.55f))
                .clickable(enabled = can) {
                    val t = tv.text; val list = atts
                    doSend(t, list) { tv = androidx.compose.ui.text.input.TextFieldValue(""); atts = emptyList() }
                    if (list.isEmpty() && (recips?.size ?: 0) == 1) tv = androidx.compose.ui.text.input.TextFieldValue("")
                }, contentAlignment = Alignment.Center) {
                if (sending) androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                else Icon(Icons.AutoMirrored.Filled.Send, "שלח", tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        if (emoji) EmojiPanel(onPick = { e -> tv = Emojis.insert(tv, e) }, onBackspace = { tv = Emojis.backspace(tv) })
    }

    msgMenu?.let { m ->
        AlertDialog(onDismissRequest = { msgMenu = null },
            title = { Text("הודעה") },
            text = {
                Column {
                    val isStar = m.key in Store.starred
                    TextButton(onClick = { Store.toggleStar(m.key, threadId, m.date); msgMenu = null }) {
                        Text(if (isStar) "☆  הסר כוכב" else "⭐  סמן בכוכב")
                    }
                    val isPin = Store.pinned[threadId] == m.key
                    TextButton(onClick = { Store.setPinned(threadId, if (isPin) null else m.key); msgMenu = null }) {
                        Text(if (isPin) "📌  בטל הצמדה" else "📌  הצמד לראש השיחה")
                    }
                    TextButton(onClick = { Clip.copy(ctx, m.body); msgMenu = null }) { Text("העתק את כל הטקסט") }
                    Otp.find(m.body)?.let { c -> TextButton(onClick = { Clip.copyCode(ctx, c); msgMenu = null }) { Text("העתק קוד $c") } }
                    TextButton(onClick = {
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.body), "שיתוף"))
                        msgMenu = null
                    }) { Text("שתף") }
                    m.parts.firstOrNull { it.isImage || it.isVideo }?.let { p ->
                        TextButton(onClick = {
                            android.widget.Toast.makeText(ctx, if (Mms.saveToGallery(ctx, p)) "נשמר בגלריה" else "השמירה נכשלה", android.widget.Toast.LENGTH_SHORT).show()
                            msgMenu = null
                        }) { Text("שמור בגלריה") }
                    }
                    m.parts.firstOrNull()?.let { p -> TextButton(onClick = { Mms.open(ctx, p, share = true); msgMenu = null }) { Text("שתף את הקובץ") } }
                    if (m.failed && !m.isMms && addr != null) TextButton(onClick = {
                        SmsRepo.deleteMessage(ctx, m); doSend(m.body, emptyList()); msgMenu = null
                    }) { Text("שלח שוב") }
                    if (isDefault) TextButton(onClick = { SmsRepo.deleteMessage(ctx, m); Store.bump(); msgMenu = null }) {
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
    val chat = LocalChat.current
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val label = if (sameDay(t, System.currentTimeMillis())) "היום"
        else if (sameDay(t, System.currentTimeMillis() - 86_400_000)) "אתמול"
        else SimpleDateFormat("EEEE, d בMMMM yyyy", Locale("iw")).format(Date(t))
        Text(label, fontSize = 12.5.sp, color = chat.meta,
            modifier = Modifier.shadow(1.dp, RoundedCornerShape(8.dp)).background(chat.theirs, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

/** Faint WhatsApp-like doodle wallpaper drawn in code (no image files). */
fun Modifier.doodles(c: Color): Modifier = this.drawBehind {
    val step = 46.dp.toPx(); val r = 5.dp.toPx(); val sw = 1.4.dp.toPx()
    var row = 0; var y = step / 2
    while (y < size.height + step) {
        var x = if (row % 2 == 0) step / 2 else step
        var k = row
        while (x < size.width + step) {
            when (k % 5) {
                0 -> drawCircle(c, r, androidx.compose.ui.geometry.Offset(x, y), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                1 -> drawRoundRect(c, androidx.compose.ui.geometry.Offset(x - r, y - r * 0.7f), androidx.compose.ui.geometry.Size(r * 2, r * 1.4f),
                    androidx.compose.ui.geometry.CornerRadius(r / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                2 -> { drawLine(c, androidx.compose.ui.geometry.Offset(x - r, y), androidx.compose.ui.geometry.Offset(x + r, y), sw)
                       drawLine(c, androidx.compose.ui.geometry.Offset(x, y - r), androidx.compose.ui.geometry.Offset(x, y + r), sw) }
                3 -> drawCircle(c, r / 3, androidx.compose.ui.geometry.Offset(x, y))
                else -> drawArc(c, 200f, 140f, false, androidx.compose.ui.geometry.Offset(x - r, y - r), androidx.compose.ui.geometry.Size(r * 2, r * 2),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
            }
            x += step; k += 2
        }
        y += step * 0.8f; row++
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bubble(m: Msg, s: Settings, tail: Boolean = true, senderName: String? = null, query: String? = null, onLong: () -> Unit) {
    val ctx = LocalContext.current
    val chat = LocalChat.current
    val mine = !m.incoming
    val r = s.bubbleRadius.dp
    val t = if (tail) 0.dp else r
    // RTL: incoming on the right (start), mine on the left (end); tail at the top corner on the outer side
    val shape = if (mine) RoundedCornerShape(topStart = r, topEnd = t, bottomStart = r, bottomEnd = r)
    else RoundedCornerShape(topStart = t, topEnd = r, bottomStart = r, bottomEnd = r)
    val color = if (mine) (if (m.failed) Color(0xFFFFD9D6) else chat.mine) else chat.theirs
    val fg = if (mine) (if (m.failed) Color(0xFF5A1A14) else chat.onMine) else chat.onTheirs
    val code = if (m.incoming) Otp.find(m.body) else null
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(min = 80.dp, max = 300.dp).shadow(0.6.dp, shape).clip(shape).background(color)
            .combinedClickable(onClick = {}, onLongClick = onLong)
            .padding(start = if (m.parts.isEmpty()) 10.dp else 4.dp, end = if (m.parts.isEmpty()) 10.dp else 4.dp, top = if (m.parts.isEmpty()) 6.dp else 4.dp, bottom = 4.dp)) {
            if (senderName != null) Text(senderName, color = avatarColor(m.from ?: senderName), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = if (m.parts.isEmpty()) 0.dp else 6.dp, bottom = 2.dp))
            m.parts.forEach { p -> MmsPartView(p, fg, onLong) }
            if (m.body.isNotEmpty()) Text(Links.apply(ChatSearch.highlight(m.body, query, Color(0xFFFFE066).copy(alpha = 0.85f)), if (mine) fg else if (color.luminance() < 0.5f) Color(0xFF8AB4F8) else Color(0xFF1A73E8)), color = fg, fontSize = 16.sp, lineHeight = 22.sp,
                modifier = Modifier.padding(horizontal = if (m.parts.isEmpty()) 0.dp else 6.dp))
            if (code != null) {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary)
                    .clickable { Clip.copyCode(ctx, code) }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("📋  העתק $code", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                }
            }
            Row(Modifier.align(Alignment.End).padding(top = 1.dp, start = 6.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (m.key in Store.starred) { Text("⭐", fontSize = 10.sp); Spacer(Modifier.width(3.dp)) }
                Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(m.date)), color = chat.meta, fontSize = 11.sp)
                if (mine) {
                    Spacer(Modifier.width(3.dp))
                    when {
                        m.failed -> Text("!", color = Color(0xFFD03B32), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        m.pending -> Text("🕓", fontSize = 10.sp)
                        // WhatsApp-style grey ticks: ✓ sent, ✓✓ reached the other phone (SMS has no "read")
                        m.delivered -> Text("✓✓", color = chat.meta, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = (-3).sp)
                        else -> Text("✓", color = chat.meta, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MmsPartView(p: MmsPart, fg: Color, onLong: () -> Unit) {
    val ctx = LocalContext.current
    if (p.isImage) {
        var bmp by remember(p.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
        LaunchedEffect(p.id) { bmp = withContext(Dispatchers.IO) { Mms.thumbnail(ctx, p) } }
        val b = bmp
        val ratio = if (b != null && b.height > 0) (b.width.toFloat() / b.height).coerceIn(0.5f, 2f) else 1.3f
        Box(Modifier.width(260.dp).aspectRatio(ratio).clip(RoundedCornerShape(8.dp)).background(Color(0x22000000))
            .combinedClickable(onClick = { Mms.open(ctx, p) }, onLongClick = onLong), contentAlignment = Alignment.Center) {
            if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), "תמונה", Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            else androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(3.dp))
    } else {
        val icon = when { p.isVideo -> "🎬"; p.isAudio -> "🎵"; p.type.contains("vcard") -> "👤"; else -> "📄" }
        Row(Modifier.widthIn(min = 200.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x14000000))
            .combinedClickable(onClick = { Mms.open(ctx, p) }, onLongClick = onLong).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(icon, fontSize = 26.sp); Spacer(Modifier.width(10.dp))
            Column {
                Text(p.name ?: when { p.isVideo -> "סרטון"; p.isAudio -> "הקלטה"; else -> "קובץ" }, color = fg, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("לחץ לפתיחה", color = fg.copy(alpha = 0.6f), fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(3.dp))
    }
}

/** Selected attachments, shown above the input (with X to remove). */
@Composable
fun AttachmentStrip(atts: List<Attachment>, onRemove: (Attachment) -> Unit) {
    val ctx = LocalContext.current
    val chat = LocalChat.current
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(atts.size) { i ->
            val a = atts[i]
            Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(chat.theirs)) {
                if (a.type.startsWith("image/")) {
                    var bmp by remember(a.uri) { mutableStateOf<android.graphics.Bitmap?>(null) }
                    LaunchedEffect(a.uri) {
                        bmp = withContext(Dispatchers.IO) {
                            try {
                                val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
                                ctx.contentResolver.openInputStream(a.uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                            } catch (_: Exception) { null }
                        }
                    }
                    bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
                } else Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Text(if (a.type.startsWith("video/")) "🎬" else "📄", fontSize = 24.sp)
                    Text(a.name, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, color = chat.onTheirs)
                }
                Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(Color(0xAA000000))
                    .clickable { onRemove(a) }, contentAlignment = Alignment.Center) {
                    Text("✕", color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }
}

/** WhatsApp-like attach menu: round coloured buttons. */
@Composable
fun AttachMenu(onGallery: () -> Unit, onCamera: () -> Unit, onFile: () -> Unit, onDismiss: () -> Unit) {
    val chat = LocalChat.current
    androidx.activity.compose.BackHandler { onDismiss() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).shadow(3.dp, RoundedCornerShape(20.dp))
        .clip(RoundedCornerShape(20.dp)).background(chat.theirs).padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf(
            Triple("גלריה", R.drawable.ic_image, Color(0xFFBF59CF)) to onGallery,
            Triple("מצלמה", R.drawable.ic_camera, Color(0xFFFF2E74)) to onCamera,
            Triple("מסמך", R.drawable.ic_doc, Color(0xFF7F66FF)) to onFile
        ).forEach { (t, action) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { action() }.padding(6.dp)) {
                Box(Modifier.size(54.dp).clip(CircleShape).background(t.third), contentAlignment = Alignment.Center) {
                    Icon(androidx.compose.ui.res.painterResource(t.second), t.first, tint = Color.White)
                }
                Spacer(Modifier.height(6.dp))
                Text(t.first, fontSize = 13.sp, color = chat.meta)
            }
        }
    }
}

/** Search bar shown at the top of a conversation. */
@Composable
fun ChatSearchBar(q: String, onQ: (String) -> Unit, count: Int?, index: Int, isDate: Boolean,
                  onOlder: () -> Unit, onNewer: () -> Unit, onPickDate: () -> Unit, onClose: () -> Unit) {
    val chat = LocalChat.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) { } }
    androidx.activity.compose.BackHandler { onClose() }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, null, tint = chat.meta, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f).padding(vertical = 11.dp)) {
                    if (q.isEmpty()) Text("מילה, או תאריך: 24/12, דצמבר 2019, אתמול", color = chat.meta, fontSize = 15.sp, maxLines = 1)
                    androidx.compose.foundation.text.BasicTextField(q, onQ, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary))
                }
            }
            IconButton(onClick = onPickDate) { Text("📅", fontSize = 20.sp) }
            IconButton(onClick = onClose) { Text("✕", fontSize = 18.sp, color = chat.meta) }
        }
        if (count != null) Row(Modifier.fillMaxWidth().padding(top = 4.dp, start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (count == 0) "לא נמצאו הודעות" else (if (isDate) "📅 " else "") + "${index + 1} מתוך $count" + (if (index == 0 && count > 1) " · החדשה ביותר" else ""),
                Modifier.weight(1f), fontSize = 13.sp, color = chat.meta)
            if (count > 0) {
                TextButton(onClick = onOlder, enabled = index < count - 1) { Text("▲ קודמת") }
                TextButton(onClick = onNewer, enabled = index > 0) { Text("▼ הבאה") }
            }
        }
    }
}

/** Message to scroll to when a conversation opens (from the starred list). */
object ScrollTo { val map = HashMap<Long, String>() }

/** Text waiting to be put into a conversation's input (e.g. shared from another app). */
object Drafts { val map = HashMap<Long, String>() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMessageScreen(threads: List<ThreadInfo>, to0: String, text0: String, isDefault: Boolean, onBack: () -> Unit, onOpenThread: (Long) -> Unit) {
    val ctx = LocalContext.current
    var to by rememberSaveable { mutableStateOf(to0) }
    var contacts by remember { mutableStateOf(listOf<Contact>()) }
    LaunchedEffect(to) { contacts = withContext(Dispatchers.IO) { SmsRepo.searchContacts(ctx, to) } }
    val matchesThreads = if (to.isBlank()) threads.filter { it.category == Category.PERSONAL }.take(20)
    else threads.filter { it.title.contains(to, true) || it.address.contains(to) }.take(10)
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) { } }

    // choosing a recipient opens the conversation; the message is written there
    fun open(id: Long) { if (text0.isNotEmpty()) Drafts.map[id] = text0; onOpenThread(id) }
    fun openNumber(number: String) {
        val existing = threads.firstOrNull { !it.isGroup && Mms.sameNumber(it.address, number) }
        val tid = existing?.id ?: SmsRepo.threadIdFor(ctx, number.trim())
        if (tid >= 0) open(tid)
    }
    val typedNumber = to.filter { it.isDigit() || it == '+' }.takeIf { it.count { c -> c.isDigit() } >= 3 && to.none { c -> c.isLetter() } }

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "חזרה") } },
            title = { Text("הודעה חדשה", fontWeight = FontWeight.Bold) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface))
    }) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("אל:", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                    if (to.isEmpty()) Text("שם או מספר טלפון", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp)
                    androidx.compose.foundation.text.BasicTextField(to, { to = it }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { typedNumber?.let { openNumber(it) } }),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Go))
                }
                if (to.isNotEmpty()) IconButton(onClick = { to = "" }, Modifier.size(32.dp)) { Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (!isDefault) Text("כדי לשלוח צריך להגדיר את האפליקציה כברירת מחדל", Modifier.padding(16.dp, 4.dp),
                fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
            LazyColumn(Modifier.weight(1f).imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (typedNumber != null) item {
                    Row(Modifier.fillMaxWidth().clickable { openNumber(typedNumber) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.Send, null, tint = MaterialTheme.colorScheme.onPrimary)
                        }
                        Spacer(Modifier.width(14.dp))
                        Text("שליחה אל $typedNumber", fontWeight = FontWeight.Medium, fontSize = 17.sp)
                    }
                }
                if (matchesThreads.isNotEmpty()) item { SectionTitle(if (to.isBlank()) "שיחות אחרונות" else "שיחות") }
                items(matchesThreads, key = { "t" + it.id }) { t ->
                    Row(Modifier.fillMaxWidth().clickable { open(t.id) }.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(t, 48); Spacer(Modifier.width(14.dp))
                        Column { Text(t.title, fontWeight = FontWeight.Medium, fontSize = 17.sp)
                            if (t.name != null && !t.isGroup) Text(t.address, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (contacts.isNotEmpty()) item { SectionTitle("אנשי קשר") }
                items(contacts, key = { "c" + it.number }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { openNumber(c.number) }.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(ThreadInfo(-1, c.number, c.name, "", 0, 0, 0, null, 0, false, Category.PERSONAL,
                            photo = SmsRepo.photoFor(ctx, c.number)), 48)
                        Spacer(Modifier.width(14.dp))
                        Column { Text(c.name, fontWeight = FontWeight.Medium, fontSize = 17.sp); Text(c.number, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
fun SectionTitle(t: String) {
    Text(t, Modifier.padding(16.dp, 10.dp, 16.dp, 4.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
}
