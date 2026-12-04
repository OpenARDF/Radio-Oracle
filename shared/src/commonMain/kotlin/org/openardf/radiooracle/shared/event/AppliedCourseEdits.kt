package org.openardf.radiooracle.shared.event

import org.openardf.radiooracle.shared.domain.RaceType

import org.openardf.radiooracle.shared.domain.ControlPointType

/** Keeps accepted geometry attached to control IDs when catalog details or course membership change. */
object AppliedCourseEdits {
    fun refreshCatalog(info: ProtectedCourseInfo, controls: List<EventControl>, allowRoleChanges: Boolean = false): ProtectedCourseInfo {
        val binding = info.appliedBindings ?: return info
        require(CourseDesignBindings.validationError(info) == null) { CourseDesignBindings.validationError(info).orEmpty() }
        val byId = controls.associateBy { it.id }
        val byPlacement = binding.controls.associate { bound ->
            val control = requireNotNull(byId[bound.controlId]) { "An applied course control is missing." }
            require(allowRoleChanges || bound.type == control.type) { "Reapply the course design before changing the role of SI code ${control.siCode}." }
            bound.placementId to control
        }
        if (binding.controls.all { bound -> byPlacement.getValue(bound.placementId).let {
            bound.siCode == it.siCode && bound.label == (it.publicLabel ?: it.label) && bound.type == it.type
        } }) return info
        val roleChanged = binding.controls.any { it.type != byPlacement.getValue(it.placementId).type }
        val renamed = info.copy(
            idealOrder = if (roleChanged || info.idealOrder.isBlank()) "" else ProtectedIdealOrderRules.formatControlIds(binding.orderedControlIds, controls),
            controlPoints = info.controlPoints.map { point -> byPlacement.getValue(point.controlId).let {
                point.copy(label = it.publicLabel ?: it.label, type = it.type)
            } },
            courseObjects = info.courseObjects.map { point -> byPlacement[point.id]?.let {
                point.copy(label = it.publicLabel ?: it.label, type = when (it.type) {
                    ControlPointType.CONTROL -> ProtectedCourseObjectType.CONTROL
                    ControlPointType.BEACON -> ProtectedCourseObjectType.BEACON
                    ControlPointType.SEPARATOR -> ProtectedCourseObjectType.SPECTATOR
                })
            } ?: point },
            // Roles constrain route order. Retain locations and supplied leg lengths, but require new analysis.
            route = if (roleChanged) emptyList() else info.route,
            lengthMeters = if (roleChanged) null else info.lengthMeters,
            climbMeters = if (roleChanged) null else info.climbMeters,
            sampledPointCount = if (roleChanged) 0 else info.sampledPointCount,
            resultControlLabelsById = emptyMap()
        )
        return prepare(
            renamed,
            controls,
            binding.controls.associate { it.placementId to it.controlId },
            binding.orderedPlacementIds,
            "catalog-edit"
        )
    }

    /** Rebinds deliberately moved geometry without duplicating binding fingerprint rules in platform code. */
    fun refreshLocations(info: ProtectedCourseInfo, controls: List<EventControl>): ProtectedCourseInfo {
        val binding = info.appliedBindings ?: return info
        return prepare(
            info.copy(appliedBindings = null),
            controls,
            binding.controls.associate { it.placementId to it.controlId },
            binding.orderedPlacementIds,
            "control-location-update"
        )
    }

