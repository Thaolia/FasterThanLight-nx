package com.pocketwormhole.nx

import org.lwjgl.opengl.GL11
import org.newdawn.slick.KeyListener
import org.newdawn.slick.MouseListener
import org.newdawn.slick.util.Log
import xyz.znix.xftl.SILFontLoader
import xyz.znix.xftl.f
import xyz.znix.xftl.game.MainGame
import xyz.znix.xftl.rendering.BulkColourRenderer
import xyz.znix.xftl.rendering.BulkImageRenderer
import xyz.znix.xftl.rendering.Colour
import xyz.znix.xftl.rendering.Cursor
import xyz.znix.xftl.rendering.Graphics
import xyz.znix.xftl.rendering.ShaderProgramme
import xyz.znix.xftl.sys.GameContainer
import xyz.znix.xftl.sys.LoadStats
import xyz.znix.xftl.sys.ResourceContext
import xyz.znix.xftl.sys.XftlResources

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
    private var gameInitialised = false

    // The loading label's font: the engine's baked Roboto, readable before ftl.dat is open,
    // loaded on first use into a context that lives as long as the process.
    private val loadingFont: SILFontLoader by lazy {
        val data = XftlResources.open("baked/roboto.font")!!.readBytes()
        SILFontLoader(ResourceContext(), null, data).apply { scale = LOADING_SCALE.f }
    }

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

        SwitchPlatform.loadingScreen = { showLoadingScreen() }
        showLoadingScreen()

        val initStart = System.nanoTime()
        game.init(this)
        gameInitialised = true
        Log.info("Game initialised in " + (System.nanoTime() - initStart) / 1_000_000 + " ms, entering the main loop")
        Log.info("perf: init loads: " + LoadStats.describe())
        LoadStats.reset()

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
            val renderEnd = System.nanoTime()
            SwitchNative.perfFrameParts(renderStart - updateStart, renderEnd - renderStart)

            // A hitch and what it loaded (or "no loads": a collection, or the game itself).
            // Measured from the input dispatch: the state switches, and their loads, run from
            // the input handlers.
            if (renderEnd - now >= SLOW_FRAME_NANOS) {
                Log.info(
                    "perf: slow frame " + (renderEnd - now) / 1_000_000 + " ms: input " +
                        (updateStart - now) / 1_000_000 + " update " +
                        (renderStart - updateStart) / 1_000_000 + " render " +
                        (renderEnd - renderStart) / 1_000_000 + " | " + LoadStats.describe()
                )
            }
            LoadStats.reset()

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

    /**
     * Draws the current screen again with a "LOADING..." label and presents it, right before a
     * long synchronous load (PlatformSpecific.showLoading): the player sees the label instead
     * of a frozen frame. Before game.init there is no screen yet, so the label sits alone.
     */
    fun showLoadingScreen() {
        GL11.glViewport(0, 0, GAME_W, GAME_H)
        GL11.glClearColor(0f, 0f, 0f, 1f)
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT or GL11.GL_STENCIL_BUFFER_BIT)
        if (gameInitialised) {
            try {
                game.render(this, g)
            } catch (ex: Exception) {
                Log.error("Exception while drawing the screen behind the loading label", ex)
                g.recoverFromAbortedRender()
            }
        }

        g.loadIdentityMatrix()
        val font = loadingFont
        // getWidth follows the font's scale; the vertical metrics do not.
        val textWidth = font.getWidth(LOADING_TEXT)
        val textHeight = font.lineSpacing * LOADING_SCALE
        val baseline = font.baselineToTop * LOADING_SCALE
        if (gameInitialised) {
            // Bottom-right corner, over whatever the screen shows.
            val boxWidth = textWidth + 2 * LOADING_PAD
            val boxHeight = textHeight + 2 * LOADING_PAD
            val boxX = GAME_W - LOADING_MARGIN - boxWidth
            val boxY = GAME_H - LOADING_MARGIN - boxHeight
            g.colour = Colour(0f, 0f, 0f, 0.7f)
            g.fillRect(boxX, boxY, boxWidth, boxHeight)
            font.drawString((boxX + LOADING_PAD).f, (boxY + LOADING_PAD + baseline).f, LOADING_TEXT, Colour.white)
        } else {
            font.drawString((GAME_W - textWidth) / 2f, (GAME_H + baseline) / 2f, LOADING_TEXT, Colour.white)
        }
        g.flushImages()
        SwitchNative.present()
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

        // Frames at or above this get a "perf: slow frame" line with their loads.
        private const val SLOW_FRAME_NANOS = 80_000_000L

        private const val LOADING_TEXT = "LOADING..."
        private const val LOADING_SCALE = 2
        private const val LOADING_PAD = 8
        private const val LOADING_MARGIN = 24
    }
}
