package com.humming.keyboard

import android.app.Application
import android.app.Service
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DictationServiceTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    private class RecordingServiceContext(base: Application, private val failure: RuntimeException? = null) :
        ContextWrapper(base) {
        val startServiceIntents = mutableListOf<Intent>()
        val startForegroundServiceIntents = mutableListOf<Intent>()

        override fun startService(service: Intent?): ComponentName? {
            failure?.let { throw it }
            service?.let { startServiceIntents.add(it) }
            return service?.component
        }

        override fun startForegroundService(service: Intent?): ComponentName? {
            service?.let { startForegroundServiceIntents.add(it) }
            return service?.component
        }
    }

    @Before
    fun setUp() {
        DictationService.onStopRequested = null
        DictationService.end(app)
    }

    @After
    fun tearDown() {
        DictationService.onStopRequested = null
        DictationService.end(app)
    }

    @Test
    fun beginUsesStartServiceNotStartForegroundService() {
        val spy = RecordingServiceContext(app)
        assertTrue(DictationService.begin(spy))
        assertEquals(1, spy.startServiceIntents.size)
        assertTrue(spy.startForegroundServiceIntents.isEmpty())
    }

    @Test
    fun beginPromotesToForegroundMicrophoneAndCleansUpOnDestroy() {
        assertTrue(DictationService.begin(app))
        val controller = Robolectric.buildService(
            DictationService::class.java,
            Intent(app, DictationService::class.java),
        ).create().startCommand(0, 1)
        val service = controller.get()
        val shadow = shadowOf(service)

        assertTrue(DictationService.running)
        assertNotNull(shadow.lastForegroundNotification)
        assertEquals(DictationService.NOTIFICATION_ID, shadow.lastForegroundNotificationId)

        controller.destroy()
        assertFalse(DictationService.running)
    }

    @Test
    fun rapidBeginThenEndStopsWithoutStartingForeground() {
        assertTrue(DictationService.begin(app))
        DictationService.end(app)
        val controller = Robolectric.buildService(
            DictationService::class.java,
            Intent(app, DictationService::class.java),
        ).create().startCommand(0, 1)
        val shadow = shadowOf(controller.get())

        assertTrue(shadow.isStoppedBySelf)
        assertNull(shadow.lastForegroundNotification)
        assertFalse(DictationService.running)
    }

    @Test
    fun actionStopInvokesCallbackAndStopsSelf() {
        var stopCalls = 0
        DictationService.onStopRequested = { stopCalls++ }
        val stopIntent = Intent(app, DictationService::class.java).setAction(DictationService.ACTION_STOP)

        val first = Robolectric.buildService(DictationService::class.java, stopIntent)
            .create()
            .startCommand(0, 1)
        assertEquals(1, stopCalls)
        assertTrue(shadowOf(first.get()).isStoppedBySelf)
        assertNull(shadowOf(first.get()).lastForegroundNotification)
        assertFalse(DictationService.running)

        DictationService.onStopRequested = null
        val second = Robolectric.buildService(DictationService::class.java, stopIntent)
            .create()
            .startCommand(0, 2)
        assertTrue(shadowOf(second.get()).isStoppedBySelf)
        assertNull(shadowOf(second.get()).lastForegroundNotification)
        assertFalse(DictationService.running)
    }

    @Test
    fun beginReturnsFalseWhenStartServiceIsBlocked() {
        val spy = RecordingServiceContext(app, IllegalStateException("app is in background"))
        assertFalse(DictationService.begin(spy))
        assertFalse(DictationService.running)

        val controller = Robolectric.buildService(
            DictationService::class.java,
            Intent(app, DictationService::class.java),
        ).create().startCommand(0, 1)
        val shadow = shadowOf(controller.get())
        assertTrue(shadow.isStoppedBySelf)
        assertNull(shadow.lastForegroundNotification)
        assertFalse(DictationService.running)
    }

    @Test
    fun nullIntentAbortsWithoutStartingForeground() {
        assertTrue(DictationService.begin(app))
        val controller = Robolectric.buildService(DictationService::class.java).create()
        val service = controller.get()
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
        val shadow = shadowOf(service)

        assertTrue(shadow.isStoppedBySelf)
        assertNull(shadow.lastForegroundNotification)
        assertFalse(DictationService.running)
    }
}
