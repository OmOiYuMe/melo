/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.presentation.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import `in`.melo.MeloModel
import `in`.melo.R
import `in`.melo.presentation.components.MeloBottomSheet
import `in`.melo.presentation.components.MeloButton
import `in`.melo.presentation.components.MeloButtonSize
import `in`.melo.presentation.components.MeloButtonStyle
import `in`.melo.presentation.components.MeloGroupedList
import `in`.melo.presentation.components.MeloTextField
import `in`.melo.presentation.components.SmartImage
import `in`.melo.presentation.icons.MeloIcons
import `in`.melo.presentation.icons.meloPainter
import `in`.melo.together.RoomInvite
import `in`.melo.together.RoomListing
import `in`.melo.together.RoomPreview
import `in`.melo.together.RoomTrack
import `in`.melo.together.Together
import `in`.melo.together.artwork
import `in`.melo.together.TogetherInvite
import `in`.melo.together.TogetherNfc
import `in`.melo.ui.glass.MeloSwitch
import `in`.melo.ui.theme.MeloLayout
import `in`.melo.ui.theme.controlFill
import `in`.melo.ui.theme.label
import `in`.melo.ui.theme.secondaryLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Opens and closes the Together sheet from anywhere: a top bar, the player, a link. */
object TogetherUi {
    private val mutableOpen = MutableStateFlow(false)
    val open = mutableOpen.asStateFlow()
    fun show() { mutableOpen.value = true }
    fun hide() { mutableOpen.value = false }
}

