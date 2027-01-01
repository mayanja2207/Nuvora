package com.nuvora.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

private data class Person(val id: String, val username: String, val name: String)
private val searchClient = com.nuvora.app.Net.client

/** Searches all of NUVORA while you type the start of a username or name. */
@Composable
fun PeopleResults(token: String, query: String, onOpen: (String, String) -> Unit) {
    var people by remember { mutableStateOf(emptyList<Person>()) }
    var status by remember { mutableStateOf("") }
    val term = query.trim().removePrefix("@")
    LaunchedEffect(term, token) {
        people = emptyList()
        status = if (term.isEmpty()) "" else if (term.length < 3) "Type at least 3 letters to find people" else "Searching…"
        if (term.length < 3) return@LaunchedEffect
        delay(400)
        try {
            people = withContext(Dispatchers.IO) {
                val url = (BuildConfig.API_BASE_URL + "api/native/search").toHttpUrl().newBuilder().addQueryParameter("q", term).build()
                searchClient.newCall(Request.Builder().url(url).header("Authorization", "Bearer $token").build()).execute().use {
                    val list = if (it.code == 404) {
                        val exact = (BuildConfig.API_BASE_URL + "api/users/search").toHttpUrl().newBuilder().addPathSegment(term).build()
                        searchClient.newCall(Request.Builder().url(exact).header("Authorization", "Bearer $token").build()).execute().use { old ->
                            if (old.code == 404) JSONArray() else {
                                check(old.isSuccessful) { "error ${old.code}" }
                                JSONArray().put(org.json.JSONObject(old.body!!.string()))
                            }
                        }
                    } else {
                        check(it.isSuccessful) { "error ${it.code}" }
                        JSONArray(it.body!!.string())
                    }
                    (0 until list.length()).map { i ->
                        val o = list.getJSONObject(i)
                        Person(o.getString("id"), o.getString("username"), o.getString("nickname"))
                    }
                }
            }
            status = if (people.isEmpty()) "No one found" else "On NUVORA"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            status = "Search failed (${e.message ?: "no connection"}). Try again in a minute."
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        if (status.isNotEmpty()) Text(status, color = Color(0xFFAAB8DD), fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
        people.take(5).forEach { person ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(person.id, person.name) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(person.name, color = Color(0xFFEAF0FF), fontSize = 16.sp)
                        TierBadge(person.id)
                    }
                    Text("@${person.username}", color = Color(0xFF087CFF), fontSize = 13.sp)
                }
            }
        }
    }
}
