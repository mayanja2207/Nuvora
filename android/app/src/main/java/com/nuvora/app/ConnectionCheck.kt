package com.nuvora.app

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Wakes the server as the sign-in page opens, and lets anyone see why a phone can't connect. */
@Composable
fun ConnectionCheck() {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf("Connecting to NUVORA…") }
    var checking by remember { mutableStateOf(true) }
    suspend fun check() {
        checking = true
        result = "Connecting to NUVORA… this can take a minute."
        result = withContext(Dispatchers.IO) { Net.test() }
        checking = false
    }
    LaunchedEffect(Unit) { check() }
    Text(result, color = Color(0xFFA6B5D8), fontSize = 12.sp)
    TextButton(enabled = !checking, onClick = { scope.launch { check() } }) { Text("Test connection") }
}