/**
 * The Together sheet, hosted once at the root of the app. It opens from the top bar and the player,
 * and on its own when a room link or a tap arrives, to ask before joining.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TogetherHost(model: MeloModel) {
    val open by TogetherUi.open.collectAsState()
    val invite by TogetherInvite.pending.collectAsState()
    LaunchedEffect(invite) { if (invite != null) TogetherUi.show() }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        Together.ended.collect { reason ->
            val text = when (reason) {
                Together.EndReason.ENDED -> R.string.together_room_ended
                Together.EndReason.REMOVED -> R.string.together_removed
                Together.EndReason.GONE -> R.string.together_room_gone
            }
            android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    if (open) {
        MeloBottomSheet(onDismissRequest = { TogetherUi.hide(); TogetherInvite.handled() }) {
            TogetherSheetContent(model)
        }
    }
}

@Composable
private fun ColumnScope.TogetherSheetContent(model: MeloModel) {
    val room by Together.state.collectAsState()
    val invite by TogetherInvite.pending.collectAsState()
    // Fully open, the sheet would reach under the status bar and the clock would sit on the title.
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
    Column(
        Modifier.fillMaxWidth().heightIn(max = maxHeight - statusBar - MeloLayout.Space6).verticalScroll(rememberScrollState())
            .padding(horizontal = MeloLayout.PageGutter).padding(bottom = MeloLayout.Space6),
        verticalArrangement = Arrangement.spacedBy(MeloLayout.Space4),
    ) {
        val pending = invite
        AnimatedContent(
            targetState = when {
                pending != null && !(room.code == pending.code.uppercase() && room.inRoom) -> 0
                room.inRoom -> 1
                else -> 2
            },
            label = "togetherPage",
        ) { page ->
            Column(verticalArrangement = Arrangement.spacedBy(MeloLayout.Space4)) {
                when (page) {
                    0 -> pending?.let { JoinInvite(it) }
                    1 -> RoomPage(model, room)
                    else -> StartPage()
                }
            }
        }
    }
    }
}

// ------------------------------------------------------------------------------------- start --

@Composable
private fun StartPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var nickname by rememberSaveable { mutableStateOf(Together.nickname()) }
    var roomName by rememberSaveable { mutableStateOf("") }
    var discoverable by rememberSaveable { mutableStateOf(false) }
    var guestsQueue by rememberSaveable { mutableStateOf(true) }
    var size by rememberSaveable { mutableStateOf(Together.DEFAULT_SIZE) }
    var code by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf(Together.server()) }
    var showServer by rememberSaveable { mutableStateOf(Together.server().isBlank()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val rooms = remember { mutableStateListOf<RoomListing>() }
    val displayName = nickname.ifBlank { Together.displayName() }
    val defaultRoomName = stringResource(R.string.together_default_room_name, displayName)

    suspend fun refreshRooms() {
        Together.discoverable().onSuccess { rooms.clear(); rooms.addAll(it) }
    }
    LaunchedEffect(Unit) { refreshRooms() }
    ListenForTaps()

    Hero(title = stringResource(R.string.together_title), subtitle = stringResource(R.string.together_intro))

    // Start a room.
    Section(stringResource(R.string.together_start_title)) {
        MeloTextField(
            value = roomName, onValueChange = { roomName = it.take(Together.MAX_ROOM_NAME) },
            singleLine = true, placeholder = { Text(defaultRoomName) },
            label = { Text(stringResource(R.string.together_room_name)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        MeloGroupedList {
            ToggleRow(stringResource(R.string.together_discoverable), stringResource(R.string.together_discoverable_note), discoverable) { discoverable = it }
            ToggleRow(stringResource(R.string.together_guests_queue), stringResource(R.string.together_guests_queue_note), guestsQueue) { guestsQueue = it }
            SizeRow(size, Together.MIN_SIZE) { size = it }
        }
        MeloButton(
            text = stringResource(R.string.together_start),
            icon = null,
            leadingContent = { Icon(meloPainter(R.drawable.rounded_group_24), null, Modifier.size(MeloLayout.IconMedium)) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true; error = null
                Together.setNickname(nickname)
                scope.launch {
                    Together.create(roomName.ifBlank { defaultRoomName }, discoverable, guestsQueue, size)
                        .onFailure { error = it.message ?: context.getString(R.string.together_unreachable) }
                    busy = false
                }
            },
        )
    }

    // Join one.
    Section(stringResource(R.string.together_join_title), subtitle = stringResource(R.string.together_join_note)) {
        MeloTextField(
            value = code, onValueChange = { code = it.take(400) }, singleLine = true,
            placeholder = { Text(stringResource(R.string.together_code_hint)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { TogetherInvite.parse(code)?.let(TogetherInvite::offer) }),
            isError = code.isNotBlank() && TogetherInvite.parse(code) == null && code.length >= TogetherInvite.CODE_LENGTH,
            modifier = Modifier.fillMaxWidth(),
        )
        MeloButton(
            text = stringResource(R.string.together_join),
            style = MeloButtonStyle.Tonal,
            enabled = TogetherInvite.parse(code) != null,
            modifier = Modifier.fillMaxWidth(),
            onClick = { TogetherInvite.parse(code)?.let(TogetherInvite::offer) },
        )
    }

    if (rooms.isNotEmpty()) {
        Section(stringResource(R.string.together_open_rooms)) {
            MeloGroupedList {
                rooms.forEach { listing ->
                    RoomListingRow(listing) { TogetherInvite.offer(RoomInvite(listing.code)) }
                }
            }
        }
    }

    // Who you are, and where rooms live.
    Section(stringResource(R.string.together_you)) {
        MeloTextField(
            value = nickname, onValueChange = { nickname = it.take(40); Together.setNickname(nickname) }, singleLine = true,
            placeholder = { Text(Together.displayName()) },
            label = { Text(stringResource(R.string.together_your_name)) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (showServer) {
            MeloTextField(
                value = server,
                onValueChange = { server = it.trim(); if (Together.setServer(server)) scope.launch { refreshRooms() } },
                singleLine = true, placeholder = { Text("https://") },
                label = { Text(stringResource(R.string.together_server)) },
                supportingText = { Text(stringResource(R.string.together_server_note)) },
                isError = server.isNotBlank() && TogetherInvite.sanitizeServer(server) == null,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(
                stringResource(R.string.together_change_server),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(MeloLayout.PillShape).clickable { showServer = true }.padding(MeloLayout.Space2),
            )
        }
    }
    error?.let { ErrorNote(it) }
}

@Composable
private fun JoinInvite(invite: RoomInvite) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember(invite) { mutableStateOf<RoomPreview?>(null) }
    var failed by remember(invite) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // Asked once, before the first room: without it the others see the phone's model.
    val askName = remember { Together.needsName() }
    var name by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(invite) {
        Together.preview(invite).onSuccess { preview = it }.onFailure { failed = it.message }
    }
    Hero(
        title = preview?.name?.takeIf(String::isNotBlank) ?: stringResource(R.string.together_join_invite_title),
        subtitle = preview?.let {
            context.resources.getQuantityString(R.plurals.together_invite_summary, it.memberCount, it.hostName, it.memberCount)
        } ?: failed ?: stringResource(R.string.together_looking_up),
    )
    CodeBadge(invite.code)
    preview?.let { room ->
        room.trackTitle?.takeIf(String::isNotBlank)?.let { title ->
            Section(stringResource(if (room.isPlaying) R.string.together_now_playing else R.string.together_paused)) {
                MeloGroupedList {
                    TrackRow(RoomTrack(videoId = "", title = title, artist = room.trackArtist.orEmpty(), thumbnailUrl = room.thumbnailUrl))
                }
            }
        }
        if (room.members.isNotEmpty()) {
            Section(stringResource(R.string.together_in_room)) {
                MeloGroupedList {
                    room.members.forEach { member ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = MeloLayout.Space4, vertical = MeloLayout.Space2),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3),
                        ) {
                            Avatar(member.displayName, member.avatarUrl, true)
                            Text(member.displayName, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.label,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (member.isHost) Text(stringResource(R.string.together_role_host), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondaryLabel)
                        }
                    }
                }
            }
        }
    }
    if (askName) {
        MeloTextField(
            value = name, onValueChange = { name = it.take(40) }, singleLine = true,
            placeholder = { Text(Together.displayName()) },
            label = { Text(stringResource(R.string.together_your_name)) },
            supportingText = { Text(stringResource(R.string.together_name_note)) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    invite.server?.takeIf { it != Together.server() }?.let { other ->
        Text(stringResource(R.string.together_other_server, other.substringAfter("://")),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3)) {
        MeloButton(stringResource(R.string.together_not_now), style = MeloButtonStyle.Tonal, modifier = Modifier.weight(1f),
            onClick = { TogetherInvite.handled() })
        MeloButton(
            stringResource(R.string.together_join), modifier = Modifier.weight(1f),
            enabled = !busy && preview?.isFull != true && failed == null,
            onClick = {
                busy = true
                if (name.isNotBlank()) Together.setNickname(name)
                scope.launch {
                    Together.join(invite)
                        .onSuccess { TogetherInvite.handled() }
                        .onFailure { failed = it.message ?: context.getString(R.string.together_unreachable) }
                    busy = false
                }
            },
        )
    }
    if (preview?.isFull == true) ErrorNote(stringResource(R.string.together_full))
}

// -------------------------------------------------------------------------------------- room --

@Composable
private fun RoomPage(model: MeloModel, room: Together.State) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val server = room.server.orEmpty()
    val code = room.code.orEmpty()
    val webLink = TogetherInvite.webUrl(code, server)
    var sharingByTap by remember { mutableStateOf(false) }
    var writingTag by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    var choosingHeir by remember { mutableStateOf(false) }

    Hero(title = room.name.ifBlank { stringResource(R.string.together_title) }, subtitle = statusLine(room))

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3)) {
        CodeBadge(code, Modifier.clickable { clipboard.setText(AnnotatedString(webLink)) })
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.together_code_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondaryLabel)
            Text(
                if (room.discoverable) stringResource(R.string.together_is_discoverable) else stringResource(R.string.together_is_private),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel,
            )
        }
    }

    // Bring people in: a link anywhere, a tap in the room, a sticker on the fridge.
    Row(horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space2)) {
        ActionPill(MeloIcons.Share, stringResource(R.string.together_share_link), Modifier.weight(1f)) {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.together_share_text, room.name.ifBlank { code }, webLink))
            context.startActivity(Intent.createChooser(send, null))
        }
        if (TogetherNfc.available(context)) {
            ActionPill(null, stringResource(R.string.together_tap_to_share), Modifier.weight(1f), selected = sharingByTap) {
                sharingByTap = !sharingByTap; writingTag = false
            }
        }
    }
    if (sharingByTap) TapToShare(webLink) { sharingByTap = false }
    // In person, on a phone without NFC: the camera opens the same link.
    Text(
        stringResource(if (showQr) R.string.together_hide_qr else R.string.together_show_qr),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clip(MeloLayout.PillShape).clickable { showQr = !showQr }.padding(MeloLayout.Space2),
    )
    if (showQr) QrCode(webLink)
    if (TogetherNfc.available(context)) {
        Text(
            stringResource(if (writingTag) R.string.together_tag_waiting else R.string.together_write_tag),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clip(MeloLayout.PillShape).clickable { writingTag = !writingTag; sharingByTap = false }.padding(MeloLayout.Space2),
        )
        if (writingTag) WriteTag(webLink) { writingTag = false }
    }

    room.playback.track?.let { track ->
        Section(stringResource(if (room.playback.isPlaying) R.string.together_now_playing else R.string.together_paused)) {
            MeloGroupedList { TrackRow(track) }
        }
    }

    Section(context.resources.getQuantityString(R.plurals.together_listeners, room.members.size, room.members.size)) {
        MeloGroupedList {
            room.members.forEach { member ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = MeloLayout.Space4, vertical = MeloLayout.Space2),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3),
                ) {
                    Avatar(member.displayName, member.avatarUrl, member.connected)
                    Column(Modifier.weight(1f)) {
                        Text(
                            member.displayName + if (member.memberId == room.you?.memberId) " · " + stringResource(R.string.together_you_marker) else "",
                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            stringResource(when {
                                member.isHost -> R.string.together_role_host
                                member.connected -> R.string.together_role_listening
                                else -> R.string.together_role_away
                            }),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel,
                        )
                    }
                    if (room.isHost && !member.isHost) {
                        Text(
                            stringResource(R.string.together_make_host), color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clip(MeloLayout.PillShape).clickable { Together.setHost(member.memberId) }.padding(MeloLayout.Space2),
                        )
                        Text(
                            stringResource(R.string.together_remove), color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clip(MeloLayout.PillShape).clickable { Together.kick(member.memberId) }.padding(MeloLayout.Space2),
                        )
                    }
                }
            }
        }
    }

    val at = `in`.melo.together.roomQueueIndexOf(room.queue, room.playback, room.playback.track?.videoId)
    val upNext = if (at >= 0) room.queue.items.drop(at + 1) else room.queue.items
    Section(stringResource(R.string.together_up_next), subtitle = stringResource(
        when { room.isHost -> R.string.together_queue_host_note; room.guestsCanQueue -> R.string.together_queue_guest_note; else -> R.string.together_queue_closed_note },
    )) {
        if (upNext.isEmpty()) {
            Text(stringResource(R.string.together_queue_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondaryLabel)
        } else MeloGroupedList {
            upNext.forEachIndexed { index, track ->
                TrackRow(
                    track,
                    onMoveUp = if (room.isHost && index > 0) ({ moveInHostQueue(model, track.videoId, -1) }) else null,
                    onRemove = if (room.isHost) ({ removeFromHostQueue(model, track.videoId) }) else null,
                )
            }
        }
    }

    if (room.isHost) {
        MeloGroupedList {
            ToggleRow(stringResource(R.string.together_guests_queue), stringResource(R.string.together_guests_queue_note), room.guestsCanQueue) {
                Together.setGuestsCanQueue(it)
            }
            // Never below the phones already in the room.
            SizeRow(room.maxMembers, maxOf(Together.MIN_SIZE, room.members.size)) { Together.setMaxMembers(it) }
        }
    }

    val others = room.members.filter { it.memberId != room.you?.memberId }
    if (room.isHost && others.isNotEmpty()) {
        if (choosingHeir) {
            Section(stringResource(R.string.together_choose_heir), subtitle = stringResource(R.string.together_choose_heir_note)) {
                MeloGroupedList {
                    others.forEach { member ->
                        Row(
                            Modifier.fillMaxWidth().clickable { scope.launch { Together.leave(handTo = member.memberId) } }
                                .heightIn(min = 56.dp).padding(horizontal = MeloLayout.Space4, vertical = MeloLayout.Space2),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3),
                        ) {
                            Avatar(member.displayName, member.avatarUrl, member.connected)
                            Text(member.displayName, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.label,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Icon(MeloIcons.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.secondaryLabel)
                        }
                    }
                }
            }
        } else {
            MeloButton(stringResource(R.string.together_leave_hand_over), style = MeloButtonStyle.Tonal, modifier = Modifier.fillMaxWidth(),
                onClick = { choosingHeir = true; confirmEnd = false })
        }
    }

    if (room.isHost) {
        MeloButton(
            stringResource(if (confirmEnd) R.string.together_end_confirm else R.string.together_end),
            containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
            modifier = Modifier.fillMaxWidth(),
            onClick = { if (confirmEnd) Together.end() else confirmEnd = true },
        )
    } else {
        MeloButton(stringResource(R.string.together_leave), style = MeloButtonStyle.Tonal, modifier = Modifier.fillMaxWidth(),
            onClick = { scope.launch { Together.leave() } })
    }
}

@Composable
private fun statusLine(room: Together.State): String {
    val host = room.host?.displayName.orEmpty()
    return when {
        room.connection != Together.Connection.LIVE -> stringResource(R.string.together_reconnecting)
        room.isHost -> stringResource(R.string.together_you_host)
        else -> stringResource(R.string.together_following, host)
    }
}

/** The host's player holds the shared queue; editing the room's is editing that. */
private fun hostIndexOf(model: MeloModel, id: String): Int? {
    val playback = model.player.state.value
    return (playback.index + 1 until playback.queue.size).firstOrNull { playback.queue[it].id == id }
}

