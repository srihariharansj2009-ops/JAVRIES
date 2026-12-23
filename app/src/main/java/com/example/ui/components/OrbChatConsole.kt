package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import com.example.ui.JavriesUiState
import com.example.ui.OrbState
import kotlinx.coroutines.delay

// Minimal Black & Grey ChatGPT Palette
private val ChatBg = Color(0xFF0D0D0D)
private val ChatUserBubble = Color(0xFF2F2F2F)
private val ChatComposerBg = Color(0xFF212121)
private val ChatCodeBg = Color(0xFF080808)
private val ChatCodeBar = Color(0xFF1A1A1A)
private val ChatBorder = Color(0xFF333333)
private val ChatText = Color(0xFFECECEC)
private val ChatMuted = Color(0xFF8E8E8E)
private val WaveGreen = Color(0xFF00FF6A)
private val WaveGreenSoft = Color(0xFF7BFFB0)

private sealed class ChatBlock {
    data class TextBlock(val text: String) : ChatBlock()
    data class CodeBlock(val language: String, val code: String) : ChatBlock()
}

private fun withHiBossPrefix(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return "HI BOSS — Ready."
    return if (clean.startsWith("HI BOSS", ignoreCase = true)) {
        "HI BOSS" + clean.substring(7)
    } else {
        "HI BOSS — $clean"
    }
}

private fun splitMarkdown(raw: String): List<ChatBlock> {
    val out = mutableListOf<ChatBlock>()
    val regex = Regex("```([a-zA-Z0-9_+#.-]*)\\s*\\n?([\\s\\S]*?)```")
    var cursor = 0
    for (m in regex.findAll(raw)) {
        if (m.range.first > cursor) {
            val t = raw.substring(cursor, m.range.first).trim()
            if (t.isNotEmpty()) out.add(ChatBlock.TextBlock(t))
        }
        val lang = m.groupValues[1].trim().ifBlank { "code" }
        val code = m.groupValues[2].trimEnd()
        if (code.isNotEmpty()) out.add(ChatBlock.CodeBlock(lang, code))
        cursor = m.range.last + 1
    }
    if (cursor < raw.length) {
        val tail = raw.substring(cursor)
        val openIdx = tail.indexOf("```")
        if (openIdx >= 0) {
            val before = tail.substring(0, openIdx).trim()
            if (before.isNotEmpty()) out.add(ChatBlock.TextBlock(before))
            val after = tail.substring(openIdx + 3)
            val nl = after.indexOf('\n')
            if (nl >= 0) {
                out.add(ChatBlock.CodeBlock(after.substring(0, nl).trim().ifBlank { "code" }, after.substring(nl + 1).trimEnd()))
            } else {
                out.add(ChatBlock.CodeBlock(after.trim().ifBlank { "code" }, ""))
            }
        } else {
            val t = tail.trim()
            if (t.isNotEmpty()) out.add(ChatBlock.TextBlock(t))
        }
    }
    return out
}

