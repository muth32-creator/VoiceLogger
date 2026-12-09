package com.voicelogger.app.calls

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * EXPERIMENTAL call recording with the microphone.
 *
 * Since Android 10, ordinary apps get silence from the microphone while a phone call
 * is active. Apps that have an accessibility service switched on are treated
 * differently on many phones, so VoiceLogger can keep listening during calls.
 *
 * This service does nothing else: it reads no screen content and only receives
 * events from VoiceLogger's own window (see res/xml/call_access_service.xml).
 *
 * Whether the other person's voice is captured depends on the phone (usually only
 * if the speaker is on). If your phone still gives silence, use the
 * "Add calls recorded by your Phone app" option instead.
 */
class CallAccessService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally empty.
    }

    override fun onInterrupt() {
        // Nothing to interrupt.
    }

    companion object {
        /** True if the user switched this service on in Accessibility settings. */
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val me = ComponentName(context, CallAccessService::class.java)
            return enabled.split(':').any { entry ->
                val c = ComponentName.unflattenFromString(entry)
                c != null && c.packageName == me.packageName && c.className == me.className
            }
        }
    }
}
