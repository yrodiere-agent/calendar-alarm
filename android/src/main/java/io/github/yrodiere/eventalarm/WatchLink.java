package io.github.yrodiere.eventalarm;

import android.content.Context;
import android.os.SystemClock;
import io.rebble.pebblekit2.client.DefaultPebbleAndroidAppPicker;
import io.rebble.pebblekit2.client.PebbleAndroidAppPicker;
import io.rebble.pebblekit2.client.java.DefaultJavaPebbleSender;
import io.rebble.pebblekit2.client.java.JavaPebbleAndroidAppPicker;
import io.rebble.pebblekit2.common.model.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

final class WatchLink implements AutoCloseable {
    static final UUID APP = UUID.fromString("e2ca6b4e-92b1-4216-b1e1-2f264c1ed97f");
    private static final String PHONE = "coredevices.coreapp";
    private static final AtomicInteger sequence = new AtomicInteger(ThreadLocalRandom.current().nextInt(1, Integer.MAX_VALUE));
    private static final Map<Integer, BlockingQueue<String>> pending = new ConcurrentHashMap<>();
    private final DefaultJavaPebbleSender sender;
    private final PebbleAndroidAppPicker picker;

    WatchLink(Context c) {
        picker = DefaultPebbleAndroidAppPicker.getInstance(c);
        picker.setEnableAutoSelect(false);
        sender = new DefaultJavaPebbleSender(c);
    }

    static void applied(int request, String watch) {
        BlockingQueue<String> queue = pending.get(request);
        if (queue != null) queue.offer(watch);
    }

    static PebbleDictionaryItem number(long value) {
        return new PebbleDictionaryItem.UInt32(value);
    }

    static Map<Integer, PebbleDictionaryItem> reminder(JSONObject row, boolean cancel) throws JSONException {
        Map<Integer, PebbleDictionaryItem> data = new HashMap<>();
        data.put(1, number(row.getLong("id")));
        data.put(2, number(row.getLong("due")));
        if (cancel) data.put(4, number(1));
        else {
            data.put(8, number(row.getLong("start")));
            data.put(12, number(row.getBoolean("allDay") ? 1 : 0));
            data.put(3, new PebbleDictionaryItem.Text(row.getString("title")));
        }
        return data;
    }

    private boolean exchange(Map<Integer, PebbleDictionaryItem> fields) throws Exception {
        int request = sequence.updateAndGet(n -> n == Integer.MAX_VALUE ? 1 : n + 1);
        Map<Integer, PebbleDictionaryItem> packet = new HashMap<>(fields);
        packet.put(0, number(1));
        packet.put(9, number(request));
        BlockingQueue<String> replies = new LinkedBlockingQueue<>();
        pending.put(request, replies);
        try {
            CompletableFuture<Map<WatchIdentifier, TransmissionResult>> sent = new CompletableFuture<>();
            sender.sendDataToPebble(APP, packet, sent::complete);
            Map<WatchIdentifier, TransmissionResult> results = sent.get(12, TimeUnit.SECONDS);
            if (results == null || results.isEmpty()) throw new IllegalStateException("Waiting for the paired Pebble");
            Set<String> outstanding = new HashSet<>();
            for (Map.Entry<WatchIdentifier, TransmissionResult> entry : results.entrySet()) {
                if (entry.getValue() == TransmissionResult.FailedNoPermissions.INSTANCE)
                    throw new IllegalStateException("Allow the Event Alarm companion in the Pebble app");
                if (entry.getValue() == TransmissionResult.FailedDifferentAppOpen.INSTANCE) return false;
                if (entry.getValue() != TransmissionResult.Success.INSTANCE)
                    throw new IllegalStateException("PebbleKit 2 delivery failed: " + entry.getValue());
                outstanding.add(entry.getKey().getValue());
            }
            long deadline = SystemClock.elapsedRealtime() + 4000;
            while (!outstanding.isEmpty()) {
                String watch = replies.poll(deadline - SystemClock.elapsedRealtime(), TimeUnit.MILLISECONDS);
                if (watch == null) throw new IllegalStateException("Waiting for watch confirmation");
                outstanding.remove(watch);
            }
            return true;
        } finally {
            pending.remove(request);
        }
    }

    void open() throws Exception {
        if (!picker.getAllEligibleApps().contains(PHONE)) throw new IllegalStateException("Install the Pebble mobile app");
        CompletableFuture<Void> selected = new CompletableFuture<>();
        JavaPebbleAndroidAppPicker.selectApp(picker, PHONE, () -> selected.complete(null));
        selected.get(5, TimeUnit.SECONDS);
        if (exchange(Collections.emptyMap())) return;
        CompletableFuture<Map<WatchIdentifier, TransmissionResult>> launch = new CompletableFuture<>();
        sender.startAppOnTheWatch(APP, launch::complete);
        launch.get(12, TimeUnit.SECONDS);
        for (int attempt = 0; attempt < 8; attempt++) {
            Thread.sleep(500);
            if (exchange(Collections.emptyMap())) return;
        }
        throw new IllegalStateException("Waiting for Event Alarm to open on the watch");
    }

    void apply(Map<Integer, PebbleDictionaryItem> fields) throws Exception {
        if (!exchange(fields)) throw new IllegalStateException("Event Alarm closed during sync");
    }

    @Override public void close() {
        sender.close();
    }
}
