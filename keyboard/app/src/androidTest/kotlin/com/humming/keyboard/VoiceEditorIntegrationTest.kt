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
import org.junit.Test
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
    private val mic = By.desc(Pattern.compile("^Dictate with Humming\\..*"))
    private val stop = By.text("Stop")
    private val insert = By.text("Insert dictation")
    private val harnessEnabled = InstrumentationRegistry.getArguments().getString("humming.editorFixture") == "true"

    @Before
    fun prepare() {
        assumeTrue("Run from the dedicated offline editor harness", harnessEnabled)
        check(BuildConfig.DEBUG && Build.HARDWARE in setOf("ranchu", "goldfish")) { "Fixture is emulator-only" }
        assertTrue("Canonical 16kHz mono PCM fixture staged", fixture.isFile && fixture.length() > Wav.HEADER_BYTES)
        assertTrue("Fast model was set up before networking was disabled", ModelStore.ready(ctx, VoiceModels.FAST))
        assertEquals(PackageManager.PERMISSION_GRANTED, ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO))
        assertOffline()
        Prefs.setMode(ctx, Prefs.MODE_DEVICE)
        Prefs.set(ctx, Prefs.KEY_ENGINE, Prefs.ENGINE_OFFLINE)
        Prefs.set(ctx, Prefs.KEY_VOICE_MODEL, VoiceModels.FAST.id)
        Prefs.set(ctx, Prefs.KEY_LIVE_TYPING, true)
        Prefs.set(ctx, Prefs.KEY_VOICE_EDIT, false)
        Prefs.set(ctx, Prefs.KEY_INCOGNITO, false)
        val launch = Intent()
            .setClassName(inst.context.packageName, VoiceFixtureEditorActivity::class.java.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        inst.context.startActivity(launch)
        waitFor(By.text("First"), "External fixture screen launched")
    }

    @After
    fun stopFixture() {
        if (harnessEnabled && BuildConfig.DEBUG && Build.HARDWARE in setOf("ranchu", "goldfish")) {
            TestAudio.set(null)
            inst.runOnMainSync { HummingVoice.cancel() }
        }
    }

    @Test
    fun localAudioReachesOnlyOriginalEditorExactlyOnce() {
        tap(By.text("First"), "first editor")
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
        tap(By.text("First"), "first editor")
        startFixture()
        tap(By.text("Second"), "move to another field before finalizing")
        waitForAllSamples()
        tap(stop, "Stop while second field is focused")
        waitFor(insert, "An uninserted result is offered explicitly")
        assertCounts("First", 0)
        assertCounts("Second", 0)
        tap(By.text("Select text in second"), "create a non-collapsed selection in the chosen destination")
        waitFor(By.text("Insert dictation").enabled(false), "Recovery cannot overwrite an active selection")
        assertCounts("Second", 0)
        tap(By.text("Second"), "collapse the selection in the same editor")
        waitFor(By.text("Insert dictation").enabled(true), "Recovery re-enables once the caret is collapsed")
        tap(insert, "Insert dictation only after choosing a destination")
        assertCounts("Second", 1)
        assertTranscriptIn("Second", VoiceFixtureEditorActivity.SECOND_TEXT)
        assertCounts("First", 0)

        startFixture()
        tap(By.text("Protected"), "move to a password field during capture")
        waitFor(By.desc("Protected editor").focused(true), "Android granted focus to the password editor")
        assertTrue("Capture stops in a protected editor", device.wait(Until.gone(stop), WAIT_MS))
        assertFalse("Protected field never offers recovery", device.hasObject(insert))
        assertCounts("Protected", 0)
        tap(By.text("First"), "return to a normal field")
        waitFor(By.desc("First editor").focused(true), "Android granted focus to the ordinary editor")
        waitFor(mic, "The ordinary Humming keyboard returned")
        assertFalse("Returning to an ordinary editor never resumes the canceled capture", device.hasObject(stop))
        assertFalse("Entering the protected field discarded the draft", device.hasObject(insert))
        assertCounts("First", 0)
        assertCounts("Second", 1)
        assertOffline()
    }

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
        val durationMs = (fixture.length() - Wav.HEADER_BYTES) * 1_000 / (WavRecorder.SAMPLE_RATE * 2)
        SystemClock.sleep(durationMs + FINAL_MARGIN_MS)
    }

    private fun tap(selector: BySelector, description: String) {
        val target = device.wait(Until.findObject(selector), WAIT_MS)
        assertNotNull(description, target)
        target!!.click()
    }

    private fun waitFor(selector: BySelector, description: String) =
        assertTrue(description, device.wait(Until.hasObject(selector), WAIT_MS))

    private fun assertCounts(label: String, commits: Int) {
        val counts = VoiceFixtureEditorActivity.countsLine(label, commits, composing = 0, deletes = 0)
        waitFor(By.text(counts), counts)
    }

    private fun assertTranscriptIn(label: String, prefix: String) {
        val expectedText = Pattern.compile(
            "^" + Pattern.quote(prefix) + ".*wish to see it any more.*$",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL,
        )
        waitFor(By.desc("$label editor").text(expectedText), "Delimited speech added to $label and prefix preserved")
    }

    private companion object {
        const val WAIT_MS = 25_000L
        const val FINAL_MARGIN_MS = 750L
    }
}
