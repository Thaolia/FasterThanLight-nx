package com.pocketwormhole.nx

import org.lwjgl.glfw.GLFW
import org.newdawn.slick.InputListener
import org.newdawn.slick.KeyListener
import org.newdawn.slick.MouseListener
import org.newdawn.slick.util.Log
import xyz.znix.xftl.math.Point
import xyz.znix.xftl.sys.Input

/**
 * Touch-to-mouse input adapter for the Switch, ported from the Android port's AndroidInput:
 * press/release/click-vs-drag detection, long-press (450 ms of rendered frame time) = right
 * click, second finger = scroll wheel, presses deferred one frame so the engine's draw-time hover
 * state is current. libnx reports touch state per frame, so [pollNative] turns the frame-to-frame
 * finger diff into the same down/move/up events.
 *
 * A controller cursor is layered on top: left stick moves the cursor, A = left button,
 * B = right click, X = pause (space), Y = enter, D-pad = arrows, L/R and right stick = wheel,
 * Plus = escape, Minus = tab. The pad is the "mouse" too, so the engine needs no changes.
 */
class SwitchInput : Input {
    override var mouseX: Int = 0
        private set
    override var mouseY: Int = 0
        private set

    private val mouseClickPos = Point(0, 0)

    private val pendingKeyPresses = BooleanArray(GLFW.GLFW_KEY_LAST + 1)
    private val buttonsDown = BooleanArray(3)

    private val keyListeners = ArrayList<KeyListener>()
    private val mouseListeners = ArrayList<MouseListener>()

    private val eventQueue = ArrayList<() -> Unit>()

    /** Events dispatched on the frame after [eventQueue]: presses are held here so the engine
     *  gets the position-setting move one update earlier. */
    private val nextFrameQueue = ArrayList<() -> Unit>()

    /** The pending release+click, dispatched only after a frame has been rendered since the press. */
    private var pendingRelease: (() -> Unit)? = null

    private var pressQueued = false
    private var pressHeld = false
    private var pressRendered = true

    fun markRendered() {
        pressRendered = true
    }

    // Two-finger scrolling
    private var scrollPointerId = -1
    private var scrollLastY = 0f

    // Long-press right click
    private var longPressPending = false
    private var longPressFired = false
    private var longPressX = 0f
    private var longPressY = 0f
    private var longPressElapsedMs = 0f

    private var pressedPointerId = -1

    private var lastDrainNanos = 0L
    private var frameGapMs = 0f

    // Synthetic right click: 0 = idle, 1 = press queued, 2 = press dispatched (release next frame)
    private var rightClickState = 0
    private var rightClickX = 0
    private var rightClickY = 0

    // Frame-to-frame touch state (id, x, y triples) from libnx
    private val touchBuffer = IntArray(MAX_FINGERS * 3)
    private var prevCount = 0
    private val prevIds = IntArray(MAX_FINGERS)
    private val prevX = IntArray(MAX_FINGERS)
    private val prevY = IntArray(MAX_FINGERS)

    // Controller cursor
    private var padCursorX = 640f
    private var padCursorY = 360f
    private var padLeftDown = false
    private var padPressX = 0
    private var padPressY = 0
    private var wheelAccumulator = 0f

    /** True when the last input came from the controller (the cursor should then be drawn). */
    var padCursorVisible = false
        private set

    // ------------------------------------------------------------------ //
    // Called once per frame from the game loop
    // ------------------------------------------------------------------ //

    fun drainEvents() {
        noteFrame()

        if (rightClickState == 2) {
            rightClickState = 0
            buttonsDown[Input.MOUSE_RIGHT_BUTTON] = false
            val rx = rightClickX
            val ry = rightClickY
            iterate(mouseListeners) {
                it.mouseReleased(Input.MOUSE_RIGHT_BUTTON, rx, ry)
                it.mouseClicked(Input.MOUSE_RIGHT_BUTTON, rx, ry, 1)
            }
        }

        if (pressRendered && pressQueued && buttonsDown[Input.MOUSE_LEFT_BUTTON]) {
            val release = pendingRelease
            if (release != null) {
                pendingRelease = null
                release()
            }
        }

        val events = ArrayList(eventQueue)
        eventQueue.clear()
        for (e in events) e()

        if (nextFrameQueue.isNotEmpty()) {
            eventQueue.addAll(nextFrameQueue)
            nextFrameQueue.clear()
        }
    }

