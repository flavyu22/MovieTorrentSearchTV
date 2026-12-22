package io.github.flavyu22.movietorrentsearchtv.ui.automation

import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.TimeoutException

/**
 * Helper for programmatic UI automation on the Android TV emulator, built only on the
 * framework [android.app.Instrumentation] / [android.app.UiAutomation] APIs so the app's
 * androidTest source set needs no extra dependency. Tests can:
 * - tap at screen coordinates,
 * - type strings into the focused text field,
 * - press directional keys (DPAD / ENTER / BACK),
 * - wait for a text to appear in the active window.
 *
 * Usage pattern:
 *   helper.waitForText("Create local access", 10_000)
 *   helper.tapAt(x, y)
 *   helper.type("tester")
 *   helper.press(Direction.DOWN); helper.type("Test1234")
 *   helper.waitForText("MovieTorrentSearchTV", 10_000)
 *
 * The previous revision called methods that do not exist on these classes
 * (`injectKeyEvent`, `injectMotionEvent`, `addStatusListener`, `KeyEvent.keyCodeForChar`,
 * `sendStatus(String, …)`), so the whole androidTest source set failed to compile and no
 * instrumented test could be built at all.
 */
object TorrserverUIAutomationHelper {

    private val instrumentation by lazy { InstrumentationRegistry.getInstrumentation() }
    private val uiAutomation by lazy { instrumentation.uiAutomation }

    enum class Direction {
        UP, DOWN, CENTER, ENTER, BACK, LEFT, RIGHT
    }

    /** Reports a helper diagnostic through the instrumentation status channel. */
    private fun reportStatus(key: String, value: String) {
        instrumentation.sendStatus(0, Bundle().apply { putString("E2E_HELPER_$key", value) })
    }

    /** Taps (touch down + up) at the given screen coordinates. */
    fun tapAt(x: Int, y: Int) {
        val downTime = SystemClock.uptimeMillis()
        injectTouch(downTime, downTime, MotionEvent.ACTION_DOWN, x, y)
        injectTouch(downTime, downTime + TAP_DURATION_MS, MotionEvent.ACTION_UP, x, y)
    }

    private fun injectTouch(downTime: Long, eventTime: Long, action: Int, x: Int, y: Int) {
        val event = MotionEvent.obtain(downTime, eventTime, action, x.toFloat(), y.toFloat(), 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            uiAutomation.injectInputEvent(event, true)
        } finally {
            event.recycle()
        }
    }

    /** Types [text] into the currently focused field. Must not run on the main thread. */
    fun type(text: String) {
        instrumentation.sendStringSync(text)
    }

    /** Sends one key press (down + up). Must not run on the main thread. */
    fun press(direction: Direction) {
        val key = when (direction) {
            Direction.UP -> KeyEvent.KEYCODE_DPAD_UP
            Direction.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            Direction.CENTER -> KeyEvent.KEYCODE_DPAD_CENTER
            Direction.ENTER -> KeyEvent.KEYCODE_ENTER
            Direction.BACK -> KeyEvent.KEYCODE_BACK
            Direction.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
            Direction.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        }
        instrumentation.sendKeyDownUpSync(key)
    }

    /**
     * Polls the active window's accessibility tree (Compose publishes its semantics there)
     * until a node containing [text] exists, then returns. Throws after [timeoutMs].
     */
    fun waitForText(text: String, timeoutMs: Long) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            if (isTextOnScreen(text)) return
            if (SystemClock.uptimeMillis() >= deadline) {
                reportStatus("TIMEOUT", text)
                throw TimeoutException("Text not found after ${timeoutMs}ms: $text")
            }
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
    }

    private fun isTextOnScreen(text: String): Boolean = try {
        uiAutomation.rootInActiveWindow
            ?.findAccessibilityNodeInfosByText(text)
            ?.isNotEmpty() == true
    } catch (failure: RuntimeException) {
        // The window can be swapped while it is being read; treat that as "not yet".
        reportStatus("READ_FAILURE", failure.message ?: failure.javaClass.simpleName)
        false
    }

    private const val TAP_DURATION_MS = 50L
    private const val POLL_INTERVAL_MS = 250L
}
