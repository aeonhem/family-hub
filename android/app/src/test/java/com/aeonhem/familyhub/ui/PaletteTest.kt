package com.aeonhem.familyhub.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PaletteTest {
    @Test fun hubStartsWithCinema() =
        assertEquals(Palette.CINEMA, Hub.palette)

    @Test fun missingOrUnknownPreferenceUsesCinema() {
        for (name in listOf(null, "", " ", "unknown", "🎬")) {
            assertEquals(name, Palette.CINEMA, Palette.named(name))
        }
    }

    @Test fun savedPaletteNamesStillResolve() {
        val names = setOf("CINEMA", "TEAL", "OCEAN", "BERRY", "FOREST", "NIGHT")
        assertEquals(names, Palette.entries.map { it.name }.toSet())
        for (name in names) assertEquals(name, Palette.named(name).name)
    }
}
