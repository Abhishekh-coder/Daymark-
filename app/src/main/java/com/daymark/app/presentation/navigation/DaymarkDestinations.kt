package com.daymark.app.presentation.navigation

sealed class DaymarkRoute(val route: String) {
    data object Dashboard : DaymarkRoute("dashboard")
    data object AddTask : DaymarkRoute("add_task")
    data object EditTask : DaymarkRoute("edit_task/{taskId}") {
        fun createRoute(taskId: String): String = "edit_task/$taskId"
    }
    data object Upcoming : DaymarkRoute("upcoming")
    data object Settings : DaymarkRoute("settings")
    data object DailyProgress : DaymarkRoute("daily_progress")
    data object StrictTracking : DaymarkRoute("strict_tracking")
    data object TaskArchive : DaymarkRoute("task_archive")
    data object AppearanceSettings : DaymarkRoute("appearance_settings")
    data object NotificationSettings : DaymarkRoute("notification_settings")
    data object PermissionsAccess : DaymarkRoute("permissions_access")
    data object DataManagement : DaymarkRoute("data_management")
    data object PersonalProfile : DaymarkRoute("personal_profile")

    companion object {
        val bottomBarRoutes: Set<String> = setOf(
            Dashboard.route,
            AddTask.route,
            Upcoming.route,
            Settings.route,
        )
    }
}
