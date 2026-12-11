package org.maun.messenger.screens

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import java.util.Base64
import org.maun.messenger.Attachment
import org.maun.messenger.ui.BannedScreen
import org.maun.messenger.ui.FileActions
import org.maun.messenger.crypto.ContactCode
import org.maun.messenger.ui.LoginScreen
import org.maun.messenger.ui.LoginUi
import org.maun.messenger.ui.MyCodeScreen
import org.maun.messenger.ui.CallActions
import org.maun.messenger.ui.CallScreen
import org.maun.messenger.ui.PendingScreen
import org.maun.messenger.ui.RecordingBar
import org.maun.messenger.webrtc.AudioRoute
import org.maun.messenger.webrtc.CallUi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.maun.messenger.ui.SettingUpScreen
import org.maun.messenger.voice.VoiceState
import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.maun.messenger.data.ChatSummary
import org.maun.messenger.data.ContactEntity
import org.maun.messenger.data.MessageEntity
import org.maun.messenger.data.MessageKind
import org.maun.messenger.data.MessageStatus
import org.maun.messenger.data.Reactions
import org.maun.messenger.network.RelayState
import org.maun.messenger.ui.ChatRow
import org.maun.messenger.ui.ChatScreen
import org.maun.messenger.ui.ContactScreen
import org.maun.messenger.ui.VerificationScreen
import org.maun.messenger.ui.DeliveryUi
import org.maun.messenger.ui.HomeLists
import org.maun.messenger.ui.HomeScreen
import org.maun.messenger.ui.LockScreen
import org.maun.messenger.ui.LiveActions
import org.maun.messenger.ui.LiveLocationRow
import org.maun.messenger.Place
import org.maun.messenger.LiveShare
import org.maun.messenger.ui.MaunTheme
import org.maun.messenger.ui.PermissionSetupState
import org.maun.messenger.ui.PermissionsScreen
import org.maun.messenger.ui.PrivacyUi
import org.maun.messenger.Messenger
import org.maun.messenger.ui.ProfileScreen
import org.maun.messenger.ui.ForwardPicker
import org.maun.messenger.ui.SelectionBar
import org.maun.messenger.ui.UpdateDialog
import org.maun.messenger.updates.PublishedRelease
import org.maun.messenger.updates.UpdateState
import org.maun.messenger.ui.SettingsScreen
import org.maun.messenger.ui.SignedOutScreen
import org.maun.messenger.ui.SoundChoices
import org.maun.messenger.SoundSettings
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws the main screens with made-up people and saves each as a picture
 * under build/screens, so that a change to the look can be seen without a
 * phone. Nothing is compared and nothing can fail on looks alone.
 *
 * Not part of the normal test run. Ask for it:
 *
 *     ./gradlew :app:testDebugUnitTest -Pmaun.screens=true
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// A plain Application: the real one would start background work nobody needs here.
@Config(application = Application::class, qualifiers = "w360dp-h760dp-xhdpi")
class ScreensTest {

    private val asha = ContactEntity("ab12".repeat(16), "Asha", verified = true, addedAt = 0)
    private val rohan = ContactEntity("cd34".repeat(16), "Rohan Mehta", verified = false, addedAt = 0)
    private val zoya = ContactEntity("9a7c".repeat(16), "Zoya", verified = true, addedAt = 0)
    private val stranger = "ef56".repeat(16)

    private val now = System.currentTimeMillis()
    private val minute = 60_000L
    private val day = 24 * 60 * minute

    private fun shoot(name: String, content: @Composable () -> Unit) {
        captureRoboImage("build/screens/$name.png") { MaunTheme(content) }
    }

    private fun summary(peer: String, text: String, outgoing: Boolean, status: Int, ago: Long, unread: Int = 0) =
        ChatSummary(peer, seq = 1, kind = MessageKind.TEXT, text = text, outgoing = outgoing, status = status, at = now - ago, unread = unread)

