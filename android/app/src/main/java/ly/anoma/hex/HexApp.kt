package ly.anoma.hex

import android.app.Application
import ly.anoma.hex.diagnostics.LastCrash

/** Every process of the app — the settings activity and the keyboard alike — starts here, so the one thing
 * both need at birth is done once: the last crash's trace is kept for «Сообщить о проблеме». */
class HexApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LastCrash.install(this)
    }
}
