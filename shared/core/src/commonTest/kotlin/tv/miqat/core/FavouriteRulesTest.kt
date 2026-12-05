package tv.miqat.core

import kotlin.test.*

class FavouriteRulesTest {
    private val available = Array(10) { index -> "app" + index }
    private val order = available.copyOfRange(0, 6)

    @Test fun visibleRowsKeepSavedOrderAndRespectBothLayouts() {
        for (count in FavouriteRules.MIN..FavouriteRules.MAX) {
            assertEquals(count, FavouriteRules.visibleCount(count, false))
            assertEquals((count + 1) / 2, FavouriteRules.columns(count, false))
            assertEquals(4, FavouriteRules.visibleCount(count, true))
            assertEquals(4, FavouriteRules.columns(count, true))
        }
        assertEquals(1, FavouriteRules.columns(0, false))
        assertTrue(FavouriteRules.valid(order, available))
        assertFalse(FavouriteRules.valid(arrayOf("app0", "app1", "app2", "app0"), available))
        assertFalse(FavouriteRules.valid(arrayOf("app0", "app1", "app2", "unknown"), available))
        assertFalse(FavouriteRules.valid(available, available))
    }

    @Test fun editsAndOfferedActionsRespectBounds() {
        assertContentEquals(arrayOf("favourites.remove", "favourites.move-later", "favourites.cancel"), FavouriteRules.actions(order, "app0"))
        assertContentEquals(arrayOf("favourites.add", "favourites.replace", "favourites.cancel"), FavouriteRules.actions(order, "app9"))
        assertFalse("favourites.remove" in FavouriteRules.actions(order.copyOfRange(0, 4), "app0"))
        assertFalse("favourites.add" in FavouriteRules.actions(available.copyOfRange(0, 9), "app9"))
        assertContentEquals(order + "app6", FavouriteRules.edit(order, "app6", "favourites.add", -1))
        assertContentEquals(arrayOf("app0", "app2", "app3", "app4", "app5"), FavouriteRules.edit(order, "app1", "favourites.remove", -1))
        assertContentEquals(arrayOf("app1", "app0", "app2", "app3", "app4", "app5"), FavouriteRules.edit(order, "app1", "favourites.move-earlier", -1))
        assertContentEquals(arrayOf("app1", "app0", "app2", "app3", "app4", "app5"), FavouriteRules.edit(order, "app0", "favourites.move-later", -1))
        assertContentEquals(arrayOf("app0", "app1", "app9", "app3", "app4", "app5"), FavouriteRules.edit(order, "app9", "favourites.replace", 2))
        assertContentEquals(available.copyOfRange(0, 6), order)
        assertFailsWith<IllegalArgumentException> { FavouriteRules.edit(order, "app0", "favourites.move-earlier", -1) }
        assertFailsWith<IllegalArgumentException> { FavouriteRules.edit(order, "app9", "favourites.replace", 6) }
        assertFailsWith<IllegalArgumentException> { FavouriteRules.edit(order, "app9", "favourites.cancel", -1) }
    }
}
