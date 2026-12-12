package app.helsing85.finance.core.domain

import java.text.Normalizer

private val COMBINING_MARKS = Regex("\\p{Mn}+")
private val AROUND_COLON = Regex("\\s*:\\s*")

/**
 * Text in the form searches compare: lower case and without diacritics, so `lodz` finds `Łódź`. Ł has no decomposition
 * in Unicode, so it needs its own rule. Spaces around a colon go, so `Food: Snacks` matches the stored `Food:Snacks`.
 */
fun foldForSearch(text: String): String {
    // Plain ASCII has no marks to strip, which saves the costly normalizing for most text.
    val ascii = text.all { it.code < 128 }
    val lower = text.lowercase()
    val bare = if (ascii) lower else COMBINING_MARKS.replace(Normalizer.normalize(lower.replace('ł', 'l'), Normalizer.Form.NFD), "")
    return if (':' in bare) AROUND_COLON.replace(bare, ":") else bare
}
