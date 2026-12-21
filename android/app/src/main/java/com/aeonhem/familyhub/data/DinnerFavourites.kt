package com.aeonhem.familyhub.data

import org.json.JSONObject

/** The family's dinner favourites, plus the grocery items behind each meal (keyed by meal name). */
data class DinnerFavourites(val favourites: List<String>, val ingredients: Map<String, List<String>>)

/** Dinner favourites, through the family server. Uses the parents' token. Call off the main thread. */
class DinnerFavouritesClient(private val base: String = FAMILY_SERVER) {

    fun list(token: String): DinnerFavourites = parse(JSONObject(call("GET", "/api/dinner/favourites", token, null)))

    fun add(token: String, meal: String): DinnerFavourites =
        parse(JSONObject(call("POST", "/api/dinner/favourites", token, JSONObject().put("add", meal))))

    private fun call(method: String, path: String, token: String?, body: JSONObject?) =
        callFamilyServer(method, path, token, body, "Dinner favourites", base)

    companion object {
        fun parse(json: JSONObject): DinnerFavourites {
            val arr = json.optJSONArray("favourites")
            val favourites = (0 until (arr?.length() ?: 0)).map { arr!!.getString(it) }
            val ing = json.optJSONObject("ingredients")
            val ingredients = ing?.keys()?.asSequence()?.associateWith { meal ->
                val items = ing.optJSONArray(meal)
                (0 until (items?.length() ?: 0)).map { items!!.getString(it) }
            } ?: emptyMap()
            return DinnerFavourites(favourites, ingredients)
        }
    }
}
