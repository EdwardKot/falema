package local.collage.workspace.export

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/**
 * Pure UTC millisecond batch prefix generator aligned with macOS ExportBatchName.swift.
 */
object ExportBatchName {
    private val formatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.US).withZone(ZoneOffset.UTC)

    fun makePrefix(
        instant: Instant = Instant.now(),
        id: UUID = UUID.randomUUID(),
    ): String {
        val compactId = id.toString().replace("-", "").lowercase(Locale.US).take(8)
        return "FLM-${formatter.format(instant)}-$compactId"
    }

    fun pageFileName(prefix: String, pageNumber: Int): String =
        "$prefix-${String.format(Locale.US, "%02d", pageNumber)}.jpg"
}
