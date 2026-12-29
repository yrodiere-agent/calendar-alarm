package io.github.yrodiere.eventalarm;

import android.Manifest;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.provider.CalendarContract;
import android.util.Log;
import org.json.*;
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem;
import java.util.*;
import java.util.concurrent.*;

public class SyncJob extends JobService {
    private static final int CHANGES = 1, PERIODIC = 2, NOW = 3, TEST = 4;
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Map<JobParameters, Future<?>> running = new HashMap<>();

    private static JobInfo.Builder job(Context c, int id) {
        return new JobInfo.Builder(id, new ComponentName(c, SyncJob.class));
    }

    private static void observe(Context c) {
        c.getSystemService(JobScheduler.class).schedule(job(c, CHANGES)
                .addTriggerContentUri(new JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(1000).setTriggerContentMaxDelay(3000).build());
    }

    static void enable(Context c) {
        if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return;
        JobScheduler scheduler = c.getSystemService(JobScheduler.class);
        if (scheduler.getPendingJob(CHANGES) == null) observe(c);
        if (scheduler.getPendingJob(PERIODIC) == null)
            scheduler.schedule(job(c, PERIODIC).setPeriodic(15 * 60 * 1000).setPersisted(true).build());
        request(c);
    }

    static void request(Context c) {
        c.getSystemService(JobScheduler.class).schedule(job(c, NOW).setOverrideDeadline(0).build());
    }

    static void testReminder(Context c) {
        JobScheduler scheduler = c.getSystemService(JobScheduler.class);
        if (scheduler.getPendingJob(TEST) != null) return;
        int result = scheduler.schedule(job(c, TEST).setOverrideDeadline(0).build());
        c.getSharedPreferences("status", 0).edit().putString("testResult",
                result == JobScheduler.RESULT_SUCCESS ? "Sending test reminder…" : "Could not start the test").apply();
    }

    private void testStatus(String text) {
        getSharedPreferences("status", 0).edit().putString("testResult", text).apply();
    }

    private void sendTestReminder() throws Exception {
        try (WatchLink link = new WatchLink(this)) {
            link.open();
            long due = System.currentTimeMillis() / 1000 + 5;
            JSONObject row = new JSONObject().put("id", 0xffffffffL).put("due", due)
                    .put("start", due).put("title", "Test reminder").put("allDay", false);
            link.apply(WatchLink.reminder(row, false));
            testStatus("Watch confirmed the test reminder");
            link.apply(Collections.singletonMap(11, WatchLink.number(1)));
        }
    }

    static void resend(Context c) {
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("resend", true);
        c.getSystemService(JobScheduler.class).schedule(job(c, NOW).setExtras(extras).setOverrideDeadline(0).build());
    }

    private void status(String message) {
        getSharedPreferences("status", 0).edit().putString("message", message).apply();
    }

    @Override public boolean onStartJob(JobParameters params) {
        running.put(params, executor.submit(() -> {
            boolean retry = false;
            try {
                if (params.getJobId() == TEST) sendTestReminder();
                else synchronize(params.getExtras().getBoolean("resend"));
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception failure) {
                if (params.getJobId() == TEST) {
                    String detail = failure.getMessage();
                    testStatus("Test incomplete" + (detail == null ? "" : " — " + detail));
                } else {
                    retry = true;
                    status(failure.getMessage());
                }
                Log.w("EventAlarm", "Sync pending", failure);
            }
            boolean reschedule = retry;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (running.remove(params) == null) return;
                if (params.getJobId() == CHANGES) {
                    observe(this);
                    if (reschedule) request(this);
                }
                jobFinished(params, reschedule && params.getJobId() == NOW);
            });
        }));
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        Future<?> task = running.remove(params);
        if (task != null) task.cancel(true);
        if (params.getJobId() == TEST) {
            testStatus("Test interrupted");
            return false;
        }
        return true;
    }

    private static void store(SharedPreferences.Editor edit) {
        if (!edit.commit()) throw new IllegalStateException("Could not save sync progress");
    }

    private void synchronize(boolean resend) throws Exception {
        Map<String,String> desired = new CalendarReader(this).read(System.currentTimeMillis() / 1000);
        SharedPreferences known = getSharedPreferences("watch", 0);
        SharedPreferences settings = getSharedPreferences("settings", 0);
        int snooze = settings.getInt("snooze", 600);
        int timeout = settings.getInt("timeout", 30);
        int catchup = settings.getInt("catchup", 43200);
        Map<Integer, PebbleDictionaryItem> config = new HashMap<>();
        config.put(5, WatchLink.number(snooze));
        config.put(6, WatchLink.number(timeout));
        config.put(7, WatchLink.number(catchup));
        String intervals = snooze + ":" + timeout + ":" + catchup;
        String previousConfig = known.getString("config", "");
        Set<String> obsolete = new HashSet<>(known.getAll().keySet());
        obsolete.remove("config");
        obsolete.removeAll(desired.keySet());
        boolean changed = !obsolete.isEmpty();
        for (Map.Entry<String,String> item : desired.entrySet())
            changed |= !item.getValue().equals(known.getString(item.getKey(), ""));
        if (!resend && !changed && (intervals.equals(previousConfig) || (desired.isEmpty() && previousConfig.isEmpty()))) {
            status(desired.size() + " calendar reminders · schedule current");
            return;
        }
        status(desired.size() + " calendar reminders · connecting to watch");
        try (WatchLink link = new WatchLink(this)) {
            link.open();
            if (resend || !intervals.equals(previousConfig)) {
                link.apply(config);
                store(known.edit().putString("config", intervals));
            }
            for (String key : obsolete) {
                String[] pair = key.split(":");
                JSONObject row = new JSONObject().put("id", Long.parseLong(pair[0])).put("due", Long.parseLong(pair[1]));
                link.apply(WatchLink.reminder(row, true));
                store(known.edit().remove(key));
            }
            for (Map.Entry<String,String> item : desired.entrySet()) {
                if (!resend && item.getValue().equals(known.getString(item.getKey(), ""))) continue;
                // Keep the identity even if the watch applies the update and the reply is lost.
                store(known.edit().putString(item.getKey(), "pending"));
                link.apply(WatchLink.reminder(new JSONObject(item.getValue()), false));
                store(known.edit().putString(item.getKey(), item.getValue()));
            }
            link.apply(Collections.singletonMap(11, WatchLink.number(1)));
            status(desired.size() + " calendar reminders · watch confirmed");
        }
    }
}