private fun removeFromHostQueue(model: MeloModel, id: String) {
    hostIndexOf(model, id)?.let(model.player::removeAt)
}

private fun moveInHostQueue(model: MeloModel, id: String, by: Int) {
    val from = hostIndexOf(model, id) ?: return
    val to = from + by
    if (to > model.player.state.value.index) model.player.move(from, to)
}

// ------------------------------------------------------------------------------------- taps --

/** While the room's page is closed to taps (not in a room), a tag or a sharing phone held to this one offers its room. */
@Composable
private fun ListenForTaps() {
    val activity = LocalContext.current.findActivity() ?: return
    if (!TogetherNfc.available(activity)) return
    DisposableEffect(activity) {
        TogetherNfc.listen(activity) { tag -> TogetherNfc.readInvite(tag)?.let { TogetherInvite.offer(it) } }
        onDispose { TogetherNfc.stopListening(activity) }
    }
}

@Composable
private fun TapToShare(link: String, onDone: () -> Unit) {
    val activity = LocalContext.current.findActivity() ?: return
    val nfcOn = TogetherNfc.enabled(activity)
    DisposableEffect(link) {
        TogetherNfc.startSharing(activity, link)
        onDispose { TogetherNfc.stopSharing(activity) }
    }
    Hint(
        icon = R.drawable.rounded_nfc_24,
        text = stringResource(when {
            !nfcOn -> R.string.together_nfc_off
            !TogetherNfc.canEmulate(activity) -> R.string.together_nfc_no_hce
            else -> R.string.together_tap_hint
        }),
        action = stringResource(R.string.together_done), onAction = onDone,
    )
}

