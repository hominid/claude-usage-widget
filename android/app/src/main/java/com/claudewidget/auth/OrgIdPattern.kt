package com.claudewidget.auth

/**
 * Pulls the org UUID out of claude.ai API URLs. Lives outside LoginActivity so
 * JVM unit tests can use it without loading an Android Activity class.
 */
object OrgIdPattern {
    val REGEX = Regex("/api/organizations/([0-9a-f-]{36})/")
}
