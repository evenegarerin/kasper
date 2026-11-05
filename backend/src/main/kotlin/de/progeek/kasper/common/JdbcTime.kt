package de.progeek.kasper.common

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

// The PostgreSQL driver binds and reads `timestamptz` as OffsetDateTime, not Instant.

/** Converts an [Instant] to a JDBC parameter value for a `timestamptz` column. */
fun Instant.toDb(): OffsetDateTime = atOffset(ZoneOffset.UTC)

/** Reads a nullable `timestamptz` column as [Instant]. */
fun ResultSet.getInstantOrNull(column: String): Instant? =
    getObject(column, OffsetDateTime::class.java)?.toInstant()

/** Reads a non-null `timestamptz` column as [Instant]. */
fun ResultSet.getInstant(column: String): Instant =
    checkNotNull(getInstantOrNull(column)) { "Column $column is null" }