@Composable
private fun WriteTag(link: String, onDone: () -> Unit) {
    val activity = LocalContext.current.findActivity() ?: return
    var result by remember { mutableStateOf<TogetherNfc.WriteResult?>(null) }
    DisposableEffect(link) {
        TogetherNfc.listen(activity) { tag -> result = TogetherNfc.write(tag, link) }
        onDispose { TogetherNfc.stopListening(activity) }
    }
    Hint(
        icon = R.drawable.rounded_nfc_24,
        text = stringResource(when (result) {
            null -> if (TogetherNfc.enabled(activity)) R.string.together_tag_hint else R.string.together_nfc_off
            TogetherNfc.WriteResult.WRITTEN -> R.string.together_tag_written
            TogetherNfc.WriteResult.READ_ONLY -> R.string.together_tag_read_only
            TogetherNfc.WriteResult.TOO_SMALL -> R.string.together_tag_too_small
            else -> R.string.together_tag_failed
        }),
        action = stringResource(R.string.together_done), onAction = onDone,
    )
}

private fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

// ---------------------------------------------------------------------------------- pieces --

@Composable
private fun Hero(title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3)) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(meloPainter(R.drawable.rounded_group_24), null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.label,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondaryLabel)
        }
    }
}

@Composable
private fun Section(title: String, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(MeloLayout.Space2)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.label,
            modifier = Modifier.semantics { heading() })
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel)
        content()
    }
}

