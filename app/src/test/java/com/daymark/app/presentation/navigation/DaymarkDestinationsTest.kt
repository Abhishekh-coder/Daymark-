package com.daymark.app.presentation.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DaymarkDestinationsTest {

    @Test
    fun `edit task route formats task id`() {
        assertEquals("edit_task/42", DaymarkRoute.EditTask.createRoute("42"))
    }

    @Test
    fun `bottom bar routes include primary destinations and exclude subscreens`() {
        assertTrue(DaymarkRoute.Dashboard.route in DaymarkRoute.bottomBarRoutes)
        assertTrue(DaymarkRoute.AddTask.route in DaymarkRoute.bottomBarRoutes)
        assertTrue(DaymarkRoute.Upcoming.route in DaymarkRoute.bottomBarRoutes)
        assertTrue(DaymarkRoute.Settings.route in DaymarkRoute.bottomBarRoutes)

        assertFalse(DaymarkRoute.EditTask.route in DaymarkRoute.bottomBarRoutes)
        assertFalse(DaymarkRoute.DailyProgress.route in DaymarkRoute.bottomBarRoutes)
        assertFalse(DaymarkRoute.StrictTracking.route in DaymarkRoute.bottomBarRoutes)
        assertFalse(DaymarkRoute.TaskArchive.route in DaymarkRoute.bottomBarRoutes)
        assertFalse(DaymarkRoute.AppearanceSettings.route in DaymarkRoute.bottomBarRoutes)
        assertFalse(DaymarkRoute.NotificationSettings.route in DaymarkRoute.bottomBarRoutes)
        assertFalse(DaymarkRoute.DataManagement.route in DaymarkRoute.bottomBarRoutes)
        assertFalse(DaymarkRoute.PersonalProfile.route in DaymarkRoute.bottomBarRoutes)
    }
}
