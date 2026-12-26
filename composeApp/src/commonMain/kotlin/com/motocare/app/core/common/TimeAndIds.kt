package com.motocare.app.core.common

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Injectable clock so reminder and timestamp logic is deterministic in tests. */
interface TimeProvider {
    fun nowMillis(): Long
    fun today(timeZone: TimeZone = TimeZone.currentSystemDefault()): LocalDate
}

object SystemTimeProvider : TimeProvider {
    override fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

    override fun today(timeZone: TimeZone): LocalDate =
        Clock.System.now().toLocalDateTime(timeZone).date
}

/** Deterministic provider used by tests and previews. */
class FixedTimeProvider(
    private var nowMillis: Long,
    private val zone: TimeZone = TimeZone.UTC,
) : TimeProvider {
    fun advanceBy(millis: Long) {
        nowMillis += millis
    }

    override fun nowMillis(): Long = nowMillis

    override fun today(timeZone: TimeZone): LocalDate =
        kotlin.time.Instant.fromEpochMilliseconds(nowMillis)
            .toLocalDateTime(this.zone)
            .date
}

@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.random().toString()
