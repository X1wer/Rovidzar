package hu.ulpifex.rovidzar.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import hu.ulpifex.rovidzar.detect.Box
import hu.ulpifex.rovidzar.detect.UiNode

/**
 * A node of the watched app's window as the detectors see it. The texts are read on demand and never kept or written
 * anywhere; only the nodes of covered rows and of an open Reels player live on until the next look at the
 * screen, to follow where they are.
 */
class AccessibilityUiNode(private val info: AccessibilityNodeInfo) : UiNode {
    override val viewId: String? get() = info.viewIdResourceName
    override val className: String? get() = info.className?.toString()
    override val text: String? get() = info.text?.toString()
    override val contentDescription: String? get() = info.contentDescription?.toString()
    override var bounds: Box = readBounds()
        private set
    override val isVisible: Boolean get() = info.isVisibleToUser
    override val isSelected: Boolean get() = info.isSelected
    override val isClickable: Boolean get() = info.isClickable
    override val isLongClickable: Boolean get() = info.isLongClickable
    override val isScrollable: Boolean get() = info.isScrollable
    override val isSideways: Boolean get() = info.collectionInfo?.let { it.columnCount > 1 && it.rowCount <= 1 } ?: false
    override val row: Int? get() = info.collectionItemInfo?.rowIndex
    override val childCount: Int get() = info.childCount
    override val parent: UiNode? get() = info.parent?.let { AccessibilityUiNode(it) }

    // Android compares these by window and view, not by what is in them.
    override val identity: Any get() = info

    // The detector looks at some children more than once; asking Android again each time would be slow.
    private var kids: Array<AccessibilityUiNode?>? = null

    override fun child(index: Int): UiNode? {
        val known = kids ?: arrayOfNulls<AccessibilityUiNode>(childCount).also { kids = it }
        if (index !in known.indices) return null
        return known[index] ?: info.getChild(index)?.let { AccessibilityUiNode(it) }?.also { known[index] = it }
    }

    override fun refresh(): Boolean {
        kids = null
        if (!info.refresh()) return false
        bounds = readBounds()
        return true
    }

    @Suppress("DEPRECATION") // the copy constructor needs Android 11
    override fun copy(): UiNode = AccessibilityUiNode(AccessibilityNodeInfo.obtain(info))

    private fun readBounds(): Box {
        val r = Rect()
        info.getBoundsInScreen(r)
        return Box(r.left, r.top, r.right, r.bottom)
    }

    override fun findAllById(name: String): List<UiNode> =
        info.findAccessibilityNodeInfosByViewId("${info.packageName}:id/$name")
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

    override fun scroll(forward: Boolean): Boolean = info.performAction(
        if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
    )
}
