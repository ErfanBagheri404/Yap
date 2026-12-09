package com.erfanbagheri.yap.data

import kotlinx.serialization.Serializable

@Serializable
data class UserDto(
    val id: String,
    val username: String,
    val displayName: String = "",
    val avatarKey: String? = null,
    val createdAt: Long = 0,
    val lastSeenAt: Long? = null,
)

@Serializable
data class MessageDto(
    val id: String,
    val chatId: String = "",
    val seq: Long = 0,
    val from: String,
    val text: String,
    val ts: Long = 0,
    val replyTo: String? = null,
)

@Serializable
data class ChatDto(
    val id: String,
    val type: String = "dm",
    val title: String? = null,
    val members: List<UserDto> = emptyList(),
    val lastMessage: MessageDto? = null,
    val unread: Int = 0,
    val updatedAt: Long = 0,
    val lastSeq: Long = 0,
)

@Serializable
data class AuthResponse(val token: String, val user: UserDto)

@Serializable
data class UserResponse(val user: UserDto)

@Serializable
data class ChatResponse(val chat: ChatDto)

@Serializable
data class ChatsResponse(val chats: List<ChatDto> = emptyList())

@Serializable
data class MessagesResponse(
    val messages: List<MessageDto> = emptyList(),
    val hasMore: Boolean = false,
)
