package br.com.vipdesk.mobile

import android.app.Application
import br.com.vipdesk.mobile.data.notifications.MessageNotifier
import br.com.vipdesk.mobile.di.AppContainer

class VipDeskApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContainer.init(this)
        br.com.vipdesk.mobile.data.network.Connectivity.init(this)
        br.com.vipdesk.mobile.data.outbox.Outbox.init(this)
        br.com.vipdesk.mobile.data.push.PushRegistrar.init(this)
        // Sessão já aberta: garante o token registrado (pode ter sido renovado)
        br.com.vipdesk.mobile.data.push.PushRegistrar.registerCurrentToken()
        MessageNotifier.start(this, AppContainer.socketService)
    }
}
