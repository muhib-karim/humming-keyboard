/*
 * Copyright 2026 Humming contributors
 * SPDX-License-Identifier: Apache-2.0
 */
package com.humming.keyboard

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.humming.keyboard.predict.AutoCorrectUndo
import dev.patrickgold.florisboard.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
 * Expanded v2.x emulator E2E coverage: onboarding + Settings > Privacy / Typing navigation, Bangla phonetic
 * transliteration on Android ART, autocorrect + immediate backspace undo (PR #36), and live key + delete UI smoke.
 */
@RunWith(AndroidJUnit4::class)
class HummingE2eTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val ctx = inst.targetContext
    private val ime = "${ctx.packageName}/dev.patrickgold.florisboard.FlorisImeService"

    @get:Rule
    val evidence = object : TestWatcher() {
        override fun failed(e: Throwable?, description: Description?) {
            val name = description?.methodName ?: "unknown"
            shot("failure_$name")
            val dump = ByteArrayOutputStream()
            runCatching { device.dumpWindowHierarchy(dump) }
            File(ctx.filesDir, "ci").apply { mkdirs() }.resolve("failure_${name}_hierarchy.xml")
                .writeBytes(dump.toByteArray())
        }
    }

    @Before
    fun prepareIme() {
        sh("mkdir -p $SHOTS")
        sh("ime enable $ime")
        sh("ime set $ime")
        sh("pm grant ${ctx.packageName} android.permission.POST_NOTIFICATIONS")
        device.wakeUp()
        sh("wm dismiss-keyguard")
        dismissSystemDialogs()
    }

    @Test
    fun onboardingAndSettingsPrivacyNavigation() {
        launchSettingsApp()
        val field = completeOnboardingToHome()
        assertNotNull("Settings home preview field visible", field)
        shot("03_settings_home")

        // Navigate to Typing screen first (above Privacy on Home) and verify PR #36 autocorrect undo preference.
        val typingTitle = ctx.getString(R.string.settings__typing__title)
        val typingRow = scrollAndFindText(typingTitle)
        assertNotNull("Typing row on Settings Home", typingRow)
        typingRow!!.click()
        assertNotNull(
            "Undo autocorrect on backspace toggle visible on Typing screen",
            scrollAndFindText("Undo autocorrect on backspace"),
        )
        shot("07_settings_typing")

        device.pressBack()
        assertNotNull(
            "Returned to Settings Home",
            device.wait(Until.findObject(By.text(typingTitle)), TIMEOUT),
        )

        // Navigate to Privacy screen and verify offline-first privacy switches.
        val privacyRow = scrollAndFindText("Privacy")
        assertNotNull("Privacy row on Settings Home", privacyRow)
        privacyRow!!.click()
        assertNotNull(
            "Incognito mode setting visible on Privacy screen",
            device.wait(Until.findObject(By.text("Incognito mode")), TIMEOUT),
        )
        assertNotNull(
            "Online GIF search toggle visible on Privacy screen",
            scrollAndFindText("Online GIF search"),
        )
        shot("06_settings_privacy")
    }

    @Test
    fun banglaPhoneticTransliterationOnArt() {
        assertEquals("আমি", BanglaPhonetic.transliterate("ami"))
        assertEquals("তমাকে", BanglaPhonetic.transliterate("tomake"))
        assertEquals("তোমাকে", BanglaPhonetic.transliterate("tOmake"))
        assertEquals("ভালবাশি", BanglaPhonetic.transliterate("bhalobashi"))
        assertEquals("আমি তমাকে ভালবাশি", BanglaPhonetic.transliterate("ami tomake bhalobashi"))
        assertEquals("আমি তোমাকে ভালবাশি", BanglaPhonetic.transliterate("ami tOmake bhalobashi"))
        assertEquals("বাংলাদেশ", BanglaPhonetic.transliterate("bangladesh"))
        assertEquals("বিজ্ঞান", BanglaPhonetic.transliterate("biggan"))
        assertTrue(BanglaPhonetic.isPhoneticInput("ami"))
        assertFalse(BanglaPhonetic.isPhoneticInput("আমি"))
    }

    @Test
    fun autoCorrectAndImmediateBackspaceUndoOnArt() {
        val undo = AutoCorrectUndo()
        val entry = AutoCorrectUndo.Entry.fromCommit(
            snapshot = AutoCorrectUndo.CommitSnapshot(
                originalWord = "Guarmanda",
                correctedWord = "Gourmand",
                beforeCommitCursor = 9,
                afterWordText = "Gourmand",
                afterWordCursor = 8,
            ),
            afterSeparatorText = "Gourmand ",
            afterSeparatorCursor = 9,
            fallbackTrailing = " ",
        )
        undo.record(entry)
        undo.onSelectionUpdate(8, 8)
        undo.onSelectionUpdate(9, 9)

        val revert = undo.consumeForBackspace(
            textBeforeSelection = "Gourmand ",
            cursorPos = 9,
            hasSelection = false,
        )
        assertNotNull("Backspace immediately after autocorrect produces RevertAction", revert)
        assertEquals(9, revert!!.deleteLength)
        assertEquals("Guarmanda", revert.replacement)
        assertTrue(undo.isAutoCommitSuppressed("Guarmanda"))
        assertNull(
            undo.consumeForBackspace(
                textBeforeSelection = "Guarmanda",
                cursorPos = 9,
                hasSelection = false,
            ),
        )
        undo.clearSuppression()
        assertFalse(undo.isAutoCommitSuppressed("Guarmanda"))
    }

    @Test
    fun uiTypingAndDeleteKeySmoke() {
        launchSettingsApp()
        val field = completeOnboardingToHome()
        assertNotNull("Settings home preview field visible", field)
        field!!.click()
        assertNotNull("Keyboard shown", device.wait(Until.findObject(By.desc(key("q"))), TIMEOUT))
        device.waitForIdle()

        for (c in "hi") {
            val k = device.wait(Until.findObject(By.desc(key(c.toString()))), TIMEOUT)
            assertNotNull("key $c", k)
            k!!.click()
            device.waitForIdle()
        }
        val deleteKey = device.wait(Until.findObject(By.desc(key("Delete"))), TIMEOUT)
        assertNotNull("Delete key accessible", deleteKey)
        deleteKey!!.click()
        device.waitForIdle()

        val afterDelete = device.wait(
            Until.hasObject(By.clazz("android.widget.EditText").text(Pattern.compile("(?i)\\s*h\\s*"))),
            TIMEOUT,
        )
        shot("08_backspace_smoke")
        assertTrue("Delete key removed trailing character leaving 'h'", afterDelete)
    }

    private fun launchSettingsApp() {
        device.pressHome()
        device.waitForIdle()
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(NEW_TASK)
        ctx.startActivity(launch)
        device.waitForIdle()
    }

    private fun completeOnboardingToHome(): UiObject2? {
        val hint = ctx.getString(R.string.settings__preview_keyboard)
        val buttons = listOf(
            ctx.getString(R.string.setup__grant_notification_permission__btn),
            ctx.getString(R.string.setup__finish_up__finish_btn),
        )
        val now = SystemClock.uptimeMillis()
        val relaunchAt = now + RELAUNCH_AFTER_MS
        val deadline = now + SETUP_TIMEOUT
        var relaunched = false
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
            if (!relaunched && SystemClock.uptimeMillis() >= relaunchAt) {
                relaunched = true
                launchSettingsApp()
            }
        }
        return null
    }

    private fun clearAccessibilityCache() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            inst.uiAutomation.clearCache()
        }
    }

    private fun scrollAndFindText(label: String): UiObject2? {
        device.waitForIdle()
        clearAccessibilityCache()
        var found = device.wait(Until.findObject(By.text(label)), STEP_TIMEOUT)
        var swipes = 0
        while (found == null && swipes < 5) {
            val w = device.displayWidth
            val h = device.displayHeight
            device.swipe(w / 2, (h * 0.72).toInt(), w / 2, (h * 0.30).toInt(), SWIPE_STEPS)
            device.waitForIdle()
            clearAccessibilityCache()
            found = device.wait(Until.findObject(By.text(label)), STEP_TIMEOUT)
            swipes++
        }
        swipes = 0
        while (found == null && swipes < 6) {
            val w = device.displayWidth
            val h = device.displayHeight
            device.swipe(w / 2, (h * 0.30).toInt(), w / 2, (h * 0.72).toInt(), SWIPE_STEPS)
            device.waitForIdle()
            clearAccessibilityCache()
            found = device.wait(Until.findObject(By.text(label)), STEP_TIMEOUT)
            swipes++
        }
        return found
    }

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

    private fun shot(name: String) {
        device.waitForIdle()
        SystemClock.sleep(SETTLE)
        sh("screencap -p $SHOTS/$name.png")
    }

    private fun sh(cmd: String): String = device.executeShellCommand(cmd)

    private companion object {
        const val SHOTS = "/data/local/tmp/humming"
        const val TIMEOUT = 20_000L
        const val STEP_TIMEOUT = 2_000L
        const val RELAUNCH_AFTER_MS = 15_000L
        const val SETUP_TIMEOUT = 45_000L
        const val SETTLE = 1_500L
        const val SWIPE_STEPS = 40
        const val NEW_TASK = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
    }
}
