package com.claudewidget.widget

import androidx.glance.appwidget.GlanceAppWidgetReceiver

/** 2×2 picker entry. Class name kept so widgets placed with build 2 keep working. */
class ClaudeUsageWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ClaudeUsageWidget()
}

/** 1×1 circular ring picker entry. */
class RingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ClaudeUsageWidget()
}

/** 4×2 weekly planner picker entry. */
class PlannerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ClaudeUsageWidget()
}

/** All receivers backed by [ClaudeUsageWidget]. */
val WIDGET_RECEIVERS = listOf(
    ClaudeUsageWidgetReceiver::class.java,
    RingWidgetReceiver::class.java,
    PlannerWidgetReceiver::class.java
)
