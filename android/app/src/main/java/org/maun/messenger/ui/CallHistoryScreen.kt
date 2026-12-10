package org.maun.messenger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import org.maun.messenger.data.CallRecord
import org.maun.messenger.data.ContactEntity

@Composable
fun HomeDock(callsSelected: Boolean, onChats: () -> Unit, onCalls: () -> Unit, progress: Float = if (callsSelected) 1f else 0f) {
    val dark = isSystemInDarkTheme()
    val active = if (dark) Color(0xFFF3F5F1) else Color(0xFF2E7058)
    val activeText = if (dark) Color(0xFF17211B) else Color.White
    val inactiveText = if (dark) Color(0xFFF3F5F1) else Color(0xFF17211B)
    Surface(color = if (dark) Color(0xFF1D1D1A) else Color.White) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth().widthIn(max = 360.dp).height(52.dp)) {
                val width = (maxWidth - 12.dp) / 2
                Box(Modifier.offset(x = (width + 12.dp) * progress.coerceIn(0f, 1f)).width(width).fillMaxHeight()
                    .background(active, RoundedCornerShape(30.dp)))
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf("Chats", "Calls").forEachIndexed { index, label ->
                        val selected = if (index == 0) progress < .5f else progress >= .5f
                        Row(Modifier.weight(1f).fillMaxHeight().selectable(selected = selected, role = Role.Tab,
                            onClick = if (index == 0) onChats else onCalls),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            val text = if (selected) activeText else inactiveText
                            Icon(if (index == 0) MaunIcons.Chat else MaunIcons.Call, null, tint = text, modifier = Modifier.size(20.dp))
                            Text(label, color = text, modifier = Modifier.padding(start = 8.dp), maxLines = 1, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

internal fun callIsUnsuccessful(record: CallRecord): Boolean =
    record.missed || record.result.contains("declined", ignoreCase = true)

internal data class CallGroup(val record: CallRecord, val members: List<CallRecord>) {
    val count: Int get() = members.size
    val key: String get() = "${record.peer}:${record.id}"
}

private fun callGroupStatus(record: CallRecord): String = when {
    record.missed -> "missed"
    record.result.contains("declined", ignoreCase = true) -> "declined"
    record.answered -> "answered"
    else -> record.result.ifBlank { "pending" }
}

internal fun groupCalls(records: List<CallRecord>): List<CallGroup> {
    val groups = mutableListOf<CallGroup>()
    for (record in records) {
        val previous = groups.lastOrNull()
        if (previous != null && previous.record.peer == record.peer && previous.record.incoming == record.incoming &&
            previous.record.video == record.video && callGroupStatus(previous.record) == callGroupStatus(record)) {
            groups[groups.lastIndex] = previous.copy(members = previous.members + record)
        } else groups.add(CallGroup(record, listOf(record)))
    }
    return groups
}

internal fun callTimestamp(timestamp: Long, now: Long = System.currentTimeMillis()): String {
    val age = now - timestamp
    if (age in 0 until 60 * 60 * 1000L) return android.text.format.DateUtils.getRelativeTimeSpanString(
        timestamp, now, android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }
    val today = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timestamp))
    return if (then.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) &&
        then.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)) "Today, $time"
    else java.text.SimpleDateFormat("MMMM d", java.util.Locale.getDefault()).format(Date(timestamp)) + ", " + time
}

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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CallHistoryScreen(
    records: List<CallRecord>, contacts: List<ContactEntity>, verified: Set<String>,
    onChats: () -> Unit, onCall: (String, Boolean) -> Unit, onOpenSettings: () -> Unit = {},
    onClearHistory: () -> Unit = {}, onDeleteHistory: (List<CallRecord>) -> Unit = {}, showDock: Boolean = true,
) {
    val dark = isSystemInDarkTheme()
    val primary = if (dark) Color(0xFFF4F6F2) else Color(0xFF17211B)
    val secondary = if (dark) Color(0xFFBFC7BF) else Color(0xFF5F6B63)
    val missedColor = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E)
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var confirmingClear by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val filtered = remember(records, contacts, query) { filterCallHistory(records, contacts, query) }
    val groups = remember(records, filtered) {
        val matching = filtered.map { it.peer to it.id }.toSet()
        groupCalls(records).filter { it.record.peer to it.record.id in matching }
    }
    BackHandler(enabled = selected.isNotEmpty() && !confirmingDelete) { selected = emptySet() }
    BackHandler(enabled = searching && selected.isEmpty() && !choosing) { searching = false; query = "" }
    Scaffold(containerColor = if (dark) Color(0xFF1D1D1A) else Color.White,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = { if (showDock) HomeDock(callsSelected = true, onChats = onChats, onCalls = {}) },
        floatingActionButton = {
            if (selected.isEmpty()) FloatingActionButton(onClick = { choosing = true }, containerColor = Color(0xFF2F6B52),
                contentColor = Color.White, shape = RoundedCornerShape(16.dp)) {
                Icon(MaunIcons.CallAdd, "New call")
            }
        }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (selected.isNotEmpty()) {
                    IconButton(onClick = { selected = emptySet() }) { Icon(MaunIcons.Close, "Close selection", tint = primary) }
                    Text("${selected.size} selected", color = primary, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { selected = groups.map { it.key }.toSet() }) { Text("Select all") }
                    IconButton(onClick = { confirmingDelete = true }) { Icon(MaunIcons.Delete, "Delete selected calls", tint = primary) }
                } else {
                Text("Calls", color = primary, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(MaunIcons.Search, if (searching) "Close call search" else "Search calls", tint = primary)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(MaunIcons.More, "More options", tint = primary) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false },
                        shape = RoundedCornerShape(16.dp), containerColor = if (dark) Color(0xFF2C2C29) else Color.White,
                        shadowElevation = 8.dp) {
                        DropdownMenuItem(text = { Text("Clear call log") }, enabled = records.isNotEmpty(),
                            onClick = { menu = false; confirmingClear = true })
                        DropdownMenuItem(text = { Text("Scheduled calls") }, enabled = false, onClick = {})
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; onOpenSettings() })
                    }
                }
                }
            }
            if (searching && selected.isEmpty()) {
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
            Text("Recent", color = primary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp))
            if (records.isEmpty()) {
                Text("No calls yet", color = primary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, top = 24.dp))
                Text("Your incoming and outgoing calls will appear here.", color = secondary, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
            } else if (filtered.isEmpty()) {
                Text("No calls found", color = secondary, modifier = Modifier.padding(20.dp))
            } else LazyColumn(modifier = Modifier.weight(1f)) {
                items(groups, key = { "${it.record.peer}:${it.record.id}" }) { group ->
                    val record = group.record
                    val contact = contacts.firstOrNull { it.id == record.peer }
                    val name = contact?.name ?: shortId(record.peer)
                    val unsuccessful = callIsUnsuccessful(record)
                    val directionColor = if (unsuccessful) missedColor else if (dark) Color(0xFF22CE62) else Color(0xFF2E7058)
                    val start = rememberCallStarter { video -> onCall(record.peer, video) }
                    val direction = when { record.missed -> "Missed"; record.incoming -> "Incoming"; else -> "Outgoing" }
                    val isSelected = group.key in selected
                    fun toggle() { selected = if (isSelected) selected - group.key else selected + group.key }
                    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp)
                        .background(if (isSelected) { if (dark) Color(0xFF34483A) else Color(0xFFDDF2E3) } else Color.Transparent)
                        .combinedClickable(onClick = { if (selected.isNotEmpty()) toggle() else if (contact != null) start(record.video) },
                            onLongClick = { if (!isSelected) selected = selected + group.key }, onLongClickLabel = "Select call")
                        .semantics { this.selected = isSelected }
                        .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(record.peer, contact?.name)
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (group.count > 1) "$name (${group.count})" else name, color = if (unsuccessful) missedColor else primary,
                                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                VerifiedBadge(record.peer in verified, modifier = Modifier.padding(start = 4.dp), explainable = false)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (unsuccessful) "↙" else "↗", color = directionColor,
                                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 5.dp).clearAndSetSemantics { })
                                Text(callTimestamp(record.startedAt), color = secondary, style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.semantics { contentDescription = "$direction, ${if (record.video) "video" else "voice"}, ${callTimestamp(record.startedAt)}" })
                            }
                        }
                        if (isSelected) Icon(MaunIcons.Check, "Selected", tint = if (dark) Color(0xFF22CE62) else Color(0xFF2F6B52), modifier = Modifier.size(24.dp))
                        else if (selected.isEmpty() && contact != null) IconButton(onClick = { start(record.video) }) {
                            Icon(if (record.video) MaunIcons.VideoOutline else MaunIcons.CallOutline,
                                contentDescription = "Call back $name", tint = primary)
                        }
                    }
                }
            }
        }
    }
    if (confirmingDelete) {
        AlertDialog(onDismissRequest = { confirmingDelete = false }, title = { Text("Delete selected calls?") },
            text = { Text("Remove the selected call entries from this device?") },
            confirmButton = { TextButton(onClick = {
                val toDelete = groups.filter { it.key in selected }.flatMap { it.members }
                onDeleteHistory(toDelete)
                selected = emptySet()
                confirmingDelete = false
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") } })
    }
    if (confirmingClear) {
        AlertDialog(onDismissRequest = { confirmingClear = false }, title = { Text("Clear call log?") },
            text = { Text("Remove all call history from this device? This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmingClear = false; onClearHistory() }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmingClear = false }) { Text("Cancel") } })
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
