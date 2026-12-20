// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.presentation

import android.content.Context
import org.json.JSONObject
import com.glancenative.R
import androidx.annotation.StringRes

/**
 * 19D.1.2: which original icons each category of the HUD editor offers. The relation is data (assets/presentation/hud-icon-groups.json,
 * next to the catalog hud.json), not a rule hidden in the screen. It is a VIEW filter: it never changes which icon a category has
 * assigned, nor the variants, copies or custom icons. An icon may be listed under several categories (the data is a list per
 * category); icons listed nowhere are shown under "General".
 */
internal class HudIconGroups private constructor(private val byCategory: Map<HudCategory, List<String>>) {
    val isEmpty get() = byCategory.isEmpty()

    /** The icons [category] offers, in the order of the data file, limited to the icons that exist in [catalog]. */
    fun offered(category: HudCategory, catalog: Set<String>): List<String> = byCategory[category].orEmpty().filter { it in catalog }

    fun belongs(icon: String, category: HudCategory) = icon in byCategory[category].orEmpty()

    /** The whole catalog, grouped: each icon under the first category that lists it; the ones no category lists go under General. */
    fun grouped(catalog: Set<String>): List<Pair<Int, List<String>>> {
        val placed = mutableSetOf<String>()
        val groups = notificationCategories.mapNotNull { category ->
            offered(category, catalog).filter { placed.add(it) }.takeIf { it.isNotEmpty() }?.let { category.title to it }
        }
        val rest = (catalog - placed).sorted()
        return if (rest.isEmpty()) groups else groups + (GENERAL_GROUP to rest)
    }

    companion object {
        val GENERAL_GROUP = R.string.hud_cat_general
        val NONE = HudIconGroups(emptyMap())

        /** [lists]: category name (a [HudCategory] name) to the icons it offers. */
        fun of(lists: Map<String, List<String>>) = HudIconGroups(lists.entries.associate { HudCategory.valueOf(it.key) to it.value })

        fun parse(json: JSONObject): HudIconGroups {
            val categories = json.getJSONObject("categories")
            return of(categories.keys().asSequence().associateWith { name ->
                val list = categories.getJSONArray(name)
                List(list.length()) { list.getString(it) }
            })
        }

        @Volatile private var cached: HudIconGroups? = null
        fun load(context: Context): HudIconGroups = cached ?: synchronized(this) {
            cached ?: context.assets.open("presentation/hud-icon-groups.json").bufferedReader()
                .use { parse(JSONObject(it.readText())) }.also { cached = it }
        }
    }
}

/**
 * 19D.1.3: the view state of the "Icono original" menu. Every transition is local to the screen: opening, closing and swapping
 * the list never write preferences or copies (only the editor's Save does, through HudDesignStore). Choosing an icon closes
 * the menu and returns it to the category's filtered view, where [iconChoices] lists the chosen icon, marked if foreign.
 */
internal data class IconMenuState(val expanded: Boolean = false, val showAll: Boolean = false) {
    fun opened() = copy(expanded = true)
    fun dismissed() = copy(expanded = false)
    fun showingAll(all: Boolean) = copy(showAll = all)
    fun picked() = IconMenuState()
}

/** One row of the "Icono original" menu. */
internal sealed interface IconChoice {
    data class Heading(@StringRes val title: Int) : IconChoice
    /** [foreign]: the icon is not one of the category's own; it is shown because it is selected or assigned there. */
    data class Icon(val key: String, val foreign: Boolean = false) : IconChoice
    data object ShowAll : IconChoice
    data class OnlyCategory(@StringRes val title: Int) : IconChoice
}

/**
 * What the menu lists. [selected] and [assigned] (bases with an applied icon in this category) are always offered, marked as
 * foreign when the category does not list them, so a view filter can never hide what is in use.
 * [custom]: a user filter has no icon set of its own, so it sees the whole catalog, grouped.
 */
internal fun iconChoices(groups: HudIconGroups, catalog: Set<String>, category: HudCategory, selected: String,
    assigned: Collection<String>, showAll: Boolean, custom: Boolean): List<IconChoice> {
    fun full() = groups.grouped(catalog).flatMap { (title, icons) -> listOf(IconChoice.Heading(title)) + icons.map { IconChoice.Icon(it) } }
    if (custom || groups.isEmpty) return full()
    if (showAll) return listOf(IconChoice.OnlyCategory(category.title)) + full()
    val own = groups.offered(category, catalog)
    val foreign = (listOf(selected) + assigned.sorted()).filter { it in catalog && it !in own }.distinct()
    return own.map { IconChoice.Icon(it) } + foreign.map { IconChoice.Icon(it, foreign = true) } + IconChoice.ShowAll
}

/**
 * The base icon a category opens on: the one with an applied icon in this category (the default one when it has it), otherwise
 * the category's own default. Read-only.
 */
internal fun HudLibrary.assignedBase(category: HudCategory): String {
    val bases = assignedBases(category)
    return if (category.icon in bases || bases.isEmpty()) category.icon else bases.sorted().first()
}

internal fun HudLibrary.assignedBases(category: HudCategory): List<String> =
    icons.keys.filter { it.startsWith("${category.name}/") }.map { it.substringAfter('/') }
