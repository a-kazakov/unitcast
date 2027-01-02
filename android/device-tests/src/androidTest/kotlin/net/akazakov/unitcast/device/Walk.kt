package net.akazakov.unitcast.device

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent

internal enum class Gesture { Tap, LongPress, DoubleTap }

/** One thing that a person does. */
internal sealed interface Step {
    /** Whether the [screen] has a place for it. */
    fun fits(screen: Screen): Boolean

    fun perform(screen: Screen)
}

/** Uses the control with this [label], or another one of its [kind]: some texts change with every start. */
internal data class Touch(val gesture: Gesture, val kind: String, val label: String) : Step {
    constructor(gesture: Gesture, control: Element) : this(gesture, control.kind, control.label)

    override fun fits(screen: Screen) = screen.controls.any { it.kind == kind }

    override fun perform(screen: Screen) {
        val alike = screen.controls.filter { it.kind == kind }
        val control = alike.firstOrNull { it.label == label } ?: alike.firstOrNull()
        val (x, y) = control?.touchPoint() ?: return
        when (gesture) {
            Gesture.Tap -> Phone.tap(x, y)
            Gesture.LongPress -> Phone.longPress(x, y)
            Gesture.DoubleTap -> Phone.doubleTap(x, y)
        }
    }

    override fun toString() = "$gesture \"$label\" $kind"
}

/** Puts this [text] into the field, in the place of what it has. */
internal data class Enter(val text: String) : Step {
    override fun fits(screen: Screen) = screen.field?.touchPoint() != null

    override fun perform(screen: Screen) {
        val (x, y) = screen.field?.touchPoint() ?: return
        Phone.tap(x, y)
        if (screen.field?.text != "") Phone.press(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)
        Phone.type(text)
    }
}

internal data class Press(val key: Int) : Step {
    override fun fits(screen: Screen) = true

    override fun perform(screen: Screen) = Phone.press(key)

    override fun toString() = "Press ${KeyEvent.keyCodeToString(key)}"
}

internal data class Scroll(val type: String, val isForward: Boolean) : Step {
    override fun fits(screen: Screen) = screen.lists.any { it.type == type }

    override fun perform(screen: Screen) {
        val bounds = screen.lists.firstOrNull { it.type == type }?.bounds ?: return
        val isHorizontal = "Horizontal" in type
        val reach = (if (isHorizontal) bounds.width() else bounds.height()) * 2 / 5 * if (isForward) 1 else -1
        val (x, y) = bounds.centerX() to bounds.centerY()
        if (isHorizontal) Phone.drag(x + reach, y, x - reach, y) else Phone.drag(x, y + reach, x, y - reach)
    }
}

/**
 * Finds everything that can be used in the app and uses it with each of the [gestures]. Nothing here knows the
 * screens of the app: a control is what the system calls one, and what a gesture opens is searched in turn.
 *
 * On each page, it takes one control of each kind, and that one has to get all gestures. Each way that has led to
 * something is then gone again in an app that has calculated, because there may be more at its end.
 */
internal class Walk(private val gestures: List<Gesture> = Gesture.entries, private val onPlace: Walk.() -> Unit = {}) {
    private val seen = mutableSetOf<String>()
    private val used = mutableMapOf<String, MutableSet<Gesture>>()
    private val scrolled = mutableSetOf<String>()
    private val open = ArrayDeque<Place>()
    private val ways = mutableSetOf<List<Step>>()
    private val problems = linkedMapOf<String, String>()
    private var steps = listOf<Step>()
    private var hasEnded = false
    private var gestureCount = 0

    /** The [controls] of a [page] that nobody has used yet, and the [way] there, or all that was done [before]. */
    private class Place(val page: String, val way: List<Step>, val before: List<Step>, val controls: List<Element>)

    /** Returns what went wrong. */
    fun run(): Collection<String> {
        val end = SystemClock.uptimeMillis() + LONGEST_WALK_MILLIS
        Phone.openAnew()
        // The units follow when the app can calculate. In a low window, they have no place.
        discover(Phone.waitFor(Phone.SETTLE_MILLIS) { it.lists.isNotEmpty() }, emptyList())
        visitAll(end)
        ways.map { calculation + it }.forEach { way -> orReport { follow(way)?.let { discover(it, way) } } }
        visitAll(end)
        if (open.isNotEmpty()) report("The walk takes too long: ${open.size} places are left")
        seen.forEach { kind ->
            val missing = gestures - used[kind].orEmpty()
            if (missing.isNotEmpty()) report("No control got $missing: $kind")
        }
        Log.i(TAG, "${seen.size} kinds of controls, $gestureCount gestures")
        return problems.values
    }

    private fun visitAll(end: Long) {
        while (open.isNotEmpty() && SystemClock.uptimeMillis() < end) orReport { visit(open.removeFirst()) }
    }

    /** One place where the app is stuck says nothing about the others. */
    private fun orReport(action: () -> Unit) = try {
        action()
    } catch (stuck: IllegalStateException) {
        report(stuck.message.orEmpty())
    }

