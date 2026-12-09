package com.erfanbagheri.yap.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.erfanbagheri.yap.R
import com.erfanbagheri.yap.data.AppContainer
import com.erfanbagheri.yap.data.db.MessageEntity
import com.erfanbagheri.yap.data.db.MsgStatus
import com.erfanbagheri.yap.ui.motion.pressScale
import com.erfanbagheri.yap.ui.motion.rememberHaptic
import com.erfanbagheri.yap.util.dayLabel
import com.erfanbagheri.yap.util.formatTime
import com.erfanbagheri.yap.util.sameDay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(
    container: AppContainer,
    chatId: String,
    onOpenProfile: () -> Unit,
    onBack: () -> Unit,
) {
    val chat by container.repo.chatFlow(chatId).collectAsStateWithLifecycle(null)
    val messages by container.repo.messagesFlow(chatId).collectAsStateWithLifecycle(emptyList())
    val typing by container.repo.typing.collectAsStateWithLifecycle(emptyMap())
    val presence by container.repo.presence.collectAsStateWithLifecycle(emptyMap())
    val user by container.session.user.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val peerId = chat?.peerId
    val typingHere = peerId != null && typing[chatId]?.contains(peerId) == true
    val subtitle = when {
        typingHere -> stringResource(R.string.thread_typing)
        peerId != null && presence[peerId] == true -> stringResource(R.string.thread_online)
        chat != null -> stringResource(R.string.thread_offline)
        else -> ""
    }
    val title = chat?.peerName ?: chat?.peerUsername ?: chat?.title ?: ""

    DisposableEffect(chatId) {
        container.repo.setActive(chatId)
        container.notifier.clear(chatId)
        onDispose { container.repo.setActive(null) }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = {
                Column(
                    Modifier.clickable(onClick = onOpenProfile),
                ) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotEmpty()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (typingHere) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            navigationIcon = {
                YapIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            },
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            itemsIndexed(messages, key = { _, m -> m.id }) { index, message ->
                val previous = messages.getOrNull(index - 1)
                if (previous == null || !sameDay(previous.ts, message.ts)) {
                    DayDivider(dayLabel(context, message.ts))
                }
                MessageBubble(
                    message = message,
                    mine = message.senderId == user?.id,
                    onRetry = { container.repo.retry(message) },
                )
            }
            if (typingHere) {
                item(key = "typing") { TypingBubble() }
            }
        }

        Composer(
            onSend = { text ->
                container.repo.send(chatId, text)
            },
            onTyping = { container.repo.notifyTyping(chatId) },
        )
    }
}

@Composable
private fun DayDivider(label: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun MessageBubble(
    message: MessageEntity,
    mine: Boolean,
    onRetry: () -> Unit,
) {
    val entrance = remember(message.id) { Animatable(0f) }
    LaunchedEffect(message.id) {
        entrance.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 420f))
    }
    val retryLabel = stringResource(R.string.action_retry)
    val maxBubbleWidth = (LocalConfiguration.current.screenWidthDp * 0.78f).dp
    val failed = message.status == MsgStatus.FAILED
    val shape = if (mine) {
        RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)
    } else {
        RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp)
    }

    Box(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            shape = shape,
            color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .widthIn(max = maxBubbleWidth)
                .clickable(enabled = failed, onClickLabel = retryLabel) { onRetry() }
                .graphicsLayer {
                    scaleX = 0.92f + 0.08f * entrance.value
                    scaleY = 0.92f + 0.08f * entrance.value
                    alpha = entrance.value.coerceIn(0f, 1f)
                },
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (failed) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = retryLabel,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = when (message.status) {
                            MsgStatus.PENDING -> stringResource(R.string.msg_sending)
                            MsgStatus.FAILED -> stringResource(R.string.msg_failed)
                            else -> formatTime(LocalContext.current, message.ts)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (mine) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TypingBubble() {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 6.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val transition = rememberInfiniteTransition(label = "typing")
                repeat(3) { index ->
                    val offset by transition.animateFloat(
                        initialValue = 0f,
                        targetValue = 0f,
                        animationSpec = infiniteRepeatable(
                            animation = keyframes {
                                durationMillis = 900
                                1f at 150 + index * 120
                                0f at 350 + index * 120
                            },
                            repeatMode = RepeatMode.Restart,
                        ),
                        label = "dot$index",
                    )
                    Box(
                        Modifier
                            .offset(y = (-4 * offset).dp)
                            .size(6.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun Composer(onSend: (String) -> Unit, onTyping: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var lastTyping by remember { mutableLongStateOf(0L) }
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    val sendScale by animateFloatAsState(
        targetValue = if (text.isNotBlank()) 1f else 0.92f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 600f),
        label = "sendScale",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { value ->
                text = value
                val now = System.currentTimeMillis()
                if (value.isNotEmpty() && now - lastTyping > 3000) {
                    lastTyping = now
                    onTyping()
                }
            },
            placeholder = { Text(stringResource(R.string.msg_hint)) },
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(24.dp),
            maxLines = 5,
        )
        Spacer(Modifier.width(8.dp))
        FilledIconButton(
            onClick = {
                if (text.isNotBlank()) {
                    onSend(text)
                    text = ""
                    haptic(android.view.HapticFeedbackConstants.CONFIRM)
                }
            },
            enabled = text.isNotBlank(),
            interactionSource = interaction,
            modifier = Modifier
                .size(48.dp)
                .pressScale(interaction)
                .graphicsLayer {
                    scaleX = sendScale
                    scaleY = sendScale
                },
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.action_send))
        }
    }
}
