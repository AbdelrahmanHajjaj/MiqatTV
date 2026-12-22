package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeDockTest {
    @Test fun everyDockItemAndHeaderIsReachable() = with(HomeNavigation) {
        for (apps in 0..MAX_APPS) for (recent in 0..MAX_RECENT) for (watch in listOf(false, true)) {
            val first = initial(apps, recent)
            val reached = mutableSetOf(first)
            repeat(NODE_COUNT) {
                for (from in reached.toList()) for (step in listOf(-1, 1)) {
                    reached.add(dockMove(from, apps, recent, watch, first, step, 0))
                    reached.add(dockMove(from, apps, recent, watch, first, 0, step))
                }
            }
            assertTrue(reached.containsAll(dock(apps, recent, watch, false).toList()))
            assertTrue(reached.containsAll(dock(apps, recent, watch, true).toList()))
            assertTrue(LOCATION in reached && INPUTS in reached && NETWORK in reached)
            assertEquals(first, dockMove(NETWORK, apps, recent, watch, first, 0, 1))
        }
    }
}