    fun postUpdate() {
        if (longPressPending) {
            longPressElapsedMs += frameGapMs
            if (longPressElapsedMs >= LONG_PRESS_MS) {
                longPressPending = false
                longPressFired = true
                val x = longPressX.toInt()
                val y = longPressY.toInt()
                eventQueue.add { fireRightClick(x, y) }
            }
        }
    }

    /** Reads the native touch / pad state (after SwitchNative.update()) and synthesises events. */
    fun pollNative() {
        pollTouches()
        pollPad()
        pollScriptKeys()
    }

    private val scriptKeyBuffer = IntArray(2 * MAX_SCRIPT_KEYS)

    /** Desktop verification scripts type through the same path as the pad's injected keys. */
    private fun pollScriptKeys() {
        val count = SwitchNative.scriptKeyCount()
        if (count <= 0) return
        SwitchNative.scriptKeyData(scriptKeyBuffer)
        for (i in 0 until minOf(count, MAX_SCRIPT_KEYS)) {
            injectKeyPress(scriptKeyBuffer[2 * i], scriptKeyBuffer[2 * i + 1].toChar())
        }
    }

    // ------------------------------------------------------------------ //
    // Touch: frame diff -> down / move / up
    // ------------------------------------------------------------------ //

    private fun pollTouches() {
        val count = minOf(SwitchNative.touchCount(), MAX_FINGERS)
        if (count > 0) {
            SwitchNative.touchData(touchBuffer)
            padCursorVisible = false
        }

        // Lifted fingers: ids present last frame and gone now
        for (p in 0 until prevCount) {
            val id = prevIds[p]
            var stillDown = false
            for (c in 0 until count) {
                if (touchBuffer[c * 3] == id) {
                    stillDown = true
                    break
                }
            }
            if (!stillDown) {
                onPointerUp(id, prevX[p], prevY[p], lastFinger = count == 0)
            }
        }

        // New and moved fingers
        for (c in 0 until count) {
            val id = touchBuffer[c * 3]
            val x = touchBuffer[c * 3 + 1]
            val y = touchBuffer[c * 3 + 2]
            var known = false
            for (p in 0 until prevCount) {
                if (prevIds[p] == id) {
                    known = true
                    if (prevX[p] != x || prevY[p] != y) {
                        onPointerMove(id, x, y)
                    }
                    break
                }
            }
            if (!known) {
                onPointerDown(id, x, y, primary = pressedPointerId == -1 && prevCount == 0)
            }
        }

        prevCount = count
        for (c in 0 until count) {
            prevIds[c] = touchBuffer[c * 3]
            prevX[c] = touchBuffer[c * 3 + 1]
            prevY[c] = touchBuffer[c * 3 + 2]
        }
    }

    private fun onPointerDown(pid: Int, lx: Int, ly: Int, primary: Boolean) {
        if (!primary) {
            // A second finger only scrolls - it must never press, move or release.
            if (pid != pressedPointerId) {
                scrollPointerId = pid
                scrollLastY = ly.toFloat()
            }
            return
        }

        pressedPointerId = pid

        if (buttonsDown[Input.MOUSE_LEFT_BUTTON] || pendingRelease != null) {
            pendingRelease = null
            eventQueue.add { buttonsDown[Input.MOUSE_LEFT_BUTTON] = false }
        }

        // Synthesize a move first: the engine computes hover/click targets at draw time from the
        // previous mouse position, and a quick tap has no move of its own.
        val lastX = mouseX
        val lastY = mouseY
        mouseX = lx
        mouseY = ly
        mouseClickPos.set(lx, ly)
        longPressPending = true
        longPressFired = false
        longPressX = lx.toFloat()
        longPressY = ly.toFloat()
        longPressElapsedMs = 0f

        pressQueued = true
        pressHeld = true
        eventQueue.add {
            if (lastX != mouseX || lastY != mouseY) {
                iterate(mouseListeners) { l -> l.mouseMoved(lastX, lastY, mouseX, mouseY) }
            }
        }
        nextFrameQueue.add {
            pressHeld = false
            buttonsDown[Input.MOUSE_LEFT_BUTTON] = true
            pressRendered = false
            iterate(mouseListeners) { it.mousePressed(Input.MOUSE_LEFT_BUTTON, mouseX, mouseY) }
        }
    }