private fun inlineFormat(line: String): AnnotatedString = buildAnnotatedString {
    val tokenRegex = Regex("(\\*\\*[^*]+\\*\\*|`[^`]+`)")
    var idx = 0
    for (match in tokenRegex.findAll(line)) {
        if (match.range.first > idx) append(line.substring(idx, match.range.first))
        val tok = match.value
        when {
            tok.startsWith("**") && tok.endsWith("**") -> {
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) {
                    append(tok.removeSurrounding("**"))
                }
            }
            tok.startsWith("`") && tok.endsWith("`") -> {
                withStyle(SpanStyle(color = Color.White, fontFamily = FontFamily.Monospace, background = Color(0xFF2B2B2B))) {
                    append(" ${tok.removeSurrounding("`")} ")
                }
            }
            else -> append(tok)
        }
        idx = match.range.last + 1
    }
    if (idx < line.length) append(line.substring(idx))
}

@Composable
private fun rememberTravelingWhiteGreenBrush(): Brush {
    val infinite = rememberInfiniteTransition(label = "live_wave")
    val x by infinite.animateFloat(
        initialValue = -320f,
        targetValue = 1120f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave_x",
    )
    return Brush.linearGradient(
        colors = listOf(Color.White, Color.White, WaveGreenSoft, WaveGreen, WaveGreenSoft, Color.White, Color.White),
        start = Offset(x - 220f, 0f),
        end = Offset(x + 220f, 0f),
    )
}

@Composable
fun OrbChatConsole(
    state: JavriesUiState,
    onCloseToOrb: () -> Unit,
    onMicToggle: () -> Unit,
    onStopSpeaking: () -> Unit,
    onInputChanged: (String) -> Unit,
    onSend: (String) -> Unit,
    onNewChat: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onRegenerate: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onToggleVoiceReplies: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onSpeakMessage: (String) -> Unit,
    onOpenVisionPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onCloseToOrb)

    val messages = remember(state.conversations) { state.conversations.reversed() }
    val listState = rememberLazyListState()
    val isTyping = state.streamingReply.isNotBlank() || state.orbState == OrbState.THINKING
    val waveBrush = rememberTravelingWhiteGreenBrush()

    LaunchedEffect(messages.size, state.streamingReply.length, isTyping) {
        val total = messages.size + (if (isTyping) 1 else 0) + (if (state.visionPreviewBitmap != null) 1 else 0)
        if (total > 0) listState.animateScrollToItem(total - 1)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ChatBg)
            .statusBarsPadding()
            .imePadding(),
    ) {
        // Ultra-clean minimal ChatGPT top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onCloseToOrb)
                    .testTag("chat_back_to_orb"),
            ) {
                GreenHolographicOrb(
                    orbState = state.orbState,
                    audioAmplitude = state.audioAmplitude,
                    onOrbTap = onCloseToOrb,
                    modifier = Modifier.size(30.dp),
                )
            }

            Text(
                text = "JAVRIES",
                style = MaterialTheme.typography.titleMedium.copy(
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.6.sp,
                ),
            )

            IconButton(
                onClick = onNewChat,
                modifier = Modifier.testTag("new_chat_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.EditNote,
                    contentDescription = "New chat",
                    tint = Color.White,
                    modifier = Modifier.size(23.dp),
                )
            }
        }

        // Conversation feed (pure ChatGPT simplicity)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (messages.isEmpty() && !isTyping && state.visionPreviewBitmap == null) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "HI BOSS",
                        style = MaterialTheme.typography.headlineMedium.copy(
                            brush = waveBrush,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.5.sp,
                        ),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "How can I help?",
                        style = MaterialTheme.typography.bodyLarge.copy(color = ChatMuted),
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("orb_chat_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    itemsIndexed(
                        items = messages,
                        key = { i, item -> "${item.id}_${item.timestamp}_${item.role}_$i" },
                    ) { index, entry ->
                        if (entry.role.equals("USER", ignoreCase = true)) {
                            val isRecentUser = index >= messages.lastIndex - 1
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 300.dp)
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(ChatUserBubble)
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                ) {
                                    val style = if (isRecentUser) {
                                        MaterialTheme.typography.bodyMedium.copy(brush = waveBrush, lineHeight = 21.sp)
                                    } else {
                                        MaterialTheme.typography.bodyMedium.copy(color = Color.White, lineHeight = 21.sp)
                                    }
                                    Text(text = entry.message, style = style)
                                }
                            }
                        } else {
                            AssistantReplyClean(
                                text = withHiBossPrefix(entry.message),
                                waveBrush = waveBrush,
                                isLive = false,
                            )
                        }
                    }

                    if (state.visionPreviewBitmap != null) {
                        item(key = "vision_inline") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Image(
                                    bitmap = state.visionPreviewBitmap.asImageBitmap(),
                                    contentDescription = "Image",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth(0.75f)
                                        .height(140.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                )
                                if (state.visionSummary.isNotBlank()) {
                                    AssistantReplyClean(
                                        text = withHiBossPrefix(state.visionSummary),
                                        waveBrush = waveBrush,
                                        isLive = state.visionBusy,
                                    )
                                }
                            }
                        }
                    }

                    if (isTyping) {
                        item(key = "live_typing") {
                            if (state.streamingReply.isNotBlank()) {
                                AssistantReplyClean(
                                    text = withHiBossPrefix(state.streamingReply),
                                    waveBrush = waveBrush,
                                    isLive = true,
                                )
                            } else {
                                Text(
                                    text = "HI BOSS • ▍",
                                    style = MaterialTheme.typography.bodyMedium.copy(brush = waveBrush),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Ultra-clean ChatGPT bottom Message pill
        val isBusy = state.orbState == OrbState.THINKING || state.orbState == OrbState.SPEAKING
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(ChatComposerBg)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconButton(
                onClick = onOpenVisionPicker,
                modifier = Modifier.testTag("chat_vision_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = "Attach image",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp, max = 140.dp)
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (state.chatInputText.isEmpty()) {
                    Text(
                        text = if (state.orbState == OrbState.LISTENING) "Listening..." else "Message",
                        style = MaterialTheme.typography.bodyMedium.copy(color = ChatMuted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = state.chatInputText,
                    onValueChange = onInputChanged,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        brush = waveBrush,
                        lineHeight = 20.sp,
                    ),
                    cursorBrush = SolidColor(WaveGreen),
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (state.chatInputText.isNotBlank()) onSend(state.chatInputText) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_input_field"),
                )
            }

            IconButton(
                onClick = onMicToggle,
                modifier = Modifier.testTag("chat_mic_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Mic,
                    contentDescription = "Voice input",
                    tint = if (state.orbState == OrbState.LISTENING) WaveGreen else Color.White,
                    modifier = Modifier.size(21.dp),
                )
            }

            IconButton(
                onClick = {
                    if (isBusy && state.chatInputText.isBlank()) onStopSpeaking() else onSend(state.chatInputText)
                },
                modifier = Modifier.testTag("send_chat_button"),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.chatInputText.isNotBlank() || isBusy) Color.White else Color(0xFF3E3E3E),
                        ),
                ) {
                    Icon(
                        imageVector = if (isBusy && state.chatInputText.isBlank()) {
                            Icons.Outlined.Stop
                        } else {
                            Icons.Outlined.ArrowUpward
                        },
                        contentDescription = if (isBusy && state.chatInputText.isBlank()) "Stop" else "Send",
                        tint = if (state.chatInputText.isNotBlank() || isBusy) Color.Black else ChatMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AssistantReplyClean(
    text: String,
    waveBrush: Brush,
    isLive: Boolean,
) {
    val blocks = remember(text) { splitMarkdown(text) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        blocks.forEachIndexed { bIdx, block ->
            when (block) {
                is ChatBlock.TextBlock -> {
                    val lines = remember(block.text) { block.text.split("\n") }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        lines.forEachIndexed { idx, raw ->
                            val t = raw.trim()
                            if (t.isEmpty()) {
                                Spacer(modifier = Modifier.height(2.dp))
                            } else {
                                val shown = if (isLive && bIdx == blocks.lastIndex && idx == lines.lastIndex) "$raw ▍" else raw
                                if (isLive) {
                                    Text(
                                        text = shown,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            brush = waveBrush,
                                            lineHeight = 22.sp,
                                        ),
                                    )
                                } else if (bIdx == 0 && idx == 0 && raw.startsWith("HI BOSS", ignoreCase = true)) {
                                    val rest = raw.substring(7).trimStart(' ', '—', '-', ':', ',')
                                    Text(
                                        text = "HI BOSS",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            brush = waveBrush,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 1.sp,
                                        ),
                                    )
                                    if (rest.isNotEmpty()) {
                                        Text(
                                            text = inlineFormat(rest),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                color = ChatText,
                                                lineHeight = 22.sp,
                                            ),
                                        )
                                    }
                                } else if (t.startsWith("- ") || t.startsWith("* ")) {
                                    Text(
                                        text = "• ${t.drop(2).trim()}",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            color = ChatText,
                                            lineHeight = 22.sp,
                                        ),
                                    )
                                } else {
                                    Text(
                                        text = inlineFormat(if (t.startsWith("#")) t.trimStart('#').trim() else shown),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            color = if (t.startsWith("#")) Color.White else ChatText,
                                            fontWeight = if (t.startsWith("#")) FontWeight.Bold else FontWeight.Normal,
                                            lineHeight = 22.sp,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                is ChatBlock.CodeBlock -> {
                    CleanCodeBlock(language = block.language, code = block.code)
                }
            }
        }
    }
}

@Composable
private fun CleanCodeBlock(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ChatCodeBg)
            .border(0.8.dp, ChatBorder, RoundedCornerShape(10.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ChatCodeBar)
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = language.lowercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = ChatMuted,
                    fontFamily = FontFamily.Monospace,
                ),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = "Copy",
                    tint = if (copied) WaveGreen else ChatMuted,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (copied) "Copied" else "Copy",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (copied) WaveGreen else ChatMuted,
                    ),
                )
            }
        }
        Text(
            text = code,
            style = TextStyle(
                color = ChatText,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
        )
    }
}
