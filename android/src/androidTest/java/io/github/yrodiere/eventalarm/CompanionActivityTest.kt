package io.github.yrodiere.eventalarm

import android.view.View
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionActivityTest {
    @Test fun launcherAndScreenShowCompanionName() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val info = activity.packageManager.getActivityInfo(activity.componentName, 0)
                val label = info.loadLabel(activity.packageManager).toString()
                assertEquals("Event Alarm Companion for Pebble", label)
                val matches = arrayListOf<View>()
                activity.window.decorView.findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT)
                assertTrue(matches.any { it.isShown })
            }
        }
    }
}
