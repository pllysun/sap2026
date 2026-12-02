package edu.csuft.sap.data.schedule

/** Returns indices in the incoming snapshot for changes to reliably matched occurrences. */
internal fun changedPortalCourseIndices(previous: List<PortalCourse>, incoming: List<PortalCourse>): Set<Int> {
    if (previous.isEmpty() || incoming.isEmpty()) return emptySet()

    val previousById = previous.indices.groupBy { previous[it].normalizedEventId() }
    val incomingIdCounts = incoming.groupingBy(PortalCourse::normalizedEventId).eachCount()
    val idMatches = incoming.map { course ->
        val id = course.normalizedEventId()
        if (id.isEmpty() || incomingIdCounts[id] != 1) null
        else previousById[id]?.singleOrNull()?.takeIf { previous[it].corroboratesOccurrence(course) }
    }
    val matchedPrevious = idMatches.filterNotNull().toSet()
    val previousBySlot = previous.indices.filterNot { it in matchedPrevious }.groupBy { previous[it].stableKey() }
    val incomingSlotCounts = incoming.indices.filter { idMatches[it] == null }
        .groupingBy { incoming[it].stableKey() }.eachCount()

    return buildSet {
        incoming.forEachIndexed { index, course ->
            // A stable slot can identify room changes even when the portal supplies no event ID.
            val previousIndex = idMatches[index] ?: course.stableKey()
                ?.takeIf { incomingSlotCounts[it] == 1 }
                ?.let { previousBySlot[it]?.singleOrNull() }
                ?.takeIf { !previous[it].hasDifferentEventId(course) }
            if (previousIndex != null && !previous[previousIndex].sameScheduleAs(course)) add(index)
        }
    }
}

// The portal can reuse a calendar identifier across multiple occurrences, including across refreshes.
private fun PortalCourse.corroboratesOccurrence(other: PortalCourse): Boolean {
    val sameTitle = name.isNotBlank() && name.trim() == other.name.trim()
    val sameTeacher = teacher.isNotBlank() && teacher.trim() == other.teacher.trim()
    val sameRoom = location.isNotBlank() && location.trim() == other.location.trim()
    if (sameTitle && (sameTeacher || sameRoom)) return true

    val slot = slotKey()
    val sameOccurrenceSlot = slot.isNotEmpty() && slot == other.slotKey() && date.trim() == other.date.trim()
    return sameOccurrenceSlot && (sameTitle || sameTeacher || sameRoom)
}

private fun PortalCourse.hasDifferentEventId(other: PortalCourse): Boolean {
    val id = normalizedEventId()
    val otherId = other.normalizedEventId()
    return id.isNotEmpty() && otherId.isNotEmpty() && id != otherId
}

private fun PortalCourse.sameScheduleAs(other: PortalCourse): Boolean {
    // Compare the portal's times without applying student-specific period settings.
    val timing = resolveTiming(Periods.FULL_TEMPLATE)
    val otherTiming = other.resolveTiming(Periods.FULL_TEMPLATE)
    val sameSections = timing.nodes != null ||
        (sections.trim() == other.sections.trim() && startNode == other.startNode && endNode == other.endNode)
    return date.trim() == other.date.trim() && name.trim() == other.name.trim() &&
        teacher.trim() == other.teacher.trim() && location.trim() == other.location.trim() &&
        timing == otherTiming && sameSections
}
