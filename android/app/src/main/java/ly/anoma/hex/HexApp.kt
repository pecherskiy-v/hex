package ly.anoma.hex

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ly.anoma.hex.diagnostics.LastCrash

/** Every process of the app — the settings activity and the keyboard alike — starts here, so the one thing
 * both need at birth is done once: the last crash's trace is kept for «Сообщить о проблеме». */
class HexApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LastCrash.install(this)
    }

    companion object {
        /** The process's own scope: work that must outlive the screen which started it. A picture picked for
         * the keyboard's background is read and written here — the picker's Activity can take Settings away
         * while the picture is still being decoded, and the copy must land all the same. Never cancelled: the
         * process ends when it does, and nothing in it owns a view or an Activity. */
        val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