@Composable
private fun ToggleRow(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = MeloLayout.Space4, vertical = MeloLayout.Space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = MeloLayout.Space3)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.label)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel)
        }
        MeloSwitch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun CodeBadge(code: String, modifier: Modifier = Modifier) {
    Text(
        code.chunked(3).joinToString(" "),
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = 3.sp,
        color = MaterialTheme.colorScheme.label,
        modifier = modifier.clip(MeloLayout.CardShape).background(MaterialTheme.colorScheme.controlFill)
            .padding(horizontal = MeloLayout.Space4, vertical = MeloLayout.Space2),
    )
}

@Composable
private fun ActionPill(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, modifier: Modifier, selected: Boolean = false, onClick: () -> Unit) {
    val fill by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.controlFill, label = "pill")
    val ink = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.label
    Row(
        modifier.heightIn(min = 48.dp).clip(MeloLayout.PillShape).background(fill).clickable(onClick = onClick).padding(horizontal = MeloLayout.Space4),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(MeloLayout.IconMedium))
        else Icon(meloPainter(R.drawable.rounded_nfc_24), null, tint = ink, modifier = Modifier.size(MeloLayout.IconMedium))
        Spacer(Modifier.size(MeloLayout.Space2))
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Hint(icon: Int, text: String, action: String, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MeloLayout.CardShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
            .padding(MeloLayout.Space4),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3),
    ) {
        Icon(meloPainter(icon), null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.label, modifier = Modifier.weight(1f))
        MeloButton(action, onClick = onAction, size = MeloButtonSize.Medium, style = MeloButtonStyle.Text)
    }
}

