package com.pocketwormhole.nx

import org.lwjgl.glfw.GLFW
import org.newdawn.slick.util.Log
import xyz.znix.xftl.parseFloatOrNull
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * Controller settings read from `controls.ini` next to ftl.dat: cursor speed, dead zone and
 * response curve of the left stick, the right stick's wheel, and what each button does. The
 * defaults are the built-in controls; a missing file is created from [EXAMPLE], which sets every
 * setting to its default with comments.
 */
class ControlsConfig {
    /** Cursor speed at full stick tilt, in screen pixels per second (1280x720 space). */
    var cursorSpeed = 900f

    /** Stick travel ignored around the centre, 0 to 0.9. */
    var deadZone = 0.2f

    /** Response curve exponent: 1 linear, above 1 finer near the centre and fast at full tilt. */
    var cursorCurve = 1f

    /** Wheel steps per second with the right stick fully tilted. */
    var wheelStickRate = 12f

    /** Wheel steps sent by a button bound to wheel_up / wheel_down. */
    var wheelButtonStep = 3

    var invertWheelStick = false

    // Button bit (libnx HidNpadButton) -> action, in BUTTONS order.
    private val actions = arrayOfNulls<Action>(BUTTONS.size)

    init {
        for (i in BUTTONS.indices) {
            actions[i] = DEFAULT_ACTIONS[BUTTONS[i].name]
        }
    }

    /** Buttons bound to left_click: press and release follow the button, so it can drag. */
    val leftClickMask: Long
        get() {
            var mask = 0L
            for (i in BUTTONS.indices) {
                if (actions[i]?.kind == Action.LEFT_CLICK) mask = mask or BUTTONS[i].bit
            }
            return mask
        }

    /** The bit of button [index] in [BUTTONS] and its action (null: does nothing). */
    fun buttonBit(index: Int): Long = BUTTONS[index].bit

    fun action(index: Int): Action? = actions[index]

    val buttonCount: Int get() = BUTTONS.size

    /** What a button does: a mouse action, or a key press (GLFW key code and typed character). */
    class Action(val kind: Int, val key: Int = 0, val char: Char = 0.toChar(), val name: String) {
        companion object {
            const val LEFT_CLICK = 1
            const val RIGHT_CLICK = 2
            const val WHEEL_UP = 3
            const val WHEEL_DOWN = 4
            const val KEY = 5
        }
    }

    class Button(val name: String, val bit: Long)

