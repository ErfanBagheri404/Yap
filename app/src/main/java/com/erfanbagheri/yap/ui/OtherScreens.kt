package com.erfanbagheri.yap.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.erfanbagheri.yap.BuildConfig
import com.erfanbagheri.yap.R
import com.erfanbagheri.yap.data.AppContainer
import com.erfanbagheri.yap.data.UserDto
import com.erfanbagheri.yap.data.db.ChatEntity
import com.erfanbagheri.yap.ui.motion.pressScale
import com.erfanbagheri.yap.util.applySystemLocale
import com.erfanbagheri.yap.util.currentLanguage
import com.erfanbagheri.yap.util.errorRes
import com.erfanbagheri.yap.util.findActivity
import com.erfanbagheri.yap.util.formatDate
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatScreen(
    container: AppContainer,
    onOpenChat: (String) -> Unit,
    onBack: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<UserDto?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var searchedQuery by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun search() {
        val q = query.trim().lowercase()
        if (q.isEmpty() || busy) return
        searchedQuery = q
        busy = true
        error = null
        result = null
        scope.launch {
            try {
                result = container.repo.findUser(q)
            } catch (e: Throwable) {
                error = errorRes(e)
            } finally {
                busy = false
            }
        }
    }

    fun open(username: String) {
        scope.launch {
            try {
                onOpenChat(container.repo.openChatWith(username))
            } catch (e: Throwable) {
                error = errorRes(e)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.new_chat_title)) },
                navigationIcon = {
                    YapIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.lowercase() },
                    placeholder = { Text(stringResource(R.string.search_username_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.large,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { search() }),
                )
                Spacer(Modifier.width(8.dp))
                YapIconButton(onClick = { search() }, enabled = !busy) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.action_search))
                }
            }

            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            result?.let { user ->
                Spacer(Modifier.height(16.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().clickable { open(user.username) },
                ) {
                    Row(
                        Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(user.displayName.ifBlank { user.username }, 48.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                user.displayName.ifBlank { user.username },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "@${user.username}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            stringResource(R.string.btn_message),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (result == null && error == null && query.length >= 3 && !busy && query.trim().lowercase() == searchedQuery) {
                Spacer(Modifier.height(24.dp))
                Text(
                    stringResource(R.string.search_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun ProfileScreen(
    container: AppContainer,
    chatId: String?,
    onOpenChat: (String) -> Unit,
    onBack: () -> Unit,
) {
    if (chatId == null) OwnProfile(container, onBack) else PeerProfile(container, chatId, onOpenChat, onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OwnProfile(container: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val user by container.session.user.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profile_title)) },
                navigationIcon = {
                    YapIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Avatar(user?.displayName ?: user?.username ?: "", 96.dp)
            Spacer(Modifier.height(16.dp))
            Text(
                user?.displayName?.ifBlank { user?.username.orEmpty() }.orEmpty(),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                "@${user?.username.orEmpty()}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val createdAt = user?.createdAt ?: 0L
            if (createdAt > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.profile_member_since, formatDate(context, createdAt)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(32.dp))
            YapButton(
                onClick = { container.session.logout() },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.profile_logout))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeerProfile(
    container: AppContainer,
    chatId: String,
    onOpenChat: (String) -> Unit,
    onBack: () -> Unit,
) {
    val chat by container.repo.chatFlow(chatId).collectAsStateWithLifecycle(null)
    val presence by container.repo.presence.collectAsStateWithLifecycle(emptyMap())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profile_title)) },
                navigationIcon = {
                    YapIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val name = chat?.peerName ?: chat?.peerUsername ?: ""
            Avatar(name, 96.dp)
            Spacer(Modifier.height(16.dp))
            Text(name, style = MaterialTheme.typography.headlineSmall)
            Text(
                "@${chat?.peerUsername.orEmpty()}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            val online = chat?.peerId?.let { presence[it] } == true
            Text(
                stringResource(if (online) R.string.thread_online else R.string.thread_offline),
                style = MaterialTheme.typography.labelMedium,
                color = if (online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
            YapButton(
                onClick = { onOpenChat(chatId) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(stringResource(R.string.btn_message))
            }
        }
    }
}

private val languageTags = listOf(
    "system", "en", "fa", "ar", "az", "bn", "de", "es", "fr", "he", "hi", "id", "it",
    "ja", "ko", "ms", "nl", "pl", "pt", "ru", "th", "tr", "uk", "ur", "vi", "zh",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onEditProfile: () -> Unit,
    onChangePassword: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val currentLocale = LocalConfiguration.current.locales.get(0)
    var showLanguages by remember { mutableStateOf(false) }
    var theme by remember { mutableStateOf(container.prefs.theme) }
    var dynamicColor by remember { mutableStateOf(container.prefs.dynamicColor) }
    var language by remember { mutableStateOf(currentLanguage(context, container.prefs.language)) }

    fun setTheme(value: String) {
        theme = value
        container.prefs.theme = value
        activity?.recreate()
    }

    fun setLanguage(tag: String) {
        language = tag
        container.prefs.language = tag
        applySystemLocale(context, tag)
        activity?.recreate()
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.settings_title)) }) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 110.dp),
        ) {
            SectionHeader(stringResource(R.string.settings_appearance))

            listOf("system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark)
                .forEach { (value, label) ->
                    SettingsRow(
                        title = stringResource(label),
                        onClick = { setTheme(value) },
                        trailing = { RadioButton(selected = theme == value, onClick = { setTheme(value) }) },
                    )
                }

            SettingsRow(
                title = stringResource(R.string.settings_dynamic_color),
                subtitle = stringResource(R.string.settings_dynamic_color_desc),
                onClick = {
                    dynamicColor = !dynamicColor
                    container.prefs.dynamicColor = dynamicColor
                    activity?.recreate()
                },
                trailing = {
                    Switch(
                        checked = dynamicColor,
                        onCheckedChange = {
                            dynamicColor = it
                            container.prefs.dynamicColor = it
                            activity?.recreate()
                        },
                    )
                },
            )

            SettingsRow(
                title = stringResource(R.string.settings_language),
                subtitle = if (language == "system") stringResource(R.string.language_system)
                else languageLabel(language, currentLocale),
                onClick = { showLanguages = true },
            )

            SectionHeader(stringResource(R.string.settings_account))
            SettingsRow(
                title = stringResource(R.string.profile_edit),
                onClick = onEditProfile,
            )
            SettingsRow(
                title = stringResource(R.string.settings_change_password),
                onClick = onChangePassword,
            )
            SettingsRow(
                title = stringResource(R.string.profile_logout),
                titleColor = MaterialTheme.colorScheme.error,
                onClick = {
                    container.session.logout()
                    onLoggedOut()
                },
            )

            SectionHeader(stringResource(R.string.settings_about))
            SettingsRow(
                title = stringResource(R.string.app_name),
                subtitle = stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showLanguages) {
        AlertDialog(
            onDismissRequest = { showLanguages = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(languageTags) { tag ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLanguages = false
                                    setLanguage(tag)
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (tag == "system") stringResource(R.string.language_system)
                                else languageLabel(tag, currentLocale),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            RadioButton(selected = language == tag, onClick = {
                                showLanguages = false
                                setLanguage(tag)
                            })
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showLanguages = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

private fun languageLabel(tag: String, current: Locale): String {
    if (tag == "system") return "system"
    val locale = Locale.forLanguageTag(tag)
    val name = locale.getDisplayName(current)
    return name.replaceFirstChar { it.uppercase(current) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(container: AppContainer, onBack: () -> Unit) {
    val user by container.session.user.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(user?.displayName.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profile_edit)) },
                navigationIcon = {
                    YapIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().padding(20.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.field_display_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Done),
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(it), color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(20.dp))
            YapButton(
                onClick = {
                    if (busy) return@YapButton
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            container.session.updateDisplayName(name)
                            onBack()
                        } catch (e: Throwable) {
                            error = errorRes(e)
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && name.trim().isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangePasswordScreen(container: AppContainer, onBack: () -> Unit) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var done by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_change_password)) },
                navigationIcon = {
                    YapIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().padding(20.dp),
        ) {
            if (done) {
                Text(
                    stringResource(R.string.password_changed),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = onBack) { Text(stringResource(R.string.action_done)) }
                return@Column
            }

            OutlinedTextField(
                value = current,
                onValueChange = { current = it },
                label = { Text(stringResource(R.string.password_current)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = next,
                onValueChange = { next = it },
                label = { Text(stringResource(R.string.password_new)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            )
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(it), color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(20.dp))
            YapButton(
                onClick = {
                    if (busy) return@YapButton
                    if (next.length < 8) {
                        error = R.string.error_short_password
                        return@YapButton
                    }
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            container.session.changePassword(current, next)
                            done = true
                        } catch (e: Throwable) {
                            error = errorRes(e)
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.action_save))
            }
        }
    }
}
