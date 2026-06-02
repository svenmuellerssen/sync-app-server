package de.sync.app.server.booking.service

import de.sync.app.server.booking.domain.BookingEventRepository
import org.springframework.stereotype.Service

@Service
class BookingOverlapService(
    private val bookingEventRepository: BookingEventRepository
) {

    fun checkOverlap(
        newStart: Long,
        newEnd: Long,
        sharedCalendarId: String,
        accountName: String,
        excludeBookingId: String? = null
    ): Boolean {
        // Get all existing bookings for this calendar and account
        val existingEvents = bookingEventRepository.findByAccountNameAndSharedCalendarId(accountName, sharedCalendarId)
        
        // Filter only BOOKING_CREATED events (ignore updates/deletes)
        return existingEvents.any { event ->
            if (excludeBookingId != null && event.bookingId == excludeBookingId) {
                return@any false
            }
            
            val existingStart = event.payload["startTime"] as? Long ?: return@any false
            val existingEnd = event.payload["endTime"] as? Long ?: return@any false
            
            // Check for overlap: ranges overlap if one starts before the other ends
            // No overlap if: newEnd <= existingStart OR newStart >= existingEnd
            val noOverlap = newEnd <= existingStart || newStart >= existingEnd
            !noOverlap
        }
    }
}
