package com.akira.island.service

internal object ShadeDetection {
    private val panelIds = setOf(
        "notification_panel",
        "notification_shade",
        "quick_settings_panel",
        "qs_panel",
        "shade_window_root",
        "scene_container_root",
        "shade_root",
        "quick_settings_container",
        "qs_container",
        "qs_header_panel",
        "split_shade_status_bar",
        "notification_stack_scroller",
    )

    fun isPanel(viewId: String, className: String): Boolean {
        val id = viewId.substringAfterLast('/').lowercase()
        val cls = className.substringAfterLast('.').lowercase()
        return id in panelIds ||
            cls == "notificationshadewindowview" || cls == "notificationpanelview"
    }
}
