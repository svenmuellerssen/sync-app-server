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
        // Use TimeRange query instead of loading ALL bookings
        val overlappingEvents = if (excludeBookingId != null) {
            bookingEventRepository.findOverlappingBookingsExcluding(sharedCalendarId, newStart, newEnd, excludeBookingId)
        } else {
            bookingEventRepository.findOverlappingBookings(sharedCalendarId, newStart, newEnd)
        }
        
        return overlappingEvents.isNotEmpty()
    }
}
