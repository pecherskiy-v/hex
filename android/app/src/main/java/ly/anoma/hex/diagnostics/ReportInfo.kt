package ly.anoma.hex.diagnostics

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import java.util.Locale
import ly.anoma.hex.BuildConfig
import ly.anoma.hex.keyboard.HexKeyPlace
import ly.anoma.hex.keyboard.KeyboardTheme
import ly.anoma.hex.speech.FluidModelDownload
import ly.anoma.hex.speech.LocalModel
import ly.anoma.hex.speech.onPhone
import ly.anoma.hex.speech.NetworkServerStatus
import ly.anoma.hex.speech.ServerChoice
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.typing.TypingPreferences

/** «Сообщить о проблеме»: the technical info a person carries by hand into a public GitHub issue of this fork,
 * never sent anywhere by Hex itself. Simple "key: value" lines in English whatever the phone's language (like
 * Labs › Diagnostics' report), built from what the version line on Home and Diagnostics already gather: the
 * build's own mark, this phone and its shell, the keyboard's standing with Android, where recognition runs
 * and the microphone, and the keyboard's main choices. Never in it: dictation text, the dictionary, the
 * clipboard history, own hold symbols, server addresses and ports, tokens, account names, IMEI or serials.
 * The server's reachability is one network round trip, so build this off the main thread. */
internal fun reportInfo(context: Context): String {
    val speech = SpeechPreferences(context)
    val typing = TypingPreferences(context)
    val model = LocalModel.read(context)
    return (listOf(
        "Hex RU technical info",
        // The build's own mark, the fields Home's foot shows: this Hex RU on the Hex base it carries.
        "Version: Hex RU ${BuildConfig.VERSION_NAME} (base Hex ${BuildConfig.UPSTREAM_VERSION}), " +
            "build ${BuildConfig.VERSION_CODE}, commit ${BuildConfig.GIT_HASH}, built ${BuildConfig.BUILD_DATE}",
        phoneLine(),
        "System language: ${context.resources.configuration.locales[0].toLanguageTag()}; dark theme: " +
            yes((context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES),
        keyboardLine(context),
        "Recognition: " + if (speech.networkServer) "network server (the phone's model when it can't be reached)"
            else "on this phone",
        // The fixed label, never the title: a person's own model is titled by the file its link names.
        "Model: ${model.recognizer.label}, downloaded: ${yes(model != LocalModel.None && model.onPhone(context))}, " +
            String.format(Locale.ROOT, "%.0f MB", (model.folder(context)?.let { FluidModelDownload.footprint(context, it) } ?: 0L) / 1e6),
    ) + serverLine(speech) + listOf(
        "Microphone permission: " + yes(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED),
        "Layout: " + (typing.layout?.label ?: "follows the dictation language (${speech.spoken.label})"),
        "Theme: " + themeName(typing.theme),
        "Hex key: " + when (typing.hexKeyPlace) {
            HexKeyPlace.Right -> "right"
            HexKeyPlace.Left -> "left"
            HexKeyPlace.Between -> "between the arrows"
            HexKeyPlace.Hidden -> "hidden"
        },
        "Space hold: " + if (typing.spaceHoldDictates) "dictation" else "none",
        "Key sound: ${onOff(typing.keySound)}; haptics: ${onOff(typing.haptics)}",
    ) + LastCrash.lines(context)).joinToString("\n")
}

/** The issue form's own address, the technical info carried in its tech field when the whole URL stays under
 * the 6000 characters a browser takes — over that the person pastes from the clipboard instead. */
internal fun issueUrl(info: String): String {
    // The title starts as the phone itself, so no issue is left as the bare "[Ошибка] " prefix.
    val title = "[Ошибка] ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}: "
    val plain = "https://github.com/pecherskiy-v/hex/issues/new?template=bug.yml&title=" + Uri.encode(title)
    val carrying = "$plain&tech=" + Uri.encode(info)
    return if (carrying.length < 6000) carrying else plain
}

/** The phone as Home's and Diagnostics' reports name it, plus the shell when one is detected — a fork's
 * problems follow HarmonyOS, HyperOS and MIUI more than Android's own number does. */
private fun phoneLine(): String {
    val shell = shellName()?.let { ", $it" } ?: ""
    return "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} " +
        "(API ${Build.VERSION.SDK_INT})$shell"
}

/** HarmonyOS, HyperOS and MIUI, told by the system properties each keeps; nothing when none answers. */
@SuppressLint("PrivateApi")
private fun shellName(): String? {
    fun prop(name: String) = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as? String
    }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    prop("ro.build.version.harmonyos")?.let { return "HarmonyOS $it" }
    prop("ro.mi.os.version.name")?.let { return "HyperOS $it" }
    prop("ro.miui.ui.version.name")?.let { return if (it.startsWith("OS", ignoreCase = true)) "HyperOS $it" else "MIUI $it" }
    return null
}

/** The keyboard's standing with Android, read as Home's setup rows read it. */
private fun keyboardLine(context: Context): String {
    val id = context.getSystemService(InputMethodManager::class.java)
        ?.enabledInputMethodList?.firstOrNull { it.packageName == context.packageName }?.id
    val chosen = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    return "Keyboard: enabled in the system: ${yes(id != null)}; the default: ${yes(id != null && id == chosen)}"
}

/** The network server's standing, never its address: asked of it live while it is on, as Settings' own
 * Проверить asks. An empty list when it is off — the recognition line already says where dictation runs. */
private fun serverLine(speech: SpeechPreferences): List<String> {
    if (!speech.networkServer) return emptyList()
    val choice: ServerChoice = speech.networkChoice
    if (choice.host.isEmpty()) return listOf("Server: no address set")
    val reached = runCatching { NetworkServerStatus.check(choice.protocol, choice.host, choice.port) }.getOrNull() != null
    return listOf("Server: reachable: ${yes(reached)}")
}

/** The theme as the report names it, the same words in every language. */
private fun themeName(theme: KeyboardTheme): String = when (theme) {
    KeyboardTheme.System -> "System"
    KeyboardTheme.Night -> "Night"
    KeyboardTheme.Day -> "Day"
    KeyboardTheme.Ocean -> "Ocean"
    KeyboardTheme.Forest -> "Forest"
    KeyboardTheme.Sunset -> "Sunset"
}

private fun yes(value: Boolean) = if (value) "yes" else "no"
private fun onOff(value: Boolean) = if (value) "on" else "off"
