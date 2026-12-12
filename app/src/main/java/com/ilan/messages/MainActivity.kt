package com.ilan.messages

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.database.ContentObserver
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class Screen {
    data object List : Screen()
    data class Chat(val ids: kotlin.collections.List<Long>, val start: Int) : Screen()
    data class New(val to: String = "", val text: String = "") : Screen()
    data object Settings : Screen()
}

class MainActivity : ComponentActivity() {
    private val screen = mutableStateOf<Screen>(Screen.List)
    private val pendingThread = mutableStateOf<Long?>(null)
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { Store.bump() }
    }

    private val permLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { SmsRepo.clearNameCache(); Store.bump() }

    private val roleLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { askPermissions(); Store.bump() }

    fun requestDefault() {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_SMS) && !rm.isRoleHeld(RoleManager.ROLE_SMS)) {
                roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_SMS)); return
            }
            // already held (or the dialog is unavailable): open the system default-apps screen
            try { startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (_: Exception) { }
            Store.bump()
        } else {
            @Suppress("DEPRECATION")
            roleLauncher.launch(Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName))
        }
    }

    private fun askPermissions() {
        val p = mutableListOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= 33) p += Manifest.permission.POST_NOTIFICATIONS
        val missing = p.filter { !SmsRepo.has(this, it) }
        if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this)
        Thread { ContactsBridge.ensure(applicationContext, force = true) }.start()
        Notif.ensure(this)
        askPermissions()
        handleIntent(intent)
        setContent { AppRoot(this, screen, pendingThread) }
    }

    override fun onResume() {
        super.onResume(); Popup.appVisible = true; Popup.dismiss()
        if (CardSync.enabled(this) && CardSync.queued(this) > 0) { val app = applicationContext; Thread { try { CardSync.flush(app) } catch (_: Exception) { } }.start() }
        Thread { ContactsBridge.ensure(applicationContext) }.start()
    }
    override fun onPause() { super.onPause(); Popup.appVisible = false }

    override fun onStart() {
        super.onStart()
        try { contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer) } catch (_: Exception) { }
        try { contentResolver.registerContentObserver(Telephony.Mms.CONTENT_URI, true, observer) } catch (_: Exception) { }
        Store.bump()
    }

    override fun onStop() {
        super.onStop()
        try { contentResolver.unregisterContentObserver(observer) } catch (_: Exception) { }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        val t = i.getLongExtra("thread", -1)
        if (t >= 0) { pendingThread.value = t; return }
        when (i.action) {
            Intent.ACTION_SENDTO, Intent.ACTION_VIEW -> {
                val d = i.data ?: return
                if (d.scheme in listOf("sms", "smsto", "mms", "mmsto")) {
                    val to = d.schemeSpecificPart?.substringBefore('?')?.replace(",", ";") ?: ""
                    val body = i.getStringExtra("sms_body") ?: i.getStringExtra(Intent.EXTRA_TEXT) ?: ""
                    screen.value = Screen.New(Uri_decode(to), body)
                }
            }
            Intent.ACTION_SEND -> {
                screen.value = Screen.New("", i.getStringExtra(Intent.EXTRA_TEXT) ?: "")
            }
        }
    }

    @Suppress("FunctionName")
    private fun Uri_decode(s: String) = try { java.net.URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }
}

/** WhatsApp-like palette */
data class ChatColors(
    val wallpaper: Color, val doodle: Color, val mine: Color, val onMine: Color,
    val theirs: Color, val onTheirs: Color, val meta: Color, val chip: Color, val chipSelected: Color, val onChipSelected: Color,
    val divider: Color
)

val LocalChat = androidx.compose.runtime.staticCompositionLocalOf {
    ChatColors(Color(0xFFEFEAE2), Color(0x14000000), Color(0xFFD9FDD3), Color(0xFF111B21), Color.White, Color(0xFF111B21),
        Color(0xFF667781), Color.White, Color(0xFFD8FDD2), Color(0xFF15603E), Color(0xFFE9EDEF))
}

fun lerpColor(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)

