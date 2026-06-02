package de.sync.app.server.dto

import de.sync.app.server.AppointmentDtoResponse
import de.sync.app.server.ContactEventStreamDto

// --- Request ---

data class ManifestRequest(
    val accountName: String,
    val contacts: List<SyncEntry> = emptyList(),
    val appointments: List<SyncEntry> = emptyList(),
    /** "contacts" | "appointments" | "all" — controls which manifest parts are computed */
    val type: String = "all",
    /**
     * Set to true by the app ONLY when CalendarReader successfully queried the device
     * and the result is genuinely empty (not a read error or permission denial).
     * Prevents soft-archiving all server appointments when the phone couldn't read its calendar.
     * G1 fix.
     */
    val confirmedEmpty: Boolean = false,
)

/** Eine einzelne Zeile im Manifest: syncId + Timestamp des lokalen Eintrags. */
data class SyncEntry(
    val syncId: String,
    val lastUpdatedAt: Long,
)

// --- Response ---

data class ManifestResponse(
    val contacts: ContactManifest,
    val appointments: AppointmentManifest,
)

data class ContactManifest(
    /** syncIds, die das Telefon hochladen soll (fehlen auf dem Server) */
    val toUpload: List<String>,
    /** Kontakt-Event-Streams, die das Telefon lokal anlegen soll (fehlen auf dem Telefon) */
    val toDownload: List<ContactEventStreamDto>,
    /** Kontakt-Event-Streams, bei denen der Server neuer ist → Telefon soll updaten */
    val toUpdate: List<ContactEventStreamDto>,
    /** syncIds, die das Telefon lokal löschen soll (auf dem Server explizit gelöscht) */
    val toDeleteLocally: List<String> = emptyList(),
)

data class AppointmentManifest(
    /** syncIds, die das Telefon hochladen soll (fehlen auf dem Server) */
    val toUpload: List<String>,
    /** LOCAL-Kalender-Termine, die das Telefon lokal anlegen soll */
    val toDownload: List<AppointmentDtoResponse>,
    /** LOCAL-Kalender-Termine, bei denen der Server neuer ist */
    val toUpdate: List<AppointmentDtoResponse>,
    /** syncIds, die das Telefon lokal löschen soll (auf dem Server explizit gelöscht) */
    val toDeleteLocally: List<String> = emptyList(),
)
