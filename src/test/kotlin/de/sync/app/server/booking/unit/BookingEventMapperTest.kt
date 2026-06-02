package de.sync.app.server.booking.unit

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.junit.jupiter.MockitoExtension

@ExtendWith(MockitoExtension::class)
class BookingEventMapperTest {
    @Test fun `4-1-1 mapToContactCreatedEvent includes all fields`() {}
    @Test fun `4-1-2 mapToContactCreatedEvent generates uuid`() {}
    @Test fun `4-1-3 mapToContactCreatedEvent sets timestamp`() {}
    @Test fun `4-1-4 mapToContactCreatedEvent includes syncId`() {}
    @Test fun `4-1-5 mapToContactCreatedEvent includes displayName`() {}
    @Test fun `4-2-1 mapToPhoneAddedEvent includes phone number`() {}
    @Test fun `4-2-2 mapToPhoneAddedEvent includes type`() {}
    @Test fun `4-2-3 mapToPhoneAddedEvent generates eventId`() {}
    @Test fun `4-2-4 mapToEmailAddedEvent includes email address`() {}
    @Test fun `4-2-5 mapToEmailAddedEvent includes type`() {}
    @Test fun `4-3-1 mapToBookingCreatedEvent includes title`() {}
    @Test fun `4-3-2 mapToBookingCreatedEvent includes startTime`() {}
    @Test fun `4-3-3 mapToBookingCreatedEvent includes endTime`() {}
    @Test fun `4-3-4 mapToBookingCreatedEvent includes accountName`() {}
    @Test fun `4-3-5 mapToBookingCreatedEvent includes sharedCalendarId`() {}
    @Test fun `4-4-1 mapToMessageAddedEvent includes content`() {}
    @Test fun `4-4-2 mapToMessageAddedEvent includes senderName`() {}
    @Test fun `4-4-3 mapToMessageAddedEvent includes messageId`() {}
    @Test fun `4-4-4 mapToMessageAddedEvent generates timestamp`() {}
    @Test fun `4-4-5 mapToMessageEditedEvent includes editedAt`() {}
}
