package app.moneta.sync.client

import app.moneta.sync.protocol.api.DeviceDto
import app.moneta.sync.protocol.api.DeviceKinds
import app.moneta.sync.protocol.api.FamilyResponse
import app.moneta.sync.protocol.api.MemberDto
import app.moneta.sync.protocol.api.Role
import app.moneta.sync.protocol.api.SyncJson
import kotlinx.serialization.Serializable
import kotlin.test.Test
import kotlin.test.assertEquals

/** The device as apps released before device kinds read it. */
@Serializable
private data class OldDeviceDto(
    val id: String,
    val memberId: String,
    val name: String,
    val createdAt: Long,
    val lastSeenAt: Long? = null,
    val revokedAt: Long? = null,
)

@Serializable
private data class OldFamilyResponse(
    val familyId: String,
    val name: String,
    val members: List<MemberDto>,
    val devices: List<OldDeviceDto>,
    val currentDeviceId: String,
)

class FamilyResponseCompatTest {

    @Test
    fun `WHEN an old app reads a family with a Claude device EXPECT the whole family`() {
        // Prepare
        val member = MemberDto("m1", "Мама", Role.OWNER, createdAt = 10)
        val json = SyncJson.encodeToString(
            FamilyResponse.serializer(),
            FamilyResponse(
                "f", "Семья", listOf(member),
                listOf(DeviceDto("d1", "m1", "Claude", createdAt = 11, kind = DeviceKinds.AI)),
                "d1",
            ),
        )
        val expected = OldFamilyResponse("f", "Семья", listOf(member), listOf(OldDeviceDto("d1", "m1", "Claude", createdAt = 11)), "d1")

        // Do
        val actual = SyncJson.decodeFromString(OldFamilyResponse.serializer(), json)

        // Check
        assertEquals(expected, actual)
    }
}
