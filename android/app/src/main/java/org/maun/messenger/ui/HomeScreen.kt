package org.maun.messenger.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.maun.messenger.HomeCover
import org.maun.messenger.data.ChatSummary
import org.maun.messenger.data.ContactEntity
import org.maun.messenger.data.MessageStatus
import org.maun.messenger.network.RelayState

/** The chat hub, including a locally chosen cover or the user's profile photo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    relay: RelayState,
    lists: HomeLists,
    delivery: DeliveryUi,
    pushProblem: String?,
    onChoosePushApp: (String) -> Unit,
    onGooglePush: (Boolean) -> Unit,
    onDeliveryChanged: () -> Unit,
    onShowMyCode: () -> Unit,
    onAddContact: () -> Unit,
    onOpenChat: (String) -> Unit,
    onReconnect: () -> Unit,
    onOpenSettings: () -> Unit,
    /** IDs carrying the relay administrator's badge, not safety verification. */
    verified: Set<String> = emptySet(),
    selfId: String = "",
    onOpenCalls: () -> Unit = {},
) {
    val dark = isSystemInDarkTheme()
    val canvas = if (dark) Color(0xFF1D1D1A) else Color(0xFFF7F6F1)
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(HomeFilter.ALL) }
    val visible = remember(lists, query, filter, verified) { filterHomeLists(lists, query, filter, verified) }
    val nobody = lists.chats.isEmpty() && lists.requests.isEmpty()
    val unread = (lists.chats + lists.requests).sumOf { it.last?.unread ?: 0 }
    Scaffold(containerColor = canvas, contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = { HomeDock(callsSelected = false, onChats = {}, onCalls = onOpenCalls) }) { padding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val heroHeight = (maxHeight * .33f).coerceIn(150.dp, 250.dp)
            Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                HomeHero(selfId, unread, heroHeight, onShowMyCode, onAddContact, onOpenSettings)
                ConnectionLine(relay, onReconnect)
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        .border(1.dp, if (dark) Color(0xFF747C74) else Color(0xFFD0D4CD), RoundedCornerShape(28.dp)),
                    singleLine = true,
                    placeholder = { Text("Search chats or contacts") },
                    leadingIcon = { Icon(MaunIcons.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { Icon(MaunIcons.Close, contentDescription = "Clear search") } }
                    } else null,
                    shape = RoundedCornerShape(28.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = if (dark) Color(0xFF383E39) else Color(0xFFF0EEE8),
                        unfocusedContainerColor = if (dark) Color(0xFF383E39) else Color(0xFFF0EEE8),
                        focusedTextColor = if (dark) Color(0xFFF3F5F1) else Color(0xFF17211B),
                        unfocusedTextColor = if (dark) Color(0xFFF3F5F1) else Color(0xFF17211B),
                        focusedPlaceholderColor = if (dark) Color(0xFFDBE1DB) else Color(0xFF5F6B63),
                        unfocusedPlaceholderColor = if (dark) Color(0xFFDBE1DB) else Color(0xFF5F6B63),
                        focusedLeadingIconColor = if (dark) Color(0xFFF3F5F1) else Color(0xFF17211B),
                        unfocusedLeadingIconColor = if (dark) Color(0xFFF3F5F1) else Color(0xFF17211B),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val choices = listOf(
                        HomeFilter.ALL to "All",
                        HomeFilter.UNREAD to if (unread > 0) "Unread $unread" else "Unread",
                        HomeFilter.REQUESTS to if (lists.requests.isNotEmpty()) "Requests ${lists.requests.size}" else "Requests",
                        HomeFilter.VERIFIED to "Verified",
                    )
                    choices.forEach { (value, label) ->
                        FilterChip(
                            selected = filter == value, onClick = { filter = value }, label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = if (dark) Color(0xFF272724) else Color.White,
                                selectedContainerColor = if (dark) Color(0xFF22CE62) else Color(0xFFDDF9D4),
                                selectedLabelColor = if (dark) Color(0xFF062C18) else Color(0xFF17211B),
                            ),
                        )
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (delivery.needsAttention) {
                        item(key = "delivery") {
                            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                DeliveryCard(delivery, pushProblem, onChoosePushApp, onGooglePush, onDeliveryChanged)
                            }
                        }
                    }
                    if (visible.requests.isNotEmpty()) {
                        item(key = "requests") { ListHeading("Message requests") }
                        items(visible.requests, key = { "r" + it.peer }) { row ->
                            ChatRowItem(row, verified = row.peer in verified, onClick = { onOpenChat(row.peer) })
                        }
                        if (visible.chats.isNotEmpty()) item(key = "chats") { ListHeading("Chats") }
                    }
                    items(visible.chats, key = { "c" + it.peer }) { row ->
                        ChatRowItem(row, verified = row.peer in verified, onClick = { onOpenChat(row.peer) })
                    }
                    if (nobody && query.isBlank() && filter == HomeFilter.ALL) {
                        item(key = "nobody") { NobodyYet(onAddContact, onShowMyCode) }
                    } else if (visible.requests.isEmpty() && visible.chats.isEmpty()) {
                        item(key = "no-results") {
                            Text("No chats found", modifier = Modifier.fillMaxWidth().padding(32.dp),
                                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHero(
    selfId: String,
    unread: Int,
    height: androidx.compose.ui.unit.Dp,
    onShowMyCode: () -> Unit,
    onAddContact: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val avatarRevision = LocalAvatarRevision.current
    var coverRevision by remember { mutableStateOf(0) }
    var picture by remember(selfId) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(selfId, avatarRevision, coverRevision) {
        picture = HomeCover.load(context, selfId)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && selfId.isNotEmpty()) scope.launch {
            if (HomeCover.choose(context, selfId, uri)) coverRevision++
            else Toast.makeText(context, "That picture could not be read.", Toast.LENGTH_SHORT).show()
        }
    }
    Box(modifier = Modifier.fillMaxWidth().height(height).background(Color(0xFF43534B))) {
        picture?.let { bitmap ->
            Image(bitmap = bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color(0x33000000), Color(0xDD101512)))))
        Row(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box {
                HeroAction(MaunIcons.More, "More options", onClick = { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Choose cover photo") }, enabled = selfId.isNotEmpty(), onClick = {
                        menu = false
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                    DropdownMenuItem(text = { Text("Use profile photo") }, enabled = selfId.isNotEmpty(), onClick = {
                        menu = false
                        scope.launch {
                            HomeCover.useProfile(context, selfId)
                            coverRevision++
                        }
                    })
                    DropdownMenuItem(text = { Text("Settings") }, onClick = { menu = false; onOpenSettings() })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroAction(MaunIcons.Qr, "Show my code", onShowMyCode)
                HeroAction(MaunIcons.AddPerson, "Add contact", onAddContact, primary = true)
            }
        }
        Column(modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 16.dp)) {
            Text("Chats", style = MaterialTheme.typography.displaySmall, color = Color.White, fontWeight = FontWeight.Light)
            Text(if (unread == 0) "Your conversations" else "$unread unread ${if (unread == 1) "message" else "messages"}",
                style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = .9f))
        }
    }
}

@Composable
private fun HeroAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, primary: Boolean = false) {
    Surface(shape = CircleShape, color = if (primary) Color.White else Color.White.copy(alpha = .16f)) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(icon, contentDescription = label, tint = if (primary) Color(0xFF17211B) else Color.White)
        }
    }
}

