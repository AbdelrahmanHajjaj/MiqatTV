package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeDockTest {
    @Test fun everyDockItemAndHeaderIsReachable() = with(HomeNavigation) {
        for (apps in 0..MAX_APPS) for (watch in listOf(false, true)) {
            val first = initial(apps, 0)
            val reached = mutableSetOf(first)
            repeat(NODE_COUNT) {
                for (from in reached.toList()) for (step in listOf(-1, 1)) {
                    reached.add(dockMove(from, apps, watch, first, step, 0))
                    reached.add(dockMove(from, apps, watch, first, 0, step))
                }
            }
            assertTrue(reached.containsAll(dock(apps, watch).toList()))
            for (item in dock(apps, watch)) {
                assertEquals(item, dockMove(item, apps, watch, first, 0, 1))
            }
            assertTrue(reached.none { it in FIRST_RECENT until ALL_APPS })
            assertTrue(LOCATION in reached && INPUTS in reached && NETWORK in reached)
            assertEquals(first, dockMove(NETWORK, apps, watch, first, 0, 1))
        }
    }
}
