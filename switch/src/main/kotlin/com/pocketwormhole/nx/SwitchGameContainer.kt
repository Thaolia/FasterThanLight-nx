package com.pocketwormhole.nx

import org.lwjgl.opengl.GL11
import org.newdawn.slick.KeyListener
import org.newdawn.slick.MouseListener
import org.newdawn.slick.util.Log
import xyz.znix.xftl.game.MainGame
import xyz.znix.xftl.rendering.BulkColourRenderer
import xyz.znix.xftl.rendering.BulkImageRenderer
import xyz.znix.xftl.rendering.Cursor
import xyz.znix.xftl.rendering.Graphics
import xyz.znix.xftl.rendering.ShaderProgramme
import xyz.znix.xftl.sys.GameContainer

/**
 * Drives the engine from the Java main loop: input polling, update, render straight into the
 * 1280x720 EGL surface (the Switch's native handheld resolution and FTL's), then swap through
 * SwitchNative.update(). Mirrors AndroidGameContainer minus the Android surface plumbing.
 */
class SwitchGameContainer(
    private val game: MainGame,
    override val input: SwitchInput,
) : GameContainer {
    override val width: Int = GAME_W
    override val height: Int = GAME_H

    private val g = Graphics()
    private var lastNanos = System.nanoTime()
    private var exitRequested = false
    private var currentCursor: Cursor? = null
    private var padCursorBroken = false

    fun run() {
        BulkColourRenderer.onContextRecreated()
        BulkImageRenderer.onContextRecreated()

        // Base GL state, as the desktop container sets up
        GL11.glDisable(GL11.GL_DEPTH_TEST)
        GL11.glClearColor(0f, 0f, 0f, 0f)
        GL11.glEnable(GL11.GL_BLEND)
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA)
        ShaderProgramme.SHADER_SCREEN_SIZE.set(GAME_W, GAME_H)
        g.markCurrentImageTransformSource()

        if (game is KeyListener) input.addListener(game)
        if (game is MouseListener) input.addListener(game)

        val initStart = System.nanoTime()
        game.init(this)
        Log.info("Game initialised in " + (System.nanoTime() - initStart) / 1_000_000 + " ms, entering the main loop")

        while (!exitRequested) {
            val now = System.nanoTime()
            val deltaSec = (now - lastNanos) / 1_000_000_000f
            lastNanos = now

            try {
                input.drainEvents()
                input.postUpdate()
            } catch (ex: Exception) {
                Log.error("Exception during input dispatch", ex)
            }

            val updateStart = System.nanoTime()
            try {
                game.update(this, deltaSec)
            } catch (ex: Exception) {
                Log.error("Exception during game update", ex)
            }
            val renderStart = System.nanoTime()

            GL11.glViewport(0, 0, GAME_W, GAME_H)
            GL11.glClearColor(0f, 0f, 0f, 1f)
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT or GL11.GL_STENCIL_BUFFER_BIT)

            try {
                game.render(this, g)
            } catch (ex: Exception) {
                Log.error("Exception during game render", ex)
                g.recoverFromAbortedRender()
            }

            drawPadCursor()
            g.flushImages()
            input.markRendered()
            SwitchNative.perfFrameParts(renderStart - updateStart, System.nanoTime() - renderStart)

            if (!SwitchNative.update()) {
                Log.info("Exit requested by the system")
                break
            }
            input.pollNative()
        }
    }

    override fun exit() {
        exitRequested = true
    }

    override fun setCursor(cursor: Cursor?) {
        // No OS cursor on the Switch: touch needs none, and the controller cursor is drawn by
        // drawPadCursor from the engine's own cursor images.
        currentCursor = cursor
    }

    /**
     * The controller cursor: the state's current cursor image, or FTL's plain pointer when the
     * state has none (the main menu), drawn at the input position on top of the frame while the
     * last input came from the pad. Touch hides it (see SwitchInput.padCursorVisible).
     */
    private fun drawPadCursor() {
        if (!input.padCursorVisible || padCursorBroken) {
            return
        }
        try {
            val cursor = currentCursor ?: game.gameContent?.getCursor(DEFAULT_CURSOR) ?: return
            g.loadIdentityMatrix()
            val x = input.mouseX
            val y = input.mouseY
            cursor.image.draw(x, y)
            cursor.overlayImage?.draw(x, y)
        } catch (ex: Exception) {
            padCursorBroken = true
            Log.error("Cannot draw the controller cursor, disabling it", ex)
        }
    }

    companion object {
        const val GAME_W = 1280
        const val GAME_H = 720

        /** FTL's plain arrow (pointerValid is the hover variant). */
        private const val DEFAULT_CURSOR = "img/mouse/pointerInvalid.png"
    }
}