    /** Uses only explicit accepted IDs, never labels, aliases, station numbers, or inactive draft geometry. */
    fun reassign(race: EventRaceData, data: EventCategoryData): EventCategoryData {
        val info = data.category.courseInfo ?: return data
        val binding = info.appliedBindings ?: return data
        val prescribed = race.race.raceType == RaceType.ORIENTEERING
        val visits = if (prescribed) data.controlPoints.sortedBy { it.order } else data.controlPoints
        val assigned = visits.map { it.controlId }.ifEmpty { data.publicControlIds }
        val sameCourse = if (prescribed) assigned == binding.orderedControlIds
            else assigned.toSet() == binding.controls.map { it.controlId }.toSet()
        if (sameCourse) return data
        if (assigned.isEmpty()) return data.copy(category = data.category.copy(
            courseInfo = null, idealOrder = null, encryptedIdealOrder = null, lengthMeters = 0, climbMeters = 0))
        val sources = (race.categories + race.courseMappings).mapNotNull {
            it.category.courseInfo?.takeIf { info -> it.category.encryptedCourseInfo == null && info.appliedBindings != null }
        }
        sources.forEach { require(CourseDesignBindings.validationError(it) == null) { CourseDesignBindings.validationError(it).orEmpty() } }
        val controls = race.controls.associateBy { it.id }
        val points = assigned.distinct().map { id ->
            val control = requireNotNull(controls[id]) { "An assigned control is missing." }
            val resolution = CourseControlResolver.resolve(control, sources)
            require(resolution.status == CourseResolutionStatus.RESOLVED) {
                "Cannot update ${data.category.name}: ${resolution.explanation} Import and apply this control's location first."
            }
            val candidates = sources.mapNotNull { source -> source.appliedBindings!!.controls.singleOrNull { it.controlId == id }
                ?.let { source.validatedPlacements().getValue(it.placementId) } }
            require(candidates.mapNotNull { it.speedFactor }.distinct().size <= 1) { "Course speed factors disagree for ${control.label}." }
            candidates.first().copy(id = id, label = control.publicLabel ?: control.label,
                elevationMeters = resolution.location!!.elevationMeters,
                speedFactor = candidates.mapNotNull { it.speedFactor }.firstOrNull())
        }
        val oldPoints = info.validatedPlacements()
        val byPlacement = binding.controls.associateBy { it.placementId }
        val order = if (prescribed) {
            revisedPrescribedOrder(binding.orderedPlacementIds.map { byPlacement[it]?.controlId ?: it }, oldPoints, assigned)
        } else {
            val retainedOrder = binding.orderedPlacementIds.mapNotNull { id ->
                byPlacement[id]?.controlId?.takeIf { it in assigned } ?: id.takeIf { it !in byPlacement }
            }.toMutableList()
            val added = assigned.distinct().filter { it !in retainedOrder }
            // Keep existing mandatory visits and their order; add new controls before the terminal beacon/finish.
            val terminal = retainedOrder.indexOfFirst { id -> controls[id]?.type == ControlPointType.BEACON ||
                oldPoints[id]?.type == ProtectedCourseObjectType.FINISH }.takeIf { it >= 0 } ?: retainedOrder.size
            retainedOrder.addAll(terminal, added)
            retainedOrder
        }
        val objects = oldPoints.values.filter { it.type.controlRole() == null && (!prescribed || it.id in order) } + points
        require(objects.map { it.id }.distinct().size == objects.size) { "Course placement IDs conflict with assigned control IDs." }
        val updated = prepare(info.copy(
            // The old route and its metrics describe a different course. Analyzer calculates the new ideal route.
            route = emptyList(), lengthMeters = null, climbMeters = null, sampledPointCount = 0,
            suppliedLegLengths = if (prescribed) emptyList() else info.suppliedLegLengths,
            idealOrder = "", controlPoints = points.map { ProtectedCourseControlPoint(it.id, it.label, it.latitude, it.longitude,
                it.type.controlRole()!!, it.elevationMeters, it.speedFactor, it.description) }, courseObjects = objects,
            resultControlLabelsById = emptyMap()
        ), race.controls, points.associate { it.id to it.id }, order, "catalog-edit")
        return data.copy(category = data.category.copy(courseInfo = updated,
            idealOrder = null, encryptedIdealOrder = null, lengthMeters = 0, climbMeters = 0))
    }

    /** A mandatory bend stays on its original directed leg, including the occurrence when a leg repeats. */
    private fun revisedPrescribedOrder(oldOrder: List<String>, oldPoints: Map<String, ProtectedCourseObjectPoint>,
                                      assigned: List<String>): List<String> {
        val waypoints = oldPoints.filterValues { it.type == ProtectedCourseObjectType.WAYPOINT }.keys
        val bendsByLeg = mutableMapOf<Pair<String, String>, ArrayDeque<List<String>>>()
        var previous: String? = null
        val pending = mutableListOf<String>()
        for (id in oldOrder) {
            if (id in waypoints) pending += id else {
                previous?.let { bendsByLeg.getOrPut(it to id) { ArrayDeque() }.addLast(pending.toList()) }
                pending.clear()
                previous = id
            }
        }
        val endpoints = oldOrder.filter { oldPoints[it]?.type == ProtectedCourseObjectType.START } +
            assigned + oldOrder.filter { oldPoints[it]?.type == ProtectedCourseObjectType.FINISH }
        return buildList {
            endpoints.forEachIndexed { index, id ->
                if (index > 0) addAll(bendsByLeg[endpoints[index - 1] to id]?.removeFirstOrNull().orEmpty())
                add(id)
            }
        }
    }

    /** Explicit repair for a known current-format race; ordinary file loading never calls this. */
    fun reconcile(project: EventProjectFile): EventProjectFile {
        require((project.raceData.categories + project.raceData.courseMappings).none { it.category.encryptedCourseInfo != null }) {
            "Unlock and remove course protection before repairing saved course bindings."
        }
        fun refresh(data: EventCategoryData): EventCategoryData = data.copy(category = data.category.copy(
            courseInfo = data.category.courseInfo?.let { refreshCatalog(it, project.raceData.controls) }))
        val race = project.raceData.copy(categories = project.raceData.categories.map(::refresh), courseMappings = project.raceData.courseMappings.map(::refresh))
        return project.copy(raceData = race.copy(categories = race.categories.map { reassign(race, it) },
            courseMappings = race.courseMappings.map { reassign(race, it) }))
    }

    private fun prepare(
        info: ProtectedCourseInfo,
        controls: List<EventControl>,
        ids: Map<String, String>,
        order: List<String>,
        revision: String
    ): ProtectedCourseInfo {
        val prepared = CourseDesignBindings.prepare(info, controls, ids, order, revision)
        return prepared.copy(appliedBindings = prepared.appliedBindings!!.copy(revision = prepared.appliedBindings.inputFingerprint))
    }
}