/** Says so when Maun is not connected. Says nothing when it is: that is the normal state. */
@Composable
private fun ConnectionLine(relay: RelayState, onReconnect: () -> Unit) {
    val colors = LocalStatusColors.current
    // Connecting takes a moment every time the app is opened. That is not
    // worth a line; only say something when it is taking long.
    val settling = relay == RelayState.Connecting || relay == RelayState.Offline || relay is RelayState.Retrying
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(settling) {
        slow = false
        if (settling) {
            delay(CONNECTING_PATIENCE_MILLIS)
            slow = true
        }
    }
    if (settling && !slow) return
    val (color, text) = when (relay) {
        RelayState.Online -> return
        RelayState.Connecting -> MaterialTheme.colorScheme.outline to "Connecting…"
        RelayState.Offline -> MaterialTheme.colorScheme.outline to "Not connected"
        is RelayState.Retrying -> colors.warning to "${relay.reason} Trying again…"
        is RelayState.Rejected -> colors.failed to relay.reason
        is RelayState.LoginNeeded -> colors.warning to "This relay asks you to log in."
        RelayState.Banned -> colors.failed to "This relay no longer accepts this account."
        RelayState.Pending -> colors.warning to "Waiting for the relay's administrator."
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = color, modifier = Modifier.size(8.dp)) {}
            Text(
                text = text,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (relay is RelayState.Rejected) {
                TextButton(onClick = onReconnect) { Text("Try again") }
            }
        }
    }
}

