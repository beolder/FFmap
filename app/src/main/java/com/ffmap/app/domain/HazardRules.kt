package com.ffmap.app.domain

import com.ffmap.app.model.HazardType

/**
 * Display and timing rules for lane-change hazards.
 *
 * RIGHT_MERGE is deliberately given its own orange colour and a longer lead
 * time than ordinary turns. Turns only become early-warning hazards when the
 * route data gives evidence of lane-change difficulty: crowded approach,
 * three or more lanes, or lane guidance that only allows some lanes.
 */
object HazardRules {
    const val RIGHT_MERGE_COLOR = "#EA580C"
    const val LEFT_TURN_COLOR = "#4F46E5"
    const val RIGHT_TURN_COLOR = "#0891B2"

    const val BASE_RIGHT_MERGE_LEAD_METERS = 900
    const val BASE_TURN_LEAD_METERS = 650
    const val DIFFICULTY_BONUS_METERS = 200
    const val MULTI_LANE_THRESHOLD = 3

    fun colorHex(type: HazardType): String = when (type) {
        HazardType.RIGHT_MERGE -> RIGHT_MERGE_COLOR
        HazardType.LEFT_TURN -> LEFT_TURN_COLOR
        HazardType.RIGHT_TURN -> RIGHT_TURN_COLOR
    }

    fun title(type: HazardType): String = when (type) {
        HazardType.RIGHT_MERGE -> "右侧匝道汇入"
        HazardType.LEFT_TURN -> "前方左转"
        HazardType.RIGHT_TURN -> "前方右转"
    }

    fun shortLabel(type: HazardType): String = when (type) {
        HazardType.RIGHT_MERGE -> "右侧汇入"
        HazardType.LEFT_TURN -> "左转"
        HazardType.RIGHT_TURN -> "右转"
    }

    fun glyph(type: HazardType): String = when (type) {
        HazardType.RIGHT_MERGE -> "汇"
        HazardType.LEFT_TURN -> "左"
        HazardType.RIGHT_TURN -> "右"
    }

    fun isMultiLane(laneCount: Int?): Boolean =
        (laneCount ?: 0) >= MULTI_LANE_THRESHOLD

    fun needsEarlyWarning(
        type: HazardType,
        crowded: Boolean,
        laneCount: Int?,
        limitedLaneGuidance: Boolean,
    ): Boolean = type == HazardType.RIGHT_MERGE ||
        crowded ||
        isMultiLane(laneCount) ||
        limitedLaneGuidance

    fun leadDistanceMeters(
        type: HazardType,
        crowded: Boolean,
        laneCount: Int?,
        limitedLaneGuidance: Boolean,
    ): Int {
        val base = if (type == HazardType.RIGHT_MERGE) {
            BASE_RIGHT_MERGE_LEAD_METERS
        } else {
            BASE_TURN_LEAD_METERS
        }
        val bonus = if (crowded || isMultiLane(laneCount) || limitedLaneGuidance) {
            DIFFICULTY_BONUS_METERS
        } else {
            0
        }
        return base + bonus
    }

    fun laneHint(type: HazardType): String = when (type) {
        HazardType.RIGHT_MERGE -> "提前靠左，留出右侧汇入空间"
        HazardType.LEFT_TURN -> "提前靠左变道，留出加塞空间"
        HazardType.RIGHT_TURN -> "提前靠右变道，留出加塞空间"
    }

    fun zoneBeforeMeters(type: HazardType): Double =
        if (type == HazardType.RIGHT_MERGE) 260.0 else 180.0

    fun zoneRadiusMeters(type: HazardType): Double =
        if (type == HazardType.RIGHT_MERGE) 95.0 else 70.0
}
