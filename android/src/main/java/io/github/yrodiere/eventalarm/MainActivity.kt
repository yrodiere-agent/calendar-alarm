package io.github.yrodiere.eventalarm

import android.Manifest.permission.READ_CALENDAR
import android.content.DialogInterface
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.provider.CalendarContract.Calendars
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import android.view.WindowInsets
import android.view.WindowInsetsController
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textview.MaterialTextView
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {
    private lateinit var form: LinearLayout
    private val settings by lazy { getSharedPreferences("settings", 0) }
    private val status by lazy { getSharedPreferences("status", 0) }
    private lateinit var message: TextView
    private lateinit var testResult: TextView
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> showStatus() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val scroll = ScrollView(this)
        form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(24))
        }
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            val padding = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }
        scroll.addView(form)
        setContentView(scroll)
        val light = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (light) bars else 0, bars)
        render()
        SyncJob.enable(this)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun showStatus() {
        val result = status.getString("testResult", "").orEmpty()
        testResult.text = result
        testResult.visibility = if (result.isEmpty()) View.GONE else View.VISIBLE
        message.text = status.getString("message", "Reading calendar…")
    }

    override fun onStart() {
        super.onStart()
        status.registerOnSharedPreferenceChangeListener(listener)
        showStatus()
    }

    override fun onStop() {
        status.unregisterOnSharedPreferenceChangeListener(listener)
        super.onStop()
    }

    private fun button(title: String, style: Int, action: () -> Unit) =
        MaterialButton(this, null, style).apply {
            text = title
            setOnClickListener { action() }
        }

    private fun label(parent: LinearLayout, title: String, appearance: Int) =
        MaterialTextView(this).apply {
            setTextAppearance(appearance)
            text = title
            parent.addView(this)
        }

    private fun heading(text: String) {
        label(form, text, MaterialR.style.TextAppearance_Material3_TitleMedium)
            .setPadding(0, dp(18), 0, dp(4))
    }

    private fun supportingText(parent: LinearLayout, resource: Int) {
        val text = label(parent, getString(resource), MaterialR.style.TextAppearance_Material3_BodyMedium)
        text.setTextColor(MaterialColors.getColor(text, MaterialR.attr.colorOnSurfaceVariant))
    }

    private fun check(group: String, value: String, title: String) {
        val key = "$group.$value"
        val choice = MaterialCheckBox(this)
        choice.text = title
        choice.isChecked = settings.getBoolean(key, value != "declined")
        choice.setOnCheckedChangeListener { _, enabled ->
            settings.edit().putBoolean(key, enabled).apply()
            SyncJob.request(this)
        }
        form.addView(choice)
    }

    private fun group(title: String, key: String, description: Int, vararg values: String) {
        heading(title)
        supportingText(form, description)
        for (value in values) {
            val name = if (key == "response" && value == "unknown") "No known invitation response"
                else value.replaceFirstChar { it.uppercaseChar() }
            check(key, value, name)
        }
    }

    private fun duration(total: Int): String {
        if (total == 0) return "0 seconds"
        return listOf(total / 3600 to "hour", total / 60 % 60 to "minute", total % 60 to "second")
            .filter { it.first > 0 }
            .joinToString(" ") { (count, unit) -> if (count == 1) "1 $unit" else "$count ${unit}s" }
    }

    private fun wheel(row: LinearLayout, name: String, maximum: Int, initial: Int): NumberPicker {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(MaterialTextView(this).apply { text = name })
        return NumberPicker(this).apply {
            contentDescription = name
            maxValue = maximum
            wrapSelectorWheel = false
            value = initial
            column.addView(this)
        }
    }

    private fun timing(title: String, key: String, description: Int, fallback: Int, minimum: Int, maximum: Int) {
        val setting = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            val ripple = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            setBackgroundResource(ripple.resourceId)
            isFocusable = true
        }
        fun summary(seconds: Int) = "$title  ·  ${duration(seconds)}"
        val headline = label(setting, summary(settings.getInt(key, fallback)), MaterialR.style.TextAppearance_Material3_BodyLarge)
        supportingText(setting, description)
        form.addView(setting)
        setting.setOnClickListener {
            val value = settings.getInt(key, fallback)
            val row = LinearLayout(this).apply { setPadding(dp(12), dp(16), dp(12), 0) }
            val hours = wheel(row, "Hours", maximum / 3600, value / 3600)
            val minutes = wheel(row, "Minutes", 59, value / 60 % 60)
            val seconds = wheel(row, "Seconds", 59, value % 60)
            val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setView(row)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).show()
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                row.clearFocus()
                val total = hours.value * 3600 + minutes.value * 60 + seconds.value
                if (total in minimum..maximum) {
                    settings.edit().putInt(key, total).apply()
                    headline.text = summary(total)
                    SyncJob.request(this)
                    dialog.dismiss()
                } else {
                    Toast.makeText(this, "Choose ${duration(minimum)} to ${duration(maximum)}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun render() {
        form.removeAllViews()
        label(form, getString(R.string.app_name), MaterialR.style.TextAppearance_Material3_HeadlineMedium)
        message = label(form, "", MaterialR.style.TextAppearance_Material3_BodyMedium)
        val buttons = LinearLayout(this).apply { setPadding(0, dp(8), 0, 0) }
        form.addView(buttons)
        buttons.addView(button("Test reminder", MaterialR.attr.materialButtonStyle) { SyncJob.testReminder(this) })
        testResult = label(form, "", MaterialR.style.TextAppearance_Material3_BodyMedium)
        testResult.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        showStatus()
        if (checkSelfPermission(READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            message.visibility = View.GONE
            form.addView(button("Allow calendar access", MaterialR.attr.materialButtonOutlinedStyle) {
                requestPermissions(arrayOf(READ_CALENDAR), 1)
            })
            return
        }
        val sync = button("Sync now", MaterialR.attr.materialButtonOutlinedStyle) { SyncJob.request(this, resend = true) }
        buttons.addView(sync, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        heading("Alarm timing")
        timing("Snooze", "snooze", R.string.snooze_summary, 600, 1, 86400)
        timing("Auto-snooze timeout", "timeout", R.string.timeout_summary, 30, 1, 86400)
        timing("Catch-up window", "catchup", R.string.catchup_summary, 43200, 0, 604800)
        heading("Visible calendars")
        supportingText(form, R.string.calendar_summary)
        val columns = arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME)
        contentResolver.query(Calendars.CONTENT_URI, columns, "${Calendars.VISIBLE}=1", null,
            Calendars.CALENDAR_DISPLAY_NAME)?.use { c ->
            while (c.moveToNext()) check("calendar", c.getString(0), "${c.getString(1)} · ${c.getString(2)}")
        }
        group("Attendance", "response", R.string.attendance_summary, "accepted", "tentative", "declined", "unanswered", "unknown")
        group("Event duration", "duration", R.string.duration_summary, "timed", "all-day")
        group("Availability", "availability", R.string.availability_summary, "busy", "free", "tentative", "unknown")
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        render()
        SyncJob.enable(this)
    }
}
