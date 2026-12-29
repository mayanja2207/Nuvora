package com.nuvora.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A glowing count of unread messages. */
@Composable
fun UnreadBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(
        modifier.defaultMinSize(minWidth = 24.dp, minHeight = 24.dp).background(Color(0xFF29D3FF), CircleShape).padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (count > 999) "999+" else "$count", color = Color(0xFF030624), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
}
