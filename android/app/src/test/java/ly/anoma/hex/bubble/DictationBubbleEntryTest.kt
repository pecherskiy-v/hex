package ly.anoma.hex.bubble

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.Tile
import androidx.test.core.app.ApplicationProvider
import ly.anoma.hex.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowToast
import org.xmlpull.v1.XmlPullParser

/** The ways in: the launcher icon's shortcut and the Quick Settings tile with the feature off. They turn it on and
 * bring the button up themselves, or open Android's screen for «Поверх других приложений» when it is missing — and
 * they never open Hex's own window. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DictationBubbleEntryTest {
    private lateinit var app: Application

    @Before fun ready() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(DictationBubble.PREFS, Application.MODE_PRIVATE).edit().clear().commit()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSettings.setCanDrawOverlays(true)
    }

    @After fun done() {
        ShadowSettings.setCanDrawOverlays(false)
        app.stopService(Intent(app, DictationBubbleService::class.java))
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

    @Test fun withoutTheOverlayPermissionTheTileHandsOverToTheShortcutActivityAndTheButtonComesUpOnReturn() {
        DictationBubble.setEnabled(app, false)
        ShadowSettings.setCanDrawOverlays(false)
        val tile = Robolectric.buildService(DictationBubbleTile::class.java).create()
        tile.get().onStartListening()
        tile.get().onClick()
        // Nothing turns on yet, and the tile starts no screen of its own: the shortcut's activity does it all, so
        // the person is not asked to tap the tile a second time after allowing the permission.
        assertFalse(DictationBubble.enabled(app))
        assertNull(shadowOf(app).nextStartedService)
        val started = shadowOf(app).nextStartedActivity
        assertEquals(ComponentName(app, ShowDictationBubbleActivity::class.java), started.component)
        val controller = Robolectric.buildActivity(ShowDictationBubbleActivity::class.java, started).create()
        val activity = controller.get()
        controller.start().resume()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, opened.action)
        assertEquals("package:${app.packageName}", opened.data.toString())
        assertEquals(app.getString(R.string.bubble_overlay_toast), ShadowToast.getTextOfLatestToast())
        controller.pause()
        ShadowSettings.setCanDrawOverlays(true)
        controller.resume()
        assertTrue(DictationBubble.enabled(app))
        assertFalse(DictationBubble.hidden(app))
        assertEquals(DictationBubble.ACTION_SHOW, shadowOf(app).nextStartedService.action)
        assertTrue(activity.isFinishing)
        controller.close()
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
        // must, for this app — never through MainActivity. Its words are the short and the long one.
        assertEquals(DictationBubble.ACTION_SHOW, action)
        assertEquals("ly.anoma.hex.bubble.ShowDictationBubbleActivity", target)
        assertEquals(app.packageName, pkg)
        assertEquals("Dictation button", app.getString(R.string.bubble_shortcut_short))
        assertEquals("Show dictation button", app.getString(R.string.bubble_shortcut_long))
    }

    @Test fun theShortcutActivityIsTransparentAndLeavesNoTrace() {
        val info = app.packageManager.getActivityInfo(ComponentName(app, ShowDictationBubbleActivity::class.java), 0)
        assertEquals(android.R.style.Theme_Translucent_NoTitleBar, info.theme)
        assertTrue(info.taskAffinity.isNullOrEmpty())
        assertTrue(info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        // Not noHistory: Android finishes such an activity as soon as its permission screen covers it, and then
        // nothing would be left to bring the button up on return. It finishes itself on every path instead.
        assertEquals(0, info.flags and ActivityInfo.FLAG_NO_HISTORY)
        assertTrue(info.exported)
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

    @Test fun comingBackWithoutThePermissionTheShortcutActivityJustGoesAway() {
        DictationBubble.setEnabled(app, false)
        ShadowSettings.setCanDrawOverlays(false)
        val controller = Robolectric.buildActivity(ShowDictationBubbleActivity::class.java).create()
        val activity = controller.get()
        controller.start().resume().pause()
        // Android's screen is left as it was found: the feature stays off, nothing starts, and no blank transparent
        // window is left over whatever the person goes back to.
        controller.resume()
        assertFalse(DictationBubble.enabled(app))
        assertNull(shadowOf(app).nextStartedService)
        assertTrue(activity.isFinishing)
        controller.close()
    }

    @Test fun madeAgainUnderThePermissionScreenItNeitherAsksTwiceNorLingers() {
        DictationBubble.setEnabled(app, false)
        ShadowSettings.setCanDrawOverlays(false)
        // Android threw the process away while the person was on the permission screen, and made the activity again
        // as they came back without allowing it: no second screen, no second word — it just goes.
        var controller = Robolectric.buildActivity(ShowDictationBubbleActivity::class.java, null).create(Bundle())
        controller.start().resume()
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(ShadowToast.getTextOfLatestToast())
        assertNull(shadowOf(app).nextStartedService)
        assertTrue(controller.get().isFinishing)
        controller.close()
        // Made again as they came back having allowed it: the button comes up, as from the first time.
        ShadowSettings.setCanDrawOverlays(true)
        controller = Robolectric.buildActivity(ShowDictationBubbleActivity::class.java, null).create(Bundle())
        controller.start().resume()
        assertTrue(DictationBubble.enabled(app))
        assertEquals(DictationBubble.ACTION_SHOW, shadowOf(app).nextStartedService.action)
        assertNull(shadowOf(app).nextStartedActivity)
        assertTrue(controller.get().isFinishing)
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
}
