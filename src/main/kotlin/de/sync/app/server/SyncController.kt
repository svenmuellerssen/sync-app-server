package de.sync.app.server

import de.sync.app.server.dto.AppointmentManifest
import de.sync.app.server.dto.ContactManifest
import de.sync.app.server.dto.ManifestRequest
import de.sync.app.server.dto.ManifestResponse
import de.sync.app.server.graph.ContactEventService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class CleanupOnceResponse(val executed: Boolean)

/**
 * SyncController – Event-Sourced Version
 * 
 * Replaces legacy Node-based manifest generation with Event-Sourced implementation.
 * Maintains identical sync protocol contract for backward compatibility.
 * 
 * Endpoints:
 * - POST /sync/manifest: Build sync manifest (contacts + appointments)
 * - POST /sync/cleanup-once: Clean old data on initial sync
 */
@RestController
@RequestMapping("/sync")
class SyncController(
    private val contactEventService: ContactEventService,
    private val appointmentSyncService: AppointmentSyncService,
) {

    @Transactional
    @PostMapping("/manifest")
    fun manifest(
        @RequestHeader("X-Sync-Token") token: String,
        @RequestBody request: ManifestRequest,
        req: HttpServletRequest,
    ): ResponseEntity<ManifestResponse> {
        val accountName = req.getAttribute("accountName") as String
        val emptyContacts = ContactManifest(emptyList(), emptyList(), emptyList())
        val emptyAppointments = AppointmentManifest(emptyList(), emptyList(), emptyList())

        val contactManifest = if (request.type == "contacts" || request.type == "all")
            buildContactManifest(request, accountName) else emptyContacts
        val appointmentManifest = if (request.type == "appointments" || request.type == "all") {
            val manifest = appointmentSyncService.buildManifest(request, accountName)
            // Process batch uploads after building manifest to emit events
            appointmentSyncService.processUploadBatch(request.appointments, accountName)
            manifest
        } else emptyAppointments

        return ResponseEntity.ok(ManifestResponse(contactManifest, appointmentManifest))
    }

    @Transactional
    @PostMapping("/cleanup-once")
    fun cleanupOnce(
        @RequestHeader("X-Sync-Token") token: String,
        req: HttpServletRequest,
    ): ResponseEntity<CleanupOnceResponse> {
        val accountName = req.getAttribute("accountName") as String
        if (contactEventService.isCleanupExecuted(accountName)) {
            return ResponseEntity.ok(CleanupOnceResponse(executed = false))
        }

        contactEventService.deleteAllForAccount(accountName)
        appointmentSyncService.deleteAllByAccountName(accountName)
        appointmentSyncService.invalidateCache(accountName)
        contactEventService.markCleanupExecuted(accountName, System.currentTimeMillis())
        return ResponseEntity.ok(CleanupOnceResponse(executed = true))
    }

    private fun buildContactManifest(request: ManifestRequest, accountName: String): ContactManifest {
        val localMap = request.contacts.associateBy { it.syncId }
        val serverNodes = contactEventService.findAllActiveByAccountName(accountName)
        val serverMap = serverNodes.associateBy { it.syncId }

        val localSyncIds = localMap.keys.toList()
        val tombstoneSyncIds = if (localSyncIds.isEmpty()) emptySet()
            else contactEventService.findAllTombstonedByAccountNameAndSyncIdIn(accountName, localSyncIds)
                .map { it.syncId }.toSet()

        val missingOnPhone = serverMap.keys - localMap.keys
        val toDownload = if (missingOnPhone.isEmpty()) emptyList()
            else contactEventService.getContactEventStreamsForManifest(accountName, missingOnPhone)
        
        val toUpload = ((localMap.keys - serverMap.keys - tombstoneSyncIds) + serverNodes.filter { node ->
            val local = localMap[node.syncId]
            local != null && local.lastUpdatedAt > node.lastEventAt
        }.map { it.syncId }).toList()
        
        val toUpdateSyncIds = serverNodes.filter { node ->
            val local = localMap[node.syncId]
            local != null && node.lastEventAt > local.lastUpdatedAt
        }.map { it.syncId }.toSet()
        val toUpdate = if (toUpdateSyncIds.isEmpty()) emptyList()
            else contactEventService.getContactEventStreamsForManifest(accountName, toUpdateSyncIds)

        return ContactManifest(
            toUpload = toUpload,
            toDownload = toDownload,
            toUpdate = toUpdate,
            toDeleteLocally = tombstoneSyncIds.toList(),
        )
    }
}
