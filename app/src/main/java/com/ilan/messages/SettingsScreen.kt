package com.ilan.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val accentChoices = listOf(0xFF1DAA61L, 0xFF3D63FFL, 0xFF00A884L, 0xFF8E5CF7L, 0xFFE8614DL, 0xFFD6487EL, 0xFFF2A31BL, 0xFF1E9BD7L)
val bgChoices = listOf(0L, 0xFFFFFFFFL, 0xFFDCF8C6L, 0xFFE8F1FBL, 0xFFEAF5EBL, 0xFFF6ECF6L, 0xFF1B1F27L, 0xFF0B141AL)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(isDefault: Boolean, onRequestDefault: () -> Unit, onBack: () -> Unit) {
    val s = Store.settings
    fun up(n: Settings) = Store.updateSettings(n)
    var editFolder by remember { mutableStateOf<Folder?>(null) }
    var addFolder by remember { mutableStateOf(false) }
    var delFolder by remember { mutableStateOf<Folder?>(null) }

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "חזרה") } },
            title = { Text("הגדרות ועיצוב", fontWeight = FontWeight.Bold) })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            if (!isDefault) Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(14.dp)) {
                    Text("האפליקציה אינה אפליקציית ההודעות הראשית", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp)); Button(onClick = onRequestDefault) { Text("הגדר כברירת מחדל") }
                }
            }

            Group("🎨 מראה") {
                Label("ערכת נושא")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("לפי המערכת", "בהיר", "כהה").forEachIndexed { i, l -> Choice(l, s.themeMode == i) { up(s.copy(themeMode = i)) } }
                }
                Label("צבע ראשי")
                ColorRow(accentChoices, s.accent) { up(s.copy(accent = it)) }
                Label("צבע הבועות שלי")
                ColorRow(listOf(0L, 0xFFD9FDD3L, 0xFFE3ECFFL, 0xFFFFF3C4L, 0xFFF3E5FFL) + accentChoices.take(3), s.myBubble, zeroLabel = "גוון בהיר של הצבע הראשי (כמו וואטסאפ)") { up(s.copy(myBubble = it)) }
                Label("רקע השיחה")
                ColorRow(bgChoices, s.chatBg, zeroLabel = "רקע וואטסאפ") { up(s.copy(chatBg = it)) }
                Toggle("רקע מעוטר (דוגמה עדינה כמו בוואטסאפ)", s.pattern) { up(s.copy(pattern = it)) }
                Label("גודל טקסט: " + (s.fontScale * 100).toInt() + "%")
                Slider(s.fontScale, { up(s.copy(fontScale = (Math.round(it * 20) / 20f))) }, valueRange = 0.85f..1.45f)
                Label("עיגול פינות הבועות: " + s.bubbleRadius)
                Slider(s.bubbleRadius.toFloat(), { up(s.copy(bubbleRadius = it.toInt())) }, valueRange = 2f..24f)
                PreviewBubbles(s)
            }

            Group("📂 תיקייה בפתיחת האפליקציה") {
                Text("איזו רשימה תוצג כשפותחים את האפליקציה", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val opts = listOf("all" to "הכל", "unread" to "לא נקראו") +
                    Category.entries.map { "cat:" + it.name to (it.emoji + " " + it.label) } + listOf("starred" to "⭐ מסומנות בכוכב") +
                    Store.folders.map { "f:" + it.id to (it.emoji + " " + it.name) }
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    opts.forEach { (k, l) -> Choice(l, s.defaultTab == k) { up(s.copy(defaultTab = k)) } }
                }
            }

            Group("📋 רשימת השיחות") {
                Toggle("תצוגה צפופה (יותר שיחות במסך)", s.compactList) { up(s.copy(compactList = it)) }
                Toggle("הצג תמונות/אותיות של אנשי קשר", s.showAvatars) { up(s.copy(showAvatars = it)) }
                Toggle("הצג תווית סוג (קוד / פרסום / ספאם)", s.showCategoryChips) { up(s.copy(showCategoryChips = it)) }
                Toggle("הצג פס מעבר בין שיחות בהחלקה", s.swipeHint) { up(s.copy(swipeHint = it)) }
            }

            Group("💬 חלון קופץ להודעה חדשה") {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Store.version // re-check the permission when coming back from system settings
                val can = Popup.canDraw(ctx)
                if (!can) {
                    Text("כדי שהחלון יופיע מעל כל מסך, צריך לאשר לאפליקציה \"הצגה מעל אפליקציות אחרות\".", fontSize = 14.sp)
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = { try { ctx.startActivity(Popup.permissionIntent(ctx)) } catch (_: Exception) { } }) { Text("אשר הרשאה") }
                    Spacer(Modifier.height(6.dp))
                }
                Toggle("הצג חלון קופץ בסגנון וואטסאפ", s.popupEnabled) { up(s.copy(popupEnabled = it)) }
                if (s.popupEnabled) {
                    Label("להציג חלון עבור")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice("כל ההודעות החשובות", s.popupFor == 0) { up(s.copy(popupFor = 0)) }
                        Choice("רק אנשי קשר וקודים", s.popupFor == 1) { up(s.copy(popupFor = 1)) }
                    }
                    Label("החלון נסגר לבד אחרי: " + s.popupSeconds + " שניות")
                    Slider(s.popupSeconds.toFloat(), { up(s.copy(popupSeconds = (Math.round(it / 5f) * 5).coerceIn(5, 60))) }, valueRange = 5f..60f)
                    Label("תשובות מהירות (שורה לכל תשובה)")
                    var qr by remember { mutableStateOf(s.quickReplies.replace("|", "\n")) }
                    androidx.compose.material3.OutlinedTextField(qr, { qr = it
                        up(Store.settings.copy(quickReplies = it.split("\n").map { l -> l.trim() }.filter { l -> l.isNotEmpty() }.joinToString("|")))
                    }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 6)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(enabled = can, onClick = {
                        Popup.show(ctx, PopupData(-1, "0501234567", "דוגמה", "כך ייראה החלון כשתגיע הודעה חדשה 🙂", null, false))
                    }) { Text("הצג חלון לדוגמה") }
                    Text("כשהמסך נעול מופיעה התראה רגילה (חלון מעל אפליקציות לא יכול להופיע במסך הנעילה). כשהחלון שלנו מופיע, לא יופיע באנר נוסף של המערכת.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // other messaging apps that might still pop up their own banners
                val others = listOf("com.samsung.android.messaging" to "הודעות של סמסונג", "com.google.android.apps.messaging" to "Google Messages",
                    "com.truecaller" to "Truecaller").filter { (pkg, _) ->
                    try { ctx.packageManager.getApplicationInfo(pkg, 0); true } catch (_: Exception) { false }
                }
                if (others.isNotEmpty()) {
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    Text("כדי שרק החלון של האפליקציה הזו ייפתח, כבה את ההתראות של אפליקציות ההודעות האחרות:", fontSize = 14.sp)
                    others.forEach { (pkg, name) ->
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f), fontSize = 15.sp)
                            OutlinedButton(onClick = {
                                try {
                                    ctx.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (_: Exception) { }
                            }) { Text("כבה התראות") }
                        }
                    }
                }
            }

            Group("🔴 סימון על סמל האפליקציה") {
                Text("הודעות חדשות מאילו סוגים יוצגו כמספר/נקודה על סמל האפליקציה במסך הבית", fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                val chosen = s.badgeCats.split(",").filter { it.isNotEmpty() }.toSet()
                Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Category.entries.forEach { c ->
                        val on = c.name in chosen
                        Choice((if (on) "✓ " else "") + c.emoji + " " + c.label, on) {
                            up(s.copy(badgeCats = (if (on) chosen - c.name else chosen + c.name).joinToString(",")))
                        }
                    }
                }
                Text("אפשר לבחור כמה סוגים. השינוי חל על הודעות שיגיעו מעכשיו. אם מופיעה נקודה ולא מספר: הגדרות הטלפון ← התראות ← סמלי אפליקציה ← הצג מספר.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }

            Group("🔑 קודים והתראות") {
                Toggle("העתק אוטומטית כל קוד שמגיע", s.autoCopyCodes) { up(s.copy(autoCopyCodes = it)) }
                Toggle("התראה עם צליל על הודעות פרסום", s.notifyPromo) { up(s.copy(notifyPromo = it)) }
                Toggle("התראה על הודעות ספאם", s.notifySpam) { up(s.copy(notifySpam = it)) }
            }

            Group("💳 חיבור לתקציב (ישראכרט ומקס)") {
                val cctx = androidx.compose.ui.platform.LocalContext.current
                var keyTxt by remember { mutableStateOf(CardSync.key(cctx)) }
                var info by remember { mutableStateOf(CardSync.status(cctx)) }
                var busy by remember { mutableStateOf(false) }
                Text("הודעות ישראכרט ומקס על עסקאות (ובהוראות קבע) יישלחו לאפליקציית התקציב ויחכו שם לאישור שלך לפני שייכנסו כהוצאה.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.OutlinedTextField(value = keyTxt, onValueChange = { keyTxt = it; CardSync.setKey(cctx, it) },
                    label = { Text("מפתח חיבור (מהגדרות התקציב)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(if (CardSync.enabled(cctx)) "✓ מחובר — הודעות ישראכרט ומקס חדשות יישלחו אוטומטית"
                    else "בתקציב: הגדרות ← כרטיס \"כרטיסי אשראי\" ← יצירת מפתח, ואז הדבק כאן", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                if (info.isNotBlank()) Text(info, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(8.dp))
                OutlinedButton(enabled = !busy && CardSync.enabled(cctx), onClick = {
                    busy = true; info = "שולח…"
                    Thread {
                        val n = try { CardSync.backfill(cctx, 45) } catch (_: Exception) { -1 }
                        info = CardSync.status(cctx) + (if (n >= 0) " · נמצאו $n הודעות אשראי" else "")
                        busy = false
                    }.start()
                }) { Text("שלח את הודעות האשראי מ־45 הימים האחרונים") }
            }

            Group("📁 תיקיות") {
                Store.folders.forEachIndexed { i, f ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.emoji + "  " + f.name, Modifier.weight(1f), fontSize = 16.sp)
                        IconButton(onClick = { Store.moveFolder(f.id, -1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, "למעלה") }
                        IconButton(onClick = { Store.moveFolder(f.id, 1) }, enabled = i < Store.folders.size - 1) { Icon(Icons.Filled.KeyboardArrowDown, "למטה") }
                        IconButton(onClick = { editFolder = f }) { Icon(Icons.Filled.Edit, "עריכה") }
                        IconButton(onClick = { delFolder = f }) { Icon(Icons.Filled.Delete, "מחיקה") }
                    }
                }
                OutlinedButton(onClick = { addFolder = true }) { Text("+ תיקייה חדשה") }
                Text("כדי להוסיף שיחה לתיקייה: לחיצה ארוכה על השיחה ברשימה.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Group("💾 גיבוי הגדרות") {
                val bctx = androidx.compose.ui.platform.LocalContext.current
                val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
                    if (uri != null) android.widget.Toast.makeText(bctx,
                        if (Backup.export(bctx, uri)) "הגיבוי נשמר" else "השמירה נכשלה", android.widget.Toast.LENGTH_SHORT).show()
                }
                val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
                    if (uri != null) android.widget.Toast.makeText(bctx,
                        Backup.import(bctx, uri) ?: "ההגדרות שוחזרו", android.widget.Toast.LENGTH_LONG).show()
                }
                Text("שומר לקובץ את העיצוב, התיקיות והשיחות שבהן, סוגי השולחים, כוכבים, הצמדות, החלון הקופץ והתשובות המהירות. " +
                    "ההודעות עצמן שמורות בטלפון ולא צריכות גיבוי. המפתח לתקציב לא נשמר בקובץ – אחרי שחזור מעתיקים אותו שוב מהגדרות התקציב.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                        try { exportLauncher.launch("ההודעות-שלי-הגדרות-$d.json") } catch (_: Exception) { }
                    }) { Text("שמור גיבוי") }
                    OutlinedButton(onClick = { try { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) } catch (_: Exception) { } }) {
                        Text("שחזר מגיבוי")
                    }
                }
            }

            Group("🛡️ זיהוי סוגי הודעות") {
                Text("הזיהוי אוטומטי: אנשי קשר ושיחות שעניתי בהן = נחוצות; הודעה עם קוד = קודים; שולח עסקי עם 'להסרה' / קישור = פרסום; מספר לא מוכר עם קישור חשוד = ספאם.",
                    fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Text("טעות בזיהוי? לחיצה ארוכה על השיחה ← בחר את הסוג הנכון. ההגדרה נשמרת לשולח.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (Store.overrides.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("שולחים שסיווגת ידנית: " + Store.overrides.size, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
    if (addFolder) FolderDialog(null) { addFolder = false }
    editFolder?.let { f -> FolderDialog(f) { editFolder = null } }
    delFolder?.let { f ->
        AlertDialog(onDismissRequest = { delFolder = null }, title = { Text("למחוק את התיקייה ${f.name}?") },
            text = { Text("השיחות עצמן לא יימחקו, רק השיוך לתיקייה.") },
            confirmButton = { TextButton(onClick = { Store.deleteFolder(f.id); delFolder = null }) { Text("מחק") } },
            dismissButton = { TextButton(onClick = { delFolder = null }) { Text("ביטול") } })
    }
}

@Composable
fun Group(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

@Composable
fun Label(t: String) { Text(t, Modifier.padding(top = 10.dp, bottom = 4.dp), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }

@Composable
fun Choice(label: String, sel: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(16.dp))
        .background(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(label, color = if (sel) Color.White else MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
    }
}

@Composable
fun ColorRow(colors: List<Long>, sel: Long, zeroLabel: String? = null, onPick: (Long) -> Unit) {
    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        colors.forEach { c ->
            val isSel = c == sel
            Box(Modifier.size(32.dp).clip(CircleShape)
                .background(if (c == 0L) MaterialTheme.colorScheme.surface else Color(c))
                .border(if (isSel) 3.dp else 1.dp, if (isSel) MaterialTheme.colorScheme.onSurface else Color.Gray.copy(alpha = 0.4f), CircleShape)
                .clickable { onPick(c) }, contentAlignment = Alignment.Center) {
                if (c == 0L) Text("A", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    if (zeroLabel != null && sel == 0L) Text("A = $zeroLabel", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Switch(value, onChange)
    }
}

@Composable
fun PreviewBubbles(s: Settings) {
    Label("תצוגה מקדימה")
    val chat = LocalChat.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(chat.wallpaper)
        .then(if (s.pattern) Modifier.doodles(chat.doodle) else Modifier).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Bubble(Msg(-1, "היי, מתי נפגשים מחר?", System.currentTimeMillis() - 60_000, android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX), s) {}
        Bubble(Msg(-2, "בעשר בבוקר מתאים לי 👍", System.currentTimeMillis(), android.provider.Telephony.Sms.MESSAGE_TYPE_SENT), s) {}
    }
    Spacer(Modifier.width(1.dp).widthIn(max = 1.dp))
}
