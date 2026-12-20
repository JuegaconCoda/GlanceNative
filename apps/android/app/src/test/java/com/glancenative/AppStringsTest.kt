// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Phase 19E.2: every text moved from the Kotlin code to resources.
 * - values/ (English) and values-es/ (Spanish) have the same strings and plurals, with the same placeholders, none empty.
 * - Every key is used somewhere in the app (code, manifest or another resource).
 * - Case A: the Spanish of each moved text is the literal it replaced in the 0.9.3 source, character for character.
 *   test/resources/i18n/es-origin.tsv says which 0.9.3 literal(s) each key came from; inventory-0.9.3.tsv is the full
 *   list of the 0.9.3 literals (generated from 773dc4f, never edited). Kotlin templates ($x, ${…}) become %n$s / %n$d.
 */
class AppStringsTest {
    private val root = File(checkNotNull(System.getProperty("ei.repoRoot")))
    private val app = root.resolve("apps/android/app/src")
    private val fixtures = app.resolve("test/resources/i18n")

    private data class Text(val value: String, val translatable: Boolean)

    /**
     * 19E.3, case K: the HUD editor preview samples now show what the glasses draw (apps/even-hub/test/
     * hud-preview-parity.test.ts checks them), so their Spanish no longer is the 0.9.3 literal; the two captions are new. language_partial now speaks of plugin 0.1.20.
     */
    private val changedIn19e3 = setOf("hud_sample_workout", "hud_sample_rest", "hud_sample_transit", "hud_sample_timer",
        "hud_sample_footer", "hud_sample_caption_navigation", "hud_sample_caption_transit", "hud_sample_clock_24", "hud_sample_clock_12",
        "language_partial")

    /** 19E.4: new texts with no 0.9.3 origin (the exit, roundabout and merge icons, and the editor note about them). */
    private val newIn19e4 = setOf("icon_exit", "icon_roundabout", "icon_merge", "hud_delivery_icons")

    /** 19E.4 (D20): the plugin is called «GlanceNative» in Even Hub, so these texts no longer match their 0.9.3 origin. */
    private val changedIn19e4 = setOf("setup_requirements_why", "trouble_no_plugin_text", "privacy_local_body") // 19E.5: privacy_local_body no longer says the policy is yet to be published