    @Composable
    private fun Home(relay: RelayState = RelayState.Online, delivery: DeliveryUi = DeliveryUi(pushApp = "Google's push service", google = true), showHero: Boolean = false) {
        HomeScreen(
            relay = relay,
            lists = HomeLists(
                chats = listOf(
                    ChatRow(asha.id, asha, summary(asha.id, "Are we still on for today?", false, 0, 2 * minute, unread = 2)),
                    ChatRow(rohan.id, rohan, summary(rohan.id, "See you at six", true, MessageStatus.READ, 50 * minute)),
                    ChatRow(zoya.id, zoya, summary(zoya.id, "Sent you the address, it is the second gate after the bridge", true, MessageStatus.SENT, day)),
                    ChatRow("77aa".repeat(16), ContactEntity("77aa".repeat(16), "Imran", true, 0), null),
                ),
                requests = listOf(ChatRow(stranger, null, summary(stranger, "Hi, it's Meera from the workshop", false, 0, 3 * day, unread = 1))),
            ),
            delivery = delivery,
            pushProblem = null,
            onChoosePushApp = {},
            onGooglePush = {},
            onDeliveryChanged = {},
            onShowMyCode = {},
            onAddContact = {},
            onOpenChat = {},
            onReconnect = {},
            onOpenSettings = {},
            verified = setOf(asha.id, zoya.id),
            showHero = showHero,
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun homeNarrowDark() = shoot("home-narrow-dark") { Home() }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun homeNarrowLargeText() = shoot("home-narrow-large-text") {
        val density = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1.5f),
        ) { Home() }
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun homeHeroNarrowDark() = shoot("home-hero-narrow-dark") { Home(showHero = true) }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun callHistoryNarrowDark() = shoot("call-history-narrow-dark") {
        org.maun.messenger.ui.CallHistoryScreen(
            records = listOf(org.maun.messenger.data.CallRecord("call", asha.id, incoming = true, video = false,
                startedAt = now, finished = true, missed = true, result = "Missed call")),
            contacts = listOf(asha), verified = setOf(asha.id), onChats = {}, onCall = { _, _ -> },
        )
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun callHistoryNarrowLargeText() = shoot("call-history-narrow-large-text") {
        val density = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1.5f),
        ) {
            org.maun.messenger.ui.CallHistoryScreen(
                records = listOf(org.maun.messenger.data.CallRecord("call", asha.id, incoming = false, video = true,
                    startedAt = now, finished = true, answered = true, result = "Call ended", durationMillis = 65000)),
                contacts = listOf(asha), verified = setOf(asha.id), onChats = {}, onCall = { _, _ -> },
            )
        }
    }

    private fun message(
        seq: Long,
        outgoing: Boolean,
        text: String,
        ago: Long,
        status: Int = MessageStatus.READ,
        kind: Int = MessageKind.TEXT,
        replyTo: String? = null,
    ) = MessageEntity(
        seq = seq,
        peer = asha.id,
        id = "m$seq",
        outgoing = outgoing,
        kind = kind,
        text = text,
        at = now - ago,
        status = status,
        replyTo = replyTo,
    )

