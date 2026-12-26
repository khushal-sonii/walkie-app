package com.walkielink.app

import android.app.Application
import com.walkielink.app.data.local.ServerPrefs
import com.walkielink.app.data.network.SocketManager
import com.walkielink.app.data.repository.ChatRepository

class WalkieApplication : Application() {

    lateinit var socketManager: SocketManager
        private set

    lateinit var chatRepository: ChatRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val prefs = ServerPrefs(applicationContext)
        socketManager = SocketManager()
        chatRepository = ChatRepository(
            appContext = applicationContext,
            serverPrefs = prefs,
            socketManager = socketManager
        )
        chatRepository.startNetworkMonitoring()
    }
}
