package edu.csuft.sap.ui.schedule

import edu.csuft.sap.data.schedule.CourseGroup

private val emptyLocation = Regex("""\(\s*\)|（\s*）""")
private val parenthesizedLocation = Regex("""^([^()（）]+)[(（]([^()（）]*)[)）]$""")
private const val ROOM_NUMBER = """[东西南北中]?\s*(?:[A-Za-z]{1,2}[- ]?)?\d{2,5}[A-Za-z]?"""
private val roomNumber = Regex(ROOM_NUMBER)
private val buildingRoom = Regex("""^.+[楼馆座]\s*($ROOM_NUMBER)$""")

internal fun formatLocation(rawLocation: String?): String? {
    val text = rawLocation.orEmpty().trim()
    if (text.isEmpty() || text.equals("null", ignoreCase = true) || emptyLocation.matches(text)) {
        return null
    }

    val match = parenthesizedLocation.matchEntire(text) ?: return text
    val (outer, inner) = match.destructured
    val building = outer.trim()
    val detail = inner.trim()
    return when {
        detail.isEmpty() -> building.ifBlank { null }
        building.isNotEmpty() && detail.contains(building) -> detail
        else -> text
    }
}

internal fun CourseGroup.formattedLocationSummary(): String? {
    val formatted = locations.mapNotNull(::formatLocation).distinct()
    return when (formatted.size) {
        0 -> null
        1 -> formatted.single()
        else -> "${formatted.size} 处教室"
    }
}

internal fun gridRoomLabel(location: String): String {
    buildingRoom.matchEntire(location)?.let { return it.groupValues[1] }

    val (prefix, detail) = parenthesizedLocation.matchEntire(location)?.destructured ?: return location
    val hasBuildingSuffix = prefix.trimEnd().lastOrNull()?.let { it in "楼馆座" } == true
    return detail.trim().takeIf { hasBuildingSuffix && roomNumber.matches(it) } ?: location
}
