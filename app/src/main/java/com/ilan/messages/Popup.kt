package com.ilan.messages

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.delay

/** What the popup shows. */
data class PopupData(
    val threadId: Long, val address: String, val title: String, val body: String,
    val code: String?, val copied: Boolean, val stamp: Long = System.currentTimeMillis(),
    val count: Int = 1, val recent: List<Msg> = emptyList()
)

/** Lifecycle owner for a Compose view that lives in a system window (not in an Activity). */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry
    fun start() {
        controller.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }
    fun stop() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
}

/** WhatsApp-style popup window drawn over other apps. */
object Popup {
    /** true while one of our screens is open; then no popup is needed */
    @Volatile var appVisible = false

    private val main = Handler(Looper.getMainLooper())
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private val data = mutableStateOf<PopupData?>(null)

    fun canDraw(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun permissionIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Should this message get our popup (instead of the system heads-up banner)? */
    fun shouldShow(ctx: Context, threadId: Long, cat: Category, code: String?): Boolean {
        val s = Store.settings
        if (!s.popupEnabled || !canDraw(ctx) || appVisible || Store.isMuted(threadId)) return false
        if (cat == Category.SPAM || (cat == Category.PROMO && code == null)) return false
        if (s.popupFor == 1 && code == null && cat != Category.PERSONAL) return false
        // a window over other apps cannot appear on the lock screen; there the normal notification is used
        val pm = ctx.getSystemService(PowerManager::class.java)
        val km = ctx.getSystemService(KeyguardManager::class.java)
        return pm?.isInteractive == true && km?.isKeyguardLocked != true
    }

    fun show(ctx: Context, d: PopupData) {
        val app = ctx.applicationContext
        main.post {
            val cur = data.value
            val count = if (cur != null && cur.threadId == d.threadId && cur.code == null && d.code == null) cur.count + 1 else 1
            data.value = d.copy(count = count, recent = if (cur?.threadId == d.threadId) cur.recent else emptyList())
            if (view == null) attach(app)
        }
        // recent messages of the conversation, loaded in the background
        // (read twice: the first read can come before the phone has saved the new message)
        Thread {
            for (wait in longArrayOf(0, 1500)) {
                if (wait > 0) Thread.sleep(wait)
                val recent = try { SmsRepo.loadMessages(app, d.threadId, 4) } catch (_: Exception) { emptyList() }
                main.post { data.value?.let { if (it.threadId == d.threadId && it.stamp == d.stamp) data.value = it.copy(recent = recent) } }
            }
        }.start()
    }

    fun dismiss() {
        main.post {
            val v = view ?: return@post
            try { (v.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Exception) { }
            owner?.stop()
            view = null; owner = null; params = null; data.value = null
        }
    }

    /** The window cannot take keyboard input until the user taps the reply field. */
    fun setFocusable(focus: Boolean) {
        val v = view ?: return; val p = params ?: return
        p.flags = if (focus) p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        else p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try { (v.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).updateViewLayout(v, p) } catch (_: Exception) { }
    }

    private fun attach(ctx: Context) {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val o = OverlayOwner().also { it.start() }
        val v = ComposeView(ctx).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { AppTheme { data.value?.let { PopupCard(it) } } }
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP
            y = (28 * ctx.resources.displayMetrics.density).toInt()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }
        try { wm.addView(v, p); view = v; owner = o; params = p } catch (_: Exception) { o.stop() }
    }

    fun openChat(ctx: Context, threadId: Long) {
        try {
            ctx.startActivity(Intent(ctx, MainActivity::class.java).putExtra("thread", threadId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } catch (_: Exception) { }
        dismiss()
    }

    fun quickReplies(): List<String> = Store.settings.quickReplies.split("|").map { it.trim() }.filter { it.isNotEmpty() }
}

@Composable
private fun PopupCard(d: PopupData) {
    val ctx = LocalContext.current
    val chat = LocalChat.current
    val green = MaterialTheme.colorScheme.primary
    var typing by remember(d.threadId) { mutableStateOf(false) }
    var reply by remember(d.threadId) { mutableStateOf("") }
    var sent by remember(d.threadId) { mutableStateOf(false) }
    var copiedAgain by remember(d.stamp) { mutableStateOf(false) }
    val progress = remember(d.stamp) { Animatable(1f) }
    val focus = remember { FocusRequester() }
    var drag by remember { mutableStateOf(0f) }

    // auto close; stops while the user is typing
    LaunchedEffect(d.stamp, typing) {
        if (typing) return@LaunchedEffect
        progress.snapTo(1f)
        progress.animateTo(0f, tween(Store.settings.popupSeconds * 1000, easing = LinearEasing))
        Popup.dismiss()
    }
    LaunchedEffect(typing) {
        if (typing) { Popup.setFocusable(true); delay(150); try { focus.requestFocus() } catch (_: Exception) { } }
    }
    LaunchedEffect(sent) { if (sent) { delay(900); Popup.dismiss() } }

    fun send(text: String) {
        if (text.isBlank()) return
        val group = SmsRepo.cached?.firstOrNull { it.id == d.threadId }?.recipients?.takeIf { it.size > 1 }
        if (group != null) Thread { Mms.send(ctx, group, text, emptyList()) }.start() else SmsRepo.send(ctx, d.address, text)
        SmsRepo.markRead(ctx, d.threadId)
        sent = true
    }

    Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).pointerInput(Unit) {
        detectVerticalDragGestures(onDragEnd = { if (drag < -60f) Popup.dismiss(); drag = 0f }) { _, dy -> drag += dy }
    }) {
        Column(Modifier.fillMaxWidth().shadow(14.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surface)) {
            // header
            Row(Modifier.fillMaxWidth().background(green).clickable { Popup.openChat(ctx, d.threadId) }
                .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val t = SmsRepo.cached?.firstOrNull { it.id == d.threadId }
                    ?: ThreadInfo(d.threadId, d.address, SmsRepo.contactName(ctx, d.address), "", 0, 0, 0, null, 0, false,
                        if (d.code != null) Category.CODE else Category.PERSONAL, photo = SmsRepo.photoFor(ctx, d.address))
                Box(Modifier.border(2.dp, Color.White.copy(alpha = 0.5f), CircleShape)) { Avatar(t, 42) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(when { d.code != null -> "קוד אימות · עכשיו"; d.count > 1 -> "${d.count} הודעות חדשות · עכשיו"; else -> "הודעה חדשה · עכשיו" },
                        color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                }
                Box(Modifier.size(36.dp).clip(CircleShape).clickable { Popup.dismiss() }, contentAlignment = Alignment.Center) {
                    Text("✕", color = Color.White, fontSize = 18.sp)
                }
            }

            if (d.code != null) {
                // ---- verification code ----
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🔑", fontSize = 28.sp)
                    Text(d.code, fontSize = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(if (d.copied || copiedAgain) "✓ הועתק ללוח – אפשר להדביק" else "לחץ להעתקה", color = green, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text(d.body, fontSize = 13.sp, color = chat.meta, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.clip(RoundedCornerShape(22.dp)).background(green)
                        .clickable { Clip.copyCode(ctx, d.code, null); copiedAgain = true }.padding(horizontal = 26.dp, vertical = 10.dp)) {
                        Text("📋 העתק שוב", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                // ---- conversation preview ----
                // the message that just arrived is always shown, last — even if the phone hadn't saved it yet when the
                // conversation was read — and the preview opens scrolled to the bottom, so long older messages can't hide it
                val inbox = android.provider.Telephony.Sms.MESSAGE_TYPE_INBOX
                val msgs = remember(d.recent, d.body, d.stamp) {
                    val r = d.recent
                    val has = r.any { it.incoming && it.body.trim() == d.body.trim() && kotlin.math.abs(it.date - d.stamp) < 10 * 60_000 }
                    (if (has) r else r + Msg(-1, d.body, d.stamp, inbox)).sortedBy { it.date }.takeLast(3)
                }
                val sc = remember(msgs) { androidx.compose.foundation.ScrollState(Int.MAX_VALUE) }
                Column(Modifier.fillMaxWidth().background(chat.wallpaper).doodles(chat.doodle)
                    .heightIn(max = 230.dp).verticalScroll(sc).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    msgs.forEachIndexed { i, m ->
                        val prev = msgs.getOrNull(i - 1)
                        Bubble(m, Store.settings, tail = prev == null || prev.incoming != m.incoming) {}
                    }
                }
                if (sent) {
                    Text("✓ התשובה נשלחה", Modifier.fillMaxWidth().padding(14.dp), color = green, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                } else {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Popup.quickReplies().forEach { q ->
                            Box(Modifier.clip(RoundedCornerShape(16.dp)).border(1.dp, green, RoundedCornerShape(16.dp))
                                .clickable { send(q) }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Text(q, fontSize = 14.sp, color = chat.onChipSelected)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable(enabled = !typing) { typing = true }.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            if (reply.isEmpty()) Text("הקלד תשובה…", color = chat.meta, fontSize = 15.sp)
                            if (typing) BasicTextField(reply, { reply = it }, Modifier.fillMaxWidth().focusRequester(focus), maxLines = 4,
                                textStyle = TextStyle(fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(green))
                        }
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(44.dp).clip(CircleShape).background(green.copy(alpha = if (reply.isNotBlank()) 1f else 0.5f))
                            .clickable(enabled = reply.isNotBlank()) { send(reply) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.Send, "שלח", tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }

            // footer buttons
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                FooterBtn("פתח שיחה", green, Modifier.weight(1f)) { Popup.openChat(ctx, d.threadId) }
                FooterBtn("סמן כנקרא", green, Modifier.weight(1f)) {
                    Thread { SmsRepo.markRead(ctx, d.threadId) }.start(); Popup.dismiss()
                }
                if (d.code == null) FooterBtn("השתק שעה", chat.meta, Modifier.weight(1f)) {
                    Store.mute(d.threadId, 60 * 60_000L); Popup.dismiss()
                }
            }
            // time left
            Box(Modifier.fillMaxWidth(if (typing) 1f else progress.value).height(3.dp).background(green))
        }
    }
}

@Composable
private fun FooterBtn(label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.clickable { onClick() }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}
