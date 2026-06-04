package de.sync.app.server.graph

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.InjectMocks
import org.mockito.Mock
import org.mockito.junit.jupiter.MockitoExtension
import org.mockito.kotlin.whenever
import java.util.*

/**
 * Unit tests for LegacyContactProjectionMapper service component.
 * Tests the conversion logic from LegacyContactProjectionNode to ContactProjection.
 * External Neo4j repository is mocked — we test the service logic, not the DB.
 */
@ExtendWith(MockitoExtension::class)
class ContactProjectionRepositoryTest {
    
    @Mock
    private lateinit var projectionRepo: ContactProjectionRepository
    
    @InjectMocks
    private lateinit var repository: LegacyContactProjectionMapper
    
    @Test
    fun `sollte leere Liste zurückgeben wenn keine lookupKeys gegeben`() {
        val result = repository.findAllActiveByAccountNameAndLookupKeyIn("test-account", emptyList())
        assertThat(result).isEmpty()
    }
    
    @Test
    fun `sollte leere Liste zurückgeben wenn kein Kontakt mit den lookupKeys existiert`() {
        whenever(projectionRepo.findAllActiveByAccountNameAndLookupKeyIn("test-account", listOf("unknown-key")))
            .thenReturn(emptyList())
        
        val result = repository.findAllActiveByAccountNameAndLookupKeyIn("test-account", listOf("unknown-key"))
        assertThat(result).isEmpty()
    }
    
    @Test
    fun `sollte nur aktive nicht gelöschte Kontakte zurückgeben`() {
        val accountName = "test-account"
        val lookupKey = "contact-1"
        val syncId = UUID.randomUUID().toString()
        
        // Gelöschter Kontakt
        val deletedNode = LegacyContactProjectionNode(
            projectionVersionId = UUID.randomUUID().toString(),
            syncId = syncId,
            lookupKey = lookupKey,
            accountName = accountName,
            deletedAt = System.currentTimeMillis()
        )
        
        whenever(projectionRepo.findAllActiveByAccountNameAndLookupKeyIn(accountName, listOf(lookupKey)))
            .thenReturn(listOf(deletedNode))
        
        val result = repository.findAllActiveByAccountNameAndLookupKeyIn(accountName, listOf(lookupKey))
        assertThat(result).isEmpty()
    }
    
    @Test
    fun `sollte nur Kontakte des angegebenen Accounts zurückgeben`() {
        val accountName1 = "account-1"
        val accountName2 = "account-2"
        val lookupKey = "shared-key"
        val syncId1 = UUID.randomUUID().toString()
        val syncId2 = UUID.randomUUID().toString()
        
        val node1 = LegacyContactProjectionNode(
            projectionVersionId = UUID.randomUUID().toString(),
            syncId = syncId1,
            lookupKey = lookupKey,
            accountName = accountName1,
            deletedAt = null
        )
        
        val node2 = LegacyContactProjectionNode(
            projectionVersionId = UUID.randomUUID().toString(),
            syncId = syncId2,
            lookupKey = lookupKey,
            accountName = accountName2,
            deletedAt = null
        )
        
        whenever(projectionRepo.findAllActiveByAccountNameAndLookupKeyIn(accountName1, listOf(lookupKey)))
            .thenReturn(listOf(node1))
        
        whenever(projectionRepo.findAllActiveByAccountNameAndLookupKeyIn(accountName2, listOf(lookupKey)))
            .thenReturn(listOf(node2))
        
        val result1 = repository.findAllActiveByAccountNameAndLookupKeyIn(accountName1, listOf(lookupKey))
        assertThat(result1).hasSize(1)
        assertThat(result1[0].accountName).isEqualTo(accountName1)
        
        val result2 = repository.findAllActiveByAccountNameAndLookupKeyIn(accountName2, listOf(lookupKey))
        assertThat(result2).hasSize(1)
        assertThat(result2[0].accountName).isEqualTo(accountName2)
    }
    
    @Test
    fun `sollte mehrere Kontakte mit unterschiedlichen lookupKeys zurückgeben`() {
        val accountName = "test-account"
        val lookupKey1 = "contact-1"
        val lookupKey2 = "contact-2"
        val lookupKey3 = "contact-3"
        val syncId1 = UUID.randomUUID().toString()
        val syncId2 = UUID.randomUUID().toString()
        val syncId3 = UUID.randomUUID().toString()
        
        val node1 = LegacyContactProjectionNode(
            projectionVersionId = UUID.randomUUID().toString(),
            syncId = syncId1,
            lookupKey = lookupKey1,
            accountName = accountName,
            deletedAt = null
        )
        
        val node2 = LegacyContactProjectionNode(
            projectionVersionId = UUID.randomUUID().toString(),
            syncId = syncId2,
            lookupKey = lookupKey2,
            accountName = accountName,
            deletedAt = null
        )
        
        val node3 = LegacyContactProjectionNode(
            projectionVersionId = UUID.randomUUID().toString(),
            syncId = syncId3,
            lookupKey = lookupKey3,
            accountName = accountName,
            deletedAt = null
        )
        
        whenever(projectionRepo.findAllActiveByAccountNameAndLookupKeyIn(
            accountName,
            listOf(lookupKey1, lookupKey2, lookupKey3)
        )).thenReturn(listOf(node1, node2, node3))
        
        val result = repository.findAllActiveByAccountNameAndLookupKeyIn(
            accountName,
            listOf(lookupKey1, lookupKey2, lookupKey3)
        )
        assertThat(result).hasSize(3)
        assertThat(result.map { it.lookupKey }).containsExactlyInAnyOrder(lookupKey1, lookupKey2, lookupKey3)
    }
    
    @Test
    fun `sollte alle gefundenen Kontakte als ContactProjection In-Memory zurückgeben`() {
        val accountName = "test-account"
        val lookupKey = "contact-1"
        val syncId = UUID.randomUUID().toString()
        val displayName = "Test Contact"
        
        val node = LegacyContactProjectionNode(
            projectionVersionId = UUID.randomUUID().toString(),
            syncId = syncId,
            lookupKey = lookupKey,
            accountName = accountName,
            deletedAt = null,
            displayName = displayName
        )
        
        whenever(projectionRepo.findAllActiveByAccountNameAndLookupKeyIn(accountName, listOf(lookupKey)))
            .thenReturn(listOf(node))
        
        val result = repository.findAllActiveByAccountNameAndLookupKeyIn(accountName, listOf(lookupKey))
        
        assertThat(result).hasSize(1)
        assertThat(result[0]).isInstanceOf(ContactProjection::class.java)
        assertThat(result[0].accountName).isEqualTo(accountName)
        assertThat(result[0].syncId).isEqualTo(syncId)
        assertThat(result[0].lookupKey).isEqualTo(lookupKey)
        assertThat(result[0].displayName).isEqualTo(displayName)
    }
}
