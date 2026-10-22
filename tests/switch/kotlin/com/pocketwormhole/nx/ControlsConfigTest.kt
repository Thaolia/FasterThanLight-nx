package com.pocketwormhole.nx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.lwjgl.glfw.GLFW

/**
 * controls.ini (docs/ARCHITECTURE.md): the example file must reproduce the built-in controls, and
 * every unusable line must be reported and leave its setting at the default.
 */
class ControlsConfigTest {
    private fun index(name: String) = ControlsConfig.BUTTONS.indexOfFirst { it.name == name }

    private fun describe(config: ControlsConfig): List<String> {
        val out = ArrayList<String>()
        out.add("${config.cursorSpeed} ${config.deadZone} ${config.cursorCurve} ${config.wheelStickRate} " +
            "${config.wheelButtonStep} ${config.invertWheelStick}")
        for (i in 0 until config.buttonCount) {
            val a = config.action(i)
            out.add("${ControlsConfig.BUTTONS[i].name}=${a?.kind}/${a?.key}/${a?.char?.code}")
        }
        return out
    }

    @Test
    fun exampleFileEqualsTheDefaults() {
        val warnings = ArrayList<String>()
        val parsed = ControlsConfig.parse(ControlsConfig.EXAMPLE.lines()) { warnings.add(it) }
        assertEquals(emptyList<String>(), warnings)
        assertEquals(describe(ControlsConfig()), describe(parsed))
        assertEquals(1L, ControlsConfig().leftClickMask) // A only
    }

    @Test
    fun settingsAndBindingsAreRead() {
        val config = ControlsConfig.parse(listOf(
            "cursor_speed = 1500   # faster",
            "stick_dead_zone=0.3",
            "cursor_curve = 2",
            "invert_wheel_stick = yes",
            "button.zr = left_click",
            "button.a = none",
            "button.zl = q",
            "button.lstick = 3",
            "button.rstick = F5",
        )) { throw AssertionError(it) }

        assertEquals(1500f, config.cursorSpeed)
        assertEquals(0.3f, config.deadZone)
        assertEquals(2f, config.cursorCurve)
        assertTrue(config.invertWheelStick)
        assertEquals(1L shl 9, config.leftClickMask)
        assertNull(config.action(index("a")))
        val q = config.action(index("zl"))!!
        assertEquals(GLFW.GLFW_KEY_Q, q.key)
        assertEquals('q', q.char)
        assertEquals(GLFW.GLFW_KEY_3, config.action(index("lstick"))!!.key)
        assertEquals(GLFW.GLFW_KEY_F5, config.action(index("rstick"))!!.key)
    }

    @Test
    fun badLinesAreReportedAndKeepTheDefaults() {
        val warnings = ArrayList<String>()
        val config = ControlsConfig.parse(listOf(
            "cursor_speed = fast",
            "stick_dead_zone = 2",
            "button.home = space",
            "button.b = jump",
            "no equals sign",
            "colour = red",
        )) { warnings.add(it) }

        assertEquals(6, warnings.size)
        assertTrue(warnings[0], warnings[0].startsWith("line 1: cursor_speed"))
        assertEquals(ControlsConfig().cursorSpeed, config.cursorSpeed)
        assertEquals(ControlsConfig().deadZone, config.deadZone)
        assertEquals(ControlsConfig.Action.RIGHT_CLICK, config.action(index("b"))!!.kind)
    }
}
