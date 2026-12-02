package com.claudewidget.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Forces every widget instance (all three picker entries) to re-render via
 * the system update broadcast. More reliable than Glance's updateAll() for
 * triggering cross-process updates.
 */
fun forceWidgetUpdate(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    for (cls in WIDGET_RECEIVERS) {
        val component = ComponentName(context, cls)
        val ids = manager.getAppWidgetIds(component)
        if (ids.isNotEmpty()) {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                this.component = component
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }
    }
}
