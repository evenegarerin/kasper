package de.progeek.kasper.ingest

data class ScanIngestedEvent(
    val scanId: Long,
    val branchId: Long,
    val userId: Long,
    val newComponentIds: List<Long>,
)