    /** name -> text; plurals as name#quantity. Android escapes are resolved. */
    private fun texts(folder: File): Map<String, Text> {
        val out = linkedMapOf<String, Text>()
        for (file in folder.listFiles { f -> f.extension == "xml" }.orEmpty()) {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.documentElement.childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as? Element ?: continue
                val name = node.getAttribute("name")
                val translatable = node.getAttribute("translatable") != "false"
                when (node.tagName) {
                    "string" -> check(out.put(name, Text(android(node.textContent), translatable)) == null) { "duplicate $name" }
                    "plurals" -> {
                        val items = node.getElementsByTagName("item")
                        for (j in 0 until items.length) {
                            val item = items.item(j) as Element
                            out["$name#${item.getAttribute("quantity")}"] = Text(android(item.textContent), translatable)
                        }
                    }
                }
            }
        }
        return out
    }

    private fun android(raw: String): String {
        var s = raw
        if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s = s.substring(1, s.length - 1)
        val out = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val e = s[i + 1]) {
                    'n' -> out.append('\n'); 't' -> out.append('\t')
                    'u' -> { out.append(s.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }
                    else -> out.append(e)
                }
                i += 2
            } else { out.append(c); i++ }
        }
        return out.toString()
    }

    private val placeholder = Regex("""%(\d+)\$[sd]""")

    /** Skeleton of a resource: placeholders become \u0000, %% becomes %. */
    private fun skeleton(resource: String): String {
        val formatted = placeholder.containsMatchIn(resource)
        val marked = placeholder.replace(resource, "\u0000")
        return if (formatted) marked.replace("%%", "%") else marked
    }

    /** Skeleton of a Kotlin literal body as written in the source: escapes resolved, templates become \u0000. */
    private fun kotlinSkeleton(literal: String): String {
        val out = StringBuilder(); var i = 0
        while (i < literal.length) {
            val c = literal[i]
            when {
                c == '\\' -> {
                    when (val e = literal[i + 1]) {
                        'n' -> out.append('\n'); 't' -> out.append('\t'); 'r' -> out.append('\r')
                        'u' -> { out.append(literal.substring(i + 2, i + 6).toInt(16).toChar()); i += 4 }
                        else -> out.append(e)
                    }
                    i += 2
                }
                c == '$' && i + 1 < literal.length && literal[i + 1] == '{' -> {
                    var depth = 1; var j = i + 2
                    while (depth > 0) { if (literal[j] == '{') depth++ else if (literal[j] == '}') depth--; j++ }
                    out.append('\u0000'); i = j
                }
                c == '$' && i + 1 < literal.length && (literal[i + 1].isLetter() || literal[i + 1] == '_') -> {
                    var j = i + 1
                    while (j < literal.length && (literal[j].isLetterOrDigit() || literal[j] == '_')) j++
                    out.append('\u0000'); i = j
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }

    /** Every source set with resources (the public tree has only main). */
    private val resourceSets = app.listFiles().orEmpty().filter { it.resolve("res").isDirectory }.map { it.name }.sorted()

    @Test fun bothLanguagesHaveTheSameTextsAndPlaceholders() {
        for (set in resourceSets) {
            val res = app.resolve("$set/res")
            if (!res.resolve("values-es").exists()) continue
            val english = texts(res.resolve("values")).filter { it.value.translatable && !it.key.endsWith("app_name") }
            val spanish = texts(res.resolve("values-es")).filterKeys { !it.endsWith("app_name") }
            // Plural quantities follow each language's rules (Spanish has "many"); both need "other".
            assertEquals("$set: same keys", english.keys.map { it.substringBefore('#') }.toSortedSet(), spanish.keys.map { it.substringBefore('#') }.toSortedSet())
            for (plural in english.keys.filter { '#' in it }.map { it.substringBefore('#') }.toSet())
                assertTrue("$set/$plural needs other", "$plural#other" in english && "$plural#other" in spanish)
            for ((key, text) in english) {
                // A quantity only English has (none today) is compared with Spanish "other".
                val other = (spanish[key] ?: spanish.getValue(key.substringBefore('#') + "#other")).value
                assertTrue("$set/$key is empty", text.value.isNotBlank() && other.isNotBlank())
                assertEquals("$set/$key placeholders", placeholder.findAll(text.value).map { it.value }.sorted().toList(),
                    placeholder.findAll(other).map { it.value }.sorted().toList())
            }
        }
    }

    @Test fun everyKeyIsUsed() {
        val sources = resourceSets.flatMap { set -> app.resolve(set).walkTopDown().filter { it.isFile && it.extension in setOf("kt", "xml") }.toList() }
        val corpus = (sources + app.resolveSibling("build.gradle.kts")).joinToString("\n") { it.readText() }
        for (set in resourceSets) {
            val values = app.resolve("$set/res/values")
            if (!values.exists()) continue
            val names = texts(values).keys.map { it.substringBefore('#') }.toSet()
            for (name in names) {
                val used = Regex("""R\.(string|plurals)\.$name\b""").containsMatchIn(corpus) || corpus.contains("@string/$name")
                // Brand names (every *app_name) may be referenced only from the manifest placeholders of build.gradle.kts.
                assertTrue("$set: unused resource $name", used || name.endsWith("app_name"))
            }
        }
    }

    @Test fun spanishIsThe093LiteralCharacterForCharacter() {
        val inventory = fixtures.resolve("inventory-0.9.3.tsv").readLines().drop(1).filter { it.isNotBlank() }
            .map { it.split('\t') }.groupBy({ it[0] }, { it[2].replace("\\t", "\t") })
        val before = fixtures.resolve("keys-before-19e2.txt").readLines().filter { it.isNotBlank() }.toSet()
        val origin = fixtures.resolve("es-origin.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        val spanish = resourceSets.flatMap { set ->
            app.resolve("$set/res/values-es").takeIf { it.exists() }?.let { texts(it).mapValues { e -> e.value.value }.toList() }.orEmpty()
        }.toMap()
        val covered = mutableSetOf<String>()
        // A literal nested in another moved literal of the same file (`${if (x) "a" else "b"}`) is checked through it.
        fun nested(part: String, file: String) = origin.any { other -> other[1] == file && other.drop(2).any { "\"$part\"" in it && inInventory(it, inventory[file].orEmpty()) } }
        for (row in origin) {
            val key = row[0]; val file = row[1]; val parts = row.drop(2)
            if (key in changedIn19e3 || key in changedIn19e4) { covered += key; continue }
            val literals = inventory[file].orEmpty()
            if (parts.first().matches(Regex("""^(zero|one|two|few|many|other)=.*"""))) {
                for (part in parts) {
                    val quantity = part.substringBefore('='); val literal = part.substringAfter('=')
                    assertTrue("$key#$quantity: «$literal» is not a 0.9.3 literal of $file", inInventory(literal, literals) || nested(literal, file) || !visibleLiteral(literal))
                    val text = checkNotNull(spanish["$key#$quantity"]) { "$key#$quantity missing in values-es" }
                    assertEquals("$key#$quantity", kotlinSkeleton(literal), skeleton(text))
                    covered += "$key#$quantity"
                }
            } else {
                for (part in parts) assertTrue("$key: «$part» is not a 0.9.3 literal of $file", inInventory(part, literals) || nested(part, file) || !visibleLiteral(part))
                val text = checkNotNull(spanish[key]) { "$key missing in values-es" }
                assertEquals(key, kotlinSkeleton(parts.joinToString("")), skeleton(text))
                covered += key
            }
        }
        // Only the shared texts of src/main need an origin; other source sets keep their own texts.
        val main = texts(app.resolve("main/res/values-es")).keys
        val uncovered = main.filter { it.substringBefore('#') !in before && it !in covered && it !in changedIn19e3 && it !in newIn19e4 }
        assertEquals("Spanish texts without a 0.9.3 origin", emptyList<String>(), uncovered)
    }

    /**
     * The 19E.1 scanner stops a literal at the first quote inside a nested template (`${x ?: "y"}`), so such a literal
     * is in the inventory cut short: a part matches when it is the inventory line or starts with it (at least 20 chars).
     */
    private fun inInventory(part: String, literals: List<String>) =
        part in literals || literals.any { it.length >= 20 && it.contains("\${") && part.startsWith(it) }

    /** Pieces the 19E.1 counter ignores (punctuation, a lone word in lower case) need not be in its inventory. */
    private fun visibleLiteral(text: String): Boolean {
        val plain = text.replace(Regex("""\$\{[^}]*\}|\$[A-Za-z_][A-Za-z0-9_]*"""), "")
        if (plain.count { it.isLetter() } < 2) return false
        return plain.trim().contains(Regex("""\s""")) || plain.contains(Regex("[áéíóúüñÁÉÍÓÚÜÑ¿¡]")) || plain.trim().firstOrNull()?.isUpperCase() == true
    }
}
