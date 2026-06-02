package de.sync.app.server.booking.controller

import de.sync.app.server.booking.dto.BookingRequestDto
import de.sync.app.server.booking.dto.BookingResponseDto
import de.sync.app.server.booking.service.BookingEventService
import de.sync.app.server.cache.SessionRepository
import de.sync.app.server.graph.SharedCalendarRepository
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID
import org.slf4j.LoggerFactory

@RestController
@RequestMapping("/booking")
class BookingController(
    private val bookingEventService: BookingEventService,
    private val sharedCalendarRepository: SharedCalendarRepository,
    private val sessionRepository: SessionRepository
) {
    private val logger = LoggerFactory.getLogger(BookingController::class.java)

    @PostMapping
    fun createBooking(
        @RequestBody request: BookingRequestDto,
        @RequestHeader("X-Sync-Token") syncToken: String?
    ): ResponseEntity<BookingResponseDto> {
        logger.info("createBooking called with title=${request.title}, startTime=${request.startTime}, endTime=${request.endTime}, sharedCalendarId=${request.sharedCalendarId}")
        
        // Authorization: validate X-Sync-Token
        if (syncToken == null || syncToken.isEmpty()) {
            logger.warn("Missing X-Sync-Token header")
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }
        
        val session = sessionRepository.findById(syncToken)
        if (!session.isPresent) {
            logger.warn("Invalid X-Sync-Token: $syncToken")
            return ResponseEntity(HttpStatus.FORBIDDEN)
        }
        // Validation: title
        if (request.title == null || request.title.isEmpty() || request.title.isBlank()) {
            logger.warn("Invalid title: $request.title")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        // Validation: time window
        if (request.startTime == null || request.endTime == null) {
            logger.warn("Missing time window")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }
        if (request.startTime < 0 || request.endTime < 0) {
            logger.warn("Negative time values")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }
        if (request.startTime >= request.endTime) {
            logger.warn("Invalid time range: $request.startTime >= $request.endTime")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        // Validation: sharedCalendarId
        if (request.sharedCalendarId == null || request.sharedCalendarId.isEmpty()) {
            logger.warn("Missing sharedCalendarId")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        // Validate UUID format
        try {
            UUID.fromString(request.sharedCalendarId)
        } catch (e: IllegalArgumentException) {
            logger.warn("Invalid UUID format: ${request.sharedCalendarId}")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        // Validation: calendar exists and is not soft-deleted
        val calendar = sharedCalendarRepository.findByCalendarId(request.sharedCalendarId)
        if (calendar == null) {
            logger.warn("Calendar not found or soft-deleted: ${request.sharedCalendarId}")
            return ResponseEntity(HttpStatus.NOT_FOUND)
        }

        // Validation: check for overlapping bookings
        val overlappingBookings = bookingEventRepository.findOverlappingBookings(
            request.sharedCalendarId, 
            request.startTime, 
            request.endTime
        )
        if (overlappingBookings.isNotEmpty()) {
            logger.warn("Overlapping booking detected for calendar ${request.sharedCalendarId} in time range ${request.startTime}-${request.endTime}")
            return ResponseEntity(HttpStatus.CONFLICT)
        }

        logger.info("Calling bookingEventService.addBooking...")
        // Call service to create booking
        val event = bookingEventService.addBooking(
            title = request.title,
            accountName = session.get().accountName,
            startTime = request.startTime,
            endTime = request.endTime,
            sharedCalendarId = request.sharedCalendarId,
            description = request.description,
            locationName = request.locationName
        )
        
        if (event == null) {
            logger.warn("bookingEventService.addBooking returned null")
            return ResponseEntity(HttpStatus.BAD_REQUEST)
        }

        logger.info("Successfully created booking with bookingId=${event.bookingId}")
        return ResponseEntity.status(HttpStatus.CREATED).body(BookingResponseDto(event.bookingId))
    }
}
