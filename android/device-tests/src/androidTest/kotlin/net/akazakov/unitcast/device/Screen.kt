package net.akazakov.unitcast.device

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** A copy of one node of the screen. The system changes the original at any time. */
internal data class Element(
    val text: String,
    val description: String,
    val isControl: Boolean,
    val isField: Boolean,
    val hasLongPress: Boolean,
    val bounds: Rect,
    val children: List<Element>,
) {
    val all: Sequence<Element> get() = sequenceOf(this) + children.asSequence().flatMap { it.all }

    /** What a user reads on it, with plain spaces. */
    val words: List<String>
        get() = listOf(text, description).filter { it.isNotEmpty() }.map { it.replace(Regex("\\p{Z}+"), " ") }

    val label: String get() = all.flatMap { it.words }.distinct().joinToString(" ")

    /** Where a finger touches it: in the middle of the widest part that has no other control in it. */
    val touchPoint: Pair<Int, Int>
        get() {
            val y = bounds.centerY()
            val inner = all.drop(1).filter { it.isControl && y in it.bounds.top..it.bounds.bottom }.map { it.bounds }
                .sortedBy { it.left }.toList()
            val starts = inner.runningFold(bounds.left) { end, next -> maxOf(end, next.right) }
            val (left, right) = starts.zip(inner.map { it.left } + bounds.right).maxBy { (start, end) -> end - start }
            return (left + right) / 2 to y
        }
}

/**
 * Everything that the app and the menu of the text show at one moment. The highest window comes last. While another
 * app closes, the app is visible before it [is in front][isInFront].
 */
internal data class Screen(val windows: List<Element> = emptyList(), val isInFront: Boolean = false) {
    val elements: List<Element> get() = windows.flatMap { it.all }

    val field: Element? get() = elements.firstOrNull { it.isField }

    /** On the main screen, nothing else has a long press of its own. */
    val answer: Element? get() = elements.firstOrNull { it.isControl && it.hasLongPress && !it.isField }

    fun shows(words: String): Boolean = elements.any { words in it.words }

    /** The control with these [words], or none while one page replaces another one and both have it. */
    fun control(words: String): Element? = controls.singleOrNull { control -> control.all.any { words in it.words } }

    /** The controls with something to read, but without the field. */
    val controls: List<Element> get() = elements.filter { it.isControl && !it.isField && it.label.isNotEmpty() }

    override fun toString() = (listOfNotNull(field) + controls).joinToString { "[${it.label}]" }
}

internal fun screenOf(windows: List<AccessibilityWindowInfo>): Screen {
    // The trees of the keyboard and the bars take a long time and are irrelevant to the app.
    val shown = windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.sortedBy { it.layer }
        .mapNotNull { window -> window.nodes()?.let { window to it } }
        // Newer systems draw the menu of the text themselves.
        .filter { (_, nodes) -> nodes.packageName?.toString() in listOf(APP, "android") }
    val isInFront = shown.any { (window, nodes) -> window.isFocused && nodes.packageName?.toString() == APP }
    return Screen(shown.map { (_, nodes) -> nodes.copy() }, isInFront)
}

private fun AccessibilityWindowInfo.nodes(): AccessibilityNodeInfo? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST)
    } else {
        root
    }

private fun AccessibilityNodeInfo.child(index: Int): AccessibilityNodeInfo? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getChild(index, AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_DEPTH_FIRST)
    } else {
        getChild(index)
    }

private fun AccessibilityNodeInfo.copy(): Element = Element(
    // An empty field has its hint as its text.
    text = if (isShowingHintText) "" else text?.toString().orEmpty(),
    description = contentDescription?.toString().orEmpty(),
    isControl = isEnabled && (isClickable || isLongClickable || isEditable),
    isField = isEditable,
    hasLongPress = isLongClickable,
    bounds = Rect().also(::getBoundsInScreen),
    children = (0 until childCount).mapNotNull { index -> child(index)?.takeIf { it.isVisibleToUser }?.copy() },
)

internal const val APP = "net.akazakov.unitcast"