@Composable
private fun Avatar(name: String, url: String?, online: Boolean) {
    Box(Modifier.size(40.dp)) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            if (url != null) SmartImage(model = url, contentDescription = null, modifier = Modifier.size(40.dp).clip(CircleShape))
        }
        // Presence: green while the device holds its connection, grey while it is away.
        Box(
            Modifier.align(Alignment.BottomEnd).size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(2.dp)
                .clip(CircleShape).background(if (online) Color(0xFF34C759) else MaterialTheme.colorScheme.secondaryLabel),
        )
    }
}

@Composable
private fun TrackRow(track: RoomTrack, onMoveUp: (() -> Unit)? = null, onRemove: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = MeloLayout.Space3, vertical = MeloLayout.Space2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3),
    ) {
        Box(Modifier.size(44.dp).clip(MeloLayout.ArtworkShape).background(MaterialTheme.colorScheme.controlFill), contentAlignment = Alignment.Center) {
            Icon(MeloIcons.MusicNote, null, tint = MaterialTheme.colorScheme.secondaryLabel)
            track.artwork?.let { SmartImage(model = it, contentDescription = null, modifier = Modifier.size(44.dp).clip(MeloLayout.ArtworkShape)) }
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val byline = listOfNotNull(
                track.artist.takeIf(String::isNotBlank),
                track.addedBy?.takeIf(String::isNotBlank)?.let { stringResource(R.string.together_added_by, it) },
            ).joinToString(" · ")
            Text(byline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        onMoveUp?.let { SmallIcon(MeloIcons.KeyboardArrowUp, stringResource(R.string.together_move_up), it) }
        onRemove?.let { SmallIcon(MeloIcons.Close, stringResource(R.string.together_remove), it) }
    }
}

@Composable
private fun RoomListingRow(listing: RoomListing, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = MeloLayout.Space3, vertical = MeloLayout.Space2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MeloLayout.Space3),
    ) {
        Avatar(listing.hostName, null, listing.isPlaying)
        Column(Modifier.weight(1f)) {
            Text(listing.name.ifBlank { listing.hostName }, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val context = LocalContext.current
            val line = listOfNotNull(
                context.resources.getQuantityString(R.plurals.together_listening_count, listing.memberCount, listing.memberCount),
                listing.trackTitle?.let { title -> listOfNotNull(title, listing.trackArtist).joinToString(" – ") },
            ).joinToString(" · ")
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(MeloIcons.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.secondaryLabel)
    }
}

@Composable
private fun SmallIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = MaterialTheme.colorScheme.secondaryLabel, modifier = Modifier.size(20.dp))
    }
}

