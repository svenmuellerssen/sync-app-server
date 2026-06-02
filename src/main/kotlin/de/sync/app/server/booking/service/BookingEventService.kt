package de.sync.app.server.booking.service

import de.sync.app.server.booking.domain.BookingEvent
import de.sync.app.server.booking.domain.BookingEventProjector
import de.sync.app.server.booking.domain.BookingValidator
import de.sync.app.server.booking.domain.BookingEventRepository
import de.sync.app.server.booking.domain.BookingEventType
import de.sync.app.server.booking.api.CreateBookingRequest
import org.springframework.stereotype.Service
import java.util.UUID
import org.slf4j.LoggerFactory

@Service
class BookingEventService(
    private val eventRepository: BookingEventRepository,
    private val validator: BookingValidator,
) {
    private val logger = LoggerFactory.getLogger(BookingEventService::class.java)
    
    fun createBooking(
        request: CreateBookingRequest,
        accountName: String,
    ): Pair<String, BookingEvent> {
        // Validate
        validator.validateTitle(request.title).let {
            if (!it.isValid) throw IllegalArgumentException(it.error)
        }
        
        validator.validateTimeWindow(request.startTime, request.endTime).let {
            if (!it.isValid) throw IllegalArgumentException(it.error)
        }
        
        // Create event
        val bookingId = UUID.randomUUID().toString()
        val duration = request.endTime - request.startTime
        val event = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = bookingId,
            timestamp = System.currentTimeMillis(),
            title = request.title,
            startTime = request.startTime,
            endTime = request.endTime,
            duration = duration,
            sharedCalendarId = request.sharedCalendarId,
            accountName = accountName,
            description = request.description,
            locationName = request.locationName,
        )
        
        return Pair(bookingId, event)
    }

    fun addBooking(
        title: String?,
        accountName: String,
        startTime: Long,
        endTime: Long,
        sharedCalendarId: String,
        description: String?,
        locationName: String?
    ): BookingEvent? {
        logger.info("addBooking called: title=$title, accountName=$accountName, startTime=$startTime, endTime=$endTime, sharedCalendarId=$sharedCalendarId")
        
        // Validation: title
        if (title == null || title.isEmpty() || title.isBlank()) {
            logger.warn("Invalid title: $title")
            return null
        }
        
        // Validation: time window
        if (startTime >= endTime) {
            logger.warn("Invalid time window: $startTime >= $endTime")
            return null
        }
        
        // Trim strings
        val trimmedTitle = title.trim()
        val trimmedDescription = description?.trim()
        val trimmedLocationName = locationName?.trim()
        
        // Generate booking ID
        val bookingId = UUID.randomUUID().toString()
        val duration = endTime - startTime
        
        // Create event with individual nullable properties
        val event = BookingEvent(
            eventType = "BOOKING_CREATED",
            bookingId = bookingId,
            timestamp = System.currentTimeMillis(),
            title = trimmedTitle,
            accountName = accountName,
            startTime = startTime,
            endTime = endTime,
            duration = duration,
            description = trimmedDescription,
            locationName = trimmedLocationName,
            sharedCalendarId = sharedCalendarId
        )
        
        logger.info("Persisting event: eventId=${event.eventId}, bookingId=$bookingId")
        // Persist event
        try {
            eventRepository.save(event)
            logger.info("Event persisted successfully")
        } catch (e: Exception) {
            logger.error("Error persisting event", e)
            throw e
        }
        
        return event
    }

    fun updateBooking(
        bookingId: String,
        title: String?,
        accountName: String,
        startTime: Long,
        endTime: Long,
        sharedCalendarId: String,
        description: String?,
        locationName: String?
    ): BookingEvent? {
        // Validation: title
        if (title == null || title.isEmpty() || title.isBlank()) {
            return null
        }
        
        // Validation: time window
        if (startTime >= endTime) {
            return null
        }
        
        // Trim strings
        val trimmedTitle = title.trim()
        val trimmedDescription = description?.trim()
        val trimmedLocationName = locationName?.trim()
        
        // Create BOOKING_UPDATED event with only changed properties
        val event = BookingEvent(
            eventType = "BOOKING_UPDATED",
            bookingId = bookingId,
            timestamp = System.currentTimeMillis(),
            title = trimmedTitle,
            startTime = startTime,
            endTime = endTime,
            description = trimmedDescription,
            locationName = trimmedLocationName,
            sharedCalendarId = sharedCalendarId
        )
        
        // Persist event
        eventRepository.save(event)
        
        return event
    }
}
