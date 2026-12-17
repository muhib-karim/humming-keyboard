package com.humming.keyboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.patrickgold.florisboard.BuildConfig
import dev.patrickgold.florisboard.ime.voice.HummingVoice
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
    private val stop = By.text("Stop")
    private val insert = By.text("Insert dictation")
    private val harnessEnabled = InstrumentationRegistry.getArguments().getString("humming.editorFixture") == "true"

    @get:Rule
    val caseName = TestName()

    @get:Rule
    val failureEvidence = object : TestWatcher() {
        override fun failed(e: Throwable, description: Description) {
            if (!harnessEnabled) return
            phase("evidence: collecting test window")
            val directory = File(ctx.filesDir, "ci").apply { mkdirs() }
            val base = File(directory, "offline_editor_${description.methodName}")
            runCatching { device.dumpWindowHierarchy(File("${base.path}.xml")) }
            runCatching { device.takeScreenshot(File("${base.path}.png")) }
            runCatching {
                File("${base.path}.txt").writeText(
                    "component=$fixtureComponent\nforeground=${device.currentPackageName}\n$launchResult\n",
                )
            }
        }
    }

    // Only fixed test milestones, never dictated text or an editor's contents.
    private fun phase(label: String) {
        android.util.Log.i("HummingEditorTest", "case=${caseName.methodName} $label")
    }

    @Before
    fun prepare() {
        assumeTrue("Run from the dedicated offline editor harness", harnessEnabled)
        check(BuildConfig.DEBUG && Build.HARDWARE in setOf("ranchu", "goldfish")) { "Fixture is emulator-only" }
        assertTrue("Canonical 16kHz mono PCM fixture staged", fixture.isFile && fixture.length() > Wav.HEADER_BYTES)
        assertTrue("Fast model was set up before networking was disabled", ModelStore.ready(ctx, VoiceModels.FAST))
        assertEquals(PackageManager.PERMISSION_GRANTED, ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        phase("prepare: select debug IME")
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
        if (harnessEnabled && BuildConfig.DEBUG && Build.HARDWARE in setOf("ranchu", "goldfish")) {
            phase("teardown: cancel on main")
            TestAudio.set(null)
            inst.runOnMainSync { HummingVoice.cancel() }
            phase("teardown: complete")
        }
    }

    @Test
    fun localAudioReachesOnlyOriginalEditorExactlyOnce() {
        tap(focusButton("First"), "first editor")
        startFixture()
        waitFor(By.text("On-device"), "The actual dictation session declares its on-device route")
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
    fun switchedEditorNeedsExplicitInsertAndProtectedEditorCannotRecover() {
        tap(focusButton("First"), "first editor")
        startFixture()
        tap(focusButton("Second"), "move to another field before finalizing")
        waitForAllSamples()
        tap(stop, "Stop while second field is focused")
        waitFor(insert, "An uninserted result is offered explicitly")
        assertCounts("First", 0)
        assertCounts("Second", 0)
        assertRecoveryDoesNotOverwriteSelection()
        tap(focusButton("Second"), "collapse the selection in the same editor")
        val suffix = VoiceFixtureEditorActivity.SECOND_TEXT.length
        assertSelection("Second", suffix, suffix)
        waitFor(
            By.pkg(ctx.packageName).text("Dictation not inserted. Place the cursor, then tap Insert."),
            "Recovery re-enables once the caret is collapsed",
        )
        assertTrue("Insert is an action again at the collapsed cursor", hasClickableInsert())
        tap(insert, "Insert dictation only after choosing a destination")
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
        waitFor(
            By.pkg(ctx.packageName).text("Place the cursor without selecting text to insert dictation."),
            "The IME explains why insertion is blocked",
        )
        assertFalse("The Android accessibility tree exposes no Insert action while selected", hasClickableInsert())
        val label = checkNotNull(device.wait(Until.findObject(insert), WAIT_MS))
        val bounds = label.visibleBounds
        assertTrue(
            "Attempt a real screen tap on the disabled affordance",
            device.click(bounds.centerX(), bounds.centerY()),
        )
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

    private fun assertSelection(label: String, start: Int, end: Int) {
        val report = VoiceFixtureEditorActivity.selectionLine(label, start, end)
        waitFor(By.pkg(fixturePackage).desc(report), "The external editor reports $report")
    }

    private fun hasClickableInsert() =
        device.hasObject(By.pkg(ctx.packageName).text("Insert dictation").clickable(true)) ||
            device.hasObject(By.pkg(ctx.packageName).clickable(true).hasDescendant(insert))

    private fun startFixture() {
        TestAudio.set(fixture.absolutePath)
        tap(mic, "keyboard microphone")
        waitFor(stop, "Native IME capture has started")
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
    }

    private fun waitFor(selector: BySelector, description: String) =
        assertTrue(description, device.wait(Until.hasObject(selector), WAIT_MS))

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
        const val FINAL_MARGIN_MS = 750L
    }
}