    @Composable
    private fun Chat(
        contactName: String? = asha.name,
        waiting: String? = null,
        reactions: Map<String, Reactions> = emptyMap(),
        /** The newest message answers the one before it. */
        replying: Boolean = false,
        /** Messages already picked out, as a long press would leave them. */
        selected: Set<Long> = emptySet(),
    ) {
        ChatScreen(
            startSelected = selected,
            peerId = asha.id,
            contactName = contactName,
            contactUsername = "asha_k",
            onCall = {},
            peerVerified = true,
            reactions = reactions,
            // Newest first.
            messages = listOfNotNull(
                if (replying) message(10, true, "Six it is, see you there", 0, MessageStatus.SENT, replyTo = "m6") else null,
                message(9, true, "Leaving now", 1 * minute, MessageStatus.PENDING),
                message(8, true, "See you at six", 2 * minute, MessageStatus.SENT),
                message(7, true, "Yes! I booked the table by the window, the one you liked last time. The menu is at https://maun.example.org/menu?table=12 if you want to look.", 3 * minute, MessageStatus.DELIVERED),
                message(6, false, "Are we still on for today? https://example.org/a and https://example.org/b", 5 * minute),
                message(5, false, "Good morning", 6 * minute),
                message(4, true, "Sleep well", day + 10 * minute),
                message(3, false, "", day + 12 * minute, kind = MessageKind.UNREADABLE),
                message(2, false, "That was a long day. Talk tomorrow?", day + 15 * minute),
                message(1, true, "Hello", day + 20 * minute),
            ),
            hasOlder = false,
            waiting = waiting,
            relay = RelayState.Online,
            onSend = { _, _ -> },
            onSeen = {},
            onLoadOlder = {},
            onDelete = {},
            onBack = {},
            onOpenDetails = {},
            onAccept = {},
            onBlock = {},
        )
    }

    @Composable
    private fun Settings(
        sounds: SoundChoices = SoundChoices(),
        update: UpdateState = UpdateState.Idle,
        section: String = "",
    ) {
        SettingsScreen(
            section = section,
            selfId = asha.id,
            sounds = sounds,
            update = update,
            version = "0.23.0",
            relay = RelayState.Online,
            delivery = DeliveryUi(pushApp = "Google's push service", google = true),
            privacy = PrivacyUi(appLock = true),
            blockedCount = 2,
            onNotificationsChanged = {},
            onAppLock = {},
            onBlockScreenshots = {},
            onOpenBlocked = {},
            onBack = {},
        )
    }

    @Composable
    private fun Contact(contact: ContactEntity, ticked: Boolean = true) {
        ContactScreen(
            contact = contact,
            ticked = ticked,
            onBack = {},
            onRename = {},
            onRemove = {},
            onBlock = {},
            onCall = {},
            onOpenEncryption = {},
        )
    }

    @Composable
    private fun Verification(contact: ContactEntity) {
        VerificationScreen(
            contact = contact,
            safetyNumber = "12345 67890 12345 67890\n12345 67890 12345 67890\n12345 67890 12345 67890",
            onBack = {},
            onChecked = {},
        )
    }

    @Test
    fun home() = shoot("home") { Home() }

    @Test
    @Config(qualifiers = "+night")
    fun homeDark() = shoot("home-dark") { Home() }

    @Test
    fun homeNeedingAttention() = shoot("home-attention") {
        Home(relay = RelayState.Connecting, delivery = DeliveryUi(notificationsAllowed = false, googleOffered = true))
    }

    @Test
    fun homeEmpty() = shoot("home-empty") {
        HomeScreen(
            relay = RelayState.Online,
            lists = HomeLists(),
            delivery = DeliveryUi(pushApp = "Google's push service", google = true),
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

    @Test
    fun chat() = shoot("chat") { Chat() }

    @Test
    @Config(qualifiers = "+night")
    fun chatDark() = shoot("chat-dark") { Chat() }

    @Test
    fun chatStuck() = shoot("chat-stuck") { Chat(waiting = "Their mailbox is full until they come online.") }

    @Test
    fun messageRequest() = shoot("chat-request") { Chat(contactName = null) }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-mdpi")
    fun chatOnATablet() = shoot("chat-tablet") { Chat() }

    // ---- Files ---------------------------------------------------------------

    private fun attachment(name: String, mime: String, size: Long, state: Int, key: String = "ab".repeat(32)) =
        Attachment(key, Base64.getEncoder().encodeToString(ByteArray(32)), name, mime, size, state)

    private fun fileMessage(seq: Long, outgoing: Boolean, file: Attachment, ago: Long, status: Int = MessageStatus.READ) =
        MessageEntity(seq = seq, peer = asha.id, id = "f$seq", outgoing = outgoing, kind = MessageKind.FILE, text = file.toLocal(), at = now - ago, status = status)

    /** A stand-in for a photo: nothing is decrypted when a screen is only drawn. */
    private fun picture(): Bitmap {
        val bitmap = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, 640f, 480f, 0xFF2F6B55.toInt(), 0xFFE7B76B.toInt(), Shader.TileMode.CLAMP)
        }
        Canvas(bitmap).drawRect(0f, 0f, 640f, 480f, paint)
        return bitmap
    }

