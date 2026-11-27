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
        Notif.ensure(this)
        askPermissions()
        handleIntent(intent)
        setContent { AppRoot(this, screen, pendingThread) }
    }

    override fun onStart() {
        super.onStart()
        try { contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer) } catch (_: Exception) { }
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

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val s = Store.settings
    val dark = when (s.themeMode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val accent = Color(s.accent)
    val scheme = if (dark) darkColorScheme(
        primary = accent, onPrimary = Color.White, secondary = accent,
        primaryContainer = accent.copy(alpha = 0.30f), onPrimaryContainer = Color.White,
        background = Color(0xFF111318), surface = Color(0xFF111318),
        surfaceVariant = Color(0xFF262A33), onSurfaceVariant = Color(0xFFC4C7D0)
    ) else lightColorScheme(
        primary = accent, onPrimary = Color.White, secondary = accent,
        primaryContainer = accent.copy(alpha = 0.14f), onPrimaryContainer = Color(0xFF101830),
        background = Color(0xFFF7F8FB), surface = Color(0xFFF7F8FB),
        surfaceVariant = Color(0xFFECEEF3), onSurfaceVariant = Color(0xFF50545E)
    )
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * s.fontScale)) {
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
    AppTheme {
        val sc = screenState.value
        if (sc != Screen.List) BackHandler { screenState.value = Screen.List }
        when (sc) {
            is Screen.List -> ListScreen(threads, loaded, isDefault,
                onRequestDefault = { act.requestDefault() },
                onOpen = { ids, i -> screenState.value = Screen.Chat(ids, i) },
                onNew = { screenState.value = Screen.New() },
                onSettings = { screenState.value = Screen.Settings })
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