    companion object {
        const val FILE_NAME = "controls.ini"

        // libnx HidNpadButton bit positions (SwitchNative.cpp maps the desktop keys onto them).
        val BUTTONS = listOf(
            Button("a", 1L shl 0), Button("b", 1L shl 1), Button("x", 1L shl 2), Button("y", 1L shl 3),
            Button("lstick", 1L shl 4), Button("rstick", 1L shl 5), Button("l", 1L shl 6), Button("r", 1L shl 7),
            Button("zl", 1L shl 8), Button("zr", 1L shl 9), Button("plus", 1L shl 10), Button("minus", 1L shl 11),
            Button("dpad_left", 1L shl 12), Button("dpad_up", 1L shl 13), Button("dpad_right", 1L shl 14),
            Button("dpad_down", 1L shl 15),
        )

        // Before DEFAULT_ACTIONS: parseAction reads it while the companion initialises.
        private val NAMED_KEYS: Map<String, Pair<Int, Char>> = mapOf(
            "space" to (GLFW.GLFW_KEY_SPACE to ' '), "enter" to (GLFW.GLFW_KEY_ENTER to 0.toChar()),
            "escape" to (GLFW.GLFW_KEY_ESCAPE to 0.toChar()), "tab" to (GLFW.GLFW_KEY_TAB to 0.toChar()),
            "backspace" to (GLFW.GLFW_KEY_BACKSPACE to 0.toChar()), "delete" to (GLFW.GLFW_KEY_DELETE to 0.toChar()),
            "left" to (GLFW.GLFW_KEY_LEFT to 0.toChar()), "right" to (GLFW.GLFW_KEY_RIGHT to 0.toChar()),
            "up" to (GLFW.GLFW_KEY_UP to 0.toChar()), "down" to (GLFW.GLFW_KEY_DOWN to 0.toChar()),
            "shift" to (GLFW.GLFW_KEY_LEFT_SHIFT to 0.toChar()), "ctrl" to (GLFW.GLFW_KEY_LEFT_CONTROL to 0.toChar()),
            "alt" to (GLFW.GLFW_KEY_LEFT_ALT to 0.toChar()),
        )

        private val DEFAULT_ACTIONS: Map<String, Action?> = mapOf(
            "a" to parseAction("left_click"), "b" to parseAction("right_click"),
            "x" to parseAction("space"), "y" to parseAction("enter"),
            "l" to parseAction("wheel_up"), "r" to parseAction("wheel_down"),
            "plus" to parseAction("escape"), "minus" to parseAction("tab"),
            "dpad_left" to parseAction("left"), "dpad_up" to parseAction("up"),
            "dpad_right" to parseAction("right"), "dpad_down" to parseAction("down"),
        )

        /**
         * An action name: none, left_click, right_click, wheel_up, wheel_down, a key name from
         * [NAMED_KEYS], a letter a-z, a digit 0-9 or f1-f12. Null for "none"; throws on anything else.
         */
        fun parseAction(value: String): Action? {
            val v = value.trim().lowercase()
            when (v) {
                "none" -> return null
                "left_click" -> return Action(Action.LEFT_CLICK, name = v)
                "right_click" -> return Action(Action.RIGHT_CLICK, name = v)
                "wheel_up" -> return Action(Action.WHEEL_UP, name = v)
                "wheel_down" -> return Action(Action.WHEEL_DOWN, name = v)
            }
            NAMED_KEYS[v]?.let { return Action(Action.KEY, it.first, it.second, v) }
            if (v.length == 1) {
                val c = v[0]
                if (c in 'a'..'z') return Action(Action.KEY, GLFW.GLFW_KEY_A + (c - 'a'), c, v)
                if (c in '0'..'9') return Action(Action.KEY, GLFW.GLFW_KEY_0 + (c - '0'), c, v)
            }
            if (v.length in 2..3 && v[0] == 'f') {
                val n = v.substring(1).toIntOrNull()
                if (n != null && n in 1..12) return Action(Action.KEY, GLFW.GLFW_KEY_F1 + n - 1, name = v)
            }
            throw IllegalArgumentException("unknown action '$value'")
        }

        /**
         * Reads [lines] over the defaults; each line that cannot be used is reported through
         * [warn] (with its line number) and leaves that setting at its default.
         */
        fun parse(lines: List<String>, warn: (String) -> Unit): ControlsConfig {
            val config = ControlsConfig()
            for ((index, raw) in lines.withIndex()) {
                val lineNumber = index + 1
                val hash = raw.indexOf('#')
                val line = (if (hash >= 0) raw.substring(0, hash) else raw).trim()
                if (line.isEmpty()) continue
                val eq = line.indexOf('=')
                if (eq <= 0) {
                    warn("line $lineNumber: expected 'name = value': $raw")
                    continue
                }
                val name = line.substring(0, eq).trim().lowercase()
                val value = line.substring(eq + 1).trim()
                val problem = config.apply(name, value)
                if (problem != null) warn("line $lineNumber: $problem")
            }
            return config
        }

        /** The config at [path], written from [EXAMPLE] first when the file does not exist. */
        fun loadOrCreate(path: Path): ControlsConfig {
            try {
                if (!Files.exists(path)) {
                    Files.write(path, EXAMPLE.toByteArray(Charsets.UTF_8))
                    Log.info("Controls: wrote the example settings to $path")
                }
                val config = parse(Files.readAllLines(path)) { Log.warn("Controls: $path $it") }
                Log.info("Controls: loaded $path")
                return config
            } catch (e: IOException) {
                Log.warn("Controls: could not read $path, using the defaults: $e")
                return ControlsConfig()
            }
        }

        val EXAMPLE = """
            |# FasterThanLight NX controller settings. Lines starting with # are comments.
            |# Delete this file to get the defaults back; it is written again at the next launch.
            |# A setting that cannot be read keeps its default (see log.txt for the reason).
            |
            |# ---- Left stick: the cursor ----
            |# Cursor speed at full tilt, in pixels per second on the 1280x720 screen (100 to 5000).
            |cursor_speed = 900
            |# Part of the stick travel ignored around the centre, 0 to 0.9 (raise it if the cursor drifts).
            |stick_dead_zone = 0.2
            |# Response curve, 0.5 to 4: 1 is linear; 2 is gentler near the centre for precise aiming
            |# while keeping the full speed at full tilt.
            |cursor_curve = 1.0
            |
            |# ---- Right stick: the mouse wheel (scrolling, zoom) ----
            |# Wheel steps per second at full tilt (1 to 100).
            |wheel_stick_rate = 12
            |# true to scroll the other way.
            |invert_wheel_stick = false
            |# Wheel steps sent by a button bound to wheel_up or wheel_down (1 to 20).
            |wheel_button_step = 3
            |
            |# ---- Buttons ----
            |# button.<name> = <action>
            |# Buttons: a b x y l r zl zr plus minus dpad_up dpad_down dpad_left dpad_right lstick rstick
            |#   (lstick / rstick: pressing the stick in)
            |# Actions:
            |#   left_click   click / drag with the cursor (hold to drag)
            |#   right_click  right click at the cursor
            |#   wheel_up, wheel_down
            |#   a key: space enter escape tab backspace delete left right up down shift ctrl alt,
            |#          a letter a-z, a digit 0-9, f1-f12 (FTL's own hotkeys work this way)
            |#   none         the button does nothing
            |button.a = left_click
            |button.b = right_click
            |button.x = space
            |button.y = enter
            |button.l = wheel_up
            |button.r = wheel_down
            |button.zl = none
            |button.zr = none
            |button.plus = escape
            |button.minus = tab
            |button.dpad_up = up
            |button.dpad_down = down
            |button.dpad_left = left
            |button.dpad_right = right
            |button.lstick = none
            |button.rstick = none
            |""".trimMargin()
    }

