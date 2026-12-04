package com.bobos.shell.keyboard

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Emoji categories, built from Unicode ranges and filtered to what this device's font can draw. */
object Emoji {
    data class Category(val name: String, val icon: String, val items: List<String>)

    private fun cp(vararg ranges: IntRange): List<String> =
        ranges.flatMap { r -> r.map { String(Character.toChars(it)) } }

    private fun flags(codes: String): List<String> = codes.split(' ').filter { it.length == 2 }.map { cc ->
        cc.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
    }

    private var cache: List<Category>? = null

    fun categories(): List<Category> {
        cache?.let { return it }
        val paint = Paint()
        fun ok(list: List<String>) = list.distinct().filter { paint.hasGlyph(it) }
        val result = listOf(
            Category("Smileys", "😀", ok(cp(0x1F600..0x1F64F, 0x1F910..0x1F92F, 0x1F970..0x1F97A, 0x1F9D0..0x1F9D0, 0x1FAE0..0x1FAE8))),
            Category("People", "👋", ok(cp(0x1F44A..0x1F450, 0x1F466..0x1F487, 0x1F4AA..0x1F4AA, 0x1F918..0x1F91F, 0x1F932..0x1F93E, 0x1F9B5..0x1F9BB, 0x1F9D1..0x1F9DD, 0x1FAF0..0x1FAF8))),
            Category("Animals & nature", "🐻", ok(cp(0x1F400..0x1F43F, 0x1F980..0x1F9AE, 0x1F330..0x1F344, 0x1F308..0x1F30F))),
            Category("Food", "🍔", ok(cp(0x1F345..0x1F37F, 0x1F950..0x1F96F, 0x1F9C0..0x1F9CB))),
            Category("Activity", "⚽", ok(cp(0x1F380..0x1F3D3, 0x26BD..0x26BE, 0x1F93A..0x1F94F))),
            Category("Travel", "✈️", ok(cp(0x1F680..0x1F6FF, 0x1F3D4..0x1F3F0, 0x2708..0x2708))),
            Category("Objects", "💡", ok(cp(0x1F4A0..0x1F4FF, 0x1F500..0x1F53D, 0x1F9F0..0x1F9FF, 0x1FA70..0x1FAA8))),
            Category("Symbols", "❤️", ok(listOf("❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎") + cp(0x1F493..0x1F49F, 0x2600..0x26FF, 0x2700..0x27BF))),
            Category(
                "Flags", "🏳️",
                ok(flags("SA AE EG JO KW QA BH OM LB IQ SY PS YE MA DZ TN LY SD TR US GB FR DE ES IT NL BE CH AT SE NO DK FI PL PT IE GR CA MX BR AR AU NZ JP CN KR IN PK ID MY SG TH VN PH RU UA ZA NG KE")),
            ),
        )
        cache = result
        return result
    }

    private const val PREFS = "bob_keyboard"

    fun recents(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("recent_emoji", "")!!.split(' ').filter { it.isNotBlank() }

    fun remember(context: Context, emoji: String) {
        val list = (listOf(emoji) + recents(context).filter { it != emoji }).take(32)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("recent_emoji", list.joinToString(" ")).apply()
    }
}

/** iOS-style emoji keyboard: scrolling pages, category bar, ABC and delete. */
@Composable
fun EmojiPanel(height: Dp, context: Context, onEmoji: (String) -> Unit, onDelete: () -> Unit, onAbc: () -> Unit) {
    val categories = remember { Emoji.categories() }
    var recents by remember { mutableStateOf(Emoji.recents(context)) }
    val all = remember(recents) {
        (if (recents.isNotEmpty()) listOf(Emoji.Category("Frequently used", "🕘", recents)) else emptyList()) + categories
    }
    val grid: LazyGridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // Flatten to one horizontal scroll, like iOS, remembering where each category starts.
    val starts = remember(all) {
        var i = 0
        all.map { c -> i.also { i += c.items.size } }
    }
    val flat = remember(all) { all.flatMap { it.items } }
    val selected by remember(starts) {
        androidx.compose.runtime.derivedStateOf { starts.indexOfLast { it <= grid.firstVisibleItemIndex }.coerceAtLeast(0) }
    }

    Column(Modifier.fillMaxWidth().height(height).background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainer)) {
        Text(
            all.getOrNull(selected)?.name?.uppercase().orEmpty(),
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
        )
        LazyHorizontalGrid(
            rows = GridCells.Fixed(5),
            state = grid,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
        ) {
            items(flat) { e ->
                Box(
                    Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).clickable {
                        onEmoji(e)
                        Emoji.remember(context, e)
                    },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 32.sp) }
            }
        }

        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(8.dp)).background(androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer).clickable {
                    recents = Emoji.recents(context)
                    onAbc()
                }.padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Text("ABC", color = androidx.compose.material3.MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
                all.forEachIndexed { i, c ->
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                            .background(if (i == selected) androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .clickable { scope.launch { grid.scrollToItem(starts[i]) } },
                        contentAlignment = Alignment.Center,
                    ) { Text(c.icon, fontSize = 22.sp) }
                }
            }
            Box(
                Modifier.size(width = 64.dp, height = 40.dp).clip(RoundedCornerShape(8.dp)).background(androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer).clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Backspace, "Delete", tint = androidx.compose.material3.MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp)) }
        }
    }
}
