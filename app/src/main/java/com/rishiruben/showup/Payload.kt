// Show Up for Android. A modified, trimmed version of HC Webhook by MC.Naveen
// (https://github.com/mcnaveen/health-connect-webhook), AGPL-3.0. Modified December 2026; see NOTICE.
package com.rishiruben.showup

import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.ZoneId

/**
 * The HC Webhook JSON shape, which the Show Up server already parses
 * (steps[].count/start_time/metadata, exercise[].type/start_time/end_time/...).
 */
object Payload {
    fun build(steps: List<DaySteps>, workouts: List<Workout>, zone: ZoneId, version: String): JSONObject {
        val body = JSONObject()
        body.put("app_version", version)
        body.put("client", "show-up-android")
        body.put("platform", "android")
        body.put("timezone", zone.id)
        // Leave "steps" out when empty: the server reads an empty array as its simple format.
        if (steps.isNotEmpty()) {
            val arr = JSONArray()
            for (d in steps) {
                val meta = JSONObject().put("id", "day:${d.date}").put("data_origin", "health_connect")
                arr.put(JSONObject().put("count", d.count).put("start_time", Stamps.day(d.date, zone)).put("metadata", meta))
            }
            body.put("steps", arr)
        }
        val ex = JSONArray()
        for (w in workouts) {
            val o = JSONObject()
            o.put("type", w.type)
            if (!w.title.isNullOrBlank()) o.put("title", w.title)
            o.put("start_time", Stamps.at(w.start, w.startOffset))
            o.put("end_time", Stamps.at(w.end, w.endOffset))
            o.put("duration_seconds", Duration.between(w.start, w.end).seconds.coerceAtLeast(0))
            w.distanceMeters?.let { o.put("distance_meters", Math.round(it * 10) / 10.0) }
            o.put("metadata", JSONObject().put("id", w.id).put("data_origin", w.origin))
            ex.put(o)
        }
        body.put("exercise", ex)
        return body
    }
}
