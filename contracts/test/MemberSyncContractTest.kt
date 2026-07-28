package im.hikaru.ruoyi.contracts.app.member

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemberSyncContractTest {
    @Test
    fun resourcesAndOperationsAreStableAndUnambiguous() {
        val resources = listOf(
            MemberAddressSyncContract.RESOURCE,
            MemberProfileSyncContract.RESOURCE,
            MemberSignInSyncContract.RESOURCE,
        )

        assertEquals(resources.size, resources.toSet().size)
        assertTrue(resources.all { it.matches(Regex("[a-z][a-z0-9-]*")) })
        assertEquals(setOf("create", "update", "delete"), MemberAddressSyncContract.OPERATIONS)
        assertEquals(setOf("update"), MemberProfileSyncContract.OPERATIONS)
        assertEquals(setOf("create"), MemberSignInSyncContract.OPERATIONS)
        assertEquals("SIGN_IN_DATE_NOT_CURRENT", MemberSignInSyncContract.ERROR_DATE_NOT_CURRENT)
        assertEquals("SIGN_IN_ALREADY_COMPLETED", MemberSignInSyncContract.ERROR_ALREADY_COMPLETED)
    }
}
