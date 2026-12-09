package com.erfanbagheri.yap.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class SessionRepository(
    private val prefs: Prefs,
    private val api: Api,
    private val repo: ChatRepository,
) {
    private val _user = MutableStateFlow(
        prefs.userId?.let {
            UserDto(
                id = it,
                username = prefs.username.orEmpty(),
                displayName = prefs.displayName.orEmpty(),
            )
        }
    )
    val user: StateFlow<UserDto?> = _user

    suspend fun login(username: String, password: String) {
        apply(api.login(username, password))
    }

    suspend fun register(username: String, password: String, displayName: String) {
        apply(api.register(username, password, displayName.ifBlank { username }))
    }

    private fun apply(auth: AuthResponse) {
        prefs.token = auth.token
        prefs.userId = auth.user.id
        prefs.username = auth.user.username
        prefs.displayName = auth.user.displayName
        _user.value = auth.user.copy(displayName = auth.user.displayName.ifBlank { auth.user.username })
        repo.start()
    }

    suspend fun updateDisplayName(name: String) {
        val updated = api.patchMe(displayName = name.trim())
        prefs.displayName = updated.displayName
        _user.value = updated
    }

    suspend fun changePassword(current: String, new: String) {
        api.patchMe(password = new, currentPassword = current)
    }

    fun logout() {
        repo.logout()
        _user.value = null
    }

    fun forceLogout() {
        repo.stop()
        prefs.clearAuth()
        _user.value = null
    }
}
