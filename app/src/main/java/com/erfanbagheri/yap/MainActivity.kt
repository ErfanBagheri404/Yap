package com.erfanbagheri.yap

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import com.erfanbagheri.yap.data.AppContainer
import com.erfanbagheri.yap.data.Prefs
import com.erfanbagheri.yap.ui.AuthScreen
import com.erfanbagheri.yap.ui.ChatsScreen
import com.erfanbagheri.yap.ui.ChangePasswordScreen
import com.erfanbagheri.yap.ui.EditProfileScreen
import com.erfanbagheri.yap.ui.NewChatScreen
import com.erfanbagheri.yap.ui.ProfileScreen
import com.erfanbagheri.yap.ui.SettingsScreen
import com.erfanbagheri.yap.ui.ThreadScreen
import com.erfanbagheri.yap.util.Notifier
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.erfanbagheri.yap.ui.motion.pressScale
import com.erfanbagheri.yap.ui.theme.YapTheme
import com.erfanbagheri.yap.util.localizedContext

sealed interface Dest {
    data object Chats : Dest
    data object Settings : Dest
    data object NewChat : Dest
    data object EditProfile : Dest
    data object ChangePassword : Dest
    data class Thread(val chatId: String) : Dest
    data class Profile(val chatId: String?) : Dest
}

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        (application as YapApp).container.appVisible.set(true)
    }

    override fun onStop() {
        (application as YapApp).container.appVisible.set(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openChat(intent)
    }

    private fun openChat(intent: Intent?) {
        intent?.getStringExtra(Notifier.EXTRA_CHAT)?.let {
            (application as YapApp).container.pendingChat.value = it
        }
    }

    override fun attachBaseContext(newBase: Context) {
        // API 33+ owns the app locale (LocaleManager); overriding it here makes the
        // system app-language setting stick to a stale prefs value.
        if (Build.VERSION.SDK_INT >= 33) return super.attachBaseContext(newBase)
        val language = Prefs(newBase).language
        super.attachBaseContext(
            if (language == "system") newBase else localizedContext(newBase, language)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as YapApp).container
        val dark = when (container.prefs.theme) {
            "light" -> false
            "dark" -> true
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        val barStyle = if (dark) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        openChat(intent)
        if (Build.VERSION.SDK_INT >= 33 && container.prefs.token != null &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}.launch(
                Manifest.permission.POST_NOTIFICATIONS
            )
        }
        setContent {
            YapTheme(darkTheme = dark, dynamicColor = container.prefs.dynamicColor) {
                AppRoot(container)
            }
        }
    }
}

