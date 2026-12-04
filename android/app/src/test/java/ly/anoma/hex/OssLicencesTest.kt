package ly.anoma.hex

import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import com.google.android.gms.oss.licenses.OssLicensesMenuActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/** Google's list of every library's licence, reachable from the settings' privacy card. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OssLicencesTest {
    private val context: Context get() = org.robolectric.RuntimeEnvironment.getApplication()

    @Test fun theLicenceScreenIsDeclaredWithAnAppCompatThemeAndOpens() {
        @Suppress("DEPRECATION") // Robolectric knows the flags-free form only.
        val info = context.packageManager.getActivityInfo(ComponentName(context, OssLicensesMenuActivity::class.java), 0)
        val theme = context.resources.getResourceName(info.theme)
        assertTrue("Theme of Google's licence screen: $theme", theme.endsWith(":style/Theme.AppCompat.DayNight"))

        // The screen is an AppCompat activity: it refuses to open under the keyboard app's own theme.
        Robolectric.buildActivity(OssLicensesMenuActivity::class.java).setup().get()
    }

    @Test fun theEntryAndTheScreensTitleAreNamedInBothLanguages() {
        val russian = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale("ru")) })
        assertEquals("Open-source software licences", context.getString(R.string.settings_oss_licences))
        assertEquals("Лицензии открытого ПО", russian.getString(R.string.settings_oss_licences))
    }
}
