// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 19E.2, case E: every plural with 0, 1, 2 and one million. Spanish must read exactly as the 0.9.3 Kotlin expressions did
 * (copied below, slips included: «1 páginas fijadas activas», «1 filtros seleccionados»); English must agree in number.
 */
class PluralsTest {
    private val counts = listOf(0, 1, 2, 1_000_000)

    private fun check(id: Int, spanish093: (Int) -> String, english: (Int) -> String) = counts.forEach { n ->
        assertEquals("es n=$n", spanish093(n), TestStrings.esPlural(id, n))
        assertEquals("en n=$n", english(n), TestStrings.enPlural(id, n))
    }

    @Test fun homeApps() {
        check(R.plurals.home_apps_configured, { if (it == 1) "1 configurada" else "$it configuradas" }, { "$it set up" })
        check(R.plurals.home_apps_pinned, { if (it == 1) "1 fijada" else "$it fijadas" }, { "$it pinned" })
    }

    @Test fun sessionPagesKeepTheSpanishOf093() =
        check(R.plurals.session_pages, { "$it páginas fijadas activas" }, { if (it == 1) "1 active pinned page" else "$it active pinned pages" })

    @Test fun contextFiltersKeepTheSpanishOf093() =
        check(R.plurals.context_selected, { "$it filtros seleccionados" }, { if (it == 1) "1 filter selected" else "$it filters selected" })

    @Test fun rules() {
        check(R.plurals.rules_count, { if (it == 1) "1 regla" else "$it reglas" }, { if (it == 1) "1 rule" else "$it rules" })
        check(R.plurals.rules_yours, { if (it == 1) "1 regla tuya" else "$it reglas tuyas" }, { if (it == 1) "1 rule of yours" else "$it rules of yours" })
        check(R.plurals.rules_matches, { if (it == 1) "1 coincidencia" else "$it coincidencias" }, { if (it == 1) "1 match" else "$it matches" })
    }
}
