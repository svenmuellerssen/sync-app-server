package de.sync.app.server.appointment.domain

import org.springframework.data.neo4j.core.schema.Id
import org.springframework.data.neo4j.core.schema.Node
import org.springframework.data.neo4j.core.schema.Property
import java.util.UUID

@Node("AppointmentEventStream")
data class AppointmentEventStream(
    @Id
    val id: String = UUID.randomUUID().toString(),
    
    @Property
    val appointmentId: String,
    
    @Property
    val accountName: String,
    
    @Property
    val eventCount: Int = 0,
    
    @Property
    val createdAt: Long = System.currentTimeMillis()
)
