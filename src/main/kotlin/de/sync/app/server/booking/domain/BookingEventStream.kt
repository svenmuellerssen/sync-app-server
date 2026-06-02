package de.sync.app.server.booking.domain

import org.springframework.data.neo4j.core.schema.Id
import org.springframework.data.neo4j.core.schema.Node
import org.springframework.data.neo4j.core.schema.Property
import org.springframework.data.neo4j.core.schema.Relationship
import java.util.UUID

@Node("BookingEventStream")
data class BookingEventStream(
    @Id
    val id: String = UUID.randomUUID().toString(),
    
    @Property
    val bookingId: String,
    
    @Property
    val accountName: String,
    
    @Property
    val eventCount: Int = 0,
    
    @Property
    val lastUpdatedAt: Long = System.currentTimeMillis()
)