@Composable
private fun AppRoot(container: AppContainer) {
    val user by container.session.user.collectAsStateWithLifecycle()
    val authLost by container.repo.authLost.collectAsStateWithLifecycle()

    LaunchedEffect(user) {
        if (user != null) SyncService.start(container.appContext) else SyncService.stop(container.appContext)
    }

    LaunchedEffect(authLost) {
        if (authLost) {
            container.session.forceLogout()
            container.repo.authLost.value = false
        }
    }

    if (user == null) {
        AuthScreen(container)
        return
    }

    val stack = remember { mutableStateListOf<Dest>(Dest.Chats) }
    var forward by remember { mutableStateOf(true) }
    val current = stack.last()
    val isTab = current is Dest.Chats || current is Dest.Settings

    fun push(dest: Dest) {
        forward = true
        stack.add(dest)
    }

    fun pop() {
        if (stack.size > 1) {
            forward = false
            stack.removeAt(stack.lastIndex)
        }
    }

    fun tab(dest: Dest) {
        forward = dest == Dest.Settings
        stack.clear()
        stack.add(dest)
    }

    LaunchedEffect(Unit) {
        container.pendingChat.collect { id ->
            if (id == null) return@collect
            container.pendingChat.value = null
            val open = stack.lastOrNull()
            if (open !is Dest.Thread || open.chatId != id) push(Dest.Thread(id))
        }
    }

    BackHandler(enabled = stack.size > 1) { pop() }

    val hazeState = remember { HazeState() }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            AnimatedVisibility(
                visible = isTab,
                enter = slideInVertically(spring(dampingRatio = 0.9f, stiffness = 500f)) { it } + fadeIn(tween(180)),
                exit = slideOutVertically(spring(dampingRatio = 1f, stiffness = 700f)) { it } + fadeOut(tween(140)),
            ) {
                FloatingTabBar(
                    current = current,
                    hazeState = hazeState,
                    onTab = ::tab,
                )
            }
        },
    ) { padding ->
        AnimatedContent(
            targetState = current,
            modifier = Modifier.fillMaxSize().hazeSource(hazeState),
            transitionSpec = {
                val move = spring<IntOffset>(dampingRatio = 0.92f, stiffness = 460f)
                val enter = slideInHorizontally(move) { if (forward) it / 3 else -it / 4 } + fadeIn(tween(180))
                val exit = slideOutHorizontally(move) { if (forward) -it / 4 else it / 3 } + fadeOut(tween(140))
                enter togetherWith exit
            },
            label = "screen",
        ) { dest ->
            when (dest) {
                Dest.Chats -> ChatsScreen(
                    container = container,
                    onOpenChat = { push(Dest.Thread(it)) },
                    onNewChat = { push(Dest.NewChat) },
                    onProfile = { push(Dest.Profile(null)) },
                )

                Dest.Settings -> SettingsScreen(
                    container = container,
                    onEditProfile = { push(Dest.EditProfile) },
                    onChangePassword = { push(Dest.ChangePassword) },
                    onLoggedOut = { tab(Dest.Chats) },
                )

                Dest.NewChat -> NewChatScreen(
                    container = container,
                    onOpenChat = { push(Dest.Thread(it)) },
                    onBack = { pop() },
                )

                Dest.EditProfile -> EditProfileScreen(
                    container = container,
                    onBack = { pop() },
                )

                Dest.ChangePassword -> ChangePasswordScreen(
                    container = container,
                    onBack = { pop() },
                )

                is Dest.Thread -> ThreadScreen(
                    container = container,
                    chatId = dest.chatId,
                    onOpenProfile = { push(Dest.Profile(dest.chatId)) },
                    onBack = { pop() },
                )

                is Dest.Profile -> ProfileScreen(
                    container = container,
                    chatId = dest.chatId,
                    onOpenChat = { push(Dest.Thread(it)) },
                    onBack = { pop() },
                )
            }
        }
    }
}

@Composable
private fun FloatingTabBar(
    current: Dest,
    hazeState: HazeState,
    onTab: (Dest) -> Unit,
) {
    val shape = RoundedCornerShape(30.dp)
    val surface = MaterialTheme.colorScheme.surface

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 28.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 344.dp)
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = 20.dp,
                    shape = shape,
                    ambientColor = Color.Black.copy(alpha = 0.22f),
                    spotColor = Color.Black.copy(alpha = 0.32f),
                )
                .clip(shape)
                .hazeEffect(
                    state = hazeState,
                    style = HazeStyle(
                        backgroundColor = surface.copy(alpha = 0.54f),
                        tints = listOf(
                            HazeTint(MaterialTheme.colorScheme.primary.copy(alpha = 0.04f)),
                        ),
                        blurRadius = 30.dp,
                        noiseFactor = 0.035f,
                    ),
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f)),
                    ),
                    shape = shape,
                )
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FloatingTab(
                selected = current is Dest.Chats,
                icon = Icons.AutoMirrored.Filled.List,
                label = R.string.chats_title,
                onClick = { onTab(Dest.Chats) },
            )
            FloatingTab(
                selected = current is Dest.Settings,
                icon = Icons.Filled.Settings,
                label = R.string.settings_title,
                onClick = { onTab(Dest.Settings) },
            )
        }
    }
}

@Composable
private fun RowScope.FloatingTab(
    selected: Boolean,
    icon: ImageVector,
    label: Int,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val background by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(220),
        label = "tabBackground",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
        animationSpec = tween(220),
        label = "tabContent",
    )

    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(RoundedCornerShape(24.dp))
            .pressScale(interaction, down = 0.95f)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(label),
                color = contentColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
    }
}
