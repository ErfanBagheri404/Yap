package com.erfanbagheri.yap.data

import com.erfanbagheri.yap.data.db.AppDatabase
import com.erfanbagheri.yap.data.db.ChatEntity
import com.erfanbagheri.yap.data.db.MessageEntity
import com.erfanbagheri.yap.data.db.MsgStatus
import com.erfanbagheri.yap.util.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class Conn { OFFLINE, CONNECTING, ONLINE }

class ChatRepository(
    private val prefs: Prefs,
    private val api: Api,
    private val db: AppDatabase,
    private val notifier: Notifier,
    private val appVisible: () -> Boolean,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wsClient = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private var socket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var attempt = 0
    private var intentionalClose = false

    val chats: Flow<List<ChatEntity>> = db.chatDao().observeAll()

    fun chatFlow(id: String): Flow<ChatEntity?> = db.chatDao().observe(id)
    fun messagesFlow(id: String): Flow<List<MessageEntity>> = db.messageDao().observe(id)
    val connection = MutableStateFlow(Conn.OFFLINE)
    val authLost = MutableStateFlow(false)
    val typing = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val presence = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val activeChat = MutableStateFlow<String?>(null)
    private val typingTimers = mutableMapOf<String, Job>()

    fun start() {
        if (prefs.token == null) return
        connect()
        scope.launch { runCatching { refreshChats() } }
    }

    fun stop() {
        intentionalClose = true
        reconnectJob?.cancel()
        socket?.close(1000, null)
        socket = null
        connection.value = Conn.OFFLINE
    }

    private fun connect() {
        if (prefs.token == null || socket != null) return
        intentionalClose = false
        connection.value = Conn.CONNECTING
        val wsUrl = api.baseUrl
            .replace("https://", "wss://")
            .replace("http://", "ws://") + "/api/ws?token=" + prefs.token
        val request = Request.Builder().url(wsUrl).build()
        socket = wsClient.newWebSocket(request, Listener())
    }

    private fun scheduleReconnect() {
        if (intentionalClose || prefs.token == null) return
        reconnectJob?.cancel()
        val delayMs = longArrayOf(1_000, 2_000, 4_000, 8_000, 30_000)[attempt.coerceAtMost(4)]
        attempt++
        reconnectJob = scope.launch {
            delay(delayMs)
            connect()
        }
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            attempt = 0
            connection.value = Conn.ONLINE
            scope.launch {
                db.messageDao().pending().forEach { msg ->
                    webSocket.send(frameSend(msg.chatId, msg.id, msg.text))
                }
                catchUp()
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val obj = runCatching { api.json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
            handle(obj)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            socket = null
            connection.value = Conn.OFFLINE
            if (code == 4001) {
                authLost.value = true
                prefs.clearAuth()
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            socket = null
            connection.value = Conn.OFFLINE
            scheduleReconnect()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            socket = null
            connection.value = Conn.OFFLINE
            scheduleReconnect()
        }
    }

    private fun handle(obj: JsonObject) {
        when (obj.str("t")) {
            "ack" -> {
                val cid = obj.str("cid") ?: return
                val seq = obj.long("seq") ?: 0L
                val ts = obj.long("ts") ?: System.currentTimeMillis()
                val chatId = obj.str("chat") ?: return
                scope.launch {
                    db.messageDao().ack(cid, seq, ts)
                    db.chatDao().get(chatId)?.let { chat ->
                        db.chatDao().upsert(
                            chat.copy(
                                lastSeq = maxOf(chat.lastSeq, seq),
                                lastTs = maxOf(chat.lastTs, ts),
                                updatedAt = maxOf(chat.updatedAt, ts),
                            )
                        )
                    }
                }
            }

            "msg" -> {
                val chatId = obj.str("chat") ?: return
                val msg = MessageEntity(
                    id = obj.str("id") ?: return,
                    chatId = chatId,
                    seq = obj.long("seq") ?: 0L,
                    senderId = obj.str("from") ?: return,
                    text = obj.str("text") ?: return,
                    ts = obj.long("ts") ?: System.currentTimeMillis(),
                    status = MsgStatus.SENT,
                )
                scope.launch {
                    db.messageDao().upsert(msg)
                    // First message in a brand-new chat: fetch the chat row so it shows in the list.
                    val chat = db.chatDao().get(chatId) ?: run {
                        runCatching { refreshChats() }
                        db.chatDao().get(chatId)
                    } ?: return@launch
                    val active = activeChat.value == chatId
                    db.chatDao().upsert(
                        chat.copy(
                            lastText = msg.text,
                            lastFromId = msg.senderId,
                            lastTs = msg.ts,
                            updatedAt = msg.ts,
                            lastSeq = maxOf(chat.lastSeq, msg.seq),
                            unread = if (active) 0 else chat.unread + 1,
                        )
                    )
                    if (active) sendRead(chatId, msg.seq)
                    if (!active && !appVisible()) {
                        notifier.message(
                            chatId,
                            chat.peerName ?: chat.peerUsername ?: chat.title ?: "Yap",
                            msg.text,
                            msg.ts,
                        )
                    }
                }
            }

            "typing" -> {
                val chatId = obj.str("chat") ?: return
                val user = obj.str("user") ?: return
                val on = obj.bool("on") == true
                val key = "$chatId:$user"
                typingTimers.remove(key)?.cancel()
                typing.value = typing.value.mapValues { (k, v) ->
                    if (k != chatId) v else if (on) v + user else v - user
                }
                if (on) {
                    typingTimers[key] = scope.launch {
                        delay(5_000)
                        typing.value = typing.value.mapValues { (k, v) -> if (k == chatId) v - user else v }
                    }
                }
            }

            "presence" -> {
                val user = obj.str("user") ?: return
                presence.value = presence.value + (user to (obj.bool("online") == true))
            }

            "error" -> {
                obj.str("cid")?.let { cid ->
                    scope.launch { db.messageDao().setStatus(cid, MsgStatus.FAILED) }
                }
            }
        }
    }

    /** Pull messages that arrived while the socket was down and notify for them. */
    private suspend fun catchUp() {
        runCatching { refreshChats() }
        val me = prefs.userId
        db.chatDao().all().forEach { chat ->
            runCatching {
                val res = api.messages(chat.id, chat.lastSeq)
                if (res.messages.isNotEmpty()) {
                    db.messageDao().upsertAll(res.messages.map { it.toEntity(chat.id) })
                    val fresh = res.messages.last()
                    val incoming = res.messages.count { it.from != me }
                    val unread = if (activeChat.value == chat.id) 0 else chat.unread + incoming
                    db.chatDao().upsert(
                        chat.copy(
                            lastText = fresh.text,
                            lastFromId = fresh.from,
                            lastTs = maxOf(chat.lastTs, fresh.ts),
                            updatedAt = maxOf(chat.updatedAt, fresh.ts),
                            lastSeq = maxOf(chat.lastSeq, fresh.seq),
                            unread = unread,
                        )
                    )
                    val lastIncoming = res.messages.lastOrNull { it.from != me }
                    if (lastIncoming != null && !appVisible()) {
                        notifier.message(
                            chat.id,
                            chat.peerName ?: chat.peerUsername ?: chat.title ?: "Yap",
                            lastIncoming.text,
                            lastIncoming.ts,
                        )
                    }
                }
            }
        }
    }

    fun send(chatId: String, text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        val me = prefs.userId ?: return
        val cid = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        scope.launch {
            db.messageDao().upsert(MessageEntity(cid, chatId, 0, me, body, now, MsgStatus.PENDING))
            db.chatDao().get(chatId)?.let { chat ->
                db.chatDao().upsert(
                    chat.copy(
                        lastText = body,
                        lastFromId = me,
                        lastTs = now,
                        updatedAt = now,
                    )
                )
            }
            val sent = socket?.send(frameSend(chatId, cid, body)) == true
            if (!sent && connection.value == Conn.ONLINE) {
                db.messageDao().setStatus(cid, MsgStatus.FAILED)
            }
        }
    }

    fun retry(message: MessageEntity) {
        scope.launch {
            db.messageDao().setStatus(message.id, MsgStatus.PENDING)
            val sent = socket?.send(frameSend(message.chatId, message.id, message.text)) == true
            if (!sent && connection.value == Conn.ONLINE) {
                db.messageDao().setStatus(message.id, MsgStatus.FAILED)
            }
        }
    }

    fun notifyTyping(chatId: String) {
        if (socket == null) return
        socket?.send(buildJsonObject {
            put("t", "typing")
            put("chat", chatId)
            put("on", true)
        }.toString())
    }

    fun sendRead(chatId: String, upTo: Long) {
        if (upTo <= 0) return
        val json = buildJsonObject {
            put("t", "read")
            put("chat", chatId)
            put("upTo", upTo)
        }.toString()
        if (socket?.send(json) != true) {
            scope.launch { runCatching { api.markRead(chatId, upTo) } }
        }
    }

    fun setActive(chatId: String?) {
        activeChat.value = chatId
        if (chatId != null) {
            scope.launch {
                runCatching { loadHistory(chatId) }
                val chat = db.chatDao().get(chatId) ?: return@launch
                db.chatDao().clearUnread(chatId)
                sendRead(chatId, chat.lastSeq)
            }
        }
    }

    suspend fun refreshChats() {
        val me = prefs.userId
        val remote = api.chats()
        remote.forEach { dto ->
            val existing = db.chatDao().get(dto.id)
            val fresh = dto.toEntity(me)
            val merged = if (existing != null && existing.lastTs > fresh.lastTs) {
                fresh.copy(
                    lastText = existing.lastText,
                    lastFromId = existing.lastFromId,
                    lastTs = existing.lastTs,
                    updatedAt = maxOf(existing.updatedAt, fresh.updatedAt),
                    lastSeq = maxOf(existing.lastSeq, fresh.lastSeq),
                )
            } else fresh
            db.chatDao().upsert(merged)
        }
    }

    suspend fun loadHistory(chatId: String) {
        val after = db.messageDao().maxSeq(chatId) ?: 0L
        val res = api.messages(chatId, after)
        if (res.messages.isEmpty()) return
        db.messageDao().upsertAll(res.messages.map { it.toEntity(chatId) })
        val chat = db.chatDao().get(chatId) ?: return
        val last = res.messages.last()
        if (last.ts >= chat.lastTs) {
            db.chatDao().upsert(
                chat.copy(
                    lastText = last.text,
                    lastFromId = last.from,
                    lastTs = last.ts,
                    updatedAt = maxOf(chat.updatedAt, last.ts),
                    lastSeq = maxOf(chat.lastSeq, last.seq),
                )
            )
        } else {
            db.chatDao().upsert(chat.copy(lastSeq = maxOf(chat.lastSeq, last.seq)))
        }
    }

    suspend fun openChatWith(username: String): String {
        val dto = api.createDm(username)
        db.chatDao().upsert(dto.toEntity(prefs.userId))
        return dto.id
    }

    suspend fun findUser(username: String): UserDto = api.findUser(username)

    fun logout() {
        stop()
        scope.launch {
            db.messageDao().clear()
            db.chatDao().clear()
        }
        prefs.clearAuth()
    }

    private fun frameSend(chatId: String, cid: String, text: String): String = buildJsonObject {
        put("t", "send")
        put("cid", cid)
        put("chat", chatId)
        put("text", text)
    }.toString()

    private fun ChatDto.toEntity(meId: String?): ChatEntity {
        val peer = members.firstOrNull { it.id != meId }
        return ChatEntity(
            id = id,
            type = type,
            title = title,
            peerId = peer?.id,
            peerName = peer?.displayName?.ifBlank { peer.username } ?: peer?.username,
            peerUsername = peer?.username,
            lastText = lastMessage?.text,
            lastFromId = lastMessage?.from,
            lastTs = lastMessage?.ts ?: 0,
            updatedAt = updatedAt,
            unread = unread,
            lastSeq = lastSeq,
        )
    }

    private fun MessageDto.toEntity(forChatId: String = chatId) = MessageEntity(
        id = id,
        chatId = forChatId,
        seq = seq,
        senderId = from,
        text = text,
        ts = ts,
        status = MsgStatus.SENT,
    )

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitive?.longOrNull
    private fun JsonObject.bool(key: String): Boolean? = this[key]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull()
}