    /** Applies one setting; returns why it was refused, or null. */
    private fun apply(name: String, value: String): String? {
        when (name) {
            "cursor_speed" -> cursorSpeed = number(value, 100f, 5000f) ?: return range(name, value, "100 to 5000")
            "stick_dead_zone" -> deadZone = number(value, 0f, 0.9f) ?: return range(name, value, "0 to 0.9")
            "cursor_curve" -> cursorCurve = number(value, 0.5f, 4f) ?: return range(name, value, "0.5 to 4")
            "wheel_stick_rate" -> wheelStickRate = number(value, 1f, 100f) ?: return range(name, value, "1 to 100")
            "wheel_button_step" -> {
                val n = value.toIntOrNull()
                if (n == null || n !in 1..20) return range(name, value, "1 to 20")
                wheelButtonStep = n
            }
            "invert_wheel_stick" -> invertWheelStick = when (value.lowercase()) {
                "true", "yes", "1" -> true
                "false", "no", "0" -> false
                else -> return "$name: expected true or false, got '$value'"
            }
            else -> {
                if (!name.startsWith("button.")) return "unknown setting '$name'"
                val buttonName = name.substring("button.".length)
                var index = -1
                for (i in BUTTONS.indices) if (BUTTONS[i].name == buttonName) index = i
                if (index < 0) return "unknown button '$buttonName'"
                actions[index] = try {
                    parseAction(value)
                } catch (e: IllegalArgumentException) {
                    return "$name: ${e.message}"
                }
            }
        }
        return null
    }

    private fun number(value: String, min: Float, max: Float): Float? {
        val v = value.parseFloatOrNull() ?: return null
        return if (v in min..max) v else null
    }

    private fun range(name: String, value: String, expected: String) = "$name: expected $expected, got '$value'"
}
