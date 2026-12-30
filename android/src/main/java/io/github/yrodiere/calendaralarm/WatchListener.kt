package io.github.yrodiere.calendaralarm

import io.rebble.pebblekit2.client.BasePebbleListenerService
import io.rebble.pebblekit2.client.DefaultPebbleAndroidAppPicker
import io.rebble.pebblekit2.common.model.*
import java.util.UUID

class WatchListener : BasePebbleListenerService() {
    override fun onCreate() {
        super.onCreate()
        DefaultPebbleAndroidAppPicker.getInstance(this).enableAutoSelect = false
    }

    override fun onAppOpened(watchappUUID: UUID, watch: WatchIdentifier) {
        if (watchappUUID == WatchLink.APP &&
            checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            SyncJob.request(this)
        }
    }

    override fun onAppClosed(watchappUUID: UUID, watch: WatchIdentifier) {
        if (watchappUUID == WatchLink.APP) {
            val status = getSharedPreferences("status", 0)
            if (status.getString("verifiedWatch", null) == watch.value)
                status.edit().remove("verifiedWatch").apply()
        }
    }

    override suspend fun onMessageReceived(
        watchappUUID: UUID, data: PebbleDictionary, watch: WatchIdentifier
    ): ReceiveResult {
        val token = data[WatchProtocol.APPLIED.toUInt()] as? PebbleDictionaryItem.UInt32 ?: return ReceiveResult.Nack
        if (watchappUUID != WatchLink.APP) return ReceiveResult.Nack
        val capacity = data[WatchProtocol.CACHE_CAPACITY.toUInt()] as? PebbleDictionaryItem.UInt32
        val installation = data[WatchProtocol.INSTALLATION.toUInt()] as? PebbleDictionaryItem.UInt32
        val revision = data[WatchProtocol.CACHE_REVISION.toUInt()] as? PebbleDictionaryItem.UInt32
        val agenda = data[WatchProtocol.AGENDA_CAPACITY.toUInt()] as? PebbleDictionaryItem.UInt32
        WatchLink.applied(token.value.toInt(), watch.value, capacity?.value?.toInt(), installation?.value?.toLong(), revision?.value?.toLong(),
            (agenda?.value?.toLong() ?: 0) >= Agenda.BYTES,
            (data[WatchProtocol.RELEASE_VERSION.toUInt()] as? PebbleDictionaryItem.Text)?.value)
        return ReceiveResult.Ack
    }
}
