package ly.anoma.hex.translate

import android.content.Context
import android.content.Intent
import ly.anoma.hex.MainActivity

/** Google's translation disclaimer: the paragraph the credits carry (assets/licenses/credits.txt), verbatim, and
 * the screen the language panel's «Условия перевода» opens. The text is read from the credits so the two never
 * differ. */
internal object TranslationTerms {
    const val ASSET = "licenses/credits.txt"

    /** Google's disclaimer as one paragraph, its line breaks joined; empty if the credits lack it. */
    fun disclaimer(context: Context): String =
        disclaimer(context.assets.open(ASSET).bufferedReader().use { it.readText() })

    /** The disclaimer's paragraph in [credits], or empty when it is not there. */
    fun disclaimer(credits: String): String = credits.split(Regex("\\n\\s*\\n"))
        .firstOrNull { it.trimStart().startsWith("THIS SERVICE MAY CONTAIN TRANSLATIONS") }
        ?.replace(Regex("\\s+"), " ")?.trim() ?: ""

    /** The intent that opens the terms screen on top of whatever is in front. */
    fun intent(context: Context): Intent = Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_PAGE, MainActivity.PAGE_TRANSLATION_TERMS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}
