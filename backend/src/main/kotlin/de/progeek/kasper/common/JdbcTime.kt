package de.progeek.kasper.common

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

fun Instant.toDb(): OffsetDateTime = atOffset(ZoneOffset.UTC)

fun ResultSet.getInstantOrNull(column: String): Instant? =
    getObject(column, OffsetDateTime::class.java)?.toInstant()

fun ResultSet.getInstant(column: String): Instant =
    checkNotNull(getInstantOrNull(column)) { "Column $column is null" }
