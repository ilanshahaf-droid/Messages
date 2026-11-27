package com.ilan.messages

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

object Emojis {
    val categories: List<Pair<String, List<String>>> = listOf(
        "😀" to "😀 😃 😄 😁 😆 😅 😂 🤣 🥲 ☺️ 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😙 😚 😋 😛 😝 😜 🤪 🤨 🧐 🤓 😎 🥸 🤩 🥳 😏 😒 😞 😔 😟 😕 🙁 ☹️ 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 🤯 😳 🥵 🥶 😱 😨 😰 😥 😓 🤗 🤔 🫣 🤭 🫢 🤫 🤥 😶 😐 😑 😬 🙄 😯 😦 😧 😮 😲 🥱 😴 🤤 😪 😵 🤐 🥴 🤢 🤮 🤧 😷 🤒 🤕 🤑 🤠 😈 👿 🤡 💩 👻 💀 👽 🤖 🎃 😺 😸 😹 😻 😼 😽 🙀 😿 😾".split(" "),
        "👍" to "👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 🫶 👐 🤲 🤝 🙏 ✍️ 💅 💪 🦾 👀 👁️ 👄 🫦 🧠 👶 🧒 👦 👧 🧑 👱 👨 🧔 👩 🧓 👴 👵 🙍 🙎 🙅 🙆 💁 🙋 🧏 🙇 🤦 🤷 👮 👷 💂 🕵️ 👩‍⚕️ 👨‍⚕️ 👩‍🎓 👨‍🎓 👩‍🏫 👨‍🏫 👩‍💻 👨‍💻 👰 🤵 🤰 🎅 🧙 🧚 🧛 💃 🕺 👯 🧘 🏃 🚶 👪 👨‍👩‍👧 👨‍👩‍👦 👨‍👧 👨‍👧‍👦 👩‍👧".split(" "),
        "❤️" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 ❤️‍🔥 ❤️‍🩹 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 💌 💋 💯 💢 💥 💫 💦 💨 🕳️ 💬 💭 💤 ✨ 🌟 ⭐ 🔥 🎉 🎊 🎈 🎁 🎂 🏆 🥇 ✅ ☑️ ✔️ ❌ ❎ ➕ ➖ ❓ ❗ ‼️ ⁉️ ⚠️ 🚫 ⛔ 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟥 🟩 🟦 ⬆️ ⬇️ ➡️ ⬅️ 🔁 🔄 ⏰ ⏳ 📌 📍 🔔 🔕 💡".split(" "),
        "🐶" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🦆 🦅 🦉 🐴 🦄 🐝 🦋 🐌 🐞 🐢 🐍 🐙 🐠 🐟 🐬 🐳 🦈 🐊 🐘 🦒 🐪 🐕 🐈 🐓 🦜 🌵 🎄 🌲 🌳 🌴 🌱 🌿 ☘️ 🍀 🍁 🍂 🍃 🌷 🌹 🥀 🌺 🌸 🌼 🌻 🌞 🌝 🌛 🌙 🌎 ⭐ ⚡ ☀️ 🌤️ ⛅ 🌧️ ⛈️ ❄️ ☃️ 🌈 🌊 💧".split(" "),
        "🍕" to "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🍆 🥑 🥦 🥒 🌶️ 🌽 🥕 🧄 🧅 🥔 🥐 🥯 🍞 🥖 🧀 🥚 🍳 🥞 🧇 🥓 🍗 🍖 🌭 🍔 🍟 🍕 🥪 🌮 🌯 🥙 🧆 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍚 🍙 🍰 🎂 🧁 🍫 🍬 🍭 🍮 🍩 🍪 🥜 🍯 🥛 ☕ 🍵 🧃 🥤 🧋 🍺 🍻 🥂 🍷 🍸 🍹 🍾 🧊".split(" "),
        "⚽" to "⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🥅 ⛳ 🏊 🚴 🏋️ 🤸 🎮 🎲 🧩 ♟️ 🎯 🎳 🎭 🎨 🎬 🎤 🎧 🎼 🎹 🥁 🎷 🎺 🎸 🎻 🚗 🚕 🚌 🚑 🚒 🚓 🏍️ 🚲 🛴 ✈️ 🚀 🚢 ⛵ 🚆 🏠 🏡 🏢 🏫 🏥 🏖️ 🏝️ ⛰️ 🏕️ 🗺️ 🧳 ⌚ 📱 💻 ⌨️ 🖥️ 🖨️ 📷 📸 📺 📞 ☎️ 🔋 🔌 💰 💳 💸 🧾 📅 📆 🗓️ 📋 📝 ✏️ 📚 📖 🔑 🔒 🔓 🛒 🎁 ✉️ 📦 🩺 💊".split(" "),
        "🇮🇱" to "🇮🇱 🏳️ 🏴 🏁 🚩 🏳️‍🌈 🇺🇸 🇬🇧 🇫🇷 🇩🇪 🇮🇹 🇪🇸 🇵🇹 🇬🇷 🇨🇾 🇳🇱 🇧🇪 🇨🇭 🇦🇹 🇨🇿 🇵🇱 🇭🇺 🇷🇴 🇧🇬 🇹🇷 🇺🇦 🇷🇺 🇯🇵 🇨🇳 🇰🇷 🇹🇭 🇻🇳 🇮🇳 🇦🇪 🇪🇬 🇯🇴 🇲🇦 🇿🇦 🇧🇷 🇦🇷 🇲🇽 🇨🇦 🇦🇺 🇳🇿 🇸🇪 🇳🇴 🇩🇰 🇫🇮 🇮🇪 🇮🇸".split(" ")
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences("emoji", Context.MODE_PRIVATE)
    fun recents(ctx: Context): List<String> = sp(ctx).getString("recent", null)?.split("|")?.filter { it.isNotEmpty() }
        ?: listOf("😂", "❤️", "👍", "🙏", "😍", "😘", "🥰", "😊", "👏", "🎉", "😢", "🔥")
    fun used(ctx: Context, e: String) {
        val l = (listOf(e) + recents(ctx).filter { it != e }).take(32)
        sp(ctx).edit().putString("recent", l.joinToString("|")).apply()
    }

    /** Inserts text at the cursor (replacing any selection). */
    fun insert(v: TextFieldValue, s: String): TextFieldValue {
        val a = minOf(v.selection.start, v.selection.end); val b = maxOf(v.selection.start, v.selection.end)
        val t = v.text.substring(0, a) + s + v.text.substring(b)
        return TextFieldValue(t, TextRange(a + s.length))
    }

    /** Deletes one whole character (emoji-safe) before the cursor. */
    fun backspace(v: TextFieldValue): TextFieldValue {
        val a = minOf(v.selection.start, v.selection.end); val b = maxOf(v.selection.start, v.selection.end)
        if (a != b) return TextFieldValue(v.text.substring(0, a) + v.text.substring(b), TextRange(a))
        if (a == 0) return v
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(v.text)
        val prev = it.preceding(a).let { p -> if (p == java.text.BreakIterator.DONE) a - 1 else p }
        return TextFieldValue(v.text.substring(0, prev) + v.text.substring(a), TextRange(prev))
    }
}

/** WhatsApp-like emoji panel shown in place of the keyboard. */
@Composable
fun EmojiPanel(onPick: (String) -> Unit, onBackspace: () -> Unit) {
    val ctx = LocalContext.current
    val chat = LocalChat.current
    val recents = remember { Emojis.recents(ctx) }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // index of the header of each section inside the grid
    val sections = listOf("🕘" to recents) + Emojis.categories
    val headerIndex = remember(recents) {
        var i = 0; sections.map { (_, l) -> val h = i; i += 1 + l.size; h }
    }
    val titles = listOf("אחרונים", "פרצופים", "אנשים וידיים", "סמלים ולבבות", "חיות וטבע", "אוכל ושתייה", "פעילויות וחפצים", "דגלים")

    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            sections.forEachIndexed { i, (icon, _) ->
                Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp))
                    .clickable { scope.launch { grid.scrollToItem(headerIndex[i]) } }, contentAlignment = Alignment.Center) {
                    Text(icon, fontSize = 20.sp)
                }
            }
            Box(Modifier.size(44.dp, 40.dp).clip(RoundedCornerShape(10.dp)).clickable { onBackspace() }, contentAlignment = Alignment.Center) {
                Text("⌫", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyVerticalGrid(GridCells.Adaptive(46.dp), Modifier.fillMaxWidth().height(280.dp), state = grid,
            horizontalArrangement = Arrangement.Center) {
            sections.forEachIndexed { si, (_, list) ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "h$si") {
                    Text(titles.getOrElse(si) { "" }, Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = chat.meta)
                }
                items(list, key = { "s$si-$it" }) { e ->
                    Box(Modifier.size(46.dp).clip(CircleShape).clickable {
                        onPick(e); Emojis.used(ctx, e)
                    }, contentAlignment = Alignment.Center) { Text(e, fontSize = 28.sp) }
                }
            }
        }
    }
}
