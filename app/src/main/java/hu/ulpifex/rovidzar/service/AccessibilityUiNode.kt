package hu.ulpifex.rovidzar.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import hu.ulpifex.rovidzar.detect.Box
import hu.ulpifex.rovidzar.detect.ShortsDetector
import hu.ulpifex.rovidzar.detect.UiNode

/**
 * A node of the YouTube window as the detector sees it. Lives only during one look at the screen; the texts are
 * read on demand and never kept or written anywhere.
 */
class AccessibilityUiNode(private val info: AccessibilityNodeInfo) : UiNode {
    override val viewId: String? get() = info.viewIdResourceName
    override val className: String? get() = info.className?.toString()
    override val text: String? get() = info.text?.toString()
    override val contentDescription: String? get() = info.contentDescription?.toString()
    override val bounds: Box by lazy {
        val r = Rect()
        info.getBoundsInScreen(r)
        Box(r.left, r.top, r.right, r.bottom)
    }
    override val isVisible: Boolean get() = info.isVisibleToUser
    override val isSelected: Boolean get() = info.isSelected
    override val isClickable: Boolean get() = info.isClickable
    override val childCount: Int by lazy { info.childCount }
    override val parent: UiNode? get() = info.parent?.let { AccessibilityUiNode(it) }

    // The detector looks at some children more than once; asking Android again each time would be slow.
    private val kids: Array<AccessibilityUiNode?> by lazy { arrayOfNulls(childCount) }

    override fun child(index: Int): UiNode? {
        if (index !in kids.indices) return null
        return kids[index] ?: info.getChild(index)?.let { AccessibilityUiNode(it) }?.also { kids[index] = it }
    }

    override fun findAllById(name: String): List<UiNode> =
        info.findAccessibilityNodeInfosByViewId("${ShortsDetector.YOUTUBE_PACKAGE}:id/$name")
            .map { AccessibilityUiNode(it) }

    override fun click(): Boolean {
        var node: AccessibilityNodeInfo? = info
        var hops = 0
        while (node != null && hops < 5) {
            if (node.isClickable) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            node = node.parent
            hops++
        }
        return false
    }
}
