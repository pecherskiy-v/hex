package ly.anoma.hex.bubble

import android.Manifest
import android.app.Application
import android.app.Service
import android.content.Intent
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/** The button's switch and where it was left, and its service: on the screen only when everything allows it, off
 * when told so. (Robolectric has no microphone to listen with: the tap that records is left to the phone.) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DictationBubbleTest {
    private lateinit var app: Application

    @Before fun ready() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(DictationBubble.PREFS, Application.MODE_PRIVATE).edit().clear().commit()
        DictationBubble.setEnabled(app, true)
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSettings.setCanDrawOverlays(true)
    }

    @After fun done() {
        ShadowSettings.setCanDrawOverlays(false)
        app.stopService(Intent(app, DictationBubbleService::class.java))
    }

    @Test fun theSwitchAndThePlaceAreKept() {
        assertTrue(DictationBubble.enabled(app))
        assertTrue(DictationBubble.right(app))
        assertEquals(BubbleGeometry.WHOLE / 2, DictationBubble.part(app))
        DictationBubble.place(app, right = false, part = 250)
        DictationBubble.setEnabled(app, false)
        assertFalse(DictationBubble.enabled(app))
        assertFalse(DictationBubble.right(app))
        assertEquals(250, DictationBubble.part(app))
        assertFalse(DictationBubble.allowed(app))
    }

    @Test fun theServicePutsTheButtonUpWhenAllIsAllowedAndTakesItDownOnDestroy() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        assertFalse(service.shown)
        assertEquals(Service.START_STICKY, service.onStartCommand(Intent(app, DictationBubbleService::class.java), 0, 1))
        assertTrue(service.shown)
        // Told again (the app came back to the front, say): still one button, nothing thrown.
        service.onStartCommand(Intent(app, DictationBubbleService::class.java), 0, 2)
        assertTrue(service.shown)
        controller.destroy()
        assertFalse(service.shown)
    }

    @Test fun aRestartAfterAndroidKilledTheProcessBringsTheButtonBack() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        // A sticky restart comes with no intent: the same checks, and the button where it was left.
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
        assertTrue(service.shown)
        controller.destroy()
    }

    @Test fun withTheSwitchOffTheServiceStaysDown() {
        DictationBubble.setEnabled(app, false)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(Intent(app, DictationBubbleService::class.java), 0, 1))
        assertFalse(service.shown)
        controller.destroy()
    }

    @Test fun talkBackGetsTheTapHistoryAndRemovalAsActionsAndRemovalTakesTheButtonDown() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(Intent(app, DictationBubbleService::class.java), 0, 1)
        val circle = service.circle!!
        // What TalkBack reads for the circle, and the actions it offers besides the click.
        assertEquals("Floating dictation button", circle.contentDescription.toString())
        val info = circle.createAccessibilityNodeInfo()
        assertEquals(listOf("History", "Remove button"), info.actionList
            .filter { it.id >= DictationBubbleService.ACCESSIBILITY_HISTORY }.map { it.label.toString() })
        // The menu's «Убрать кнопку» by its action: the switch off, the window gone.
        assertTrue(circle.performAccessibilityAction(DictationBubbleService.ACCESSIBILITY_REMOVE, null))
        assertFalse(DictationBubble.enabled(app))
        assertFalse(service.shown)
        controller.destroy()
    }

    @Test fun withoutTheMicrophoneTheServiceStaysDown() {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(Intent(app, DictationBubbleService::class.java), 0, 1)
        assertFalse(service.shown)
        controller.destroy()
    }

    @Test fun withoutTheOverlayPermissionTheServiceStaysDown() {
        ShadowSettings.setCanDrawOverlays(false)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(Intent(app, DictationBubbleService::class.java), 0, 1)
        assertFalse(service.shown)
        controller.destroy()
    }

    @Test fun toldToRemoveTheButtonTurnsTheSwitchOffAndTakesItDown() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(Intent(app, DictationBubbleService::class.java), 0, 1)
        assertTrue(service.shown)
        service.onStartCommand(Intent(app, DictationBubbleService::class.java).setAction(DictationBubbleService.ACTION_REMOVE), 0, 2)
        assertFalse(DictationBubble.enabled(app))
        assertFalse(service.shown)
        assertFalse(DictationBubble.allowed(app))
        controller.destroy()
    }
}
