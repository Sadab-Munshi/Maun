package org.maun.messenger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import org.maun.messenger.data.CallRecord
import org.maun.messenger.data.ContactEntity

@Composable
fun HomeDock(callsSelected: Boolean, onChats: () -> Unit, onCalls: () -> Unit) {
    val dark = isSystemInDarkTheme()
    Surface(color = if (dark) Color(0xFF1D1D1A) else Color(0xFFF7F6F1)) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
            DockItem("Chats", MaunIcons.Chat, !callsSelected, onChats, Modifier.weight(1f, fill = false))
            DockItem("Calls", MaunIcons.Call, callsSelected, onCalls, Modifier.weight(1f, fill = false))
        }
    }
}

@Composable
private fun DockItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val dark = isSystemInDarkTheme()
    val background = if (selected) { if (dark) Color(0xFFF3F5F1) else Color(0xFF2E7058) }
        else if (dark) Color(0xFF30312E) else Color.White
    val text = if (selected) { if (dark) Color(0xFF17211B) else Color.White }
        else if (dark) Color(0xFFF3F5F1) else Color(0xFF17211B)
    Row(modifier = modifier.widthIn(max = 180.dp).heightIn(min = 52.dp)
        .background(background, RoundedCornerShape(30.dp)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = text, modifier = Modifier.size(20.dp))
        Text(label, color = text, modifier = Modifier.padding(start = 8.dp), maxLines = 1, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun CallHistoryScreen(records: List<CallRecord>, contacts: List<ContactEntity>, verified: Set<String>, onChats: () -> Unit, onCall: (String, Boolean) -> Unit) {
    val dark = isSystemInDarkTheme()
    val primary = if (dark) Color(0xFFF3F5F1) else Color(0xFF17211B)
    val secondary = if (dark) Color(0xFFBFC7BF) else Color(0xFF5F6B63)
    Scaffold(containerColor = if (dark) Color(0xFF1D1D1A) else Color(0xFFF7F6F1),
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = { HomeDock(callsSelected = true, onChats = onChats, onCalls = {}) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Text("Calls", color = primary, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 24.dp, bottom = 4.dp))
            Text("Your call history", color = secondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 20.dp))
            if (records.isEmpty()) {
                Text("No calls yet", color = primary, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 36.dp))
                Text("Your incoming and outgoing calls will appear here.", color = secondary, modifier = Modifier.padding(top = 8.dp))
            } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(records, key = { "${it.peer}:${it.id}" }) { record ->
                    val contact = contacts.firstOrNull { it.id == record.peer }
                    val start = rememberCallStarter { video -> onCall(record.peer, video) }
                    Column(modifier = Modifier.fillMaxWidth().background(if (dark) Color(0xFF2C2C29) else Color.White, RoundedCornerShape(20.dp)).padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Avatar(record.peer, contact?.name)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(contact?.name ?: shortId(record.peer), color = primary, style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    VerifiedBadge(record.peer in verified, modifier = Modifier.padding(start = 4.dp), explainable = false)
                                }
                                val direction = when { record.missed -> "Missed"; record.incoming -> "Incoming"; else -> "Outgoing" }
                                Text("$direction · ${if (record.video) "Video" else "Voice"}", color = secondary, style = MaterialTheme.typography.bodyMedium)
                                Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(record.startedAt)),
                                    color = secondary, style = MaterialTheme.typography.bodySmall)
                                val result = if (!record.finished) { if (record.answered) "Answered" else "Not completed" }
                                    else if (record.durationMillis > 0) "${record.result} · ${formatDuration(record.durationMillis)}" else record.result
                                if (result.isNotEmpty()) Text(result, color = secondary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (contact != null) TextButton(onClick = { start(record.video) }, modifier = Modifier.align(Alignment.End)) { Text("Call back") }
                    }
                }
            }
        }
    }
}