/** How long the app may be connecting before the home screen mentions it. */
private const val CONNECTING_PATIENCE_MILLIS = 3_000L

@Composable
private fun ListHeading(text: String) {
    SectionTitle(text, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp))
}

@Composable
private fun ChatRowItem(row: ChatRow, verified: Boolean, onClick: () -> Unit) {
    val last = row.last
    val unread = last?.unread ?: 0
    val colors = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val accent = if (dark) Color(0xFF22CE62) else colors.primary
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)
            .background(if (unread > 0) { if (dark) Color(0xFF2C2C29) else Color(0xFFEEF6F0) } else Color.Transparent, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).heightIn(min = 76.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(id = row.peer, name = row.contact?.name)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // The name and, right beside it, the administrators' tick: on
                // one line, so the row is no taller than it was without it.
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = row.contact?.name ?: shortId(row.peer),
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (dark) Color(0xFFF3F5F1) else Color(0xFF17211B),
                        fontFamily = if (row.contact == null) FontFamily.Monospace else null,
                        fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // A mark, not a button: a tap anywhere on the row, the
                    // tick included, opens the conversation.
                    VerifiedBadge(verified, explainable = false)
                }
                if (last != null) {
                    Text(
                        text = formatListTime(last.at),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (unread > 0) accent else if (dark) Color(0xFFBFC7BF) else colors.onSurfaceVariant,
                        fontWeight = if (unread > 0) FontWeight.Bold else null,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (last != null && last.outgoing) {
                    // The home screen does not know why a message is stuck; the conversation says.
                    StatusTick(last.status, online = true, stuck = false, tint = colors.onSurfaceVariant)
                }
                Text(
                    text = previewOf(last),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (dark) { if (unread > 0) Color(0xFFF3F5F1) else Color(0xFFBFC7BF) }
                        else if (unread > 0) Color(0xFF17211B) else Color(0xFF5F6B63),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (unread > 0) {
                    Surface(shape = CircleShape, color = accent) {
                        Text(
                            text = if (unread > 99) "99+" else unread.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (dark) Color(0xFF062C18) else colors.onPrimary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NobodyYet(onAddContact: () -> Unit, onShowMyCode: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            MaunIcons.Chat,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.outline,
        )
        Text("Nobody here yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(
            text = "Show your code to someone, or scan theirs. Once you have added each other you can write.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAddContact, modifier = Modifier.widthIn(min = 220.dp)) { Text("Add contact") }
        OutlinedButton(onClick = onShowMyCode, modifier = Modifier.widthIn(min = 220.dp)) { Text("Show my code") }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomePreview() {
    val asha = ContactEntity("ab12".repeat(16), "Asha", verified = true, addedAt = 0)
    val rohan = ContactEntity("cd34".repeat(16), "Rohan", verified = false, addedAt = 0)
    val meera = "ef56".repeat(16)
    MaunTheme {
        HomeScreen(
            relay = RelayState.Connecting,
            lists = HomeLists(
                chats = listOf(
                    ChatRow(asha.id, asha, ChatSummary(asha.id, 2, 0, "Are we still on for today?", false, 0, 0, 2)),
                    ChatRow(rohan.id, rohan, ChatSummary(rohan.id, 3, 0, "See you at six", true, MessageStatus.READ, 0, 0)),
                ),
                requests = listOf(ChatRow(meera, null, ChatSummary(meera, 1, 0, "Hi, it's Meera", false, 0, 0, 1))),
            ),
            delivery = DeliveryUi(pushApp = "Sunup"),
            pushProblem = null,
            onChoosePushApp = {},
            onGooglePush = {},
            onDeliveryChanged = {},
            onShowMyCode = {},
            onAddContact = {},
            onOpenChat = {},
            onReconnect = {},
            onOpenSettings = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EmptyHomePreview() {
    MaunTheme {
        HomeScreen(
            relay = RelayState.Online,
            lists = HomeLists(),
            delivery = DeliveryUi(pushApp = "Sunup"),
            pushProblem = null,
            onChoosePushApp = {},
            onGooglePush = {},
            onDeliveryChanged = {},
            onShowMyCode = {},
            onAddContact = {},
            onOpenChat = {},
            onReconnect = {},
            onOpenSettings = {},
        )
    }
}
