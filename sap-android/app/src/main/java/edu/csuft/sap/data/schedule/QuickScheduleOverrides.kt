package edu.csuft.sap.data.schedule

import java.time.LocalTime
import java.util.UUID

internal data class PortalCourseEdit(
    val name: String,
    val teacher: String = "",
    val location: String = "",
    val day: Int,
    val startNode: Int,
    val endNode: Int,
    val colorIndex: Int = 0,
    val customColor: Long? = null,
)

internal data class PortalCourseOverride(
    val id: String,
    val source: PortalCourse,
    val hidden: Boolean = false,
    val edit: PortalCourseEdit? = null,
    val allowRoomChangeMatch: Boolean? = true,
)

internal data class ResolvedPortalCourse(
    val base: PortalCourse,
    val override: PortalCourseOverride? = null,
) {
    val isHidden: Boolean get() = override?.hidden == true
    val isEdited: Boolean get() = !isHidden && override?.edit != null
    val isModified: Boolean get() = override != null
}

internal data class ResolvedPortalWeek(
    val items: List<ResolvedPortalCourse>,
) {
    val visible: List<ResolvedPortalCourse> get() = items.filterNot { it.isHidden }
    val hidden: List<ResolvedPortalCourse> get() = items.filter { it.isHidden }
    val modified: List<ResolvedPortalCourse> get() = items.filter { it.isModified }
}

/**
 * Matches locally stored overrides against the latest refreshed portal courses for a week.
 *
 * Overrides are only applied when a 1-to-1 unambiguous match confirms the same class occurrence:
 * 1. Unique non-blank portal `eventId` (if present on both sides).
 * 2. Unique exact occurrence fingerprint (date, name, normalized slot, teacher, location).
 * 3. Unique classroom-resilient fingerprint (date, name, normalized slot, teacher) when the slot
 *    was unambiguous at edit time and remains unambiguous across the entire week.
 */
internal fun resolvePortalWeek(
    base: List<PortalCourse>,
    overrides: List<PortalCourseOverride>,
): ResolvedPortalWeek {
    if (base.isEmpty() || overrides.isEmpty()) {
        return ResolvedPortalWeek(base.map { ResolvedPortalCourse(it) })
    }
    val matchedByBaseIndex = arrayOfNulls<PortalCourseOverride>(base.size)
    val usedOverrideIndices = BooleanArray(overrides.size)

    fun <K> matchUnique(
        baseGroups: Map<K, List<Int>>,
        overrideGroups: Map<K, List<Int>>,
    ) {
        for ((key, oIndices) in overrideGroups) {
            val bIndices = baseGroups[key] ?: continue
            if (oIndices.size == 1 && bIndices.size == 1) {
                matchedByBaseIndex[bIndices.single()] = overrides[oIndices.single()]
                usedOverrideIndices[oIndices.single()] = true
            }
        }
    }

    // Tier 1: Unique non-blank eventId on both sides.
    val baseEventGroups = base.indices.groupBy { base[it].normalizedEventId() }.filterKeys { it.isNotEmpty() }
    val overrideEventGroups = overrides.indices.groupBy { overrides[it].source.normalizedEventId() }.filterKeys { it.isNotEmpty() }
    matchUnique(baseEventGroups, overrideEventGroups)

    val baseEventCounts = baseEventGroups.mapValues { it.value.size }

    // Tier 2: Unique exact occurrence fingerprint among remaining unmatched items.
    val exactBaseGroups = base.indices.filter { matchedByBaseIndex[it] == null }.groupBy { base[it].exactKey() }
    val exactOverrideGroups = overrides.indices.filter { !usedOverrideIndices[it] }
        .filter { oIdx -> canFallbackWithoutEventId(overrides[oIdx].source, baseEventCounts) }
        .groupBy { overrides[it].source.exactKey() }
    matchUnique(exactBaseGroups, exactOverrideGroups)

    // Tier 3: Classroom-change resilient fingerprint (date + name + anchored slot + teacher).
    // Require uniqueness across ALL base courses in the week and that the override allowed room-change matching.
    val allBaseStableCounts = base.groupingBy { it.stableKey() }.eachCount()
    val stableBaseGroups = base.indices.filter { matchedByBaseIndex[it] == null }
        .groupBy { base[it].stableKey() }
        .filterKeys { it != null && allBaseStableCounts[it] == 1 }
    val stableOverrideGroups = overrides.indices.filter { !usedOverrideIndices[it] }
        .filter { oIdx ->
            val override = overrides[oIdx]
            override.allowRoomChangeMatch != false && canFallbackWithoutEventId(override.source, baseEventCounts)
        }
        .groupBy { overrides[it].source.stableKey() }
        .filterKeys { it != null }
    matchUnique(stableBaseGroups, stableOverrideGroups)

    return ResolvedPortalWeek(base.indices.map { idx -> ResolvedPortalCourse(base[idx], matchedByBaseIndex[idx]) })
}

