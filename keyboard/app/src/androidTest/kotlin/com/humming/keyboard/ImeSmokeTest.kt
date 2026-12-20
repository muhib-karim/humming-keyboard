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
        val micPattern = Pattern.compile("^Dictate with Humming\\..*")
        val micBefore = device.wait(Until.findObject(By.desc(micPattern)), TIMEOUT)
        assertNotNull("Smartbar mic visible before dictation", micBefore)
        val keyboardTopBefore = micBefore!!.visibleBounds.top
        shot("10_practice_keyboard_before_voice")

        try {
            assertInlineVoiceActive(keyboardKey, originalEditor, keyboardTopBefore)
            assertMotionScreenshots()

            val cancel = device.wait(Until.findObject(By.desc("Cancel dictation")), TIMEOUT)
            assertNotNull("Inline Cancel visible", cancel)
            cancel!!.click()
            assertTrue("Normal Smartbar mic restored", device.wait(Until.hasObject(By.desc(micPattern)), TIMEOUT))
            assertTrue("Voice finish button dismissed", device.wait(Until.gone(By.desc("Finish dictation")), TIMEOUT))
            assertTrue("Keyboard keys stayed visible after cancel", device.wait(Until.hasObject(keyboardKey), TIMEOUT))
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
        val finishDesc = By.desc("Finish dictation")
        val finishFound = device.wait(Until.hasObject(finishDesc), STOP_FIRST_WAIT_MS) || run {
            clearA11yCache()
            device.wait(Until.hasObject(finishDesc), TIMEOUT)
        }
        assertTrue("Smartbar Finish dictation button visible", finishFound)
        val finishBtn = device.wait(Until.findObject(finishDesc), TIMEOUT)
        assertNotNull("Finish dictation node present", finishBtn)
        val cancelBtn = device.wait(Until.findObject(By.desc("Cancel dictation")), TIMEOUT)
        assertNotNull("Cancel dictation node present", cancelBtn)
        assertTrue("Synthetic audio is labeled", device.wait(Until.hasObject(By.text("Test mode")), TIMEOUT))
        assertTrue(
            "The spoken preview lives in the Smartbar, not the editor",
            device.wait(Until.hasObject(By.text(VOICE_FIXTURE_TEXT)), TIMEOUT),
        )
        val keyNode = device.wait(Until.findObject(keyboardKey), TIMEOUT)
        assertNotNull("Keyboard keys REMAIN VISIBLE during active voice", keyNode)
        val keyTop = keyNode!!.visibleBounds.top
        val finishBounds = finishBtn!!.visibleBounds
        val cancelBounds = cancelBtn!!.visibleBounds
        assertTrue(
            "Finish button stays inside Smartbar (${finishBounds.top}..${finishBounds.bottom} " +
                "vs $keyboardTopBefore..$keyTop)",
            finishBounds.top >= keyboardTopBefore - SCOPE_TOLERANCE_PX &&
                finishBounds.bottom <= keyTop + SCOPE_TOLERANCE_PX,
        )
        assertTrue(
            "Cancel button stays inside Smartbar (${cancelBounds.top}..${cancelBounds.bottom} " +
                "vs $keyboardTopBefore..$keyTop)",
            cancelBounds.top >= keyboardTopBefore - SCOPE_TOLERANCE_PX &&
                cancelBounds.bottom <= keyTop + SCOPE_TOLERANCE_PX,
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
            val reduced = captureDotScopeColumns("11_inline_voice_synthetic_reduced_motion")
            assertEquals("Reduced motion draws zero animated dots", 0, reduced.size)

            setAnimatorScale(enabled = true)
            val moving = captureDotScopeColumns("13_inline_voice_synthetic_normal_motion")
            assertTrue("Visible DotScope has separated dot columns: $moving", moving.size >= MIN_BARS)
            val distinctYs = moving.map { it.first }.toSet()
            val distinctHeights = moving.map { it.second }.toSet()
            assertTrue(
                "DotScope columns vary in vertical position or height: $moving",
                distinctYs.size >= MIN_BAR_HEIGHTS || distinctHeights.size >= MIN_BAR_HEIGHTS,
            )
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

    /** Captures (centerY, spanHeight) for each separated Rose Garnet dot column inside DotScope. */
    private fun captureDotScopeColumns(name: String): List<Pair<Int, Int>> {
        val scope = device.wait(Until.findObject(By.desc("Voice waveform")), TIMEOUT)
            ?: error("DotScope waveform missing")
        shot(name)
        val imageFile = inst.uiAutomation.executeShellCommand("cat $SHOTS/$name.png")
        val bitmap = ParcelFileDescriptor.AutoCloseInputStream(imageFile).use(BitmapFactory::decodeStream)
            ?: error("Unable to decode $name screenshot")
        return try {
            val bounds = scope.visibleBounds
            val left = bounds.left.coerceIn(0, bitmap.width)
            val right = bounds.right.coerceIn(left, bitmap.width)
            val top = bounds.top.coerceIn(0, bitmap.height)
            val bottom = bounds.bottom.coerceIn(top, bitmap.height)
            val spans = (left until right).map { x ->
                val ys = (top until bottom).filter { y -> matchesDotInk(bitmap.getPixel(x, y)) }
                if (ys.isEmpty()) null else ys.first() to ys.last()
            }
            dotColumnStats(spans)
        } finally {
            bitmap.recycle()
        }
    }

    /** Matches Rose Garnet dot ink (#B8385C light, #E56B8A dark) including anti-aliased blends. */
    private fun matchesDotInk(pixel: Int): Boolean {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return (r - g) >= DOT_RED_GREEN_GAP && (r - b) >= DOT_RED_BLUE_GAP
    }

    /** Adjacent colored x-columns form one dot column; empty space separates columns. */
    private fun dotColumnStats(spans: List<Pair<Int, Int>?>): List<Pair<Int, Int>> = buildList {
        var minY = Int.MAX_VALUE
        var maxY = Int.MIN_VALUE
        for (span in spans + null) {
            if (span != null) {
                minY = minOf(minY, span.first)
                maxY = maxOf(maxY, span.second)
            } else if (minY <= maxY) {
                add(((minY + maxY) / 2) to (maxY - minY + 1))
                minY = Int.MAX_VALUE
                maxY = Int.MIN_VALUE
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
            if (device.findObject(By.pkg(ctx.packageName)) == null &&
                device.findObject(By.pkg("com.android.permissioncontroller")) == null
            ) {
                ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                    ?.addFlags(NEW_TASK)
                    ?.let(ctx::startActivity)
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
        const val DOT_RED_GREEN_GAP = 40
        const val DOT_RED_BLUE_GAP = 18
        const val SCOPE_TOLERANCE_PX = 16
        const val MIN_BARS = 5
        const val MIN_BAR_HEIGHTS = 2
        const val VOICE_FIXTURE_TEXT = "Synthetic voice preview"
        const val NEW_TASK = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
}
