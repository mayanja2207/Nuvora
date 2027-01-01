package com.nuvora.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput

/** Choices that stay on this phone. */
object Prefs {
    private val wallpapers = listOf(Color(0xFF070B24), Color(0xFF000000), Color(0xFF17103A), Color(0xFF06233A), Color(0xFF2A2005), Color(0xFF250A3A), Color(0xFF042A24))
    var pinned by mutableStateOf(emptySet<String>())
        private set
    var wallpaperIndex by mutableStateOf(0)
        private set
    var hidePresence by mutableStateOf(false)
    var archived by mutableStateOf(emptySet<String>())
        private set
    fun toggleArchive(context: Context, id: String) {
        archived = if (id in archived) archived - id else archived + id
        store(context).edit().putStringSet("archived", archived).apply()
    }
    fun nextWallpaper(context: Context) {
        wallpaperIndex = (wallpaperIndex + 1) % wallpapers.size
        store(context).edit().putInt("wallpaper", wallpaperIndex).apply()
    }
    var bigText by mutableStateOf(false)
        private set
    fun setBig(context: Context, on: Boolean) { bigText = on; store(context).edit().putBoolean("big", on).apply() }
    private fun store(context: Context) = context.getSharedPreferences("extras", Context.MODE_PRIVATE)
    fun load(context: Context) {
        pinned = store(context).getStringSet("pinned", emptySet()).orEmpty().toSet()
        wallpaperIndex = store(context).getInt("wallpaper", 0)
        archived = store(context).getStringSet("archived", emptySet()).orEmpty().toSet()
        bigText = store(context).getBoolean("big", false)
    }
    fun togglePin(context: Context, id: String) {
        pinned = if (id in pinned) pinned - id else pinned + id
        store(context).edit().putStringSet("pinned", pinned).apply()
    }
    fun wallpaper() = if (wallpaperIndex == 0) Color.Transparent else wallpapers[wallpaperIndex.coerceIn(0, wallpapers.lastIndex)]

    @Composable
    fun WallpaperPicker() {
        val context = LocalContext.current
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Large message text", color = Color(0xFFEAF0FF), modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = bigText, onCheckedChange = { setBig(context, it) })
        }
        Text("Chat wallpaper", color = Color(0xFFEAF0FF))
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            wallpapers.forEachIndexed { index, color ->
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(color)
                        .border(2.dp, if (index == wallpaperIndex) Color(0xFF2F9BFF) else Color(0xFF33406E), CircleShape)
                        .clickable {
                            if (index >= 4 && !Membership.premium) {
                                android.widget.Toast.makeText(context, "This wallpaper is for ELITE members", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                wallpaperIndex = index
                                store(context).edit().putInt("wallpaper", index).apply()
                            }
                        },
                )
            }
        }
    }
}

@Composable
fun SettingsItem(icon: String, tint: Color, title: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).background(tint, RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
            Text(icon, color = Color.White, fontSize = 18.sp)
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, color = Color(0xFFEAF0FF), fontSize = 16.sp)
            Text(detail, color = Color(0xFFA6B5D8), fontSize = 12.sp)
        }
    }
}

/** Drag a message left or right to reply. */
fun Modifier.swipeToReply(onReply: () -> Unit): Modifier = composed {
    val reply by rememberUpdatedState(onReply)
    var drag by remember { mutableStateOf(0f) }
    this.graphicsLayer { translationX = drag }.pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragEnd = { if (kotlin.math.abs(drag) > 70.dp.toPx()) reply(); drag = 0f },
            onDragCancel = { drag = 0f },
        ) { change, amount -> change.consume(); drag = (drag + amount).coerceIn(-100.dp.toPx(), 100.dp.toPx()) }
    }
}
