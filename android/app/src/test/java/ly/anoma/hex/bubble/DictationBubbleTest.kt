package ly.anoma.hex.bubble

import android.Manifest
import android.app.Application
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.quicksettings.Tile
import android.view.View
import android.view.MotionEvent
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ly.anoma.hex.R
import ly.anoma.hex.speech.SpeechPhase
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowToast
import org.xmlpull.v1.XmlPullParser
import java.time.Duration

/** The button's switch, where it was left, whether it is hidden, how long before it docks, and its service: on the
 * screen only when everything allows it and nobody hid it, off when told so; the tile and the shortcut bring it back.
 * (Robolectric has no microphone to listen with: the recording is reported as MicCapture would.) */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DictationBubbleTest {
    private lateinit var app: Application
    private val serviceIntent get() = Intent(app, DictationBubbleService::class.java)

    @Before fun ready() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(DictationBubble.PREFS, Application.MODE_PRIVATE).edit().clear().commit()
        DictationBubble.setEnabled(app, true)
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSettings.setCanDrawOverlays(true)
        KeyboardVisibility.reset()
    }

    @After fun done() {
        KeyboardVisibility.reset()
        ShadowSettings.setCanDrawOverlays(false)
        app.stopService(Intent(app, DictationBubbleService::class.java))
    }

    private fun start(action: String? = null): DictationBubbleService = Robolectric.buildService(DictationBubbleService::class.java)
        .create().get().also { it.onStartCommand(serviceIntent.setAction(action), 0, 1) }

    private fun touch(view: android.view.View, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(0L, 0L, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    /** Down, past the slop (the drag begins), over to the ✕ zone's centre, and up. */
    private fun dragOntoZone(service: DictationBubbleService) {
        val circle = service.circle!!
        touch(circle, MotionEvent.ACTION_DOWN, 10f, 10f)
        touch(circle, MotionEvent.ACTION_MOVE, 40f, 10f)
        assertTrue(service.zoneShown)
        val bounds = app.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        val density = app.resources.displayMetrics.density
        val zone = BubbleGeometry.zoneCentre(bounds.width(), bounds.height(), (DropZone.MARGIN_DP + DropZone.RADIUS_DP) * density)
        val (w, h) = service.size!!
        touch(circle, MotionEvent.ACTION_MOVE, 40f + (zone.first - w / 2f - service.x), 10f + (zone.second - h / 2f - service.y))
        touch(circle, MotionEvent.ACTION_UP, 40f + (zone.first - w / 2f - service.x), 10f + (zone.second - h / 2f - service.y))
    }

    private fun idle(seconds: Long) = shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    // The switch and the place --------------------------------------------------------------------------------------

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
        assertEquals(Service.START_STICKY, service.onStartCommand(serviceIntent, 0, 1))
        assertTrue(service.shown)
        assertEquals(BubbleMode.Visible, service.mode)
        // Told again (the app came back to the front, say): still one button, nothing thrown.
        service.onStartCommand(serviceIntent, 0, 2)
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
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(serviceIntent, 0, 1))
        assertFalse(service.shown)
        controller.destroy()
    }

    @Test fun withoutTheMicrophoneTheServiceStaysDown() {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        assertFalse(service.shown)
        controller.destroy()
    }

    @Test fun withoutTheOverlayPermissionTheServiceStaysDown() {
        ShadowSettings.setCanDrawOverlays(false)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        assertFalse(service.shown)
        controller.destroy()
    }

    @Test fun talkBackGetsTheTapHideHistoryAndRemovalAsActionsAndEachDoesItsWork() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        val circle = service.circle!!
        // What TalkBack reads for the circle, and the actions it offers besides the click.
        assertEquals("Floating dictation button", circle.contentDescription.toString())
        val info = circle.createAccessibilityNodeInfo()
        assertEquals(listOf("Hide", "History", "Turn off button"), info.actionList
            .filter { it.id >= DictationBubbleService.ACCESSIBILITY_HIDE }.map { it.label.toString() })
        // «Скрыть» by its action: the button goes, the switch stays on.
        assertTrue(circle.performAccessibilityAction(DictationBubbleService.ACCESSIBILITY_HIDE, null))
        assertFalse(service.shown)
        assertTrue(DictationBubble.hidden(app))
        assertTrue(DictationBubble.enabled(app))
        assertEquals(BubbleMode.HiddenByUser, service.mode)
        // Back, then «Отключить кнопку»: the switch off too.
        service.onStartCommand(serviceIntent.setAction(DictationBubble.ACTION_SHOW), 0, 2)
        assertTrue(service.shown)
        assertTrue(service.circle!!.performAccessibilityAction(DictationBubbleService.ACCESSIBILITY_REMOVE, null))
        assertFalse(DictationBubble.enabled(app))
        assertFalse(service.shown)
        controller.destroy()
    }

    @Test fun toldToRemoveTheButtonTurnsTheSwitchOffAndTakesItDown() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        assertTrue(service.shown)
        service.onStartCommand(serviceIntent.setAction(DictationBubbleService.ACTION_REMOVE), 0, 2)
        assertFalse(DictationBubble.enabled(app))
        assertFalse(service.shown)
        assertFalse(DictationBubble.allowed(app))
        controller.destroy()
    }

    // Hidden by the person ------------------------------------------------------------------------------------------

    @Test fun hiddenByThePersonTheServiceStaysAndSaysSoQuietlyWithTheWayBack() {
        DictationBubble.setHidden(app, true)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        assertEquals(Service.START_STICKY, service.onStartCommand(serviceIntent, 0, 1))
        assertFalse(service.shown)
        assertEquals(BubbleMode.HiddenByUser, service.mode)
        // The feature is not off: only the button is away.
        assertTrue(DictationBubble.enabled(app))
        assertTrue(DictationBubble.allowed(app))
        assertFalse(DictationBubble.shown(app))
        assertEquals(Tile.STATE_INACTIVE, DictationBubble.tileState(app))
        // The notification is the quiet one with «Показать кнопку» and no «Убрать».
        val notification = shadowOf(service).lastForegroundNotification
        assertEquals("Show button", notification.actions?.single()?.title)
        controller.destroy()
        // A restart finds it hidden too: the choice is on the phone.
        val again = start()
        assertFalse(again.shown)
        assertEquals(BubbleMode.HiddenByUser, again.mode)
    }

    @Test fun turningTheSwitchOnAgainBringsAHiddenButtonBack() {
        DictationBubble.setHidden(app, true)
        DictationBubble.setEnabled(app, false)
        assertTrue(DictationBubble.hidden(app))
        DictationBubble.setEnabled(app, true)
        assertFalse(DictationBubble.hidden(app))
        assertEquals(Tile.STATE_ACTIVE, DictationBubble.tileState(app))
    }

    @Test fun showAndHideChangeTheButtonWithoutTouchingTheSwitch() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        assertTrue(service.shown)
        assertEquals("Remove", shadowOf(service).lastForegroundNotification.actions?.single()?.title)
        service.onStartCommand(serviceIntent.setAction(DictationBubble.ACTION_HIDE), 0, 2)
        assertFalse(service.shown)
        assertTrue(DictationBubble.hidden(app))
        assertTrue(DictationBubble.enabled(app))
        assertEquals("Show button", shadowOf(service).lastForegroundNotification.actions?.single()?.title)
        service.onStartCommand(serviceIntent.setAction(DictationBubble.ACTION_SHOW), 0, 3)
        assertTrue(service.shown)
        assertFalse(DictationBubble.hidden(app))
        assertEquals(BubbleMode.Visible, service.mode)
        assertEquals("Remove", shadowOf(service).lastForegroundNotification.actions?.single()?.title)
        controller.destroy()
    }

    @Test fun theTileSaysWhichItIsAndATapTurnsItOver() {
        DictationBubble.setHidden(app, true)
        val tile = Robolectric.buildService(DictationBubbleTile::class.java).create()
        val service = tile.get()
        service.onStartListening()
        assertEquals(Tile.STATE_INACTIVE, service.qsTile.state)
        assertEquals("Dictation button", service.qsTile.label)
        // The tile's tap shows the button: the preference, and the service told so.
        service.onClick()
        assertFalse(DictationBubble.hidden(app))
        assertEquals(Tile.STATE_ACTIVE, DictationBubble.tileState(app))
        service.onStartListening()
        assertEquals(Tile.STATE_ACTIVE, service.qsTile.state)
        service.onClick()
        assertTrue(DictationBubble.hidden(app))
        assertEquals(Tile.STATE_INACTIVE, DictationBubble.tileState(app))
    }

    @Test fun withTheFeatureOffTheTileTurnsItOn() {
        DictationBubble.setEnabled(app, false)
        DictationBubble.setHidden(app, true)
        val tile = Robolectric.buildService(DictationBubbleTile::class.java).create()
        tile.get().onStartListening()
        assertEquals(Tile.STATE_INACTIVE, tile.get().qsTile.state)
        // A tap with «Поверх других приложений» given: the switch on, whatever hiding kept forgotten, the service
        // told to show the button — and Hex's own window never opened.
        tile.get().onClick()
        assertTrue(DictationBubble.enabled(app))
        assertFalse(DictationBubble.hidden(app))
        assertEquals(Tile.STATE_ACTIVE, DictationBubble.tileState(app))
        val started = shadowOf(app).nextStartedService
        assertEquals(ComponentName(app, DictationBubbleService::class.java), started.component)
        assertEquals(DictationBubble.ACTION_SHOW, started.action)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun withoutTheOverlayPermissionTheTileOpensAndroidsScreen() {
        DictationBubble.setEnabled(app, false)
        ShadowSettings.setCanDrawOverlays(false)
        val tile = Robolectric.buildService(DictationBubbleTile::class.java).create()
        tile.get().onStartListening()
        tile.get().onClick()
        // Nothing turns on yet; Android's own screen opens with a word, as the app's shortcut does.
        assertFalse(DictationBubble.enabled(app))
        assertNull(shadowOf(app).nextStartedService)
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, opened.action)
        assertEquals("package:${app.packageName}", opened.data.toString())
        assertEquals(app.getString(R.string.bubble_overlay_toast), ShadowToast.getTextOfLatestToast())
    }

    @Test fun theTileIsOfferedWhateverTheSwitchIs() {
        val tile = ComponentName(app, DictationBubbleTile::class.java)
        val pm = app.packageManager
        // With the feature off the tile is still there: its tap turns the feature on.
        DictationBubble.tileEnabled(app, true)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, pm.getComponentEnabledSetting(tile))
        DictationBubble.tileEnabled(app, false)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, pm.getComponentEnabledSetting(tile))
        // The app's sync keeps it offered whatever the switch, whenever Hex comes back to the front.
        DictationBubble.setEnabled(app, false)
        DictationBubble.sync(app)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, pm.getComponentEnabledSetting(tile))
        DictationBubble.setEnabled(app, true)
        DictationBubble.sync(app)
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, pm.getComponentEnabledSetting(tile))
    }

    @Test fun theLauncherShortcutNamesTheTransparentActivity() {
        val parser = app.resources.getXml(R.xml.shortcuts)
        var action: String? = null
        var target: String? = null
        var pkg: String? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "intent") {
                val ns = "http://schemas.android.com/apk/res/android"
                action = parser.getAttributeValue(ns, "action")
                target = parser.getAttributeValue(ns, "targetClass")
                pkg = parser.getAttributeValue(ns, "targetPackage")
            }
        }
        parser.close()
        // The shortcut's intent is the button's «Показать», through the transparent activity as a static shortcut
        // must, for this app — never through MainActivity.
        assertEquals(DictationBubble.ACTION_SHOW, action)
        assertEquals("ly.anoma.hex.bubble.ShowDictationBubbleActivity", target)
        assertEquals(app.packageName, pkg)
        assertEquals("Dictation button", app.getString(R.string.bubble_shortcut_short))
        assertEquals("Show dictation button", app.getString(R.string.bubble_shortcut_long))
    }

    @Test fun theShortcutTurnsTheFeatureOnAndBringsTheButtonUpWithoutOpeningTheApp() {
        DictationBubble.setEnabled(app, false)
        DictationBubble.setHidden(app, true)
        val controller = Robolectric.buildActivity(ShowDictationBubbleActivity::class.java).setup()
        val activity = controller.get()
        assertTrue(DictationBubble.enabled(app))
        assertFalse(DictationBubble.hidden(app))
        assertTrue(activity.isFinishing)
        val started = shadowOf(app).nextStartedService
        assertEquals(ComponentName(app, DictationBubbleService::class.java), started.component)
        assertEquals(DictationBubble.ACTION_SHOW, started.action)
        // Not MainActivity, not any other activity of Hex's.
        assertNull(shadowOf(app).nextStartedActivity)
        controller.close()
    }

    @Test fun withoutTheOverlayPermissionTheShortcutOpensAndroidsScreenAndShowsTheButtonOnReturn() {
        DictationBubble.setEnabled(app, false)
        ShadowSettings.setCanDrawOverlays(false)
        val controller = Robolectric.buildActivity(ShowDictationBubbleActivity::class.java).create()
        val activity = controller.get()
        controller.start().resume()
        // Android's own screen opens with a word; nothing is on yet.
        assertFalse(DictationBubble.enabled(app))
        assertNull(shadowOf(app).nextStartedService)
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, opened.action)
        assertEquals("package:${app.packageName}", opened.data.toString())
        assertEquals(app.getString(R.string.bubble_overlay_toast), ShadowToast.getTextOfLatestToast())
        // The person leaves the permission screen and comes back having allowed it: the button comes up.
        controller.pause()
        ShadowSettings.setCanDrawOverlays(true)
        controller.resume()
        assertTrue(DictationBubble.enabled(app))
        assertFalse(DictationBubble.hidden(app))
        assertEquals(DictationBubble.ACTION_SHOW, shadowOf(app).nextStartedService.action)
        assertTrue(activity.isFinishing)
        controller.close()
    }

    @Test fun showingAnAlreadyVisibleButtonAgainBreaksNothing() {
        DictationBubble.setEnabled(app, true)
        DictationBubble.setHidden(app, false)
        val controller = Robolectric.buildActivity(ShowDictationBubbleActivity::class.java).setup()
        controller.get()
        // Still on, not hidden, the service told the same thing again — safe to do as often as the shortcut is tapped.
        assertTrue(DictationBubble.enabled(app))
        assertFalse(DictationBubble.hidden(app))
        assertEquals(DictationBubble.ACTION_SHOW, shadowOf(app).nextStartedService.action)
        assertNull(shadowOf(app).nextStartedActivity)
        controller.close()
    }

    // The keyboard ---------------------------------------------------------------------------------------------------

    @Test fun theKeyboardTakesTheButtonAwayAndGivesItBack() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        assertTrue(service.shown)
        KeyboardVisibility.set(true)
        assertEquals(BubbleMode.HiddenByIme, service.mode)
        assertFalse(service.shown)
        assertTrue(DictationBubble.shown(app))
        KeyboardVisibility.set(false)
        assertEquals(BubbleMode.Visible, service.mode)
        assertTrue(service.shown)
        controller.destroy()
    }

    @Test fun theKeyboardNeverUndoesThePersonsHiding() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent.setAction(DictationBubble.ACTION_HIDE), 0, 1)
        assertFalse(service.shown)
        KeyboardVisibility.set(true)
        assertEquals(BubbleMode.HiddenByUser, service.mode)
        KeyboardVisibility.set(false)
        assertEquals(BubbleMode.HiddenByUser, service.mode)
        assertFalse(service.shown)
        // And the keyboard still has its say after «Показать» while it is up.
        KeyboardVisibility.set(true)
        service.onStartCommand(serviceIntent.setAction(DictationBubble.ACTION_SHOW), 0, 2)
        assertEquals(BubbleMode.HiddenByIme, service.mode)
        assertFalse(service.shown)
        assertFalse(DictationBubble.hidden(app))
        KeyboardVisibility.set(false)
        assertEquals(BubbleMode.Visible, service.mode)
        assertTrue(service.shown)
        controller.destroy()
    }

    @Test fun theKeyboardLeavesARecordingAlone() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        // As MicCapture would report the tap that records.
        service.phase(SpeechPhase.Opening, null)
        assertTrue(service.state is BubbleState.Recording)
        KeyboardVisibility.set(true)
        assertTrue(service.shown)
        assertEquals(BubbleMode.Visible, service.mode)
        // The result is not the microphone's own button: the keyboard may take that away.
        service.phase(SpeechPhase.Idle, null)
        assertFalse(service.shown)
        assertEquals(BubbleMode.HiddenByIme, service.mode)
        KeyboardVisibility.set(false)
        assertTrue(service.shown)
        controller.destroy()
    }

    @Test fun aServiceStartedWhileTheKeyboardIsUpWaitsForItToGo() {
        KeyboardVisibility.set(true)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        assertFalse(service.shown)
        assertEquals(BubbleMode.HiddenByIme, service.mode)
        KeyboardVisibility.set(false)
        assertTrue(service.shown)
        controller.destroy()
    }

    // The drag onto ✕ ------------------------------------------------------------------------------------------------

    @Test fun aDragBringsTheZoneUpAndLettingGoOverItHidesTheButton() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        assertFalse(service.zoneShown)
        dragOntoZone(service)
        assertFalse(service.zoneShown)
        assertFalse(service.shown)
        assertTrue(DictationBubble.hidden(app))
        assertEquals(BubbleMode.HiddenByUser, service.mode)
        assertTrue(DictationBubble.enabled(app))
        controller.destroy()
    }

    @Test fun lettingGoElsewhereOnlySnapsToTheEdge() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        val circle = service.circle!!
        touch(circle, MotionEvent.ACTION_DOWN, 10f, 10f)
        touch(circle, MotionEvent.ACTION_MOVE, 40f, 10f)
        assertTrue(service.zoneShown)
        touch(circle, MotionEvent.ACTION_MOVE, 60f, 200f)
        touch(circle, MotionEvent.ACTION_UP, 60f, 200f)
        assertFalse(service.zoneShown)
        assertTrue(service.shown)
        assertFalse(DictationBubble.hidden(app))
        assertEquals(BubbleMode.Visible, service.mode)
        controller.destroy()
    }

    @Test fun aDragOntoTheZoneWhileRecordingAsksAndTheRecordingStays() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        service.phase(SpeechPhase.Opening, null)
        dragOntoZone(service)
        // Nothing hidden, nothing stopped: the question is up.
        assertTrue(service.shown)
        assertTrue(service.confirming)
        assertTrue(service.state is BubbleState.Recording)
        assertFalse(DictationBubble.hidden(app))
        // «Отмена»: the question folds and the clock goes on.
        service.bubble!!.onKeep!!.invoke()
        assertFalse(service.confirming)
        assertTrue(service.shown)
        assertTrue(service.state is BubbleState.Recording)
        // Again, and «Остановить»: the recording is finished as ✓ would, and the button goes.
        dragOntoZone(service)
        assertTrue(service.confirming)
        service.bubble!!.onStop!!.invoke()
        assertFalse(service.confirming)
        assertFalse(service.shown)
        assertTrue(DictationBubble.hidden(app))
        controller.destroy()
    }

    @Test fun theMenusHideTakesTheButtonDownAndTheSwitchStays() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        service.bubble!!.onHide!!.invoke()
        assertFalse(service.shown)
        assertTrue(DictationBubble.hidden(app))
        assertTrue(DictationBubble.enabled(app))
        controller.destroy()
    }

    // Docking --------------------------------------------------------------------------------------------------------

    @Test fun theDockingWhileIsOffUntilChosen() {
        assertEquals(BubbleDock.Off, DictationBubble.dock(app))
        assertEquals(0L, BubbleDock.Off.ms)
        DictationBubble.setDock(app, BubbleDock.Seconds5)
        assertEquals(BubbleDock.Seconds5, DictationBubble.dock(app))
        assertEquals(5_000L, BubbleDock.Seconds5.ms)
        assertEquals(15_000L, BubbleDock.Seconds15.ms)
        assertEquals(BubbleDock.Off, BubbleDock.of("nonsense"))
        assertEquals(BubbleDock.Seconds15, BubbleDock.of("Seconds15"))
    }

    @Test fun leftUntouchedTheButtonDocksAndATouchMakesItWhole() {
        DictationBubble.setDock(app, BubbleDock.Seconds5)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        assertEquals(BubbleMode.Visible, service.mode)
        idle(4)
        assertEquals(BubbleMode.Visible, service.mode)
        idle(2)
        assertEquals(BubbleMode.Docked, service.mode)
        assertTrue(service.shown)
        assertEquals(View.GONE, service.bubble!!.circle.visibility)
        assertEquals(View.VISIBLE, service.bubble!!.strip.visibility)
        // The touch on the strip: whole again, and the tap that wakes it dictates nothing.
        touch(service.bubble!!.strip, MotionEvent.ACTION_DOWN, 3f, 3f)
        assertEquals(BubbleMode.Visible, service.mode)
        assertEquals(View.VISIBLE, service.bubble!!.circle.visibility)
        touch(service.bubble!!.strip, MotionEvent.ACTION_UP, 3f, 3f)
        idle(1)
        assertEquals(BubbleState.Idle, service.state)
        assertEquals(BubbleMode.Visible, service.mode)
        controller.destroy()
    }

    @Test fun aTouchStartsTheDockingWhileOver() {
        DictationBubble.setDock(app, BubbleDock.Seconds5)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        idle(6)
        assertEquals(BubbleMode.Docked, service.mode)
        // The strip's touch makes it whole, and the while starts again from the touch.
        touch(service.bubble!!.strip, MotionEvent.ACTION_DOWN, 3f, 3f)
        touch(service.bubble!!.strip, MotionEvent.ACTION_UP, 3f, 3f)
        idle(1)
        assertEquals(BubbleState.Idle, service.state)
        idle(3)
        assertEquals(BubbleMode.Visible, service.mode)
        idle(2)
        assertEquals(BubbleMode.Docked, service.mode)
        controller.destroy()
    }

    @Test fun nothingDocksWhileTheButtonRecordsOrShowsSomething() {
        DictationBubble.setDock(app, BubbleDock.Seconds5)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        service.phase(SpeechPhase.Opening, null)
        idle(6)
        assertEquals(BubbleMode.Visible, service.mode)
        assertTrue(service.state is BubbleState.Recording)
        // The result stays its while, and only an idle button docks after its own.
        service.phase(SpeechPhase.Transcribing, null)
        service.phase(SpeechPhase.Idle, null)
        assertTrue(service.state is BubbleState.Failed)
        idle(2)
        assertEquals(BubbleMode.Visible, service.mode)
        // The failure's five seconds, then the idle button's own while.
        idle(5)
        assertEquals(BubbleState.Idle, service.state)
        assertEquals(BubbleMode.Visible, service.mode)
        idle(6)
        assertEquals(BubbleMode.Docked, service.mode)
        controller.destroy()
    }

    @Test fun talkBacksClickOnTheDockedStripMakesItWholeAndDictatesNothing() {
        DictationBubble.setDock(app, BubbleDock.Seconds5)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        idle(6)
        assertEquals(BubbleMode.Docked, service.mode)
        assertEquals("Floating dictation button", service.bubble!!.strip.contentDescription.toString())
        assertTrue(service.bubble!!.strip.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(BubbleMode.Visible, service.mode)
        idle(1)
        assertEquals(BubbleState.Idle, service.state)
        controller.destroy()
    }

    @Test fun withTheDockingOffNothingDocks() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        idle(20)
        assertEquals(BubbleMode.Visible, service.mode)
        controller.destroy()
    }

    @Test fun theDockedStripGoesWithTheKeyboardAndComesBackDocked() {
        DictationBubble.setDock(app, BubbleDock.Seconds5)
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        service.onStartCommand(serviceIntent, 0, 1)
        idle(6)
        assertEquals(BubbleMode.Docked, service.mode)
        KeyboardVisibility.set(true)
        assertEquals(BubbleMode.HiddenByIme, service.mode)
        assertFalse(service.shown)
        KeyboardVisibility.set(false)
        assertEquals(BubbleMode.Docked, service.mode)
        assertTrue(service.shown)
        assertEquals(View.VISIBLE, service.bubble!!.strip.visibility)
        controller.destroy()
    }

    @Test fun everyWindowIsAddedAndRemovedOnceHoweverOftenItIsTold() {
        val controller = Robolectric.buildService(DictationBubbleService::class.java).create()
        val service = controller.get()
        repeat(3) { service.onStartCommand(serviceIntent, 0, it + 1) }
        assertTrue(service.shown)
        repeat(3) { service.onStartCommand(serviceIntent.setAction(DictationBubble.ACTION_HIDE), 0, 10 + it) }
        assertFalse(service.shown)
        repeat(3) { service.onStartCommand(serviceIntent.setAction(DictationBubble.ACTION_SHOW), 0, 20 + it) }
        assertTrue(service.shown)
        assertNotNull(service.bubble!!.parent)
        // The ✕ zone's window too: up during a drag, gone after it.
        val circle = service.circle!!
        touch(circle, MotionEvent.ACTION_DOWN, 10f, 10f)
        touch(circle, MotionEvent.ACTION_MOVE, 40f, 10f)
        assertTrue(service.zoneShown)
        touch(circle, MotionEvent.ACTION_UP, 40f, 10f)
        assertFalse(service.zoneShown)
        controller.destroy()
        assertFalse(service.shown)
        assertNull(service.bubble)
    }
}
