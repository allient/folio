package com.allient.folio

import android.content.Context
import android.graphics.Typeface
import java.io.File

/**
 * Handwritten-style fonts for "Convert to text", all under the SIL Open Font License (texts in `assets/fonts/hand`).
 * A converted block points at a copy in `files/media/hand-fonts` through [InkText.fontFiles], so drawing, export and
 * backups handle it like any document font, and the stored format does not change.
 */
internal enum class HandFont(val label: String) {
    Excalifont("Excalifont"), Caveat("Caveat"), PatrickHand("Patrick Hand"), Kalam("Kalam"), ArchitectsDaughter("Architects Daughter"),
    IndieFlower("Indie Flower"), ShadowsIntoLight("Shadows Into Light"), GochiHand("Gochi Hand"), Handlee("Handlee"), DancingScript("Dancing Script"),
    GreatVibes("Great Vibes"), Sacramento("Sacramento"), Courgette("Courgette"), Pacifico("Pacifico"), Delius("Delius"),
    Neucha("Neucha"), NothingYouCouldDo("Nothing You Could Do"), CoveredByYourGrace("Covered By Your Grace");

    /** The face straight from the app, for previews; nothing is copied until a style is applied. */
    fun preview(context: Context): Typeface = Typeface.createFromAsset(context.assets, "fonts/hand/$name.ttf")

    /** This font's file, copied from the app on first use. Null if the copy fails, so the text stays in the plain font. */
    fun file(context: Context): File? = try {
        val target = File(context.filesDir, "media/hand-fonts/$name.ttf")
        if (!target.isFile) {
            target.parentFile?.mkdirs()
            val partial = File(target.parentFile, "$name.part")
            context.assets.open("fonts/hand/$name.ttf").use { source -> partial.outputStream().use(source::copyTo) }
            check(partial.renameTo(target)) { "Could not store the font" }
        }
        target
    } catch (error: Exception) {
        AppAnalytics.recordError(error, "hand_font")
        null
    }

    companion object {
        private const val KEY = "handwritingFont"
        private const val BUILT_IN = "convertFont"
        private const val USER = "userFont"

        /** The font Convert to text used last time; plain Sans at first. */
        fun saved(context: Context): FontChoice = context.getSharedPreferences("editor", Context.MODE_PRIVATE).let { preferences ->
            val name = preferences.getString(KEY, null)
            // A font taken off the list is no longer offered for new text.
            val own = preferences.getString(USER, null)?.takeIf { File(it) in UserFonts(context).list() }
            FontChoice(preferences.getString(BUILT_IN, "Sans") ?: "Sans", entries.firstOrNull { it.name == name }, listOfNotNull(own))
        }

        fun save(context: Context, choice: FontChoice) = context.getSharedPreferences("editor", Context.MODE_PRIVATE).edit()
            .putString(KEY, choice.hand?.name).putString(BUILT_IN, choice.builtIn)
            .putString(USER, choice.files.firstOrNull().takeIf { choice.isUserFont }).apply()
    }
}
