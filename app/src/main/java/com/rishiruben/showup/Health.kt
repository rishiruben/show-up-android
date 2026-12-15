// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException

object Health {
    val STEPS = HealthPermission.getReadPermission(StepsRecord::class)
    val EXERCISE = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    val DISTANCE = HealthPermission.getReadPermission(DistanceRecord::class)
    const val BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
    const val PROVIDER = "com.google.android.apps.healthdata"

    /** Without these there is nothing to send. Distance is optional; it only adds kilometres to workouts. */
    val REQUIRED = setOf(STEPS, EXERCISE)
    val ALL = setOf(STEPS, EXERCISE, DISTANCE)
}

data class DaySteps(val date: LocalDate, val count: Long)

data class Workout(
    val id: String,
    val type: Int,
    val title: String?,
    val start: Instant,
    val startOffset: ZoneOffset,
    val end: Instant,
    val endOffset: ZoneOffset,
    val distanceMeters: Double?,
    val origin: String,
)

/** Reads steps, exercise sessions and session distance. Nothing else. */
class HealthReader(context: Context) {
    private val client = HealthConnectClient.getOrCreate(context)

    suspend fun grantedPermissions(): Set<String> = client.permissionController.getGrantedPermissions()

    fun backgroundReadAvailable(): Boolean =
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    /** One total per local day. Health Connect removes phone-and-watch double counting. */
    suspend fun dailySteps(zone: ZoneId, days: Int): List<DaySteps> {
        val today = LocalDate.now(zone)
        val groups = client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(
                    today.minusDays((days - 1).toLong()).atStartOfDay(),
                    today.plusDays(1).atStartOfDay(),
                ),
                timeRangeSlicer = Period.ofDays(1),
            )
        )
        return groups.mapNotNull { g ->
            val count = g.result[StepsRecord.COUNT_TOTAL] ?: return@mapNotNull null
            DaySteps(g.startTime.toLocalDate(), count)
        }
    }

    suspend fun workouts(since: Instant, until: Instant, zone: ZoneId, withDistance: Boolean): List<Workout> {
        val out = mutableListOf<Workout>()
        var pageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = ExerciseSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(since, until),
                    pageSize = 200,
                    pageToken = pageToken,
                )
            )
            for (s in response.records) {
                out += Workout(
                    id = s.metadata.id,
                    type = s.exerciseType,
                    title = s.title,
                    start = s.startTime,
                    startOffset = s.startZoneOffset ?: zone.rules.getOffset(s.startTime),
                    end = s.endTime,
                    endOffset = s.endZoneOffset ?: zone.rules.getOffset(s.endTime),
                    distanceMeters = if (withDistance) distanceFor(s) else null,
                    origin = s.metadata.dataOrigin.packageName,
                )
            }
            pageToken = response.pageToken
        } while (pageToken != null && out.size < 500)
        return out
    }

    /** Distance recorded by the same app during the session; null when there is none or the read fails. */
    private suspend fun distanceFor(s: ExerciseSessionRecord): Double? {
        if (!s.startTime.isBefore(s.endTime)) return null
        return try {
            val result = client.aggregate(
                AggregateRequest(
                    metrics = setOf(DistanceRecord.DISTANCE_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(s.startTime, s.endTime),
                    dataOriginFilter = setOf(s.metadata.dataOrigin),
                )
            )
            result[DistanceRecord.DISTANCE_TOTAL]?.inMeters?.takeIf { it > 0.0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