    private fun visit(place: Place) {
        Log.i(TAG, "${open.size} more places, after ${place.way}: ${place.controls}")
        var start = arrive(place) ?: return place.controls.forEach { forget(place, it) }
        onPlace()
        var screen = Phone.settled()
        place.controls.forEach control@{ control ->
            gestures.forEach { gesture ->
                // With a menu still open, the next tap would only close it.
                val isBack = screen == start || returnsTo(start, place)
                val isThere = isBack && start.controls.any { it.kind == control.kind }
                val ready = if (isThere) start else arrive(place, listOf(control))
                screen = ready ?: Screen(emptyList())
                start = ready ?: return@control forget(place, control)
                val touch = Touch(gesture, control)
                // After a crash there is no screen of the app, so the next gesture begins with the way again.
                screen = take(touch, screen) ?: Screen(emptyList())
                if (steps.lastOrNull() == touch) used.getOrPut(place.page + control.kind) { mutableSetOf() } += gesture
                gestureCount++
                discover(screen, place.way + touch)
            }
            if (Trait.Edit in control.traits && control.text.isEmpty()) {
                enterTexts(place)
                screen = Screen(emptyList())
            }
        }
        scroll(place)
    }

    /** Chance had led there, as the examples do, which change with each start. Another way may find its controls. */
    private fun forget(place: Place, control: Element) {
        Log.w(TAG, "Nobody gets to $control again: ${place.way}")
        val kind = place.page + control.kind
        if (used[kind]?.size != gestures.size) seen -= kind
    }

    /** Most of what a gesture opens closes with Back. Without the keyboard, there can be more than at the [start]. */
    private fun returnsTo(start: Screen, place: Place): Boolean {
        val screen = if (hasEnded) null else take(Press(KeyEvent.KEYCODE_BACK))
        screen?.let { discover(it, place.way + steps.drop(place.way.size).takeLast(2)) }
        return screen == start
    }

    private fun enterTexts(place: Place) = texts.forEach { text ->
        var screen = arrive(place)
        listOf(Enter(text), Press(KeyEvent.KEYCODE_ENTER)).forEach { step ->
            screen = screen?.let { take(step, it) }?.also { discover(it, steps) }
        }
    }

    /** Goes through each list of a page once, to both ends. */
    private fun scroll(place: Place) {
        val start = arrive(place) ?: return
        start.lists.map { it.type }.distinct().filter { scrolled.add(start.page + it) }.forEach { list ->
            listOf(true, false).forEach { isForward ->
                var screen = arrive(place)
                repeat(LONGEST_LIST) {
                    val before = screen ?: return@forEach
                    val after = take(Scroll(list, isForward), before)
                    if (after == before) return@forEach
                    after?.let { discover(it, steps) }
                    screen = after
                }
            }
        }
    }

    /** Remembers the [way] to this [screen] if it has controls that no other way has led to. */
    private fun discover(screen: Screen, way: List<Step>) {
        if (!screen.isOfApp) return
        val fresh = screen.controls.filter { seen.add(screen.page + it.kind) }
        if (fresh.isEmpty()) return
        open += Place(screen.page, way, steps, fresh)
        ways += way
    }

    /** Goes to the [place] until one of its [controls] is there. */
    private fun arrive(place: Place, controls: List<Element> = place.controls): Screen? {
        val kinds = controls.map { it.kind }
        fun isThere(now: Screen) = now.page == place.page && now.controls.any { it.kind in kinds }
        return listOf(place.way, place.before).distinct().firstNotNullOfOrNull { way ->
            follow(way)?.let { Phone.waitFor(Phone.SETTLE_MILLIS, it, ::isThere) }?.takeIf(::isThere)
        }
    }

    /** Goes this [way]. The app stores things, so only a new one takes the same way again. */
    private fun follow(way: List<Step>): Screen? {
        var screen = Phone.openAnew()
        steps = emptyList()
        hasEnded = false
        way.forEach { step -> screen = take(step, screen) ?: return null }
        return screen
    }

    /** Returns the screen after this [step], or null if the app has ended or has no place for it. */
    fun take(step: Step, before: Screen = Phone.settled()): Screen? {
        val ready = if (step.fits(before)) before else Phone.waitFor(Phone.SETTLE_MILLIS, isThere = step::fits)
        if (!step.fits(ready)) return null
        step.perform(ready)
        steps = steps + step
        val after = Phone.afterGesture()
        return after.takeIf { isAlive() }
    }

    /** Notes the errors in the log, and tells whether the process of the app is still the same. */
    fun isAlive(mayRestart: Boolean = false): Boolean {
        val logged = Phone.log.takeProblems()
        val isGone = Phone.log.takeEnd() && !mayRestart
        // Android 8 keeps the process of an app that has crashed.
        hasEnded = isGone || logged.any { it.startsWith("am_crash") }
        val found = listOf("The app has ended").filter { hasEnded } + logged
        if (found.isNotEmpty()) report(found.joinToString("\n  "))
        return !hasEnded
    }

    fun report(problem: String) {
        // One fault can be met in many places. The shortest way to it is the first one.
        val fault = "${steps.lastOrNull()} ${problem.lines().first().filterNot(Char::isDigit)}"
        val message = "$problem\n  after: ${steps.joinToString(", then ")}"
        if (problems.putIfAbsent(fault, message) == null) Log.w(TAG, message)
    }

    private companion object {
        const val TAG = "Unitcast"
        const val LONGEST_LIST = 30
        const val LONGEST_WALK_MILLIS = 70 * 60_000L

        /** An answer, words with several readings, and a mistake. */
        val texts = listOf("5 ft 4 in + 8 cm", "3 pounds", "5 foo")

        val calculation = listOf(Enter(texts.first()), Press(KeyEvent.KEYCODE_ENTER))
    }
}