    private fun onPointerMove(pid: Int, lx: Int, ly: Int) {
        if (pid == scrollPointerId) {
            val dyPixels = scrollLastY - ly
            scrollLastY = ly.toFloat()
            val wheel = (dyPixels * SCROLL_SCALE).toInt()
            if (wheel != 0) {
                eventQueue.add { iterate(mouseListeners) { it.mouseWheelMoved(wheel) } }
            }
            return
        }
        if (pressedPointerId != -1 && pid != pressedPointerId) {
            return
        }

        if (longPressPending) {
            val dx = lx - longPressX
            val dy = ly - longPressY
            if (dx * dx + dy * dy > CLICK_SLOP * CLICK_SLOP) {
                longPressPending = false
                longPressElapsedMs = 0f
                // A drag starts: dispatch the held press right away, latency matters more than hover.
                if (pressHeld) {
                    pressHeld = false
                    eventQueue.addAll(nextFrameQueue)
                    nextFrameQueue.clear()
                }
            }
        }

        val lastX = mouseX
        val lastY = mouseY
        mouseX = lx
        mouseY = ly
        eventQueue.add {
            val dragging = buttonsDown[Input.MOUSE_LEFT_BUTTON]
            iterate(mouseListeners) { l ->
                if (dragging) l.mouseDragged(lastX, lastY, mouseX, mouseY)
                else l.mouseMoved(lastX, lastY, mouseX, mouseY)
            }
        }
    }

    private fun onPointerUp(pid: Int, lx: Int, ly: Int, lastFinger: Boolean) {
        if (pid == scrollPointerId) {
            scrollPointerId = -1
            return
        }
        if (pid != pressedPointerId) {
            if (lastFinger) {
                resetGestureState()
            }
            return
        }
        handleRelease(lx, ly)
    }

    private fun handleRelease(lx: Int, ly: Int) {
        pressedPointerId = -1
        mouseX = lx
        mouseY = ly
        val wasLongPress = longPressFired
        longPressPending = false
        longPressFired = false
        val dist = Point(mouseClickPos.x, mouseClickPos.y).distToSq(mouseX, mouseY)
        val isClick = dist <= CLICK_SLOP * CLICK_SLOP && !wasLongPress

        pendingRelease = {
            pressQueued = false
            buttonsDown[Input.MOUSE_LEFT_BUTTON] = false
            iterate(mouseListeners) { it.mouseReleased(Input.MOUSE_LEFT_BUTTON, mouseX, mouseY) }
            if (isClick) {
                iterate(mouseListeners) { it.mouseClicked(Input.MOUSE_LEFT_BUTTON, mouseX, mouseY, 1) }
            }
        }
    }

    private fun resetGestureState() {
        longPressPending = false
        longPressFired = false
        pressedPointerId = -1
        scrollPointerId = -1
        pendingRelease = null
        pressQueued = false
        pressHeld = false
        nextFrameQueue.clear()
        eventQueue.add { buttonsDown.fill(false) }
    }

    private fun noteFrame() {
        val now = System.nanoTime()
        frameGapMs = if (lastDrainNanos == 0L) 0f
        else ((now - lastDrainNanos) / 1_000_000f).coerceAtMost(FRAME_GAP_CAP_MS)
        lastDrainNanos = now
    }

