package com.aeonhem.familyhub.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DinnerFavouritesTest {
    @Test
    fun parsesFavouritesAndIngredients() {
        // The shape web/server.py sends from /api/dinner/favourites.
        val json = JSONObject(
            """{"favourites": ["Tacos", "Fried rice"],
                "ingredients": {"Tacos": ["Taco shells", "Beef mince"], "Fried rice": ["Rice", "Eggs"]}}""",
        )
        val got = DinnerFavouritesClient.parse(json)
        assertEquals(listOf("Tacos", "Fried rice"), got.favourites)
        assertEquals(listOf("Taco shells", "Beef mince"), got.ingredients["Tacos"])
        assertEquals(listOf("Rice", "Eggs"), got.ingredients["Fried rice"])
    }

    @Test
    fun missingIngredientsMeansNone() {
        val got = DinnerFavouritesClient.parse(JSONObject("""{"favourites": ["Tacos"]}"""))
        assertEquals(listOf("Tacos"), got.favourites)
        assertTrue(got.ingredients.isEmpty())
    }
}
