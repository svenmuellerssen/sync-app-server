package de.sync.app.server.graph

import org.springframework.data.neo4j.core.schema.GeneratedValue
import org.springframework.data.neo4j.core.schema.Id
import org.springframework.data.neo4j.core.schema.Node
import org.springframework.data.annotation.Transient

@Node("GoogleCalendar")
class GoogleCalendarNode(
    @Id @GeneratedValue val id: Long? = null,
    val calendarId: String,
    val displayName: String,
    val calendarAccountName: String,
    val color: Int? = null,
    val accessLevel: Int? = null,
    val accountName: String,
) {
    // In-memory ContactProjection list (not persisted to DB)
    // Used only for slot calculation and test fixtures
    @Transient var members: MutableList<ContactProjection> = mutableListOf()
}
