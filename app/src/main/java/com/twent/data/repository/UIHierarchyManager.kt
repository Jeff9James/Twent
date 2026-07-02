package com.twent.data.repository

import android.content.Context
import android.view.accessibility.AccessibilityManager
import android.accessibilityservice.AccessibilityServiceInfo
import com.twent.util.AppLogger
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

/**
 */
object UIHierarchyManager {
    private const val TAG = "UIHierarchyManager"

    /**
     */
    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val packageName = context.packageName
        
        // Log all enabled accessibility services for debugging
        val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        AppLogger.d(TAG, "isAccessibilityServiceEnabled check:")
        AppLogger.d(TAG, "  - am.isEnabled: ${am.isEnabled}")
        AppLogger.d(TAG, "  - checking package: $packageName")
        AppLogger.d(TAG, "  - enabled services count: ${enabledServices.size}")
        enabledServices.forEach { svc ->
            val svcPackage = svc.resolveInfo.serviceInfo.packageName
            val svcName = svc.resolveInfo.serviceInfo.name
            AppLogger.d(TAG, "    - service: $svcName (package: $svcPackage)")
        }
        
        val isEnabled = am.isEnabled && enabledServices.any {
            it.resolveInfo.serviceInfo.packageName == packageName
        }
        AppLogger.d(TAG, "  - result: $isEnabled")
        
        return isEnabled
    }

    /**
     */
    suspend fun getUIHierarchy(context: Context): String {
        val service = com.twent.services.OperitAccessibilityService.instance
        if (service == null) {
            AppLogger.w(TAG, "noneservicenot")
            return ""
        }
        return service.getUIHierarchyXml()
    }

    /**
     */
    fun extractWindowInfo(xmlHierarchy: String): Pair<String?, String?> {
        if (xmlHierarchy.isEmpty()) {
            return Pair(null, null)
        }
        try {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = false
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xmlHierarchy))

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        if (parser.name == "node") {
                            val rootPackage = parser.getAttributeValue(null, "package")
                            return Pair(rootPackage, null)
                        }
                    }
                }
                eventType = parser.next()
            }
            
            return Pair(null, null)

        } catch (e: Exception) {
            AppLogger.e(TAG, "parseinformationwhenoutwrong", e)
            return Pair(null, null)
        }
    }

    /**
     */
    suspend fun performClick(context: Context, x: Int, y: Int): Boolean {
        val service = com.twent.services.OperitAccessibilityService.instance
        if (service == null) {
            AppLogger.w(TAG, "noneservicenot")
            return false
        }
        return service.performClickAt(x, y)
    }

    suspend fun performLongPress(context: Context, x: Int, y: Int): Boolean {
        val service = com.twent.services.OperitAccessibilityService.instance
        if (service == null) {
            AppLogger.w(TAG, "noneservicenot")
            return false
        }
        return service.performLongPressAt(x, y)
    }

    /**
     */
    suspend fun performSwipe(context: Context, startX: Int, startY: Int, endX: Int, endY: Int, duration: Long): Boolean {
        val service = com.twent.services.OperitAccessibilityService.instance
        if (service == null) {
            AppLogger.w(TAG, "noneservicenot")
            return false
        }
        return service.performSwipeGesture(startX, startY, endX, endY, duration)
    }

    /**
     */
    suspend fun performGlobalAction(context: Context, actionId: Int): Boolean {
        // TODO: Implement with accessibility service
        AppLogger.w(TAG, "performGlobalAction needs to be implemented")
        return false
    }

    /**
     */
    suspend fun findFocusedNodeId(context: Context): String? {
        // TODO: Implement with accessibility service
        AppLogger.w(TAG, "findFocusedNodeId needs to be implemented")
        return null
    }

    /**
     */
    suspend fun setTextOnNode(context: Context, nodeId: String, text: String): Boolean {
        // TODO: Implement with accessibility service
        AppLogger.w(TAG, "setTextOnNode needs to be implemented")
        return false
    }

    /**
     */
    suspend fun takeScreenshot(context: Context, path: String, format: String): Boolean {
        // TODO: Implement with accessibility service
        AppLogger.w(TAG, "takeScreenshot needs to be implemented")
        return false
    }

    /**
     * getcurrentActivityname
     */
    suspend fun getCurrentActivityName(context: Context): String? {
        val service = com.twent.services.OperitAccessibilityService.instance
        if (service == null) {
            AppLogger.w(TAG, "noneservicenot")
            return null
        }
        return service.getCurrentActivity()
    }
}