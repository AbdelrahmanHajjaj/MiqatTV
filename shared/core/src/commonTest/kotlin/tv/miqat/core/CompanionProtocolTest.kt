package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals

class CompanionProtocolTest {
    @Test fun requestsUseTheDeclaredVersionAndKeepTheLegacyReadRoute() {
        with(CompanionProtocol) {
            assertEquals(1, requestVersion(1, null, false))
            assertEquals(2, requestVersion(1, "2", true))
            assertEquals(2, requestVersion(2, "2", false))
            assertEquals(0, requestVersion(1, "2", false))
            assertEquals(0, requestVersion(2, null, true))
            assertEquals(0, requestVersion(1, "02", true))
        }
    }
}
