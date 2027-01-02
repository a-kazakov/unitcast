package net.akazakov.unitcast.device

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/** What a person can do with a node. */
internal enum class Trait { Click, LongClick, Check, Edit, Scroll, Custom }

/** A copy of one node of the screen. The system changes the original at any time. */
internal data class Element(
    val type: String,
    val text: String,
    val description: String,
    val traits: Set<Trait>,
    val isEnabled: Boolean,
    val isHeading: Boolean,
    val bounds: Rect,
    val children: List<Element>,
) {
    val all: Sequence<Element> get() = sequenceOf(this) + children.asSequence().flatMap { it.all }

    val isControl: Boolean get() = isEnabled && (traits - Trait.Scroll).isNotEmpty()

    /** What the user reads on it. */
    val label: String
        get() = all.map { it.text.ifEmpty { it.description } }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }.joinToString(" ")

    /**
     * Elements of one kind are made alike, as the rows of a list: only words from the data differ. A word of the app
     * itself belongs to the kind, because it says what a control does.
     */
    val kind: String
        get() {
            val parts = children.joinToString { it.kind }
            val words = listOf(text, description).filter { it.isNotEmpty() }
                .map { word -> if (word in AppWords) "$word " else "… " }
            val shape = type.substringAfterLast('.')
            return "$shape[${words.joinToString("")}${traits.joinToString("+")}]($parts)"
        }

    override fun toString() = "\"$label\" (${type.substringAfterLast('.')} at ${bounds.toShortString()})"
}

/** One window. A higher [layer] covers a lower one. Only the app and the menu of the text have a [root] here. */
internal data class Window(val layer: Int, val isOfApp: Boolean, val bounds: Rect, val root: Element?)

/** Everything that is on the screen at one moment. */
internal data class Screen(val windows: List<Window>) {
    val isOfApp: Boolean get() = windows.any { it.isOfApp }

    val isWide: Boolean get() = windows.any { it.isOfApp && it.bounds.width() > it.bounds.height() }

    val elements: List<Element> get() = windows.flatMap { it.root?.all.orEmpty() }

    /** What a person can use now. */
    val controls: List<Element>
        get() = windows.flatMap { window ->
            window.root?.all.orEmpty().filter { it.isControl && isFree(it, window) }
        }

    val lists: List<Element> get() = elements.filter { Trait.Scroll in it.traits }

    /** The title of the page. The main screen has none. */
    val page: String get() = elements.firstOrNull { it.isHeading }?.label.orEmpty()

    val field: Element? get() = elements.firstOrNull { Trait.Edit in it.traits }

    /** The controls of the window above the one with the field, such as the menu of the text. */
    fun menu(): List<Element>? {
        val open = windows.filter { window -> window.root?.all.orEmpty().any { it.isControl } }
        return open.maxByOrNull { it.layer }?.takeIf { open.size > 1 }?.root?.all?.filter { it.isControl }?.toList()
    }

    /** Whether no other window, such as the keyboard, covers the place that a finger would touch. */
    private fun isFree(element: Element, window: Window): Boolean {
        val (x, y) = element.touchPoint() ?: return false
        return windows.none { it.layer > window.layer && it.bounds.contains(x, y) }
    }
}

/** Where a finger touches it: in the middle of the widest part that has no other control in it. */
internal fun Element.touchPoint(): Pair<Int, Int>? {
    if (bounds.height() < SMALLEST) return null
    val y = bounds.centerY()
    val inner = all.drop(1).filter { it.isControl }.map { it.bounds }.filter { y in it.top..it.bottom }
        .sortedBy { it.left }.toList()
    val starts = inner.runningFold(bounds.left) { end, next -> maxOf(end, next.right) }
    val ends = inner.map { it.left } + bounds.right
    val (left, right) = starts.zip(ends).maxBy { (start, end) -> end - start }
    return ((left + right) / 2 to y).takeIf { right - left >= SMALLEST }
}

/** The trees of the keyboard and of the bars take a long time and say nothing about the app. */
internal fun AccessibilityWindowInfo.copy(): Window {
    val root = if (type == AccessibilityWindowInfo.TYPE_APPLICATION) nodes() else null
    val owner = root?.packageName?.toString()
    // Newer systems draw the menu of the text themselves.
    val isShown = owner == APP || owner == "android"
    return Window(layer, owner == APP, Rect().also(::getBoundsInScreen), root?.takeIf { isShown }?.copy())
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

private fun AccessibilityNodeInfo.copy(): Element {
    val traits = buildSet {
        if (isClickable) add(Trait.Click)
        if (isLongClickable) add(Trait.LongClick)
        if (isCheckable) add(Trait.Check)
        if (isEditable) add(Trait.Edit)
        if (isScrollable) add(Trait.Scroll)
        // An action with a name of its own, which a screen reader offers.
        if (actionList.any { it.id > LAST_STANDARD_ACTION && it.label != null }) add(Trait.Custom)
    }
    // An empty field has its hint as its text.
    val isHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isShowingHintText
    val type = className?.toString().orEmpty()
    return Element(
        type,
        if (isHint) "" else text?.toString().orEmpty(),
        contentDescription?.toString().orEmpty(),
        traits,
        isEnabled,
        isTitle(),
        Rect().also(::getBoundsInScreen),
        (0 until childCount).mapNotNull { index -> child(index)?.takeIf { it.isVisibleToUser }?.copy() },
    )
}

private fun AccessibilityNodeInfo.isTitle(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
    isHeading
} else {
    // Before Android 9, AndroidX keeps it here.
    extras.getInt("androidx.view.accessibility.AccessibilityNodeInfoCompat.BOOLEAN_PROPERTY_KEY") and 2 != 0
}

internal const val APP = "net.akazakov.unitcast"

/** Less than this of a control at the edge of a list is no place for a finger. */
private const val SMALLEST = 20

/** The resources of Android begin after it, and apps number their actions above that too. */
private const val LAST_STANDARD_ACTION = 0x01ffffff
