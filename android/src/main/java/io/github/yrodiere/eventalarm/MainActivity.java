package io.github.yrodiere.eventalarm;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.CalendarContract.Calendars;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textview.MaterialTextView;

public class MainActivity extends AppCompatActivity {
    private LinearLayout form;
    private SharedPreferences settings, status;
    private TextView message, testResult;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (p, key) -> showStatus();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        androidx.core.view.WindowInsetsControllerCompat bars =
                androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        boolean light = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                != android.content.res.Configuration.UI_MODE_NIGHT_YES;
        bars.setAppearanceLightStatusBars(light);
        bars.setAppearanceLightNavigationBars(light);
        settings = getSharedPreferences("settings", 0);
        status = getSharedPreferences("status", 0);
        ScrollView scroll = new ScrollView(this);
        form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(12), dp(20), dp(24));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        scroll.addView(form);
        setContentView(scroll);
        render();
        SyncJob.enable(this);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void showStatus() {
        String result = status.getString("testResult", "");
        testResult.setText(result);
        testResult.setVisibility(result.isEmpty() ? View.GONE : View.VISIBLE);
        message.setText(status.getString("message", "Reading calendar…"));
    }

    @Override protected void onStart() {
        super.onStart();
        status.registerOnSharedPreferenceChangeListener(listener);
        showStatus();
    }

    @Override protected void onStop() {
        status.unregisterOnSharedPreferenceChangeListener(listener);
        super.onStop();
    }

    private MaterialButton button(String text, int style, View.OnClickListener action) {
        MaterialButton b = new MaterialButton(this, null, style);
        b.setText(text);
        b.setOnClickListener(action);
        return b;
    }

    private TextView label(LinearLayout parent, String text, int appearance) {
        MaterialTextView v = new MaterialTextView(this);
        v.setTextAppearance(appearance);
        v.setText(text);
        parent.addView(v);
        return v;
    }

    private void heading(String text) {
        label(form, text, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
                .setPadding(0, dp(18), 0, dp(4));
    }

    private void supportingText(LinearLayout parent, int resource) {
        TextView text = label(parent, getString(resource),
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        text.setTextColor(com.google.android.material.color.MaterialColors.getColor(text,
                com.google.android.material.R.attr.colorOnSurfaceVariant));
    }

    private void check(String group, String value, String title) {
        String key = group + "." + value;
        MaterialCheckBox choice = new MaterialCheckBox(this);
        choice.setText(title);
        choice.setChecked(settings.getBoolean(key, !value.equals("declined")));
        choice.setOnCheckedChangeListener((b, enabled) -> {
            settings.edit().putBoolean(key, enabled).apply();
            SyncJob.request(this);
        });
        form.addView(choice);
    }

    private void group(String title, String key, int description, String... values) {
        heading(title);
        supportingText(form, description);
        for (String value : values) {
            String name = Character.toUpperCase(value.charAt(0)) + value.substring(1);
            if (key.equals("response") && value.equals("unknown")) name = "No known invitation response";
            check(key, value, name);
        }
    }

    private static String duration(int total) {
        if (total == 0) return "0 seconds";
        StringBuilder text = new StringBuilder();
        int[] parts = { total / 3600, total / 60 % 60, total % 60 };
        String[] units = {"hour", "minute", "second"};
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] == 0) continue;
            if (text.length() > 0) text.append(" ");
            text.append(parts[i]).append(" ").append(units[i]);
            if (parts[i] != 1) text.append("s");
        }
        return text.toString();
    }

    private NumberPicker wheel(LinearLayout row, String name, int maximum, int value) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        row.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        MaterialTextView unit = new MaterialTextView(this);
        unit.setText(name);
        column.addView(unit);
        NumberPicker picker = new NumberPicker(this);
        picker.setContentDescription(name);
        picker.setMaxValue(maximum);
        picker.setWrapSelectorWheel(false);
        picker.setValue(value);
        column.addView(picker);
        return picker;
    }

    private void timing(String title, String key, int description, int fallback, int minimum, int maximum) {
        LinearLayout setting = new LinearLayout(this);
        setting.setOrientation(LinearLayout.VERTICAL);
        setting.setPadding(dp(12), dp(10), dp(12), dp(10));
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        setting.setBackgroundResource(ripple.resourceId);
        setting.setFocusable(true);
        TextView headline = label(setting, title + "  ·  " + duration(settings.getInt(key, fallback)),
                com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
        supportingText(setting, description);
        form.addView(setting);
        setting.setOnClickListener(v -> {
            int value = settings.getInt(key, fallback);
            LinearLayout row = new LinearLayout(this);
            row.setPadding(dp(12), dp(16), dp(12), 0);
            NumberPicker h = wheel(row, "Hours", maximum / 3600, value / 3600);
            NumberPicker m = wheel(row, "Minutes", 59, value / 60 % 60);
            NumberPicker s = wheel(row, "Seconds", 59, value % 60);
            androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                    .setTitle(title).setView(row).setNegativeButton("Cancel", null)
                    .setPositiveButton("Save", null).create();
            dialog.show();
            dialog.getButton(-1).setOnClickListener(save -> {
                row.clearFocus();
                int seconds = h.getValue() * 3600 + m.getValue() * 60 + s.getValue();
                if (seconds < minimum || seconds > maximum) {
                    Toast.makeText(this, "Choose " + duration(minimum) + " to " + duration(maximum),
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                settings.edit().putInt(key, seconds).apply();
                headline.setText(title + "  ·  " + duration(seconds));
                SyncJob.request(this);
                dialog.dismiss();
            });
        });
    }

    private void render() {
        form.removeAllViews();
        label(form, getString(R.string.screen_title), com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium);
        message = label(form, "", com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, dp(8), 0, 0);
        form.addView(buttons);
        buttons.addView(button("Test reminder", com.google.android.material.R.attr.materialButtonStyle,
                v -> SyncJob.testReminder(this)));
        testResult = label(form, "", com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        testResult.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        showStatus();
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            message.setVisibility(View.GONE);
            form.addView(button("Allow calendar access", com.google.android.material.R.attr.materialButtonOutlinedStyle,
                    v -> requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, 1)));
            return;
        }
        MaterialButton sync = button("Sync now", com.google.android.material.R.attr.materialButtonOutlinedStyle,
                v -> SyncJob.resend(this));
        LinearLayout.LayoutParams spacing = new LinearLayout.LayoutParams(-2, -2);
        spacing.setMarginStart(dp(8));
        buttons.addView(sync, spacing);
        heading("Alarm timing");
        timing("Snooze", "snooze", R.string.snooze_summary, 600, 1, 86400);
        timing("Auto-snooze timeout", "timeout", R.string.timeout_summary, 30, 1, 86400);
        timing("Catch-up window", "catchup", R.string.catchup_summary, 43200, 0, 604800);
        heading("Visible calendars");
        supportingText(form, R.string.calendar_summary);
        try (Cursor c = getContentResolver().query(Calendars.CONTENT_URI, new String[]{Calendars._ID,
                Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME}, Calendars.VISIBLE + "=1", null,
                Calendars.CALENDAR_DISPLAY_NAME)) {
            if (c != null) while (c.moveToNext()) check("calendar", c.getString(0), c.getString(1) + " · " + c.getString(2));
        }
        group("Attendance", "response", R.string.attendance_summary, "accepted", "tentative", "declined", "unanswered", "unknown");
        group("Event duration", "duration", R.string.duration_summary, "timed", "all-day");
        group("Availability", "availability", R.string.availability_summary, "busy", "free", "tentative", "unknown");
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        render();
        SyncJob.enable(this);
    }
}
