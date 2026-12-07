package org.maun.messenger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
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

internal fun callIsUnsuccessful(record: CallRecord): Boolean =
    record.missed || record.result.contains("declined", ignoreCase = true)

/** Filter locally; searching never sends the query or call history to the relay. */
fun filterCallHistory(records: List<CallRecord>, contacts: List<ContactEntity>, query: String): List<CallRecord> {
    val needle = query.trim()
    if (needle.isEmpty()) return records
    val names = contacts.associateBy { it.id }
    return records.filter { record ->
        val direction = if (record.missed) "missed" else if (record.incoming) "incoming" else "outgoing"
        record.peer.contains(needle, ignoreCase = true) || names[record.peer]?.name?.contains(needle, ignoreCase = true) == true ||
            direction.contains(needle, ignoreCase = true) || record.result.contains(needle, ignoreCase = true) ||
            (if (record.video) "video" else "voice").contains(needle, ignoreCase = true)
    }
}

@Composable
fun CallHistoryScreen(
    records: List<CallRecord>, contacts: List<ContactEntity>, verified: Set<String>,
    onChats: () -> Unit, onCall: (String, Boolean) -> Unit, onOpenSettings: () -> Unit = {},
) {
    val dark = isSystemInDarkTheme()
    val primary = if (dark) Color(0xFFF4F6F2) else Color(0xFF17211B)
    val secondary = if (dark) Color(0xFFBFC7BF) else Color(0xFF5F6B63)
    val missedColor = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E)
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val filtered = remember(records, contacts, query) { filterCallHistory(records, contacts, query) }
    BackHandler(enabled = searching && !choosing) { searching = false; query = "" }
    Scaffold(containerColor = if (dark) Color(0xFF1D1D1A) else Color(0xFFF7F6F1),
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = { HomeDock(callsSelected = true, onChats = onChats, onCalls = {}) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).homeTabSwipe(toCalls = false, onSwitch = onChats)) {
            Row(modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Calls", color = primary, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(MaunIcons.Search, if (searching) "Close call search" else "Search calls", tint = primary)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(MaunIcons.More, "More options", tint = primary) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; onOpenSettings() })
                    }
                }
            }
            if (searching) {
                TextField(value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Search calls") }, leadingIcon = { Icon(MaunIcons.Search, null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        .border(1.dp, if (dark) Color(0xFF747C74) else Color(0xFFD0D4CD), RoundedCornerShape(28.dp)),
                    shape = RoundedCornerShape(28.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = if (dark) Color(0xFF383E39) else Color(0xFFF0EEE8),
                        unfocusedContainerColor = if (dark) Color(0xFF383E39) else Color(0xFFF0EEE8),
                        focusedTextColor = primary, unfocusedTextColor = primary,
                        focusedPlaceholderColor = secondary, unfocusedPlaceholderColor = secondary,
                        focusedLeadingIconColor = primary, unfocusedLeadingIconColor = primary,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ))
            }
            OutlinedButton(onClick = { choosing = true }, modifier = Modifier.padding(start = 16.dp, top = 8.dp)) {
                Icon(MaunIcons.Call, contentDescription = null, modifier = Modifier.size(20.dp), tint = primary)
                Text("New call", modifier = Modifier.padding(start = 8.dp), color = primary)
            }
            Text("Recent", color = primary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp))
            if (records.isEmpty()) {
                Text("No calls yet", color = primary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, top = 24.dp))
                Text("Your incoming and outgoing calls will appear here.", color = secondary, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
            } else if (filtered.isEmpty()) {
                Text("No calls found", color = secondary, modifier = Modifier.padding(20.dp))
            } else LazyColumn(modifier = Modifier.weight(1f)) {
                items(filtered, key = { "${it.peer}:${it.id}" }) { record ->
                    val contact = contacts.firstOrNull { it.id == record.peer }
                    val name = contact?.name ?: shortId(record.peer)
                    val unsuccessful = callIsUnsuccessful(record)
                    val directionColor = if (unsuccessful) missedColor else if (dark) Color(0xFF22CE62) else Color(0xFF2E7058)
                    val start = rememberCallStarter { video -> onCall(record.peer, video) }
                    val direction = when { record.missed -> "Missed"; record.incoming -> "Incoming"; else -> "Outgoing" }
                    val result = if (!record.finished) { if (record.answered) "Answered" else "Not completed" }
                        else if (record.durationMillis > 0) "${record.result} · ${formatDuration(record.durationMillis)}" else record.result
                    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(record.peer, contact?.name)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(name, color = if (unsuccessful) missedColor else primary,
                                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                VerifiedBadge(record.peer in verified, modifier = Modifier.padding(start = 4.dp), explainable = false)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (record.incoming) "↙" else "↗", color = directionColor,
                                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 5.dp).clearAndSetSemantics { })
                                Text("$direction · ${if (record.video) "Video" else "Voice"} · " +
                                    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(record.startedAt)),
                                    color = secondary, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (result.isNotEmpty()) Text(result, color = if (unsuccessful) missedColor else secondary,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (contact != null) IconButton(onClick = { start(record.video) }) {
                            Icon(if (record.video) MaunIcons.Videocam else MaunIcons.Call,
                                contentDescription = "Call back $name", tint = primary)
                        }
                    }
                }
            }
        }
    }
    if (choosing) {
        AlertDialog(onDismissRequest = { choosing = false }, title = { Text("New call") }, text = {
            if (contacts.isEmpty()) Text("Add a contact before starting a call.")
            else LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                items(contacts, key = { it.id }) { contact ->
                    val start = rememberCallStarter { video -> onCall(contact.id, video) }
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(contact.name, style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { start(false) }) { Text("Voice call") }
                        TextButton(onClick = { start(true) }) { Text("Video call") }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { choosing = false }) { Text("Close") } })
    }
}
