package ly.anoma.hex.diagnostics

import android.content.Context
import android.os.Build
import java.io.File
import ly.anoma.hex.BuildConfig
import ly.anoma.hex.history.History
import ly.anoma.hex.history.HistoryKind
import ly.anoma.hex.speech.ServerChoice
import ly.anoma.hex.speech.ServerProtocol
import ly.anoma.hex.speech.SpeechPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What «Сообщить о проблеме» hands a person for a public issue: the versions and this phone are in it, the
 * network server's address never is — not even when one is chosen in Settings — and the kept crash appears
 * only when one was kept. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReportInfoTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun holdsTheVersionsAndThisPhone() {
        val report = reportInfo(context)
        assertTrue(report, report.contains(BuildConfig.VERSION_NAME))
        assertTrue(report, report.contains(BuildConfig.UPSTREAM_VERSION))
        assertTrue(report, report.contains("build ${BuildConfig.VERSION_CODE}"))
        assertTrue(report, report.contains("Hex RU technical info"))
        // Robolectric's own phone: its model names whatever Build carries.
        if (Build.MODEL.isNotBlank()) assertTrue(report, report.contains(Build.MODEL))
        if (Build.MANUFACTURER.isNotBlank()) assertTrue(report, report.contains(Build.MANUFACTURER))
        assertTrue(report, report.contains("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"))
    }

    @Test fun neverNamesTheServerEvenWhenOneIsChosen() {
        // A loopback choice, so the live reachability check fails fast in the test as an unanswered one does.
        val speech = SpeechPreferences(context)
        speech.networkChoice = ServerChoice(ServerProtocol.Http, "127.0.0.1", 9)
        speech.networkServer = true
        val report = reportInfo(context)
        assertFalse(report, report.contains("127.0.0.1"))
        assertFalse(report, report.contains(":9"))
        assertFalse(report, report.contains("http"))
        assertTrue(report, report.contains("Server:"))
    }

    @Test fun namesTheKeptCrashOnlyWhenOneWasKept() {
        assertFalse(reportInfo(context).contains("Last crash"))
        File(context.filesDir, LastCrash.FILE).writeText(
            "2026-11-30T10:00:00Z\nthread: main\njava.lang.RuntimeException: boom\n\tat ly.anoma.hex.Thing.run(Thing.kt:1)\n")
        val report = reportInfo(context)
        assertTrue(report, report.contains("Last crash: 2026-11-30T10:00:00Z"))
        assertTrue(report, report.contains("java.lang.RuntimeException: boom"))
    }

    /** The issue form carries the info while the whole URL fits, and drops it when it doesn't. */
    @Test fun issueUrlCarriesTheInfoOnlyWhileItFits() {
        assertTrue(issueUrl("one line").contains("tech="))
        assertFalse(issueUrl("line\n".repeat(1500)).contains("tech="))
    }

    /** The History's texts — a dictation, a translation and what it was made from — never reach the report, whatever
     * else of the phone it names. */
    @Test fun neverShowsTheHistory() {
        History.clear(context)
        History.add(context, HistoryKind.Dictation, "секретная диктовка zq7")
        History.add(context, HistoryKind.Translation, "secret translation zq8", "тайный исходник zq9")
        val end = System.currentTimeMillis() + 5_000
        while (History.items(context).size < 2 && System.currentTimeMillis() < end) Thread.sleep(20)
        assertEquals(2, History.items(context).size)
        val report = reportInfo(context)
        for (secret in listOf("zq7", "zq8", "zq9")) assertFalse(report, report.contains(secret))
    }
}