    private fun fireRightClick(x: Int, y: Int) {
        if (rightClickState != 0) return
        rightClickState = 1
        rightClickX = x
        rightClickY = y
        nextFrameQueue.add {
            if (rightClickState != 1) return@add
            rightClickState = 2
            buttonsDown[Input.MOUSE_RIGHT_BUTTON] = true
            iterate(mouseListeners) { it.mousePressed(Input.MOUSE_RIGHT_BUTTON, x, y) }
        }
    }

    // ------------------------------------------------------------------ //
    // Controller: cursor + buttons
    // ------------------------------------------------------------------ //

    private fun pollPad() {
        val down = SwitchNative.padButtonsDown()
        val held = SwitchNative.padButtonsHeld()

        // Cursor movement from the left stick, in logical pixels per second with a dead zone.
        val sx = SwitchNative.padLeftStickX()
        val sy = SwitchNative.padLeftStickY()
        val magnitude = Math.sqrt((sx * sx + sy * sy).toDouble()).toFloat()
        if (magnitude > STICK_DEAD_ZONE) {
            val speed = CURSOR_SPEED * ((magnitude - STICK_DEAD_ZONE) / (1f - STICK_DEAD_ZONE))
            val dt = frameGapMs / 1000f
            padCursorX = (padCursorX + sx / magnitude * speed * dt).coerceIn(0f, (SwitchGameContainer.GAME_W - 1).toFloat())
            padCursorY = (padCursorY - sy / magnitude * speed * dt).coerceIn(0f, (SwitchGameContainer.GAME_H - 1).toFloat())
            padCursorVisible = true
            moveCursorTo(padCursorX.toInt(), padCursorY.toInt())
        }

        // Right stick: wheel
        val ry = SwitchNative.padRightStickY()
        if (Math.abs(ry) > STICK_DEAD_ZONE) {
            wheelAccumulator += ry * WHEEL_STICK_RATE * frameGapMs / 1000f
            val wheel = wheelAccumulator.toInt()
            if (wheel != 0) {
                wheelAccumulator -= wheel
                eventQueue.add { iterate(mouseListeners) { it.mouseWheelMoved(wheel) } }
            }
        }

        if (down == 0L && !(padLeftDown && held and BUTTON_A == 0L)) {
            return
        }
        padCursorVisible = true

        // A: left button with the same click/drag semantics as a mouse
        if (down and BUTTON_A != 0L) {
            padLeftDown = true
            padPressX = mouseX
            padPressY = mouseY
            if (!buttonsDown[Input.MOUSE_LEFT_BUTTON]) {
                moveCursorTo(padCursorX.toInt(), padCursorY.toInt())
                nextFrameQueue.add {
                    buttonsDown[Input.MOUSE_LEFT_BUTTON] = true
                    pressRendered = false
                    iterate(mouseListeners) { it.mousePressed(Input.MOUSE_LEFT_BUTTON, mouseX, mouseY) }
                }
            }
        } else if (padLeftDown && held and BUTTON_A == 0L) {
            padLeftDown = false
            val px = padPressX
            val py = padPressY
            eventQueue.add {
                buttonsDown[Input.MOUSE_LEFT_BUTTON] = false
                iterate(mouseListeners) { it.mouseReleased(Input.MOUSE_LEFT_BUTTON, mouseX, mouseY) }
                val dist = Point(px, py).distToSq(mouseX, mouseY)
                if (dist <= CLICK_SLOP * CLICK_SLOP) {
                    iterate(mouseListeners) { it.mouseClicked(Input.MOUSE_LEFT_BUTTON, mouseX, mouseY, 1) }
                }
            }
        }

        if (down and BUTTON_B != 0L) {
            val x = mouseX
            val y = mouseY
            eventQueue.add { fireRightClick(x, y) }
        }
        if (down and BUTTON_X != 0L) injectKeyPress(Input.KEY_SPACE, ' ')
        if (down and BUTTON_Y != 0L) injectKeyPress(Input.KEY_ENTER)
        if (down and BUTTON_PLUS != 0L) injectKeyPress(Input.KEY_ESCAPE)
        if (down and BUTTON_MINUS != 0L) injectKeyPress(Input.KEY_TAB)
        if (down and BUTTON_LEFT != 0L) injectKeyPress(Input.KEY_LEFT)
        if (down and BUTTON_RIGHT != 0L) injectKeyPress(Input.KEY_RIGHT)
        if (down and BUTTON_UP != 0L) injectKeyPress(Input.KEY_UP)
        if (down and BUTTON_DOWN != 0L) injectKeyPress(Input.KEY_DOWN)
        if (down and BUTTON_L != 0L) eventQueue.add { iterate(mouseListeners) { it.mouseWheelMoved(WHEEL_STEP) } }
        if (down and BUTTON_R != 0L) eventQueue.add { iterate(mouseListeners) { it.mouseWheelMoved(-WHEEL_STEP) } }
    }