internal fun upsertPortalOverride(
    existing: List<PortalCourseOverride>,
    target: PortalCourse,
    edit: PortalCourseEdit?,
    hidden: Boolean,
    currentBase: List<PortalCourse>,
    idGenerator: () -> String = { UUID.randomUUID().toString() },
): List<PortalCourseOverride> {
    val resolved = resolvePortalWeek(currentBase, existing)
    val matchedOverride = resolved.items.firstOrNull { it.base == target }?.override
    val id = matchedOverride?.id ?: idGenerator()
    val stableKey = target.stableKey()
    val allowRoomChange = stableKey != null && currentBase.count { it.stableKey() == stableKey } == 1
    val updated = PortalCourseOverride(
        id = id,
        source = target,
        hidden = hidden,
        edit = if (hidden) null else edit,
        allowRoomChangeMatch = allowRoomChange,
    )
    val candidate = existing.filterNot { it.id == id } + updated
    // Guard against accumulating orphan overrides when target is already ambiguous in currentBase.
    if (currentBase.isNotEmpty() && resolvePortalWeek(currentBase, candidate).items.none { it.override?.id == id }) {
        return existing
    }
    return candidate
}

internal fun removePortalOverride(
    existing: List<PortalCourseOverride>,
    target: PortalCourse,
    currentBase: List<PortalCourse>,
): List<PortalCourseOverride> {
    val resolved = resolvePortalWeek(currentBase, existing)
    val matchedId = resolved.items.firstOrNull { it.base == target }?.override?.id ?: return existing
    return existing.filterNot { it.id == matchedId }
}

private fun canFallbackWithoutEventId(source: PortalCourse, baseEventCounts: Map<String, Int>): Boolean {
    val sourceEventId = source.normalizedEventId()
    if (sourceEventId.isEmpty() || baseEventCounts.isEmpty()) return true
    // If the eventId is non-unique across the week (e.g. shared calendar-level ID), fall back to content matching.
    return (baseEventCounts[sourceEventId] ?: 0) > 1
}

private data class ExactKey(
    val date: String,
    val name: String,
    val slot: String,
    val teacher: String,
    val location: String,
)

private data class StableKey(
    val date: String,
    val name: String,
    val slot: String,
    val teacher: String,
)

private fun PortalCourse.normalizedEventId(): String = eventId?.trim().orEmpty()
private fun String?.norm(): String = this?.trim().orEmpty()

private val portalSectionRange = Regex("""^\s*(\d+)\s*(?:[-~至—－]\s*(\d+))?\s*节?\s*$""")

internal fun PortalCourse.portalNodeRange(): Pair<Int, Int>? {
    val section = portalSectionRange.matchEntire(sections.norm())?.groupValues
    val start = section?.get(1)?.toIntOrNull()
        ?: startTime.norm().toIntOrNull()
        ?: Periods.FULL_TEMPLATE.firstOrNull { it.start == normalizedClockTime(startTime) }?.node
        ?: return null
    val end = if (section != null) {
        section[2].toIntOrNull() ?: start
    } else {
        endTime.norm().toIntOrNull()
            ?: Periods.FULL_TEMPLATE.firstOrNull { it.end == normalizedClockTime(endTime) }?.node
            ?: return null
    }
    if (start !in 1..Periods.MAX_NODES || end !in start..Periods.MAX_NODES) return null
    return start to end
}

private fun normalizedClockTime(value: String?): String {
    val trimmed = value.norm()
    if (trimmed.isEmpty()) return ""
    return runCatching { LocalTime.parse(trimmed).toString().take(5) }.getOrDefault(trimmed)
}

private fun PortalCourse.slotKey(): String {
    portalNodeRange()?.let { (start, end) -> return "nodes:$start-$end" }
    val start = normalizedClockTime(startTime)
    val end = normalizedClockTime(endTime)
    val sec = sections.norm()
    if (start.isEmpty() && end.isEmpty() && sec.isEmpty()) return ""
    return "time:$start-$end|sec:$sec"
}

private fun PortalCourse.exactKey() = ExactKey(
    date = date.norm(),
    name = name.norm(),
    slot = slotKey(),
    teacher = teacher.norm(),
    location = location.norm(),
)

private fun PortalCourse.stableKey(): StableKey? {
    val d = date.norm()
    val n = name.norm()
    val s = slotKey()
    if (d.isEmpty() || n.isEmpty() || s.isEmpty()) return null
    return StableKey(date = d, name = n, slot = s, teacher = teacher.norm())
}
