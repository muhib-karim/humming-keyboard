package com.humming.keyboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.ConnectivityManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.patrickgold.florisboard.BuildConfig
import dev.patrickgold.florisboard.ime.voice.HummingVoice
import dev.patrickgold.florisboard.ime.voice.VoiceState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/** Native IME integration: fixture PCM in place of AudioRecord, real on-device model, external Android editors. */
@RunWith(AndroidJUnit4::class)
class VoiceEditorIntegrationTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val fixture = File(ctx.filesDir, "ci/voice_fixture.wav")
    private val fixturePackage = inst.context.packageName
    private val fixtureComponent = "$fixturePackage/${VoiceFixtureEditorActivity::class.java.name}"
    private var launchResult = "Activity launch was not requested"
    private val mic = By.desc(Pattern.compile("^Dictate with Humming\\..*"))
    private val stop = By.desc("Finish dictation")
    private val insert = By.pkg(ctx.packageName).text("Insert dictation")
    private val harnessEnabled = InstrumentationRegistry.getArguments().getString("humming.editorFixture") == "true"
    private val fixtureEmulator = harnessEnabled && BuildConfig.DEBUG && Build.HARDWARE in setOf("ranchu", "goldfish")

    @get:Rule
    val caseName = TestName()

    @get:Rule
    val failureEvidence = object : TestWatcher() {
        override fun failed(e: Throwable, description: Description) {
            captureFailureEvidence(description.methodName, "after lifecycle", e, overwrite = false)
        }
    }

    private fun withFailureEvidence(block: () -> Unit) {
        try {
            block()
        } catch (failure: AssertionError) {
            // Preserve the original rendered IME and voice state before @After cancels the panel.
            runCatching { captureFailureEvidence(caseName.methodName, "before cleanup", failure) }
                .exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
    }

    private fun captureFailureEvidence(method: String, stage: String, failure: Throwable, overwrite: Boolean = true) {
        if (!fixtureEmulator) return
        val directory = File(ctx.filesDir, "ci").apply { mkdirs() }
        val base = File(directory, "offline_editor_$method")
        val report = File("${base.path}.txt")
        if (!overwrite && report.exists()) return
        val state = HummingVoice.state.value
        phase("evidence: $stage phase=${state.phase} canInsert=${state.recoveryCanInsert}")
        val reason = failure.message.orEmpty().lineSequence().firstOrNull().orEmpty().take(500)
        val origin = failure.stackTrace.firstOrNull { it.className == javaClass.name }
        report.writeText(
            "stage=$stage\ncomponent=$fixtureComponent\nbuild=${BuildConfig.BUILD_COMMIT_HASH}\n" +
                "phase=${state.phase} canInsert=${state.recoveryCanInsert}\n" +
                "failure=${failure.javaClass.simpleName}: $reason\nat=$origin\n$launchResult\n",
        )
        // Log the assertion before touching Android UI automation. A stuck Binder must not hide it
        // or block JUnit/teardown. Only the verified fixture window on this test emulator may be captured.
        val task = FutureTask { captureFixtureWindow(base) }
        Thread(task, "humming-editor-evidence").apply { isDaemon = true }.start()
        runCatching { task.get(EVIDENCE_SECONDS, TimeUnit.SECONDS) }
            .onFailure { phase("evidence: UI capture unavailable") }
        task.cancel(true)
    }

    private fun captureFixtureWindow(base: File) {
        if (!fixtureEmulator || !fixtureIsForeground() || Thread.currentThread().isInterrupted) return
        runCatching { device.takeScreenshot(File("${base.path}.png")) }
        if (!Thread.currentThread().isInterrupted && fixtureIsForeground()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                !Thread.currentThread().isInterrupted
            ) {
                inst.uiAutomation.clearCache()
            }
            if (!Thread.currentThread().isInterrupted) {
                runCatching { device.dumpWindowHierarchy(File("${base.path}.xml")) }
            }
        }
    }

    private fun fixtureIsForeground(): Boolean = inst.uiAutomation.windows.any { window ->
        window.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
            window.isFocused &&
            window.root?.packageName == fixturePackage
    }

    // Only fixed test milestones, never dictated text or an editor's contents.
    private fun phase(label: String) {
        android.util.Log.i("HummingEditorTest", "case=${caseName.methodName} $label")
    }

    @Before
    fun prepare() {
        assumeTrue("Run from the dedicated offline editor harness", harnessEnabled)
        check(fixtureEmulator) { "Fixture is emulator-only" }
        assertTrue("Canonical 16kHz mono PCM fixture staged", fixture.isFile && fixture.length() > Wav.HEADER_BYTES)
        assertTrue("Fast model was set up before networking was disabled", ModelStore.ready(ctx, VoiceModels.FAST))
        assertEquals(PackageManager.PERMISSION_GRANTED, ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        phase("prepare: select debug IME (build ${BuildConfig.BUILD_COMMIT_HASH})")
        val ime = "${ctx.packageName}/dev.patrickgold.florisboard.FlorisImeService"
        device.executeShellCommand("ime enable $ime")
        device.executeShellCommand("ime set $ime")
        assertEquals(
            "Fixture selected its own debug IME",
            ime,
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD),
        )
        phase("prepare: verify offline")
        assertOffline()
        Prefs.setMode(ctx, Prefs.MODE_DEVICE)
        Prefs.set(ctx, Prefs.KEY_ENGINE, Prefs.ENGINE_OFFLINE)
        Prefs.set(ctx, Prefs.KEY_VOICE_MODEL, VoiceModels.FAST.id)
        Prefs.set(ctx, Prefs.KEY_LIVE_TYPING, true)
        Prefs.set(ctx, Prefs.KEY_VOICE_EDIT, false)
        Prefs.set(ctx, Prefs.KEY_INCOGNITO, false)
        assertFalse("Fixture host must be external to Humming", fixturePackage == ctx.packageName)
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        // The emulator shell starts the explicit test component and returns why a launch failed.
        // No dependency on whichever app was foreground after the previous instrumentation case.
        phase("prepare: launch external fixture")
        launchResult = device.executeShellCommand("am start -W -f $flags -n $fixtureComponent").trim()
        assertTrue(
            "External fixture launch command: $launchResult",
            launchResult.lineSequence().any { it.trim() == "Status: ok" },
        )
        phase("prepare: wait for external view")
        waitFor(focusButton("First"), "External fixture screen launched: $fixtureComponent")
        assertCounts("First", 0)
    }

    @After
    fun stopFixture() {
        if (fixtureEmulator) {
            phase("teardown: cancel on main")
            TestAudio.set(null)
            val done = CountDownLatch(1)
            var failure: Throwable? = null
            Handler(Looper.getMainLooper()).post {
                try {
                    failure = runCatching { HummingVoice.cancel() }.exceptionOrNull()
                } finally {
                    done.countDown()
                }
            }
            if (!done.await(CLEANUP_SECONDS, TimeUnit.SECONDS)) {
                val stack = Looper.getMainLooper().thread.stackTrace.joinToString("\n")
                File(ctx.filesDir, "ci/offline_editor_${caseName.methodName}.stack.txt").writeText(stack)
                throw AssertionError(
                    "IME main thread did not complete cleanup in ${CLEANUP_SECONDS}s. See stack artifact.",
                )
            }
            failure?.let { throw it }
            phase("teardown: complete")
        }
    }

    @Test
    fun localAudioReachesOnlyOriginalEditorExactlyOnce() = withFailureEvidence {
        tap(focusButton("First"), "first editor")
        waitFor(
            By.pkg(fixturePackage).desc("First editor").focused(true),
            "Android granted focus to the first editor",
        )
        startFixture()
        waitFor(By.desc("On-device"), "The actual dictation session declares its on-device route")
        assertCounts("First", 0)
        assertCounts("Second", 0)
        assertCounts("Protected", 0)
        waitForAllSamples()
        tap(stop, "Stop")
        assertCounts("First", 1)
        assertTranscriptIn("First", VoiceFixtureEditorActivity.FIRST_TEXT)
        assertCounts("Second", 0)
        assertCounts("Protected", 0)
        assertOffline()
        assertFalse("No recovery after a confirmed commit", device.hasObject(insert))
        assertCounts("First", 1)
    }

    @Test
    fun switchedEditorNeedsExplicitInsertAndProtectedEditorCannotRecover() = withFailureEvidence {
        tap(focusButton("First"), "first editor")
        waitFor(
            By.pkg(fixturePackage).desc("First editor").focused(true),
            "Android granted focus to the first editor",
        )
        startFixture()
        tap(focusButton("Second"), "move to another field before finalizing")
        waitFor(
            By.pkg(fixturePackage).desc("Second editor").focused(true),
            "Android granted focus to the second editor",
        )
        waitForAllSamples()
        tap(stop, "Stop while second field is focused")
        waitFor(insert, "An uninserted result is offered explicitly")
        assertCounts("First", 0)
        assertCounts("Second", 0)
        assertRecoveryDoesNotOverwriteSelection()
        tap(focusButton("Second"), "collapse the selection in the same editor")
        val suffix = VoiceFixtureEditorActivity.SECOND_TEXT.length
        assertSelection("Second", suffix, suffix)
        tapRecoveryAffordance(available = true)
        assertCounts("Second", 1)
        assertTranscriptIn("Second", VoiceFixtureEditorActivity.SECOND_TEXT)
        assertCounts("First", 0)

        startFixture()
        tap(focusButton("Protected"), "move to a password field during capture")
        waitFor(
            By.pkg(fixturePackage).desc("Protected editor").focused(true),
            "Android granted focus to the password editor",
        )
        assertTrue("Capture stops in a protected editor", device.wait(Until.gone(stop), WAIT_MS))
        assertFalse("Protected field never offers recovery", device.hasObject(insert))
        assertCounts("Protected", 0)
        tap(focusButton("First"), "return to a normal field")
        waitFor(
            By.pkg(fixturePackage).desc("First editor").focused(true),
            "Android granted focus to the ordinary editor",
        )
        waitFor(mic, "The ordinary Humming keyboard returned")
        assertFalse("Returning to an ordinary editor never resumes the canceled capture", device.hasObject(stop))
        assertFalse("Entering the protected field discarded the draft", device.hasObject(insert))
        assertCounts("First", 0)
        assertCounts("Second", 1)
        assertOffline()
    }

    private fun assertRecoveryDoesNotOverwriteSelection() {
        tap(
            By.pkg(fixturePackage).desc(VoiceFixtureEditorActivity.SELECT_SECOND_ACTION),
            "create a non-collapsed selection in the chosen destination",
        )
        val rangeEnd = VoiceFixtureEditorActivity.SECOND_SELECTION_END
        assertSelection("Second", 0, rangeEnd)
        tapRecoveryAffordance(available = false)
        device.waitForIdle(1_000)
        assertCounts("First", 0)
        assertCounts("Second", 0)
        assertCounts("Protected", 0)
        assertSelection("Second", 0, rangeEnd)
        waitFor(
            By.pkg(fixturePackage).desc("Second editor").focused(true).text(VoiceFixtureEditorActivity.SECOND_TEXT),
            "Attempting recovery left the selected text untouched",
        )
    }

    private fun tapRecoveryAffordance(available: Boolean) {
        waitForRecovery(available)
        val bounds = freshInsertBounds(available)
        val focused = By.pkg(fixturePackage).desc("Second editor").focused(true)
        assertTrue("Second fixture editor remains focused before touching Insert", device.hasObject(focused))
        val state = HummingVoice.state.value
        assertEquals("Recovery is still displayed", VoiceState.Phase.RECOVERABLE, state.phase)
        assertEquals("Insert still has the expected availability", available, state.recoveryCanInsert)
        // Repeat only read-only geometry lookup, never the physical tap or a possible insertion.
        phase("tap once: Insert dictation (available=$available, bounds=$bounds)")
        assertTrue("The external fixture still owns the focused app window", fixtureIsForeground())
        assertTrue("A physical tap at the Insert affordance was sent", device.click(bounds.centerX(), bounds.centerY()))
    }

    private fun freshInsertBounds(available: Boolean): Rect {
        val config = Configurator.getInstance()
        val previousIdleWait = config.waitForIdleTimeout
        val bounds = try {
            config.setWaitForIdleTimeout(INSERT_BOUNDS_IDLE_MS)
            pollInsertBounds(available)
        } finally {
            config.setWaitForIdleTimeout(previousIdleWait)
        }
        assertNotNull("Find visible bounds for the current Humming Insert affordance", bounds)
        val result = checkNotNull(bounds)
        assertTrue(
            "The center of Insert is on this display",
            result.centerX() in 0 until device.displayWidth && result.centerY() in 0 until device.displayHeight,
        )
        return result
    }

    private fun pollInsertBounds(available: Boolean): Rect? {
        val deadline = SystemClock.uptimeMillis() + INSERT_BOUNDS_WAIT_MS
        val clickableButton = By.pkg(ctx.packageName).clickable(true).hasDescendant(By.text("Insert dictation"))
        val inertLabel = By.pkg(ctx.packageName).text("Insert dictation")
        var bounds: Rect? = null
        var retriedStale = false
        // Wait for Compose to finish recomposing the clickable Button vs inert Surface so UIAutomator
        // never captures stale pre-recomposition bounds.
        while (bounds == null && SystemClock.uptimeMillis() < deadline) {
            bounds = try {
                if (available) {
                    device.findObject(clickableButton)?.visibleBounds?.takeUnless { it.isEmpty }
                } else if (device.hasObject(clickableButton)) {
                    null
                } else {
                    device.findObject(inertLabel)?.visibleBounds?.takeUnless { it.isEmpty }
                }
            } catch (_: StaleObjectException) {
                refreshInsertCache(retriedStale)
                retriedStale = true
                null
            }
            if (bounds == null) {
                refreshInsertCache(retriedStale)
                retriedStale = true
                SystemClock.sleep(INSERT_BOUNDS_POLL_MS)
            }
        }
        return bounds
    }

    private fun refreshInsertCache(alreadyRetried: Boolean) {
        if (!alreadyRetried) {
            phase("bounds: Insert was rebuilt; re-querying")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            inst.uiAutomation.clearCache()
        }
    }

    private fun assertSelection(label: String, start: Int, end: Int) {
        val report = VoiceFixtureEditorActivity.selectionLine(label, start, end)
        waitFor(By.pkg(fixturePackage).desc(report), "The external editor reports $report")
    }

    // The external-editor test asserts behavior via a real tap and InputConnection writes.
    // UIAutomator can cache the IME's previous accessibility tree across a selection change.
    private fun waitForRecovery(available: Boolean) = waitForVoiceState("recovery availability=$available") {
        it.phase == VoiceState.Phase.RECOVERABLE && it.recoveryCanInsert == available
    }

    private fun waitForVoiceState(description: String, predicate: (VoiceState) -> Boolean) {
        phase("wait: $description")
        val matching = runBlocking {
            withTimeoutOrNull(WAIT_MS) { HummingVoice.state.first { predicate(it) } }
        }
        val current = HummingVoice.state.value
        assertNotNull("$description (phase=${current.phase}, canInsert=${current.recoveryCanInsert})", matching)
    }

    private fun startFixture() {
        TestAudio.set(fixture.absolutePath)
        device.waitForIdle(IDLE_WAIT_MS)
        if (device.wait(Until.findObject(mic), IME_SETTLE_WAIT_MS) == null) {
            phase("retry: tapping focused editor to show IME")
            device.findObject(By.pkg(fixturePackage).focused(true))?.click()
            device.waitForIdle(IDLE_WAIT_MS)
        }
        tap(mic, "keyboard microphone")
        waitForVoiceState("native IME is listening") { it.phase == VoiceState.Phase.LISTENING }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            inst.uiAutomation.clearCache()
        }
        if (!device.wait(Until.hasObject(stop), IME_SETTLE_WAIT_MS)) {
            refreshInsertCache(alreadyRetried = false)
            waitFor(stop, "Native IME capture has started")
        }
    }

    private fun assertOffline() {
        assertEquals(
            "Airplane mode is enabled",
            1,
            Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON),
        )
        val networks = requireNotNull(ctx.getSystemService(ConnectivityManager::class.java))
        assertEquals("No active network transport", null, networks.activeNetwork)
    }

    private fun waitForAllSamples() {
        phase("recording: awaiting fixture samples")
        val durationMs = (fixture.length() - Wav.HEADER_BYTES) * 1_000 / (WavRecorder.SAMPLE_RATE * 2)
        SystemClock.sleep(durationMs + FINAL_MARGIN_MS)
    }

    private fun tap(selector: BySelector, description: String) {
        phase("tap: $description")
        val target = device.wait(Until.findObject(selector), WAIT_MS)
        assertNotNull(description, target)
        target!!.click()
        phase("tap dispatched: $description")
    }

    private fun waitFor(selector: BySelector, description: String) {
        val deadline = SystemClock.uptimeMillis() + WAIT_MS
        var refreshed = false
        while (SystemClock.uptimeMillis() < deadline) {
            if (device.hasObject(selector)) return
            if (!refreshed && SystemClock.uptimeMillis() > deadline - WAIT_MS + IME_SETTLE_WAIT_MS) {
                // Compose can replace the voice panel without UIAutomator noticing; re-query once.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    inst.uiAutomation.clearCache()
                }
                refreshed = true
            }
            if (device.wait(Until.hasObject(selector), WAIT_POLL_MS)) return
        }
        assertTrue(description, device.hasObject(selector))
    }

    private fun focusButton(label: String): BySelector =
        By.pkg(fixturePackage).desc(VoiceFixtureEditorActivity.focusAction(label))

    private fun assertCounts(label: String, commits: Int) {
        phase("assert: $label commit count $commits")
        val counts = VoiceFixtureEditorActivity.countsLine(label, commits, 0, 0)
        waitFor(By.pkg(fixturePackage).text(counts), counts)
    }

    private fun assertTranscriptIn(label: String, prefix: String) {
        val expectedText = Pattern.compile(
            "^" + Pattern.quote(prefix) + ".*wish to see it any more.*$",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL,
        )
        waitFor(
            By.pkg(fixturePackage).desc("$label editor").text(expectedText),
            "Delimited speech added to $label and prefix preserved",
        )
    }

    private companion object {
        const val WAIT_MS = 25_000L
        const val WAIT_POLL_MS = 500L
        const val FINAL_MARGIN_MS = 1_250L
        const val CLEANUP_SECONDS = 5L
        const val EVIDENCE_SECONDS = 3L
        const val IDLE_WAIT_MS = 1_000L
        const val IME_SETTLE_WAIT_MS = 5_000L
        const val INSERT_BOUNDS_WAIT_MS = 10_000L
        const val INSERT_BOUNDS_IDLE_MS = 500L
        const val INSERT_BOUNDS_POLL_MS = 100L
    }
}