    private fun moveCursorTo(lx: Int, ly: Int) {
        if (lx == mouseX && ly == mouseY) return
        val lastX = mouseX
        val lastY = mouseY
        mouseX = lx
        mouseY = ly
        eventQueue.add {
            val dragging = buttonsDown[Input.MOUSE_LEFT_BUTTON]
            iterate(mouseListeners) { l ->
                if (dragging) l.mouseDragged(lastX, lastY, mouseX, mouseY)
                else l.mouseMoved(lastX, lastY, mouseX, mouseY)
            }
        }
    }

    // ------------------------------------------------------------------ //
    // Input interface
    // ------------------------------------------------------------------ //

    override fun isMouseButtonDown(button: Int): Boolean = buttonsDown.getOrNull(button) ?: false

    override fun isKeyPressed(key: Int): Boolean {
        if (key < 0 || key >= pendingKeyPresses.size) return false
        val old = pendingKeyPresses[key]
        pendingKeyPresses[key] = false
        return old
    }

    override fun isKeyDown(key: Int): Boolean = false

    override fun addListener(listener: InputListener) {
        if (listener is KeyListener) keyListeners.add(listener)
        if (listener is MouseListener) mouseListeners.add(listener)
    }

    override fun removeAllListeners() {
        keyListeners.clear()
        mouseListeners.clear()
    }

    override fun clearInputPressedRecord() {
        pendingKeyPresses.fill(false)
    }

    /** Inject a key press + release (pad buttons, software keyboard). */
    fun injectKeyPress(key: Int, c: Char = 0.toChar()) {
        if (key < 0 || key >= pendingKeyPresses.size) return
        eventQueue.add {
            pendingKeyPresses[key] = true
            iterate(keyListeners) { it.keyPressed(key, c) }
            iterate(keyListeners) { it.keyReleased(key, 0.toChar()) }
        }
    }

    private inline fun <T> iterate(list: List<T>, callback: (T) -> Unit) {
        var i = 0
        while (i < list.size) {
            callback(list[i])
            i++
        }
    }

    companion object {
        private const val MAX_FINGERS = 16
        private const val MAX_SCRIPT_KEYS = 64
        private const val CLICK_SLOP = 10
        private const val SCROLL_SCALE = 3.0f
        private const val LONG_PRESS_MS = 450f
        private const val FRAME_GAP_CAP_MS = 100f

        private const val STICK_DEAD_ZONE = 0.2f
        private const val CURSOR_SPEED = 900f
        private const val WHEEL_STICK_RATE = 12f
        private const val WHEEL_STEP = 3

        // libnx HidNpadButton bit positions (SwitchNative.cpp maps desktop keys onto the same bits)
        private const val BUTTON_A = 1L shl 0
        private const val BUTTON_B = 1L shl 1
        private const val BUTTON_X = 1L shl 2
        private const val BUTTON_Y = 1L shl 3
        private const val BUTTON_L = 1L shl 6
        private const val BUTTON_R = 1L shl 7
        private const val BUTTON_PLUS = 1L shl 10
        private const val BUTTON_MINUS = 1L shl 11
        private const val BUTTON_LEFT = 1L shl 12
        private const val BUTTON_UP = 1L shl 13
        private const val BUTTON_RIGHT = 1L shl 14
        private const val BUTTON_DOWN = 1L shl 15
    }
}