fun isDarkColor(c: Color) = (0.299 * c.red + 0.587 * c.green + 0.114 * c.blue) < 0.55

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val s = Store.settings
    val dark = when (s.themeMode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val accent = Color(s.accent)
    val scheme = if (dark) darkColorScheme(
        primary = lerpColor(accent, Color.White, 0.15f), onPrimary = Color(0xFF0B141A), secondary = accent,
        primaryContainer = lerpColor(accent, Color.Black, 0.65f), onPrimaryContainer = Color(0xFFD8FDD2),
        background = Color(0xFF0B141A), surface = Color(0xFF0B141A), onSurface = Color(0xFFE9EDEF),
        surfaceVariant = Color(0xFF202C33), onSurfaceVariant = Color(0xFF8696A0)
    ) else lightColorScheme(
        primary = accent, onPrimary = Color.White, secondary = accent,
        primaryContainer = lerpColor(accent, Color.White, 0.82f), onPrimaryContainer = lerpColor(accent, Color.Black, 0.55f),
        background = Color.White, surface = Color.White, onSurface = Color(0xFF111B21),
        surfaceVariant = Color(0xFFF0F2F5), onSurfaceVariant = Color(0xFF667781)
    )
    val mine = if (s.myBubble != 0L) Color(s.myBubble)
        else if (dark) lerpColor(accent, Color.Black, 0.62f) else lerpColor(accent, Color.White, 0.82f)
    val chat = if (dark) ChatColors(
        wallpaper = if (s.chatBg != 0L) Color(s.chatBg) else Color(0xFF0B141A), doodle = Color(0x10FFFFFF),
        mine = mine, onMine = if (isDarkColor(mine)) Color(0xFFE9EDEF) else Color(0xFF111B21),
        theirs = Color(0xFF202C33), onTheirs = Color(0xFFE9EDEF), meta = Color(0xFF8696A0),
        chip = Color(0xFF0B141A), chipSelected = lerpColor(accent, Color.Black, 0.65f), onChipSelected = Color(0xFFD8FDD2),
        divider = Color(0xFF222D34)
    ) else ChatColors(
        wallpaper = if (s.chatBg != 0L) Color(s.chatBg) else Color(0xFFEFEAE2), doodle = Color(0x12000000),
        mine = mine, onMine = if (isDarkColor(mine)) Color.White else Color(0xFF111B21),
        theirs = Color.White, onTheirs = Color(0xFF111B21), meta = Color(0xFF667781),
        chip = Color.White, chipSelected = lerpColor(accent, Color.White, 0.82f), onChipSelected = lerpColor(accent, Color.Black, 0.55f),
        divider = Color(0xFFE9EDEF)
    )
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * s.fontScale), LocalChat provides chat) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
fun AppRoot(act: MainActivity, screenState: androidx.compose.runtime.MutableState<Screen>, pending: androidx.compose.runtime.MutableState<Long?>) {
    val ctx = LocalContext.current
    // show the last known list immediately, then refresh in the background
    var threads by remember { mutableStateOf(SmsRepo.cachedThreads(ctx)) }
    var loaded by remember { mutableStateOf(threads.isNotEmpty()) }
    var isDefault by remember { mutableStateOf(SmsRepo.isDefault(ctx)) }
    val ver = Store.version
    val ov = Store.overrides
    LaunchedEffect(ver, ov) {
        isDefault = SmsRepo.isDefault(ctx)
        // 1) new messages since the saved list, in a fraction of a second
        withContext(Dispatchers.IO) { SmsRepo.quickRefresh(ctx) }?.let { threads = it; loaded = true }
        // 2) full, exact reload (read state, deletions, groups) in the background
        threads = withContext(Dispatchers.IO) { SmsRepo.loadThreads(ctx) }
        isDefault = SmsRepo.isDefault(ctx)
        loaded = true
    }
    // opened from a notification
    val p = pending.value
    LaunchedEffect(p, loaded) {
        if (p != null && loaded) {
            screenState.value = chatFor(threads, p)
            pending.value = null
        }
    }
    val listUi = remember { ListUi() }
    AppTheme {
        val sc = screenState.value
        if (sc != Screen.List) BackHandler { screenState.value = Screen.List }
        when (sc) {
            is Screen.List -> ListScreen(threads, loaded, isDefault,
                onRequestDefault = { act.requestDefault() },
                onOpen = { ids, i -> screenState.value = Screen.Chat(ids, i) },
                onNew = { screenState.value = Screen.New() },
                onSettings = { screenState.value = Screen.Settings }, ui = listUi)
            is Screen.Chat -> ChatPager(threads, sc.ids, sc.start, isDefault, onBack = { screenState.value = Screen.List })
            is Screen.New -> NewMessageScreen(threads, sc.to, sc.text, isDefault,
                onBack = { screenState.value = Screen.List },
                onOpenThread = { id -> screenState.value = chatFor(threads, id) })
            is Screen.Settings -> SettingsScreen(isDefault, onRequestDefault = { act.requestDefault() }, onBack = { screenState.value = Screen.List })
        }
    }
}

/** Opens a conversation inside the list of conversations, so swiping moves to the neighbours. */
fun chatFor(threads: List<ThreadInfo>, id: Long): Screen.Chat {
    val all = threads.filter { it.category != Category.SPAM || it.id == id }.map { it.id }
    val ids = if (id in all) all else listOf(id) + all
    return Screen.Chat(ids, ids.indexOf(id))
}
