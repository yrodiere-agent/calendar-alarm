package io.github.yrodiere.eventalarm;

import io.rebble.pebblekit2.client.DefaultPebbleAndroidAppPicker;
import io.rebble.pebblekit2.client.java.BaseJavaPebbleListenerService;
import io.rebble.pebblekit2.common.model.*;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

public class WatchListener extends BaseJavaPebbleListenerService {
    @Override public void onCreate() {
        super.onCreate();
        DefaultPebbleAndroidAppPicker.getInstance(this).setEnableAutoSelect(false);
    }

    @Override protected void onMessageReceived(UUID app, Map<Integer, ? extends PebbleDictionaryItem> data,
                                               String watch, Consumer<ReceiveResult> respond) {
        PebbleDictionaryItem token = data.get(10);
        if (WatchLink.APP.equals(app) && token instanceof PebbleDictionaryItem.UInt32) {
            WatchLink.applied(Integer.parseUnsignedInt(token.getValue().toString()), watch);
            respond.accept(ReceiveResult.Ack.INSTANCE);
        } else respond.accept(ReceiveResult.Nack.INSTANCE);
    }
}