    @Composable
    private fun ChatWithFiles() {
        val photo = picture()
        ChatScreen(
            peerId = asha.id,
            contactName = asha.name,
            // Newest first.
            messages = listOf(
                fileMessage(7, true, attachment("Budget 2026.xlsx", "application/vnd.ms-excel", 1_840_000, Attachment.UPLOADING, key = ""), minute, MessageStatus.PENDING),
                fileMessage(6, true, attachment("Lease.pdf", "application/pdf", 9_300_000, Attachment.FAILED, key = ""), 2 * minute, MessageStatus.PENDING),
                fileMessage(5, false, attachment("Old video.mp4", "video/mp4", 24_100_000, Attachment.GONE), 3 * minute),
                fileMessage(4, false, attachment("Tickets.pdf", "application/pdf", 412_000, Attachment.READY), 4 * minute),
                fileMessage(3, false, attachment("Route map with a rather long name for a file.gpx", "application/gpx+xml", 86_000, Attachment.REMOTE), 5 * minute),
                message(2, true, "Here is the view from the window", 6 * minute),
                fileMessage(1, true, attachment("IMG_2041.jpg", "image/jpeg", 2_600_000, Attachment.READY), 7 * minute),
            ),
            hasOlder = false,
            waiting = null,
            relay = RelayState.Online,
            files = FileActions(progress = mapOf(7L to 0.62f), loadImage = { seq, _, _ -> if (seq == 1L) photo else null }),
            onSend = { _, _ -> },
            onSeen = {},
            onLoadOlder = {},
            onDelete = {},
            onBack = {},
            onOpenDetails = {},
            onAccept = {},
            onBlock = {},
        )
    }

    @Test
    fun chatAfterAMove() = shoot("chat-moved") {
        ChatScreen(
            peerId = asha.id,
            contactName = asha.name,
            // Newest first.
            messages = listOf(
                message(4, false, "Yes, new phone. Everything from before is gone here.", 2 * minute),
                message(3, true, "Is this still you?", 3 * minute),
                MessageEntity(
                    seq = 2, peer = asha.id, id = "n2", outgoing = false, kind = MessageKind.NOTICE, at = now - 4 * minute,
                    text = "Asha set up Maun again. Messages now go to the new setup, and the safety number has changed.",
                ),
                message(1, true, "See you at six", 3 * 60 * minute),
            ),
            hasOlder = false,
            waiting = null,
            relay = RelayState.Online,
            onSend = { _, _ -> },
            onSeen = {},
            onLoadOlder = {},
            onDelete = {},
            onBack = {},
            onOpenDetails = {},
            onAccept = {},
            onBlock = {},
        )
    }

    @Composable
    private fun ChatWithVoice() {
        fun voice(millis: Long, state: Int, key: String = "ab".repeat(32)) =
            attachment("Voice message.ogg", Attachment.VOICE_MIME, millis * 3, state, key).copy(duration = millis)
        ChatScreen(
            peerId = asha.id,
            contactName = asha.name,
            // Newest first.
            messages = listOf(
                fileMessage(5, true, voice(8_000, Attachment.UPLOADING, key = ""), minute, MessageStatus.PENDING),
                fileMessage(4, false, voice(95_000, Attachment.REMOTE), 2 * minute),
                fileMessage(3, false, voice(42_000, Attachment.READY), 3 * minute),
                message(2, false, "Listen to this", 4 * minute),
                fileMessage(1, true, voice(17_000, Attachment.READY), 5 * minute),
            ),
            hasOlder = false,
            waiting = null,
            relay = RelayState.Online,
            files = FileActions(progress = mapOf(5L to 0.4f), voice = VoiceState(seq = 3, playing = true, positionMillis = 15_000, durationMillis = 42_000)),
            onSend = { _, _ -> },
            onSeen = {},
            onLoadOlder = {},
            onDelete = {},
            onBack = {},
            onOpenDetails = {},
            onAccept = {},
            onBlock = {},
        )
    }

