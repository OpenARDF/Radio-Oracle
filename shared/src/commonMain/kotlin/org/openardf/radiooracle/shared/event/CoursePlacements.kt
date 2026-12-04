package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.ControlPointType

/** Geometry has one identity even when older payloads contain both marker representations. */
fun ProtectedCourseInfo.placements(): List<ProtectedCourseObjectPoint> = courseObjects + controlPoints.map {
    ProtectedCourseObjectPoint(it.controlId, it.label, it.type.placementType(),
        it.latitude, it.longitude, it.elevationMeters, it.speedFactor, it.description)
}

/** Route samples have no station ID. Only use a vertex height when every visit there agrees. */
fun List<ProtectedCourseObjectPoint>.knownVertexElevations(): Map<Pair<Double, Double>, Double> =
    groupBy { it.latitude to it.longitude }.mapNotNull { (position, visits) ->
        visits.map { it.elevationMeters }.distinct().singleOrNull()?.let { position to it }
    }.toMap()

fun ControlPointType.placementType(): ProtectedCourseObjectType = when (this) {
    ControlPointType.CONTROL -> ProtectedCourseObjectType.CONTROL
    ControlPointType.BEACON -> ProtectedCourseObjectType.BEACON
    ControlPointType.SEPARATOR -> ProtectedCourseObjectType.SPECTATOR
}

fun ProtectedCourseObjectType.controlRole(): ControlPointType? = when (this) {
    ProtectedCourseObjectType.CONTROL -> ControlPointType.CONTROL
    ProtectedCourseObjectType.BEACON -> ControlPointType.BEACON
    ProtectedCourseObjectType.SPECTATOR -> ControlPointType.SEPARATOR
    else -> null
}

internal fun CourseControlLocation.isValid(): Boolean =
    CourseCoordinateRules.isValidLatitude(latitude) &&
        CourseCoordinateRules.isValidLongitude(longitude) &&
        (elevationMeters == null || elevationMeters.isFinite())

fun ProtectedCourseInfo.validatedPlacements(): Map<String, ProtectedCourseObjectPoint> =
    placements().groupBy { it.id }.mapValues { (_, representations) ->
        val point = representations.first()
        require(point.id.isNotBlank()) { "Course placement ID is missing." }
        require(representations.all { CourseControlLocation(it.latitude, it.longitude, it.elevationMeters).isValid() }) {
            "Invalid course coordinates for ${point.label}."
        }
        require(representations.map { Triple(it.type, it.latitude, it.longitude) }.distinct().size == 1 &&
            representations.mapNotNull { it.elevationMeters }.distinct().size <= 1 &&
            representations.mapNotNull { it.speedFactor }.distinct().size <= 1) {
            "Conflicting course placement records for ${point.label}."
        }
        require(representations.all { it.speedFactor == null || (it.speedFactor.isFinite() && it.speedFactor > 0) }) {
            "Invalid speed factor for ${point.label}."
        }
        point.copy(elevationMeters = representations.mapNotNull { it.elevationMeters }.firstOrNull(),
            speedFactor = representations.mapNotNull { it.speedFactor }.firstOrNull())
    }
