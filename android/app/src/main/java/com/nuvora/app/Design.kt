package com.nuvora.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Violet = Color(0xFF8B2CF5)
val Blue = Color(0xFF1E90FF)
val Cyan = Color(0xFF29D3FF)
val Gold = Color(0xFFFFC83D)
val NeonBrush = Brush.horizontalGradient(listOf(Violet, Blue))

/** Deep navy sky with violet and blue light and a glowing planet edge. */
fun Modifier.nebula(): Modifier = background(Color(0xFF030624)).drawBehind {
    val w = size.width
    val h = size.height
    drawRect(Brush.radialGradient(listOf(Color(0x553A1FB8), Color.Transparent), center = Offset(0f, h * 0.12f), radius = w))
    drawRect(Brush.radialGradient(listOf(Color(0x440D5BFF), Color.Transparent), center = Offset(w, h * 0.55f), radius = w))
    val planet = Offset(w * 0.5f, h + w * 1.25f)
    drawCircle(Brush.radialGradient(listOf(Color(0xFF0A1F6E), Color(0xFF040A33)), center = planet, radius = w * 1.4f), w * 1.4f, planet)
    drawCircle(Color(0x332F9BFF), w * 1.4f, planet, style = Stroke(18.dp.toPx()))
    drawCircle(Color(0xAA29D3FF), w * 1.4f, planet, style = Stroke(2.dp.toPx()))
}

@Composable
fun HeaderIcon(icon: Int, label: String, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

@Composable
fun Brand(modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.nuvora_logo), contentDescription = null, modifier = Modifier.size(42.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text("NUVORA", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text("PREMIUM", color = Gold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
        }
    }
}

@Composable
fun TopTabs(selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        listOf("Chats", "Groups", "Channels").forEach { name ->
            Column(Modifier.weight(1f).clickable { onSelect(name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    name, color = if (selected == name) Color.White else Color(0xFFA6B5D8),
                    fontWeight = if (selected == name) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
                Box(
                    Modifier.width(64.dp).height(3.dp).clip(CircleShape)
                        .background(if (selected == name) Cyan else Color.Transparent),
                )
            }
        }
    }
}

/** The large blue invitation card at the top of Groups and Channels. */
@Composable
fun Banner(title: String, subtitle: String, button: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF2A1A8F), Color(0xFF0B4FC4))))
            .border(1.dp, Cyan.copy(alpha = 0.6f), shape).padding(16.dp),
    ) {
        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Color(0xFFD5DEFF), fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.clip(CircleShape).background(NeonBrush).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 8.dp)) {
            Text(button, color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

/** A round initial inside a neon ring. */
@Composable
fun Ring(name: String) {
    Box(
        Modifier.size(54.dp).border(2.dp, Brush.linearGradient(listOf(Cyan, Violet)), CircleShape).padding(5.dp)
            .clip(CircleShape).background(Color(0xFF1A2150)),
        contentAlignment = Alignment.Center,
    ) { Text(name.take(1).uppercase(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

/** The glowing list card used across the screens. */
fun Modifier.neonCard(): Modifier = padding(vertical = 4.dp)
    .background(Color(0xD90E1438), RoundedCornerShape(18.dp))
    .border(1.dp, Color(0x664A5CFF), RoundedCornerShape(18.dp))
