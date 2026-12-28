package com.nuvora.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun isControl(text: String) = text.startsWith(REACT_PREFIX) || text.startsWith("nvdel:") || text.startsWith("nvedit:")

@Composable
fun Splash() {
    Column(Modifier.fillMaxSize().nebula(), Arrangement.Center, Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.nuvora_logo), contentDescription = "NUVORA", modifier = Modifier.size(150.dp))
        Text("NUVORA", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
        Text("— PREMIUM —", color = Color(0xFFFFC83D), fontWeight = FontWeight.Bold)
        Text("Connect Beyond Limits", color = Color(0xFFEAF0FF))
        Spacer(Modifier.height(40.dp))
        CircularProgressIndicator(color = Color(0xFF29D3FF))
        Spacer(Modifier.height(48.dp))
        Text("Powered by NOOR MODZ", color = Color(0xFFA6B5D8), fontSize = 12.sp)
    }
}