    @Test
    fun chatWithVoice() = shoot("chat-voice") { ChatWithVoice() }

    @Test
    @Config(qualifiers = "+night")
    fun chatWithVoiceDark() = shoot("chat-voice-dark") { ChatWithVoice() }

    @Test
    fun recording() = shoot("recording") {
        // The bar that takes the place of the message field while a voice message is recorded.
        val levels = List(44) { i -> ((i * 37) % 11) / 10f * if (i % 7 == 0) 0.2f else 1f }
        // On the app's background, as it stands under a conversation.
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(verticalArrangement = Arrangement.Bottom) {
                RecordingBar(elapsedMillis = 7_000, levels = levels, paused = false, onDelete = {}, onPause = {}, onSend = {})
                RecordingBar(elapsedMillis = 83_000, levels = levels, paused = true, onDelete = {}, onPause = {}, onSend = {})
            }
        }
    }

    private fun call(
        incoming: Boolean,
        phase: CallUi.Phase,
        connectedAt: Long = 0,
        muted: Boolean = false,
        route: AudioRoute = AudioRoute.Earpiece,
        routes: List<AudioRoute> = listOf(AudioRoute.Earpiece, AudioRoute.Speaker),
        ended: String? = null,
        video: Boolean = false,
    ) = CallUi(asha.id, incoming, phase, connectedAt, muted, route, routes, ended, video, canVideo = true)

    @Composable
    private fun Call(call: CallUi, verified: Boolean = false) {
        CallScreen(call = call, name = asha.name, actions = CallActions(), verified = verified, now = { 1_000_000 })
    }

    // The bar a long press puts where the contact's name was: the count, and
    // the actions that fit what is picked out, as icons, so nothing wraps.
    @Test
    fun selectionBar() = shoot("selection-bar") {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Top) {
                SelectionBar(
                    picked = listOf(message(6, false, "Are we still on for today?", 5 * minute)),
                    onCopy = {},
                    onSave = {},
                    onDelete = {},
                    onClose = {},
                )
            }
        }
    }

    // One message picked out: the emoji bar hangs at that message, and the
    // toolbar is where the header was.
    @Test
    fun chatSelecting() = shoot("chat-selection") { Chat(selected = setOf(8)) }

    // Several picked out: one count, one set of actions, nothing wrapped.
    @Test
    fun chatSelectingMany() = shoot("chat-selection-many") { Chat(selected = setOf(8, 7, 6)) }


    // A message that answers an earlier one: the quote comes from this phone's
    // own copy, so nothing extra is sent to draw it.
    @Test
    fun chatReplying() = shoot("chat-reply") { Chat(replying = true) }

    // Forwarding asks who, by name, leaving out the conversation the message is
    // already in.
    @Test
    fun forwardPicker() = shoot("forward-picker") {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ForwardPicker(
                contacts = listOf(asha, rohan, zoya),
                count = 2,
                onPick = {},
                onDismiss = {},
            )
        }
    }

    @Test
    fun chatWithReactions() = shoot("chat-reactions") {
        Chat(
            reactions = mapOf(
                "m8" to Reactions(mine = "\uD83D\uDC4D", theirs = "\u2764\uFE0F"),
                "m7" to Reactions(theirs = "\uD83D\uDE02"),
                "m6" to Reactions(mine = "\uD83D\uDE4F"),
            ),
        )
    }

    @Test
    fun callIncoming() = shoot("call-incoming") { Call(call(incoming = true, phase = CallUi.Phase.Ringing)) }

    @Test
    @Config(qualifiers = "+night")
    fun callActive() = shoot("call-active-dark") {
        Call(call(incoming = false, phase = CallUi.Phase.Active, connectedAt = 1_000_000 - 154_000, muted = true))
    }

    // The pictures of a video call cannot be drawn here; what can is the screen that asks to take one.
    @Test
    fun callIncomingVideo() = shoot("call-incoming-video") { Call(call(incoming = true, phase = CallUi.Phase.Ringing, video = true)) }

    // The administrators' tick is on the call screen too, beside the name, for
    // an account that has one.
    @Test
    fun callIncomingVerified() = shoot("call-incoming-verified") {
        Call(call(incoming = true, phase = CallUi.Phase.Ringing), verified = true)
    }

    @Test
    @Config(qualifiers = "+night")
    fun callActiveVerifiedDark() = shoot("call-active-verified-dark") {
        Call(
            call(incoming = false, phase = CallUi.Phase.Active, connectedAt = 1_000_000 - 41_000),
            verified = true,
        )
    }

    @Test
    fun callOutgoing() = shoot("call-outgoing") { Call(call(incoming = false, phase = CallUi.Phase.Ringing, route = AudioRoute.Speaker)) }

    @Test
    fun callWithHeadset() = shoot("call-bluetooth") {
        val everything = listOf(AudioRoute.Earpiece, AudioRoute.Speaker, AudioRoute.Bluetooth)
        Call(call(incoming = true, phase = CallUi.Phase.Active, connectedAt = 1_000_000 - 61_000, route = AudioRoute.Bluetooth, routes = everything))
    }

    @Test
    fun callEnded() = shoot("call-ended") { Call(call(incoming = false, phase = CallUi.Phase.Ended, ended = "No answer")) }

    @Test
    fun settingUpFailed() = shoot("setting-up-failed") {
        SettingUpScreen(problem = "Could not reach the relay: no route to host", working = false, onRetry = {}, onChooseServer = {})
    }

    @Test
    fun chatWithFiles() = shoot("chat-files") { ChatWithFiles() }

    @Test
    @Config(qualifiers = "+night")
    fun chatWithFilesDark() = shoot("chat-files-dark") { ChatWithFiles() }

    // ---- A member-only relay ---------------------------------------------------

    // Still needed to build a Maun ID for a picture; nowhere on the screen.
    private val relayName = "maun.example.workers.dev"

    @Composable
    private fun Login(ui: LoginUi, checking: Boolean = false) {
        LoginScreen(ui, checking, onEmail = {}, onCode = {}, onUsername = {}, onStartOver = {})
    }

    @Test
    fun login() = shoot("login") { Login(LoginUi()) }

    @Test
    fun loginCode() = shoot("login-code") { Login(LoginUi(LoginUi.Step.Code, "asha@example.com")) }

    @Test
    @Config(qualifiers = "+night")
    fun loginCodeWrong() = shoot("login-code-wrong-dark") {
        Login(LoginUi(LoginUi.Step.Code, "asha@example.com", problem = "That code is not right."))
    }

    @Test
    fun loginUsername() = shoot("login-username") {
        Login(LoginUi(LoginUi.Step.Username, "asha@example.com", problem = "Somebody already has that username."))
    }

    @Test
    fun pending() = shoot("pending") { PendingScreen("asha", checking = false, onCheckAgain = {}) }

    @Test
    fun myCodeWithUsername() = shoot("my-code-member") {
        MyCodeScreen(code = ContactCode(asha.id, relayName), onBack = {}, username = "asha")
    }

    @Test
    fun banned() = shoot("banned") { BannedScreen(onCheckAgain = {}) }

    @Test
    fun settings() = shoot("settings") { Settings() }

    // ---- The update check ------------------------------------------------------

    private val newer = PublishedRelease(
        versionName = "0.25.0",
        versionCode = 30,
        notes = "Calls ring on the locked screen again.\nSmaller download.\nFixes to the chat list.",
        apkUrl = "https://example.org/maun-0.25.0-30-arm64-v8a.apk",
    )

    @Composable
    private fun Update(state: UpdateState) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            UpdateDialog(
                state = state,
                installed = "Maun 0.24.0",
                onDownload = {},
                onInstall = {},
                onDismiss = {},
            )
        }
    }

    @Test
    fun updateUpToDate() = shoot("update-uptodate") { Update(UpdateState.UpToDate("0.24.0")) }

    @Test
    fun updateAvailable() = shoot("update-available") { Update(UpdateState.Available(newer)) }

    @Test
    fun updateDownloading() = shoot("update-downloading") { Update(UpdateState.Downloading(newer, 0.42f)) }

    @Test
    fun updateReady() = shoot("update-ready") { Update(UpdateState.ReadyToInstall(newer)) }

    @Test
    fun updateInstalling() = shoot("update-installing") { Update(UpdateState.Installing(newer)) }

    @Test
    fun updateOffline() = shoot("update-offline") {
        Update(UpdateState.Failed("Could not reach GitHub. Check the connection and try again."))
    }

    // The row in Settings says which of those it is, without opening anything.
    @Test
    fun settingsWithAnUpdate() = shoot("settings-update-row") {
        Settings(update = UpdateState.Available(newer))
    }

    // ---- A narrow phone ---------------------------------------------------------
    // The smallest width Maun is expected on: nothing may wrap, clip or overlap.

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun narrowSelection() = shoot("narrow-chat-selection") { Chat(selected = setOf(8)) }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun narrowSelectionMany() = shoot("narrow-chat-selection-many") { Chat(selected = setOf(8, 7, 6)) }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun narrowSettings() = shoot("narrow-settings") { Settings() }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun narrowLogin() = shoot("narrow-login") { Login(LoginUi()) }

    @Test
    @Config(qualifiers = "+night")
    fun settingsDark() = shoot("settings-dark") { Settings() }

    @Test
    // A taller screen so that the whole page, including Message sounds, is in one picture.
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun settingsOnATallScreen() = shoot("settings-tall") { Settings() }

    @Test
    // Tall enough for About, the last group, and the note it opens.
    @Config(qualifiers = "w360dp-h2100dp-xhdpi")
    fun settingsAbout() = shoot("settings-about") { Settings() }

    @Test
    @Config(qualifiers = "w320dp-h640dp-night-xhdpi")
    fun settingsPrivacyNarrowDark() = shoot("settings-privacy-narrow-dark") { Settings(section = "Privacy & Security") }

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun settingsChatsNarrow() = shoot("settings-chats-narrow") { Settings(section = "Chat Settings") }

    @Test
    fun settingsSoundsSilent() = shoot("settings-sounds-silent") {
        Settings(
            section = "Notifications & Sounds",
            sounds = SoundChoices(
                sent = SoundSettings.SENT_SILENT,
                incoming = SoundSettings.INCOMING_SILENT,
            ),
        )
    }

    @Test
    fun settingsSoundsPhone() = shoot("settings-sounds-phone") {
        Settings(
            section = "Notifications & Sounds",
            sounds = SoundChoices(
                sent = SoundSettings.SENT_MAUN,
                incoming = SoundSettings.INCOMING_SYSTEM,
            ),
        )
    }

    @Composable
    private fun Profile(hasPhoto: Boolean = false) {
        ProfileScreen(
            code = asha.id,
            username = "asha",
            memberEmail = "asha@example.com",
            onPhoto = {},
            onRemovePhoto = {},
            sharingPending = !hasPhoto,
            onShowCode = {},
            onBack = {},
            recovery = Messenger.RecoveryUi(on = true, at = 1),
            onLogOut = {},
        )
    }

    @Test
    // Tall enough for the whole page, including Log out, in one picture.
    @Config(qualifiers = "w360dp-h1500dp-xhdpi")
    fun profile() = shoot("profile") { Profile() }

    @Test
    fun loginExistingAccount() = shoot("login-existing") {
        LoginScreen(
            ui = LoginUi(step = LoginUi.Step.Existing, email = "asha@example.com", existing = LoginUi.Existing("ab12".repeat(16), "asha", true)),
            checking = false,
            onEmail = {}, onCode = {}, onUsername = {}, onStartOver = {},
            onRestore = {}, onStartNewIdentity = {},
        )
    }

    @Test
    fun loginWithoutABackup() = shoot("login-no-backup") {
        LoginScreen(
            ui = LoginUi(step = LoginUi.Step.Existing, email = "asha@example.com", existing = LoginUi.Existing("ab12".repeat(16), "asha", false)),
            checking = false,
            onEmail = {}, onCode = {}, onUsername = {}, onStartOver = {},
            onRestore = {}, onStartNewIdentity = {},
        )
    }

    @Test
    fun signedOut() = shoot("signed-out") {
        SignedOutScreen(username = "asha", onLogIn = {})
    }

    @Test
    fun contact() = shoot("contact") { Contact(rohan, ticked = false) }

    @Test
    fun contactTicked() = shoot("contact-ticked") { Contact(zoya) }

    @Test
    @Config(qualifiers = "+night")
    fun contactChecked() = shoot("contact-checked-dark") { Contact(asha) }

    @Test
    fun verification() = shoot("verification") { Verification(rohan) }

    @Test
    @Config(qualifiers = "+night")
    fun verificationChecked() = shoot("verification-checked-dark") { Verification(asha) }

    @Test
    fun locked() = shoot("locked") { LockScreen(onShown = {}, onUnlock = {}) }

    /**
     * The two ways of saying where you are, on a phone. A place sent once is a
     * preview and nothing else: no button, and a small map in the corner that
     * says a tap opens it. A share is a card with one thing to do about it.
     */
    @Composable
    private fun LocationCards() {
        val sent = Place.of(22.34739, 87.96799, 1.0, now - 13 * minute, "Anantapur, Shyampur - II, Howrah, 711301")!!
        val bare = Place.of(22.36523, 87.99999, 146.0, now - 223 * minute)!!
        val share = LiveShare("3f2c".repeat(8), "ab".repeat(32), minutes = 15, until = now + 12 * minute)
        val watched = LiveShare("9a1b".repeat(8), "cd".repeat(32), minutes = 60, until = now + 40 * minute, state = LiveShare.WATCHING)
        val live = LiveActions()
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiveLocationRow(message(4, false, sent.toLocal(), 13 * minute, kind = MessageKind.LOCATION), name = "Asha", live = live)
                LiveLocationRow(message(3, true, sent.toLocal(), 13 * minute, kind = MessageKind.LOCATION), name = "Asha", live = live)
                LiveLocationRow(message(2, true, bare.toLocal(), 223 * minute, kind = MessageKind.LOCATION), name = "Asha", live = live)
                LiveLocationRow(message(1, false, share.toLocal(), 1 * minute, kind = MessageKind.LOCATION), name = "Asha", live = live)
                LiveLocationRow(message(5, true, watched.toLocal(), 1 * minute, kind = MessageKind.LOCATION), name = "Asha", live = live)
            }
        }
    }

    @Test
    fun locationCards() = shoot("chat-location") { LocationCards() }

    @Test
    @Config(qualifiers = "+night")
    fun locationCardsDark() = shoot("chat-location-dark") { LocationCards() }

    @Test
    fun permissionsSetup() = shoot("permissions") {
        PermissionsScreen(
            onContinue = {},
            initialState = PermissionSetupState(
                notifications = true,
                microphone = false,
                camera = false,
                fullScreenCalls = false,
            ),
        )
    }
}
