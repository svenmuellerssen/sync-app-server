// Composite Index on (accountName, sharedCalendarId) for fast calendar queries in overlap detection
CREATE INDEX idx_booking_account_calendar IF NOT EXISTS
FOR (e:BookingEvent) ON (e.accountName, e.sharedCalendarId);

// Index on bookingId for fast event lookup by booking identifier
CREATE INDEX idx_booking_id IF NOT EXISTS
FOR (e:BookingEvent) ON (e.bookingId);

// Index on sharedCalendarId for fast calendar-specific queries and slot calculations
CREATE INDEX idx_booking_sharedCalendarId IF NOT EXISTS
FOR (e:BookingEvent) ON (e.sharedCalendarId);

// Index on eventType for efficient event filtering (BOOKING_CREATED, BOOKING_UPDATED, BOOKING_DELETED)
CREATE INDEX idx_booking_eventType IF NOT EXISTS
FOR (e:BookingEvent) ON (e.eventType);
