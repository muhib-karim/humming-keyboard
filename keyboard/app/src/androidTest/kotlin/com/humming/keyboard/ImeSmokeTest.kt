/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package com.humming.keyboard

import android.Manifest
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.ime.voice.HummingVoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * Humming 1.7.1: the emulator smoke test (android-emulator.yml). Makes Humming the keyboard, opens Android's keyboard
 * settings and Humming's own settings, then types "hello" by tapping Humming's keys in the local practice field.
 * Screenshots go to [SHOTS] on the device (a shell-owned directory; the workflow pulls them as an artifact). On a
 * failure the screen and the window hierarchy are saved too.
 */
@RunWith(AndroidJUnit4::class)
class ImeSmokeTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val ctx = inst.targetContext
    private val ime = "${ctx.packageName}/dev.patrickgold.florisboard.FlorisImeService"

    @get:Rule
    val evidence = object : TestWatcher() {
        override fun failed(e: Throwable?, description: Description?) {
            shot("failure")
            val dump = ByteArrayOutputStream()
            runCatching { device.dumpWindowHierarchy(dump) }
            File(ctx.filesDir, "ci").apply { mkdirs() }.resolve("failure_hierarchy.xml").writeBytes(dump.toByteArray())
        }
    }

    @Before
    fun makeHummingTheKeyboard() {
        sh("mkdir -p $SHOTS")
        sh("ime enable $ime")
        sh("ime set $ime")
        sh("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS")
        device.wakeUp()
        sh("wm dismiss-keyguard")
        dismissSystemDialogs()
    }

    @Test
    fun opensKeyboardSettingsAndTypesWithHumming() {
        // 1. Android's keyboard settings list Humming.
        val listed = openInputMethodSettingsAndFindHumming()
        assertNotNull("Humming in Android's keyboard settings", listed)
        shot("01_android_keyboard_settings")

        // 2. Humming's settings: finish the first-run setup if it shows, until the home screen's preview field shows.
        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(NEW_TASK))
        val field = homePreviewField()
        assertNotNull("Humming's settings home with the \"Try out your setup\" field", field)
        shot("03_settings_home")

        // 3. Focus the field: Humming's keyboard opens.
        field!!.click()
        assertNotNull("Humming's keyboard is shown", device.wait(Until.findObject(By.desc(key("q"))), TIMEOUT))
        device.waitForIdle()
        shot("04_keyboard")

        // 4. Type with Humming's keys (each key carries its label as its accessibility name since 1.7.0).
        for (c in "hello") {
            val k = device.wait(Until.findObject(By.desc(key(c.toString()))), TIMEOUT)
            assertNotNull("key $c", k)
            k!!.click()
            device.waitForIdle()
        }
        val typed = device.wait(
            Until.hasObject(By.clazz("android.widget.EditText").text(Pattern.compile("(?i)\\s*hello\\s*"))),
            TIMEOUT,
        )
        shot("05_typed")
        assertTrue("the field shows the typed word", typed)
    }

    @Test
    fun practiceReopensAfterSystemBackFromVoiceSettings() {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        assertNotNull("Humming launch intent", launch)
        ctx.startActivity(launch!!.addFlags(NEW_TASK))
        assertNotNull("Setup leads to the local practice field", homePreviewField())
        val practice = By.text(ctx.getString(R.string.settings__practice_action))
        val keyboardKey = By.desc(key("q"))
        if (device.hasObject(keyboardKey)) {
            device.pressBack()
            assertTrue("System Back hides the keyboard first", device.wait(Until.gone(keyboardKey), TIMEOUT))
        }

        val voice = device.wait(Until.findObject(By.text("Voice")), TIMEOUT)
        assertNotNull("Voice settings are reachable from practice", voice)
        voice!!.click()
        assertTrue("Voice settings opened", device.wait(Until.gone(practice), TIMEOUT))
        device.pressBack()
        val action = device.wait(Until.findObject(practice), TIMEOUT)
        assertNotNull("System Back restores the practice action", action)
        action!!.click()
        assertTrue("Practice action refocuses the editor", device.wait(Until.hasObject(keyboardKey), TIMEOUT))
        device.pressBack()
        assertTrue("System Back returns to the practice screen", device.wait(Until.gone(keyboardKey), TIMEOUT))
        assertTrue("Practice remains reachable", device.wait(Until.hasObject(practice), TIMEOUT))
    }

    /** Exercises real app composition and actions; the audio levels are a debug fixture, not mic evidence. */
    @Test
    fun inlineVoicePreviewLeavesPracticeFieldIntact() {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        assertNotNull("Humming launch intent", launch)
        ctx.startActivity(launch!!.addFlags(NEW_TASK))
        val field = homePreviewField()
        assertNotNull("Local practice field", field)
        field!!.click()
        val keyboardKey = By.desc(key("q"))
        assertTrue("Ordinary keyboard attached", device.wait(Until.hasObject(keyboardKey), TIMEOUT))
        val editor = By.clazz("android.widget.EditText")
        val originalText = "Keep this text"
        device.wait(Until.findObject(editor), TIMEOUT)?.text = originalText
        val originalEditor = editor.text(originalText)
        assertTrue("Practice editor contains the original text", device.wait(Until.hasObject(originalEditor), TIMEOUT))
        val micBefore = device.wait(Until.findObject(By.desc(Pattern.compile("^Dictate with Humming\\..*"))), TIMEOUT)
        assertNotNull("Smartbar mic visible before dictation", micBefore)
        val keyboardTopBefore = micBefore!!.visibleBounds.top
        shot("10_practice_keyboard_before_voice")

        try {
            assertInlineVoiceActive(keyboardKey, originalEditor, keyboardTopBefore)
            assertMotionScreenshots()

            val cancel = device.wait(Until.findObject(By.text("Cancel")), TIMEOUT)
            assertNotNull("Inline Cancel visible", cancel)
            cancel!!.click()
            assertTrue("Normal keyboard restored", device.wait(Until.hasObject(keyboardKey), TIMEOUT))
            assertTrue("Cancel preserved the edit field", device.wait(Until.hasObject(originalEditor), TIMEOUT))
            shot("12_practice_keyboard_after_cancel")
        } catch (e: AssertionError) {
            runCatching { shot("failure_voice_panel") }
            throw e
        } finally {
            inst.runOnMainSync { HummingVoice.close() }
        }
    }

    private fun assertInlineVoiceActive(
        keyboardKey: androidx.test.uiautomator.BySelector,
        originalEditor: androidx.test.uiautomator.BySelector,
        keyboardTopBefore: Int,
    ) {
        showVoiceFixture()
        val stop = By.text("Stop")
        val stopFound = device.wait(Until.hasObject(stop), STOP_FIRST_WAIT_MS) || run {
            clearA11yCache()
            device.wait(Until.hasObject(stop), TIMEOUT)
        }
        assertTrue("Inline Stop visible", stopFound)
        assertTrue("Voice orb visible", device.wait(Until.hasObject(By.desc("Stop dictating")), TIMEOUT))
        assertTrue("Synthetic audio is labeled", device.wait(Until.hasObject(By.text("Test mode")), TIMEOUT))
        assertTrue(
            "The spoken preview lives in the keyboard, not the editor",
            device.wait(Until.hasObject(By.text(VOICE_FIXTURE_TEXT)), TIMEOUT),
        )
        assertTrue(
            "Keyboard keys are replaced in-scope while voice is active",
            device.wait(Until.gone(keyboardKey), TIMEOUT),
        )
        val listeningNode = device.wait(Until.findObject(By.text("Listening")), TIMEOUT)
        assertNotNull("Listening label visible", listeningNode)
        assertTrue(
            "Voice panel stays within keyboard scope (${listeningNode!!.visibleBounds.top} vs $keyboardTopBefore)",
            listeningNode.visibleBounds.top >= keyboardTopBefore - SCOPE_TOLERANCE_PX,
        )
        assertTrue(
            "Voice preview did not replace the editor",
            device.wait(Until.hasObject(originalEditor), TIMEOUT),
        )
    }

    private fun clearA11yCache() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            inst.uiAutomation.clearCache()
        }
    }

    private fun showVoiceFixture() {
        inst.runOnMainSync { HummingVoice.previewListening(VOICE_FIXTURE_TEXT) }
        SystemClock.sleep(FIXTURE_SETTLE_MS)
        clearA11yCache()
    }

    private fun assertMotionScreenshots() {
        val previousScale = sh("settings get $ANIMATOR_SCALE").trim().toFloatOrNull()
        val wereAnimatorsEnabled = ValueAnimator.areAnimatorsEnabled()
        try {
            setAnimatorScale(enabled = false)
            val reduced = captureMeterPixels("11_inline_voice_synthetic_reduced_motion")
            assertEquals("Reduced motion does not display meter bars", 0, reduced.size)

            setAnimatorScale(enabled = true)
            val moving = captureMeterPixels("13_inline_voice_synthetic_normal_motion")
            assertTrue("Visible meter has separated strokes of different heights: $moving", moving.size >= MIN_BARS)
            assertTrue("Meter strokes have different heights: $moving", moving.toSet().size >= MIN_BAR_HEIGHTS)
        } finally {
            if (previousScale == null) {
                sh("settings delete $ANIMATOR_SCALE")
            } else {
                sh("settings put $ANIMATOR_SCALE $previousScale")
            }
            assertEquals(
                "Original animation setting restored",
                previousScale,
                sh("settings get $ANIMATOR_SCALE").trim().toFloatOrNull(),
            )
            awaitAnimatorScale(wereAnimatorsEnabled)
        }
    }

    private fun setAnimatorScale(enabled: Boolean) {
        sh("settings put $ANIMATOR_SCALE ${if (enabled) 1 else 0}")
        awaitAnimatorScale(enabled)
        // Publishing a fresh debug snapshot recomposes the signal for the changed accessibility setting.
        showVoiceFixture()
    }

    private fun awaitAnimatorScale(enabled: Boolean) {
        val deadline = SystemClock.uptimeMillis() + ANIMATOR_TIMEOUT
        while (ValueAnimator.areAnimatorsEnabled() != enabled && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(ANIMATOR_POLL)
        }
        assertEquals("Animator scale reached the instrumented process", enabled, ValueAnimator.areAnimatorsEnabled())
    }

    private fun captureMeterPixels(name: String): List<Int> {
        val orb = device.wait(Until.findObject(By.desc("Stop dictating")), TIMEOUT)
            ?: error("Voice orb missing")
        shot(name)
        val imageFile = inst.uiAutomation.executeShellCommand("cat $SHOTS/$name.png")
        val bitmap = ParcelFileDescriptor.AutoCloseInputStream(imageFile).use(BitmapFactory::decodeStream)
            ?: error("Unable to decode $name screenshot")
        return try {
            val bounds = orb.visibleBounds
            val left = bounds.left.coerceIn(0, bitmap.width)
            val right = bounds.right.coerceIn(left, bitmap.width)
            val top = bounds.top.coerceIn(0, bitmap.height)
            val bottom = (bounds.top + (bounds.height() * ORB_SCAN_FRACTION).toInt()).coerceIn(top, bitmap.height)
            val colors = listOf(Color.parseColor("#B8385C"), Color.parseColor("#E56B8A"))
            val heights = (left until right).map { x ->
                (top until bottom).count { y -> matchesMeterInk(bitmap.getPixel(x, y), colors) }
            }
            meterBarHeights(heights)
        } finally {
            bitmap.recycle()
        }
    }

    private fun matchesMeterInk(pixel: Int, colors: List<Int>): Boolean = colors.any { ink ->
        abs(Color.red(pixel) - Color.red(ink)) <= COLOR_TOLERANCE &&
            abs(Color.green(pixel) - Color.green(ink)) <= COLOR_TOLERANCE &&
            abs(Color.blue(pixel) - Color.blue(ink)) <= COLOR_TOLERANCE
    }

    /** Adjacent colored columns form one bar; empty space separates bars. */
    private fun meterBarHeights(heights: List<Int>): List<Int> = buildList {
        var tallest = 0
        for (height in heights + 0) {
            if (height > 0) {
                tallest = maxOf(tallest, height)
            } else if (tallest > 0) {
                add(tallest)
                tallest = 0
            }
        }
    }

    @Test
    fun voiceEditRunsOnAndroidArt() {
        val r = VoiceEdit.voiceCommand("Let's meet on Tuesday", "change Tuesday to Wednesday")
        assertNotNull("VoiceEdit works on Android ART without unsupported regex flags", r?.outcome)
        assertEquals("Let's meet on Wednesday", r!!.outcome!!.text)
    }

    /** Exercises the real permission dialog on the IME mic path without relying on emulator audio. */
    @Test
    fun microphonePermissionCanBeDeniedThenGrantedFromTheKeyboard() {
        assumeTrue(
            "run after revoking RECORD_AUDIO, with -e humming.micPermission true",
            InstrumentationRegistry.getArguments().getString("humming.micPermission") == "true",
        )
        val permission = Manifest.permission.RECORD_AUDIO
        assertEquals(PackageManager.PERMISSION_DENIED, ctx.checkSelfPermission(permission))

        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        assertNotNull("Humming launch intent", launch)
        ctx.startActivity(launch!!.addFlags(NEW_TASK))
        val field = homePreviewField()
        assertNotNull("Settings home preview field visible", field)
        field!!.click()

        val editor = By.clazz("android.widget.EditText")
        val input = device.wait(Until.findObject(editor), TIMEOUT)
        assertNotNull("Focused preview input", input)
        val preserved = "Keep this text"
        input!!.text = preserved
        val deny = By.res("com.android.permissioncontroller:id/permission_deny_button")
        val allow = By.res("com.android.permissioncontroller:id/permission_allow_foreground_only_button")
        val voiceButton = By.desc(Pattern.compile("^(Dictate with Humming\\..*|Retry dictation)$"))

        device.wait(Until.findObject(voiceButton), TIMEOUT)?.click() ?: error("IME voice button not found")
        device.wait(Until.findObject(deny), TIMEOUT)?.click() ?: error("Microphone permission prompt did not appear")
        assertTrue("Denial prompt closed", device.wait(Until.gone(deny), TIMEOUT))
        assertEquals(PackageManager.PERMISSION_DENIED, ctx.checkSelfPermission(permission))

        val preservedInput = editor.text(preserved)
        val afterDeny = device.wait(Until.findObject(preservedInput), TIMEOUT)
        assertNotNull("Denial left the existing editor text alone", afterDeny)
        afterDeny!!.click()
        val retry = device.findObject(By.text("Try again")) ?: device.wait(Until.findObject(voiceButton), TIMEOUT)
        assertNotNull("Dictation retry remains reachable after denial", retry)
        retry!!.click()
        device.wait(Until.findObject(allow), TIMEOUT)?.click() ?: error("Microphone retry prompt did not appear")
        assertTrue("Grant prompt closed", device.wait(Until.gone(allow), TIMEOUT))
        assertEquals(PackageManager.PERMISSION_GRANTED, ctx.checkSelfPermission(permission))
        assertTrue("Granting permission does not insert text", device.wait(Until.hasObject(preservedInput), TIMEOUT))
        shot("09_microphone_permission")
    }

    private fun homePreviewField(): UiObject2? {
        val hint = ctx.getString(R.string.settings__preview_keyboard)
        val buttons = listOf(
            ctx.getString(R.string.setup__grant_notification_permission__btn),
            ctx.getString(R.string.setup__finish_up__finish_btn),
        )
        val deadline = SystemClock.uptimeMillis() + SETUP_TIMEOUT
        while (SystemClock.uptimeMillis() < deadline) {
            dismissSystemDialogs()
            device.wait(Until.findObject(By.text(hint)), STEP_TIMEOUT)?.let { return it }
            device.findObject(By.res("com.android.permissioncontroller:id/permission_allow_button"))?.click()
            for (label in buttons) {
                device.findObject(By.text(label))?.let {
                    shot("02_setup")
                    it.click()
                }
            }
        }
        return null
    }

    private fun openInputMethodSettingsAndFindHumming(): UiObject2? {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(NEW_TASK)
        ctx.startActivity(intent)
        val deadline = SystemClock.uptimeMillis() + SETUP_TIMEOUT
        while (SystemClock.uptimeMillis() < deadline) {
            if (dismissSystemDialogs()) {
                ctx.startActivity(intent)
            }
            device.wait(Until.findObject(By.text("Humming")), STEP_TIMEOUT)?.let { return it }
            if (device.findObject(By.pkg("com.android.settings")) == null) {
                ctx.startActivity(intent)
            }
        }
        return null
    }

    /** Dismisses emulator ANR/system dialogs (e.g. "Pixel Launcher isn't responding") blocking UI tests. */
    private fun dismissSystemDialogs(): Boolean {
        var dismissed = false
        val closeBtn = device.findObject(By.res("android:id/aerr_close"))
            ?: device.findObject(By.res("android:id/aerr_wait"))
        if (closeBtn != null) {
            closeBtn.click()
            device.waitForIdle()
            dismissed = true
        }
        runCatching { sh("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS") }
        return dismissed
    }

    private fun key(label: String): Pattern = Pattern.compile("(?i)" + Pattern.quote(label))

    /** Lets the window finish drawing first (the first capture of a newly opened screen came out blank). */
    private fun shot(name: String) {
        device.waitForIdle()
        SystemClock.sleep(SETTLE)
        sh("screencap -p $SHOTS/$name.png")
    }

    private fun sh(cmd: String): String = device.executeShellCommand(cmd)

    private companion object {
        const val SHOTS = "/data/local/tmp/humming"
        const val TIMEOUT = 20_000L
        const val STOP_FIRST_WAIT_MS = 5_000L
        const val FIXTURE_SETTLE_MS = 200L
        const val STEP_TIMEOUT = 2_000L
        const val ANIMATOR_TIMEOUT = 5_000L
        const val SETUP_TIMEOUT = 45_000L
        const val SETTLE = 1_500L
        const val ANIMATOR_SCALE = "global animator_duration_scale"
        const val ANIMATOR_POLL = 50L
        const val COLOR_TOLERANCE = 12
        const val SCOPE_TOLERANCE_PX = 16
        const val ORB_SCAN_FRACTION = 0.18f
        const val MIN_BARS = 5
        const val MIN_BAR_HEIGHTS = 2
        const val VOICE_FIXTURE_TEXT = "Synthetic voice preview"
        const val NEW_TASK = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
}
