package com.focusguard.app.guard

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.focusguard.core.guard.ScreenSnapshot
import com.focusguard.core.guard.SnapNode

object GuardSensor {
    const val MAX_NODES = 300
    const val MAX_VISITED = 600
    private const val MAX_DEPTH = 60

    fun snapshot(root: AccessibilityNodeInfo, pkg: String, cls: String?, maxNodes: Int = MAX_NODES, maxVisited: Int = MAX_VISITED): ScreenSnapshot {
        val walk = Walk(maxNodes, maxVisited)
        walk.visit(root, 0, false)
        return ScreenSnapshot(pkg, cls, walk.nodes, truncated = walk.full)
    }

    private class Walk(private val maxNodes: Int, private val maxVisited: Int) {
        val nodes = ArrayList<SnapNode>()
        private var visited = 0
        val full: Boolean get() = nodes.size >= maxNodes || visited >= maxVisited

        fun visit(node: AccessibilityNodeInfo, depth: Int, insideClickable: Boolean) {
            if (full || depth > MAX_DEPTH) return
            visited++
            val clickable = insideClickable || node.isClickable || node.isLongClickable || node.isCheckable
            val snap = SnapNode(
                text = node.text?.toString(),
                desc = node.contentDescription?.toString(),
                id = node.viewIdResourceName,
                cls = node.className?.toString(),
                clickable = clickable,
                editable = node.isEditable,
                focused = node.isFocused,
                depth = depth,
            )
            if (snap.meaningful()) nodes += snap
            for (index in 0 until node.childCount) {
                if (full) return
                val child = node.getChild(index) ?: continue
                visit(child, depth + 1, clickable)
                release(child)
            }
        }
    }

    private fun SnapNode.meaningful(): Boolean =
        !text.isNullOrBlank() || !desc.isNullOrBlank() || id != null || editable || focused ||
            cls?.endsWith("Button") == true || cls?.contains("Switch") == true

    @Suppress("DEPRECATION")
    fun release(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) node.recycle()
    }

    fun activeRoot(service: AccessibilityService): AccessibilityNodeInfo? = service.rootInActiveWindow

    fun setViewIds(service: AccessibilityService, on: Boolean) {
        val info = service.serviceInfo ?: return
        val flags = if (on) info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS else info.flags and AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS.inv()
        if (flags == info.flags) return
        info.flags = flags
        service.serviceInfo = info
    }
}
