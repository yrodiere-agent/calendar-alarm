package io.github.yrodiere.eventalarm

import io.rebble.pebblekit2.client.BasePebbleListenerService
import io.rebble.pebblekit2.client.DefaultPebbleAndroidAppPicker
import io.rebble.pebblekit2.common.model.*
import java.util.UUID

class WatchListener : BasePebbleListenerService() {
    override fun onCreate() {
        super.onCreate()
        DefaultPebbleAndroidAppPicker.getInstance(this).enableAutoSelect = false
    }

    override suspend fun onMessageReceived(
        watchappUUID: UUID, data: PebbleDictionary, watch: WatchIdentifier
    ): ReceiveResult {
        val token = data[WatchProtocol.APPLIED.toUInt()] as? PebbleDictionaryItem.UInt32 ?: return ReceiveResult.Nack
        if (watchappUUID != WatchLink.APP) return ReceiveResult.Nack
        val capacity = data[WatchProtocol.CACHE_CAPACITY.toUInt()] as? PebbleDictionaryItem.UInt32
        WatchLink.applied(token.value.toInt(), watch.value, capacity?.value?.toInt())
        return ReceiveResult.Ack
    }
}
