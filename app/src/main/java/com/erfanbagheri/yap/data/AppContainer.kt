package com.erfanbagheri.yap.data

import android.content.Context
import androidx.room.Room
import com.erfanbagheri.yap.data.db.AppDatabase
import com.erfanbagheri.yap.util.Notifier
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicBoolean

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val prefs = Prefs(appContext)
    val db: AppDatabase = Room.databaseBuilder(appContext, AppDatabase::class.java, "yap.db").build()
    val api = Api(prefs)
    val notifier = Notifier(appContext)
    val appVisible = AtomicBoolean(false)
    val pendingChat = MutableStateFlow<String?>(null)
    val repo = ChatRepository(prefs, api, db, notifier, appVisible::get)
    val session = SessionRepository(prefs, api, repo)
}
