package de.sync.app.server.booking.controller

import de.sync.app.server.booking.domain.Booking
import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventProjector
import de.sync.app.server.booking.domain.BookingEventRepository
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.booking.dto.BookingRequestDto
import de.sync.app.server.booking.dto.BookingResponseDto
import de.sync.app.server.booking.service.BookingEventService
import de.sync.app.server.booking.service.SlotCalculationService
import de.sync.app.server.booking.service.SlotReservationService
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.SharedCalendarRepository
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Lazy
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

// DTOs for chat and attendees endpoints
data class AddMessageRequest(val content: String?)
data class UpdateMessageRequest(val content: String?)
data class AddAttendeesRequest(
    val attendees: List<AttendeeInput>?
) {
    data class AttendeeInput(
        val contactId: String,
        val displayName: String?
    )
}
data class MessageResponseDto(val messageId: String)
data class MessageDto(val messageId: String, val content: String, val senderName: String, val createdAt: Long, val editedAt: Long?)
data class AttendeeDto(val attendeeId: String, val contactId: String?, val displayName: String)
data class AddAttendeesResponseDto(val saved: List<String>, val filtered: List<String>)
data class SlotDto(val slotId: String, val startTime: Long, val endTime: Long)

@RestController
@RequestMapping("/booking")
@Lazy
class BookingController(
    private val bookingEventService: BookingEventService,
    private val sharedCalendarRepository: SharedCalendarRepository,
    private val sessionRepository: SessionRepository,
    private val bookingEventRepository: BookingEventRepository,
    private val bookingEventProjector: BookingEventProjector,
    private val slotCalculationService: SlotCalculationService,
    private val slotReservationService: SlotReservationService
) {
    private val logger = LoggerFactory.getLogger(BookingController::class.java)

    @PostMapping
    fun createBooking(
        @RequestBody request: BookingRequestDto,
        @RequestHeader("X-Sync-Token", required = false) syncToken: String?,
        httpRequest: HttpServletRequest
    ): ResponseEntity<BookingResponseDto> {
        logger.info("createBooking called with title=${request.title}, startTime=${request.startTime}, endTime=${request.endTime}, sharedCalendarId=${request.sharedCalendarId}")

        if (syncToken.isNullOrEmpty()) {
            logger.warn("Missing X-Sync-Token header")
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }

        val session = sessionRepository.findById(syncToken)
        if (!session.isPresent) {
            logger.warn("Invalid X-Sync-Token: $syncToken")
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }

        if (request.title == null || request.title.isBlank()) {
            logger.warn("Invalid title: ${request.title}")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }
        if (request.startTime == null || request.endTime == null) {
            logger.warn("Missing time window")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }
        if (request.startTime < 0 || request.endTime < 0) {
            logger.warn("Negative time values")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }
        if (request.startTime >= request.endTime) {
            logger.warn("Invalid time range: ${request.startTime} >= ${request.endTime}")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }
        
        // Validate slotId if provided (Phase 4 slot reservation)
        if (!request.slotId.isNullOrEmpty()) {
            val isReserved = slotReservationService.isSlotReserved(request.slotId)
            if (!isReserved) {
                logger.warn("Slot ${request.slotId} is not reserved or has expired")
                return ResponseEntity(HttpStatus.BAD_REQUEST)
            }
        }
        
        if (request.sharedCalendarId.isNullOrEmpty()) {
            logger.warn("Missing sharedCalendarId")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        try {
            UUID.fromString(request.sharedCalendarId)
        } catch (_: IllegalArgumentException) {
            logger.warn("Invalid UUID format: ${request.sharedCalendarId}")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        val calendar = sharedCalendarRepository.findByCalendarId(request.sharedCalendarId)
            ?: run {
                logger.warn("Calendar not found or soft-deleted: ${request.sharedCalendarId}")
                return ResponseEntity(HttpStatus.NOT_FOUND)
            }

        val accountName = session.get().accountName
        val isOwner = calendar.createdBy == accountName
        if (!isOwner) {
            logger.warn("Account $accountName is not the owner of calendar ${request.sharedCalendarId}")
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }

        val overlappingBookings = bookingEventRepository.findOverlappingBookings(
            request.sharedCalendarId,
            request.startTime,
            request.endTime
        )
        if (overlappingBookings.isNotEmpty()) {
            logger.warn("Overlapping booking detected for calendar ${request.sharedCalendarId} in time range ${request.startTime}-${request.endTime}")
            return ResponseEntity(HttpStatus.CONFLICT)
        }

        val event = bookingEventService.addBooking(
            title = request.title,
            accountName = accountName,
            startTime = request.startTime,
            endTime = request.endTime,
            sharedCalendarId = request.sharedCalendarId,
            description = request.description,
            locationName = request.locationName
        ) ?: run {
            logger.warn("bookingEventService.addBooking returned null")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        httpRequest.setAttribute("accountName", accountName)
        logger.info("Successfully created booking with bookingId=${event.bookingId}")
        
        // Remove slot reservation if provided
        if (!request.slotId.isNullOrEmpty()) {
            slotReservationService.removeReservation(request.slotId)
            logger.info("Removed slot reservation for slotId=${request.slotId}")
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(BookingResponseDto(event.bookingId))
    }

    @GetMapping
    @Transactional(readOnly = true)
    fun getBookings(
        @RequestHeader("X-Sync-Token", required = false) syncToken: String?,
        request: HttpServletRequest
    ): ResponseEntity<List<BookingEvent>> {
        val accountName = request.getAttribute("accountName") as? String
            ?: return ResponseEntity(HttpStatus.FORBIDDEN)

        val events = bookingEventRepository.findByAccountName(accountName)
        return ResponseEntity.ok(events)
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    fun getBooking(
        @PathVariable id: String,
        @RequestHeader("X-Sync-Token", required = false) syncToken: String?,
        request: HttpServletRequest
    ): ResponseEntity<Booking> {
        val accountName = request.getAttribute("accountName") as? String
            ?: return ResponseEntity(HttpStatus.FORBIDDEN)

        // Event-sourced booking IDs are UUID strings; reject non-UUID IDs (e.g., legacy Neo4j Long IDs)
        try { UUID.fromString(id) } catch (e: IllegalArgumentException) { return ResponseEntity(HttpStatus.NOT_FOUND) }

        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity(HttpStatus.NOT_FOUND)

        val lastEvent = events.maxByOrNull { it.timestamp }
        if (lastEvent?.type == BookingEventType.BOOKING_DELETED) {
            return ResponseEntity(HttpStatus.NOT_FOUND)
        }

        val createdEvent = events.firstOrNull { it.type == BookingEventType.BOOKING_CREATED }
            ?: return ResponseEntity(HttpStatus.NOT_FOUND)
        if (createdEvent.accountName != accountName) {
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }

        createdEvent.sharedCalendarId
            ?.let(sharedCalendarRepository::findAnyByCalendarId)
            ?.takeIf { it.deletedAt != null }
            ?.let { return ResponseEntity(HttpStatus.NOT_FOUND) }

        val booking = try {
            bookingEventProjector.projectFromEvents(events)
        } catch (e: Exception) {
            logger.error("Failed to project booking $id", e)
            return ResponseEntity(HttpStatus.INTERNAL_SERVER_ERROR)
        }

        return ResponseEntity.ok(booking)
    }

    @DeleteMapping("/{id}")
    fun deleteBooking(
        @PathVariable id: String,
        @RequestHeader("X-Sync-Token", required = false) syncToken: String?,
        request: HttpServletRequest
    ): ResponseEntity<Void> {
        val accountName = request.getAttribute("accountName") as? String
            ?: return ResponseEntity(HttpStatus.FORBIDDEN)

        val events = bookingEventRepository.findByBookingId(id)
        val createdEvent = events.firstOrNull { it.type == BookingEventType.BOOKING_CREATED }
            ?: return ResponseEntity(HttpStatus.NOT_FOUND)

        if (events.any { it.type == BookingEventType.BOOKING_DELETED }) {
            return ResponseEntity(HttpStatus.NOT_FOUND)
        }

        if (createdEvent.accountName != accountName) {
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }

        bookingEventRepository.save(
            BookingEvent(
                bookingId = id,
                eventType = BookingEventType.BOOKING_DELETED.toString(),
                accountName = accountName,
                timestamp = System.currentTimeMillis()
            )
        )

        return ResponseEntity(HttpStatus.NO_CONTENT)
    }

    @PutMapping("/{id}")
    fun updateBooking(
        @PathVariable id: String,
        @RequestBody request: BookingRequestDto,
        @RequestHeader("X-Sync-Token", required = false) syncToken: String?,
        httpRequest: HttpServletRequest
    ): ResponseEntity<BookingResponseDto> {
        val accountName = httpRequest.getAttribute("accountName") as? String
            ?: return ResponseEntity(HttpStatus.FORBIDDEN)

        if (request.title == null || request.title.isBlank()) return ResponseEntity(HttpStatus.BAD_REQUEST)
        if (request.startTime == null || request.endTime == null) return ResponseEntity(HttpStatus.BAD_REQUEST)
        if (request.startTime < 0 || request.endTime < 0) return ResponseEntity(HttpStatus.BAD_REQUEST)
        if (request.startTime >= request.endTime) return ResponseEntity(HttpStatus.BAD_REQUEST)
        if (request.sharedCalendarId.isNullOrEmpty()) return ResponseEntity(HttpStatus.BAD_REQUEST)
        try {
            UUID.fromString(request.sharedCalendarId)
        } catch (_: IllegalArgumentException) {
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        val calendar = sharedCalendarRepository.findByCalendarId(request.sharedCalendarId)
            ?: return ResponseEntity(HttpStatus.NOT_FOUND)

        val events = bookingEventRepository.findByBookingId(id)
        val createdEvent = events.firstOrNull { it.type == BookingEventType.BOOKING_CREATED }
            ?: return ResponseEntity(HttpStatus.NOT_FOUND)

        if (events.any { it.type == BookingEventType.BOOKING_DELETED }) {
            return ResponseEntity(HttpStatus.NOT_FOUND)
        }

        if (createdEvent.accountName != accountName) {
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }

        val isOwner = calendar.createdBy == accountName
        if (!isOwner) {
            logger.warn("Account $accountName is not the owner of calendar ${request.sharedCalendarId}")
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }

        val overlapping = bookingEventRepository.findOverlappingBookingsExcluding(
            request.sharedCalendarId,
            request.startTime,
            request.endTime,
            id
        )
        if (overlapping.isNotEmpty()) return ResponseEntity(HttpStatus.CONFLICT)

        bookingEventRepository.save(
            BookingEvent(
                bookingId = id,
                eventType = BookingEventType.BOOKING_UPDATED.toString(),
                accountName = accountName,
                sharedCalendarId = request.sharedCalendarId,
                timestamp = System.currentTimeMillis(),
                title = request.title,
                startTime = request.startTime,
                endTime = request.endTime,
                description = request.description,
                locationName = request.locationName
            )
        )

        return ResponseEntity.ok(BookingResponseDto(id))
    }

    // ── Helper ────────────────────────────────────────────────────────────────

    private fun resolveAccount(token: String): String? =
        sessionRepository.findById(token).map { it.accountName }.orElse(null)

    private fun getBookingOwner(bookingId: String): String? =
        bookingEventRepository.findByBookingId(bookingId)
            .firstOrNull { it.eventType == BookingEventType.BOOKING_CREATED.toString() }
            ?.accountName

    private fun isAccessible(calendarId: String?, accountName: String): Boolean =
        calendarId != null && sharedCalendarRepository.countAccessibleByAccount(calendarId, accountName) > 0

    // ── POST /{id}/chat ───────────────────────────────────────────────────────

    @PostMapping("/{id}/chat")
    fun addMessage(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String,
        @RequestBody request: AddMessageRequest
    ): ResponseEntity<MessageResponseDto> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        val isOwner = accountName == owner
        val isMember = isAccessible(booking.sharedCalendarId, accountName)
        if (!isOwner && !isMember) return ResponseEntity.status(403).build()
        if (request.content.isNullOrBlank()) return ResponseEntity.status(400).build()
        val messageId = UUID.randomUUID().toString()
        bookingEventRepository.save(
            BookingEvent(
                bookingId = id,
                eventType = BookingEventType.MESSAGE_ADDED.toString(),
                timestamp = System.currentTimeMillis(),
                messageId = messageId,
                content = request.content,
                senderName = accountName,
                createdAt = System.currentTimeMillis()
            )
        )
        return ResponseEntity.status(201).body(MessageResponseDto(messageId))
    }

    // ── GET /{id}/chat ────────────────────────────────────────────────────────

    @GetMapping("/{id}/chat")
    @Transactional(readOnly = true)
    fun getMessages(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String
    ): ResponseEntity<List<MessageDto>> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        val isOwner = accountName == owner
        val isMember = isAccessible(booking.sharedCalendarId, accountName)
        if (!isOwner && !isMember) return ResponseEntity.status(403).build()
        val dtos = booking.messages.map {
            MessageDto(it.messageId, it.content, it.senderName, it.createdAt, it.editedAt)
        }
        return ResponseEntity.ok(dtos)
    }

    // ── PUT /{id}/chat/{messageId} ────────────────────────────────────────────

    @PutMapping("/{id}/chat/{messageId}")
    fun updateMessage(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String,
        @PathVariable messageId: String,
        @RequestBody request: UpdateMessageRequest
    ): ResponseEntity<MessageResponseDto> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val msg = booking.messages.find { it.messageId == messageId }
            ?: return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        val isSender = accountName == msg.senderName
        val isOwner = accountName == owner
        if (!isSender && !isOwner) return ResponseEntity.status(403).build()
        if (request.content.isNullOrBlank()) return ResponseEntity.status(400).build()
        bookingEventRepository.save(
            BookingEvent(
                bookingId = id,
                eventType = BookingEventType.MESSAGE_EDITED.toString(),
                timestamp = System.currentTimeMillis(),
                messageId = messageId,
                content = request.content,
                editedAt = System.currentTimeMillis()
            )
        )
        return ResponseEntity.ok(MessageResponseDto(messageId))
    }

    // ── DELETE /{id}/chat/{messageId} ─────────────────────────────────────────

    @DeleteMapping("/{id}/chat/{messageId}")
    fun deleteMessage(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String,
        @PathVariable messageId: String
    ): ResponseEntity<Void> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val msg = booking.messages.find { it.messageId == messageId }
            ?: return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        val isSender = accountName == msg.senderName
        val isOwner = accountName == owner
        if (!isSender && !isOwner) return ResponseEntity.status(403).build()
        bookingEventRepository.save(
            BookingEvent(
                bookingId = id,
                eventType = BookingEventType.MESSAGE_DELETED.toString(),
                timestamp = System.currentTimeMillis(),
                messageId = messageId
            )
        )
        return ResponseEntity.noContent().build()
    }

    // ── POST /{id}/attendees ───────────────────────────────────────────────────

    @PostMapping("/{id}/attendees")
    fun addAttendees(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String,
        @RequestBody request: AddAttendeesRequest
    ): ResponseEntity<AddAttendeesResponseDto> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        if (accountName != owner) return ResponseEntity.status(403).build()
        if (request.attendees == null) return ResponseEntity.status(400).build()
        
        val existingContactIds = booking.attendees.mapNotNull { it.contactId }.toSet()
        val saved = mutableListOf<String>()
        val filtered = mutableListOf<String>()
        
        for (attendee in request.attendees.distinctBy { it.contactId }) {
            if (existingContactIds.contains(attendee.contactId)) {
                filtered.add(attendee.contactId)
                continue
            }
            val attendeeId = UUID.randomUUID().toString()
            
            val savedEvent = bookingEventRepository.save(
                BookingEvent(
                    bookingId = id,
                    eventType = BookingEventType.ATTENDEE_CREATED.toString(),
                    timestamp = System.currentTimeMillis(),
                    inviteeId = attendeeId,
                    contactId = attendee.contactId,
                    displayName = attendee.displayName
                )
            )
            bookingEventRepository.linkInviteeEventToContactProjection(savedEvent.eventId, accountName, attendee.contactId)
            saved.add(attendee.contactId)
        }
        return ResponseEntity.ok(AddAttendeesResponseDto(saved, filtered))
    }

    // ── GET /{id}/attendees ────────────────────────────────────────────────────

    @GetMapping("/{id}/attendees")
    @Transactional(readOnly = true)
    fun getAttendees(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String
    ): ResponseEntity<List<AttendeeDto>> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        val isOwner = accountName == owner
        val isMember = isAccessible(booking.sharedCalendarId, accountName)
        if (!isOwner && !isMember) return ResponseEntity.status(403).build()
        val dtos = booking.attendees.map { AttendeeDto(it.attendeeId, it.contactId, it.displayName) }
        return ResponseEntity.ok(dtos)
    }

    // ── DELETE /{id}/attendees/{attendeeId} ────────────────────────────────────

    @DeleteMapping("/{id}/attendees/{attendeeId}")
    fun deleteAttendee(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String,
        @PathVariable attendeeId: String
    ): ResponseEntity<Void> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        if (accountName != owner) return ResponseEntity.status(403).build()
        val attendee = booking.attendees.find { it.attendeeId == attendeeId }
            ?: return ResponseEntity.status(404).build()
        bookingEventRepository.save(
            BookingEvent(
                bookingId = id,
                eventType = BookingEventType.ATTENDEE_REMOVED.toString(),
                timestamp = System.currentTimeMillis(),
                inviteeId = attendee.attendeeId,
                contactId = attendee.contactId
            )
        )
        return ResponseEntity.noContent().build()
    }

    // ── POST /{id}/invitees ───────────────────────────────────────────────────

    @PostMapping("/{id}/invitees")
    fun addInvitees(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String,
        @RequestBody request: AddAttendeesRequest
    ): ResponseEntity<AddAttendeesResponseDto> {
        logger.warn("DEPRECATED: POST /booking/$id/invitees called - Please use POST /booking/$id/attendees instead")
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        if (accountName != owner) return ResponseEntity.status(403).build()
        if (request.attendees == null) return ResponseEntity.status(400).build()
        
        val existingContactIds = booking.attendees.mapNotNull { it.contactId }.toSet()
        val saved = mutableListOf<String>()
        val filtered = mutableListOf<String>()
        
        for (attendee in request.attendees.distinctBy { it.contactId }) {
            if (existingContactIds.contains(attendee.contactId)) {
                filtered.add(attendee.contactId)
                continue
            }
            val attendeeId = UUID.randomUUID().toString()
            
            val savedEvent = bookingEventRepository.save(
                BookingEvent(
                    bookingId = id,
                    eventType = BookingEventType.INVITEE_CREATED.toString(),
                    timestamp = System.currentTimeMillis(),
                    inviteeId = attendeeId,
                    contactId = attendee.contactId,
                    displayName = attendee.displayName
                )
            )
            bookingEventRepository.linkInviteeEventToContactProjection(savedEvent.eventId, accountName, attendee.contactId)
            saved.add(attendee.contactId)
        }
        return ResponseEntity.ok()
            .header("Deprecation", "true")
            .header("Link", "</booking/{id}/attendees>; rel=\"successor-version\"")
            .body(AddAttendeesResponseDto(saved, filtered))
    }

    // ── GET /{id}/invitees ────────────────────────────────────────────────────

    @GetMapping("/{id}/invitees")
    @Transactional(readOnly = true)
    fun getInvitees(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String
    ): ResponseEntity<List<AttendeeDto>> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        val isOwner = accountName == owner
        val isMember = isAccessible(booking.sharedCalendarId, accountName)
        if (!isOwner && !isMember) return ResponseEntity.status(403).build()
        val dtos = booking.attendees.map { AttendeeDto(it.attendeeId, it.contactId, it.displayName) }
        return ResponseEntity.ok()
            .header("Deprecation", "true")
            .header("Link", "</booking/{id}/attendees>; rel=\"successor-version\"")
            .body(dtos)
    }

    // ── DELETE /{id}/invitees/{contactId} ────────────────────────────────────

    @DeleteMapping("/{id}/invitees/{contactId}")
    fun deleteInvitee(
        @RequestHeader("X-Sync-Token") token: String,
        @PathVariable id: String,
        @PathVariable contactId: String
    ): ResponseEntity<Void> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        val events = bookingEventRepository.findByBookingId(id)
        if (events.isEmpty()) return ResponseEntity.status(404).build()
        val booking = try { bookingEventProjector.projectFromEvents(events) } catch (e: Exception) { return ResponseEntity.status(404).build() }
        if (booking.isDeleted) return ResponseEntity.status(404).build()
        val owner = getBookingOwner(id)
        if (accountName != owner) return ResponseEntity.status(403).build()
        val attendee = booking.attendees.find { it.contactId == contactId }
            ?: return ResponseEntity.status(404).build()
        bookingEventRepository.save(
            BookingEvent(
                bookingId = id,
                eventType = BookingEventType.INVITEE_REMOVED.toString(),
                timestamp = System.currentTimeMillis(),
                inviteeId = attendee.attendeeId,
                contactId = contactId
            )
        )
        return ResponseEntity.noContent()
            .header("Deprecation", "true")
            .header("Link", "</booking/{id}/attendees>; rel=\"successor-version\"")
            .build()
    }

    // ── GET /slots/available ──────────────────────────────────────────────────

    @GetMapping("/slots/available")
    @Transactional(readOnly = true)
    fun getAvailableSlots(
        @RequestHeader("X-Sync-Token") token: String,
        @RequestParam startTime: String?,
        @RequestParam endTime: String?,
        @RequestParam duration: String?
    ): ResponseEntity<List<SlotDto>> {
        val accountName = resolveAccount(token) ?: return ResponseEntity.status(401).build()
        
        // Parse and validate parameters
        val startTimeMs: Long
        val endTimeMs: Long
        val durationMs: Long
        
        try {
            startTimeMs = startTime?.toLong() ?: return ResponseEntity.status(400).build()
            endTimeMs = endTime?.toLong() ?: return ResponseEntity.status(400).build()
            durationMs = duration?.toLong() ?: return ResponseEntity.status(400).build()
        } catch (e: NumberFormatException) {
            logger.warn("Invalid parameter format: startTime=$startTime, endTime=$endTime, duration=$duration")
            return ResponseEntity.status(400).build()
        }
        
        // Validate parameter values
        if (startTimeMs >= endTimeMs) {
            logger.warn("Invalid time range: startTime=$startTimeMs >= endTime=$endTimeMs")
            return ResponseEntity.status(400).build()
        }
        
        if (durationMs <= 0) {
            logger.warn("Invalid duration: $durationMs")
            return ResponseEntity.status(400).build()
        }
        
        logger.info("getAvailableSlots: account=$accountName, timeWindow=$startTimeMs-$endTimeMs, duration=$durationMs")
        
        // For now, collect slots from all accessible shared calendars
        // In future, could add optional sharedCalendarId parameter to filter
        val allSlots = mutableListOf<SlotDto>()
        
        // Get all shared calendars accessible by this account
        val accessibleCalendars = sharedCalendarRepository.findAllAccessibleByAccountName(accountName)
        logger.debug("Found ${accessibleCalendars.size} accessible calendars for $accountName")
        
        for (calendar in accessibleCalendars) {
            try {
                val slots = slotCalculationService.getAvailableSlots(
                    calendar.calendarId,
                    accountName,
                    startTimeMs,
                    endTimeMs,
                    durationMs
                )
                allSlots.addAll(slots)
            } catch (e: Exception) {
                logger.warn("Failed to calculate slots for calendar ${calendar.calendarId}", e)
            }
        }
        
        logger.info("Returning ${allSlots.size} total slots")
        return ResponseEntity.ok(allSlots)
    }
}
