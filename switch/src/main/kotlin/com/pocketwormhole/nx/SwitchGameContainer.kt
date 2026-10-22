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

    // Status overlay (battery and FPS, top right): FTL's own JustinFont12Bold once ftl.dat is
    // loaded (the baked Roboto has no '%' nor '+'), the Roboto glyphs at 1x before that.
    private val robotoStatusFont: SILFontLoader by lazy { SILFontLoader(loadingFont) }
    private var ftlStatusFont: SILFontLoader? = null
    private var ftlStatusFontFailed = false
    private val statusEnabled = SwitchNative.showStatusOverlay()
    private var statusText = ""
    private var statusLowBattery = false
    private var fpsFrames = 0
    private var fpsWindowStart = 0L
    private var fps = 0
    private var batteryPollAt = 0L
    private var batteryPercent = -1
    private var batteryCharging = false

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
            val texUploads0 = GL11.wormholeTexUploadStat(0)
            val texBytes0 = GL11.wormholeTexUploadStat(1)
            val texNanos0 = GL11.wormholeTexUploadStat(2)
            val draws0 = GL11.wormholeDrawStat(0)
            val drawNanos0 = GL11.wormholeDrawStat(1)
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

            drawStatusOverlay()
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
                        (renderEnd - renderStart) / 1_000_000 + " | " + LoadStats.describe() +
                        " | tex uploads " + (GL11.wormholeTexUploadStat(0) - texUploads0) + " (" +
                        (GL11.wormholeTexUploadStat(1) - texBytes0) / 1024 + " KB) in " +
                        (GL11.wormholeTexUploadStat(2) - texNanos0) / 1_000_000 + " ms, " +
                        (GL11.wormholeDrawStat(0) - draws0) + " draws in " +
                        (GL11.wormholeDrawStat(1) - drawNanos0) / 1_000_000 + " ms"
                )
            }
            LoadStats.reset()

            if (!SwitchNative.update()) {
                Log.info("Exit requested by the system")
                break
            }
            input.pollNative()
        }

        // Release the game's GL resources while the context still exists (SwitchLauncher then
        // calls SwitchNative.shutdown for audio, threads and EGL).
        try {
            game.shutdown()
        } catch (ex: Exception) {
            Log.error("Exception while shutting the game down", ex)
        }
    }

    override fun exit() {
        exitRequested = true
    }

    /**
     * Battery level and frame rate in the top-right corner, yellow on a dark box (red when the
     * battery is low and not charging). The frame rate is counted over one-second windows and the
     * battery read every 5 s; the text is rebuilt only when one of them changes.
     */
    private fun drawStatusOverlay() {
        if (!statusEnabled) return
        val now = System.nanoTime()
        fpsFrames++
        if (fpsWindowStart == 0L) {
            fpsWindowStart = now
        } else if (now - fpsWindowStart >= 1_000_000_000L) {
            fps = ((fpsFrames * 1_000_000_000L + (now - fpsWindowStart) / 2) / (now - fpsWindowStart)).toInt()
            fpsFrames = 0
            fpsWindowStart = now
            statusText = ""
        }
        if (now >= batteryPollAt) {
            batteryPollAt = now + BATTERY_POLL_NANOS
            batteryPercent = SwitchNative.batteryPercent()
            batteryCharging = SwitchNative.batteryCharging()
            statusText = ""
        }
        val ftlFont = ftlStatusFont()
        if (statusText.isEmpty()) {
            // The Roboto fallback has neither '%' nor '+'.
            val percent = if (ftlFont != null) "%" else ""
            val charging = if (ftlFont != null) "+" else " CHG"
            val battery = when {
                batteryPercent < 0 -> ""
                batteryCharging -> "BAT $batteryPercent$percent$charging   "
                else -> "BAT $batteryPercent$percent   "
            }
            statusText = battery + "$fps FPS"
            statusLowBattery = batteryPercent in 0..LOW_BATTERY_PERCENT && !batteryCharging
        }

        g.loadIdentityMatrix()
        val font = ftlFont ?: robotoStatusFont
        val boxWidth = font.getWidth(statusText) + 2 * STATUS_PAD
        val boxHeight = ROBOTO_CAP_HEIGHT + 2 * STATUS_PAD
        val boxX = GAME_W - STATUS_MARGIN - boxWidth
        val boxY = STATUS_MARGIN
        g.colour = STATUS_BACKGROUND
        g.fillRect(boxX.f, boxY.f, boxWidth.f, boxHeight.f)
        val colour = if (statusLowBattery) STATUS_LOW else STATUS_TEXT
        font.drawString((boxX + STATUS_PAD).f, (boxY + STATUS_PAD + ROBOTO_CAP_HEIGHT).f, statusText, colour)
    }

    /** JustinFont12Bold from the game data, loaded once the game content exists. */
    private fun ftlStatusFont(): SILFontLoader? {
        ftlStatusFont?.let { return it }
        if (ftlStatusFontFailed) return null
        val datafile = game.gameContent?.datafile ?: return null
        val file = datafile.getOrNull(STATUS_FONT)
        if (file == null) {
            ftlStatusFontFailed = true
            Log.warn("$STATUS_FONT missing from the game data: the status overlay keeps the Roboto font")
            return null
        }
        val font = SILFontLoader(ResourceContext(), datafile, file)
        ftlStatusFont = font
        statusText = ""
        return font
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
        // getWidth follows the font's scale; the label is capitals only, so its height is the
        // cap height and its baseline sits at the bottom of that.
        val textWidth = font.getWidth(LOADING_TEXT)
        val textHeight = ROBOTO_CAP_HEIGHT * LOADING_SCALE
        val baseline = textHeight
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
            font.drawString((GAME_W - textWidth) / 2f, (GAME_H + textHeight) / 2f, LOADING_TEXT, Colour.white)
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

        // Height of a capital of the baked Roboto at 1x, measured on the desktop dumps: its
        // header gives no usable baseline (baselineToTop is ~0), and drawString takes the baseline.
        // JustinFont12Bold's capitals and digits are 12 px too (ftl.dat glyph table).
        private const val ROBOTO_CAP_HEIGHT = 12

        private const val STATUS_FONT = "fonts/JustinFont12Bold.font"
        private const val STATUS_PAD = 4
        private const val STATUS_MARGIN = 2
        private const val LOW_BATTERY_PERCENT = 15
        private const val BATTERY_POLL_NANOS = 5_000_000_000L
        private val STATUS_BACKGROUND = Colour(0f, 0f, 0f, 0.7f)
        private val STATUS_TEXT = Colour(1f, 0.9f, 0.1f, 1f)
        private val STATUS_LOW = Colour(1f, 0.3f, 0.3f, 1f)
        private const val LOADING_SCALE = 2
        private const val LOADING_PAD = 8
        private const val LOADING_MARGIN = 24
    }
}
