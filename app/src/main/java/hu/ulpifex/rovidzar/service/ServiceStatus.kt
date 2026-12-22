package hu.ulpifex.rovidzar.service

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.view.accessibility.AccessibilityManager

object ServiceStatus {
    /** True if the person switched the Rövidzár on in the phone's accessibility settings. */
    fun isEnabled(context: Context): Boolean {
        val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        val mine = ComponentName(context, RovidzarService::class.java)
        return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { info ->
            val s = info.resolveInfo?.serviceInfo ?: return@any false
            s.packageName == mine.packageName && s.name == mine.className
        }
    }
}
