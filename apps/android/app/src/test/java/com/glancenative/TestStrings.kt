// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 19E.2: JVM tests have the R ids but no Resources. This reads the text of an id from the resource files, so a test can
 * still check what a message says (for example that it names a limit) after the text moved out of the Kotlin code.
 * Only plain <string> entries, with the Android escapes resolved; formatting arguments are substituted like getString.
 */
internal object TestStrings {
    private val root = File(checkNotNull(System.getProperty("ei.repoRoot"))).resolve("apps/android/app/src")
    private val names: Map<Int, String> by lazy {
        R.string::class.java.fields.associate { it.getInt(null) to it.name }
    }
    private val cache = mutableMapOf<String, Map<String, String>>()

    private fun folder(folder: String): Map<String, String> = cache.getOrPut(folder) {
        root.listFiles().orEmpty().filter { it.resolve("res").isDirectory }.sortedBy { it.name }.flatMap { set ->
            set.resolve("res/$folder").listFiles { f -> f.extension == "xml" }.orEmpty().flatMap { file ->
                val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.getElementsByTagName("string")
                (0 until nodes.length).map { (nodes.item(it) as Element).let { e -> e.getAttribute("name") to unescape(e.textContent) } }
            }
        }.toMap()
    }

    private fun unescape(raw: String): String {
        var s = raw
        if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s = s.substring(1, s.length - 1)
        return Regex("""\\(u[0-9a-fA-F]{4}|.)""").replace(s) { m ->
            val e = m.groupValues[1]
            when {
                e.startsWith("u") && e.length == 5 -> e.substring(1).toInt(16).toChar().toString()
                e == "n" -> "\n"; e == "t" -> "\t"
                else -> e
            }
        }
    }

    private fun format(text: String, args: Array<out Any>): String =
        if (args.isEmpty()) text else String.format(java.util.Locale.ROOT, text, *args)

    fun es(id: Int, vararg args: Any): String = format(checkNotNull(folder("values-es")[names[id]]) { "no Spanish text for ${names[id]}" }, args)
    fun en(id: Int, vararg args: Any): String = format(checkNotNull(folder("values")[names[id]]) { "no English text for ${names[id]}" }, args)

    private val pluralNames: Map<Int, String> by lazy { R.plurals::class.java.fields.associate { it.getInt(null) to it.name } }
    private val pluralCache = mutableMapOf<String, Map<String, Map<String, String>>>()
    private fun plurals(folder: String) = pluralCache.getOrPut(folder) {
        root.resolve("main/res/$folder").listFiles { f -> f.extension == "xml" }.orEmpty().flatMap { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.getElementsByTagName("plurals")
            (0 until nodes.length).map { (nodes.item(it) as Element).let { e ->
                val items = e.getElementsByTagName("item")
                e.getAttribute("name") to (0 until items.length).associate { i -> (items.item(i) as Element).let { it.getAttribute("quantity") to unescape(it.textContent) } }
            } }
        }.toMap()
    }

    /**
     * CLDR cardinal rules of the two app languages (what Android's pluralStringResource picks for an integer):
     * Spanish one = 1, many = 1 000 000 multiples (and other numbers with the "c" exponent, not reachable from an Int),
     * other = the rest; English one = 1, other = the rest. A missing quantity falls back to other, as on Android.
     */
    private fun quantity(language: String, n: Int) = when {
        n == 1 -> "one"
        language == "es" && n != 0 && n % 1_000_000 == 0 -> "many"
        else -> "other"
    }

    private fun plural(folder: String, language: String, id: Int, n: Int): String {
        val forms = checkNotNull(plurals(folder)[pluralNames[id]]) { "no $language plural for ${pluralNames[id]}" }
        return format(forms[quantity(language, n)] ?: checkNotNull(forms["other"]), arrayOf(n))
    }

    fun esPlural(id: Int, n: Int): String = plural("values-es", "es", id, n)
    fun enPlural(id: Int, n: Int): String = plural("values", "en", id, n)
}