/** How many phones a room holds, stepped one at a time between [min] and the server's limit. */
@Composable
private fun SizeRow(value: Int, min: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = MeloLayout.Space4, end = MeloLayout.Space2, top = MeloLayout.Space2, bottom = MeloLayout.Space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = MeloLayout.Space3)) {
            Text(stringResource(R.string.together_room_size), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.label)
            Text(stringResource(R.string.together_room_size_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel)
        }
        StepButton("−", stringResource(R.string.together_size_fewer), value > min) { onChange(value - 1) }
        Text(value.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.label, modifier = Modifier.padding(horizontal = MeloLayout.Space2))
        StepButton("+", stringResource(R.string.together_size_more), value < Together.MAX_SIZE) { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.controlFill)
            .clickable(enabled = enabled, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, style = MaterialTheme.typography.titleLarge,
            color = if (enabled) MaterialTheme.colorScheme.label else MaterialTheme.colorScheme.secondaryLabel.copy(alpha = 0.4f))
    }
}

/** The room's link as a QR code, dark on white so every camera reads it in any theme. */
@Composable
private fun QrCode(link: String) {
    val matrix = remember(link) {
        runCatching {
            com.google.zxing.qrcode.QRCodeWriter().encode(link, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 0))
        }.getOrNull()
    } ?: return
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(MeloLayout.Space2)) {
        Box(Modifier.clip(MeloLayout.CardShape).background(Color.White).padding(MeloLayout.Space4)) {
            Canvas(Modifier.size(200.dp).semantics { contentDescription = link }) {
                val cell = size.width / matrix.width
                for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                    if (matrix[x, y]) drawRect(Color.Black, androidx.compose.ui.geometry.Offset(x * cell, y * cell),
                        androidx.compose.ui.geometry.Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
        Text(stringResource(R.string.together_qr_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondaryLabel)
    }
}

@Composable
private fun ErrorNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}
