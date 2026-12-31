package io.github.yrodiere.calendaralarm

import android.app.Activity
import android.app.Instrumentation.ActivityResult
import android.content.IntentFilter
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionActivityTest {
    @Test fun upcomingGroupsByCachePriorityAndCountsOverflow() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.READ_CALENDAR)
        val status = context.getSharedPreferences("status", 0)
        val original = status.getString("upcoming", null)
        val exemptionPrompt = instrumentation.addMonitor(
            IntentFilter(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply { addDataScheme("package") },
            ActivityResult(Activity.RESULT_CANCELED, null), true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    fun views(text: String): List<View> = arrayListOf<View>().also {
                        activity.window.decorView.findViewsWithText(it, text, View.FIND_VIEWS_WITH_TEXT)
                    }
                    val tab = views("Upcoming").filterIsInstance<android.widget.TextView>().single()
                    val rows = org.json.JSONArray()
                    val now = System.currentTimeMillis() / 1000
                    for (n in 0..36) {
                        rows.put(org.json.JSONObject().put("id", n + 1).put("due", now + n * 86400L)
                            .put("title", "Reminder #$n!"))
                    }
                    status.edit().putString("upcoming", rows.toString()).commit()
                    generateSequence(tab.parent) { it.parent }
                        .filterIsInstance<com.google.android.material.tabs.TabLayout.TabView>().first().performClick()
                    assertTrue(views("Next for watch").isNotEmpty())
                    assertTrue(views("Later reminders").isNotEmpty())
                    fun parentOf(n: Int) = views("Reminder #$n!").single().parent.parent
                    assertEquals(parentOf(1), parentOf(24))
                    assertTrue(parentOf(24) !== parentOf(25))
                    assertEquals(parentOf(25), parentOf(34))
                    assertTrue(views("Reminder #35!").isEmpty())
                    assertTrue(views("+2 more reminders").isNotEmpty())
                }
            }
        } finally {
            instrumentation.removeMonitor(exemptionPrompt)
            status.edit().putString("upcoming", original).commit()
        }
    }

    @Test fun syntheticReminderReportsDisconnectedWithoutCalendarAccess() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        org.junit.Assume.assumeTrue(context.packageManager.getLaunchIntentForPackage("coredevices.coreapp") == null)
        val status = context.getSharedPreferences("status", 0)
        status.edit().remove("testResult").commit()
        val finished = java.util.concurrent.CountDownLatch(1)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "testResult") finished.countDown()
        }
        status.registerOnSharedPreferenceChangeListener(listener)
        try {
            instrumentation.runOnMainSync { TestReminder.start(context) }
            assertTrue(finished.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals("Watch disconnected", status.getString("testResult", null))
        } finally {
            status.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    @Test fun settingsLinksMismatchedAndLegacyWatchappsToTheCompanionRelease() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName!!
        val status = context.getSharedPreferences("status", 0)
        val releases = "https://github.com/yrodiere/calendar-alarm/releases"
        val expected = if (version == "0.0.0") releases else "$releases/tag/v$version"
        val monitor = instrumentation.addMonitor(
            IntentFilter(android.content.Intent.ACTION_VIEW).apply {
                addDataScheme("https")
                addDataAuthority("github.com", null)
                addDataPath(android.net.Uri.parse(expected).path!!, android.os.PatternMatcher.PATTERN_LITERAL)
            }, ActivityResult(Activity.RESULT_CANCELED, null), true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    fun links(): List<View> {
                        val matches = arrayListOf<View>()
                        activity.window.decorView.findViewsWithText(matches, "Open GitHub release", View.FIND_VIEWS_WITH_TEXT)
                        return matches.filter { it.isShown }
                    }
                    assertTrue(links().isEmpty())
                    for (installed in listOf("0.1.0", "")) {
                        status.edit().putString("watchRelease", installed).commit()
                        links().single().performClick()
                    }
                    assertEquals(2, monitor.hits)
                    status.edit().putString("watchRelease", version).commit()
                    assertTrue(links().isEmpty())
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            status.edit().remove("watchRelease").commit()
        }
    }

    @Test fun launcherAndSettingsReflectBatteryExemption() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val power = context.getSystemService(PowerManager::class.java)
        val originallyExempt = power.isIgnoringBatteryOptimizations(context.packageName)
        fun setExempt(exempt: Boolean) {
            val prefix = if (exempt) "+" else "-"
            val output = instrumentation.uiAutomation.executeShellCommand("cmd deviceidle whitelist $prefix${context.packageName}")
            ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
        }
        val filter = IntentFilter(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply { addDataScheme("package") }
        val monitor = instrumentation.addMonitor(filter, ActivityResult(Activity.RESULT_CANCELED, null), true)
        fun visible(activity: MainActivity, text: String): List<View> {
            val matches = arrayListOf<View>()
            activity.window.decorView.findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT)
            return matches.filter { it.isShown }
        }
        try {
            setExempt(false)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val info = activity.packageManager.getActivityInfo(activity.componentName, 0)
                    val label = info.loadLabel(activity.packageManager).toString()
                    assertEquals("Calendar Alarm Companion for Pebble", label)
                    assertTrue(visible(activity, label).isNotEmpty())
                    assertEquals(1, monitor.hits)
                    assertTrue(visible(activity, "Status: Not exempt").isNotEmpty())
                    visible(activity, "Request exemption").single().performClick()
                    assertEquals(2, monitor.hits)
                }
                scenario.recreate()
                scenario.onActivity { assertEquals(2, monitor.hits) }
            }
            setExempt(true)
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    assertTrue(visible(activity, "Status: Exempt").isNotEmpty())
                    assertTrue(visible(activity, "Request exemption").isEmpty())
                    assertEquals(2, monitor.hits)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
            setExempt(originallyExempt)
        }
    }
}
