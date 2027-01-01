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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// NUVORA v42 design tokens. Screen implementations share these values so a
// single carefully reviewed theme change stays consistent across the app.
val Violet = Color(0xFF9B5CFF)
val Blue = Color(0xFF287BFF)
val Cyan = Color(0xFF43E4FF)
val Gold = Color(0xFFFFD166)
val NuvoraInk = Color(0xFFF5F7FF)
val NuvoraMuted = Color(0xFFB2BFDF)
val NuvoraPanel = Color(0xFF0A1230)
val NuvoraPanelRaised = Color(0xFF121D43)
val NuvoraBackground = Color(0xFF05091F)
val NuvoraOutline = Color(0xFF263766)
val NeonBrush = Brush.horizontalGradient(listOf(Color(0xFF9B5CFF), Color(0xFF287BFF), Color(0xFF20D6F2)))

/** Deep navy sky with violet and blue light and a glowing planet edge. */
fun Modifier.nebula(): Modifier = background(NuvoraBackground).drawBehind {
    val w = size.width
    val h = size.height
    drawRect(Brush.radialGradient(listOf(Color(0x66442BC4), Color.Transparent), center = Offset(0f, h * 0.12f), radius = w))
    drawRect(Brush.radialGradient(listOf(Color(0x553078FF), Color.Transparent), center = Offset(w, h * 0.55f), radius = w))
    val planet = Offset(w * 0.5f, h + w * 1.25f)
    drawCircle(Brush.radialGradient(listOf(Color(0xFF102A75), Color(0xFF050B2B)), center = planet, radius = w * 1.4f), w * 1.4f, planet)
    drawCircle(Color(0x443B9FFF), w * 1.4f, planet, style = Stroke(18.dp.toPx()))
    drawCircle(Color(0xCC43E4FF), w * 1.4f, planet, style = Stroke(2.dp.toPx()))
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
                    name, color = if (selected == name) Color.White else Color(0xFFAAB8DD),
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
            .clip(CircleShape).background(NuvoraPanelRaised),
        contentAlignment = Alignment.Center,
    ) { Text(name.take(1).uppercase(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

/** The glowing list card used across the screens. */
@Composable
fun SectionHeading(title: String, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = NuvoraInk, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (!subtitle.isNullOrBlank()) Text(subtitle, color = NuvoraMuted, fontSize = 12.sp)
        }
        action?.invoke()
    }
}

@Composable
fun PremiumAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(NeonBrush).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

/** Shared elevated panel used throughout NUVORA's native pages. */
fun Modifier.neonCard(): Modifier = padding(vertical = 5.dp)
    .shadow(12.dp, RoundedCornerShape(18.dp))
    .background(Brush.linearGradient(listOf(Color(0xF014214D), Color(0xF908102C))), RoundedCornerShape(18.dp))
    .border(1.dp, Brush.linearGradient(listOf(Cyan.copy(alpha = .62f), Violet.copy(alpha = .42f))), RoundedCornerShape(18.dp))
