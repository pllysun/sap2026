package edu.csuft.sap.ui.grade

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import edu.csuft.sap.BuildConfig
import edu.csuft.sap.data.remote.dto.GradeShareDto
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val GRADE_SHARE_LIMIT_MESSAGE = "有效链接已达 3 条，删除一条后可继续生成"
internal const val GRADE_SHARE_LIMIT = 3

internal data class GradeShareListing(
    val link: GradeShareLink,
    val scope: String,
    val format: GradeExportFormat,
    val createdAt: Long,
    val discriminator: String? = null,
) {
    val creationLabel: String
        get() {
            val created = Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).format(createdFormatter)
            return if (discriminator == null) "创建于 $created" else "创建于 $created · $discriminator"
        }
}

internal fun gradeShareListing(dto: GradeShareDto, baseUrl: String = BuildConfig.BASE_URL): GradeShareListing? {
    val link = gradeShareLink(dto, baseUrl) ?: return null
    val scope = dto.scope?.takeIf { it.isNotBlank() } ?: return null
    val format = GradeExportFormat.entries.firstOrNull { it.extension == dto.format } ?: return null
    return GradeShareListing(link, scope, format, dto.createdAt)
}

internal fun List<GradeShareListing>.activeAt(now: Long): List<GradeShareListing> =
    filter { it.link.expiresAt > now }

internal fun List<GradeShareListing>.distinguishMatchingRows(): List<GradeShareListing> {
    val matchingRows = groupingBy { Triple(it.scope, it.format, it.createdAt) }.eachCount()
    return map { listing ->
        val key = Triple(listing.scope, listing.format, listing.createdAt)
        if (matchingRows.getValue(key) == 1) listing else {
            val digest = MessageDigest.getInstance("SHA-256").digest(listing.link.id.toByteArray(Charsets.UTF_8))
            val discriminator = digest.take(4).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
            listing.copy(discriminator = discriminator)
        }
    }
}

internal fun gradeShareRemainingSeconds(expiresAt: Long, now: Long): Long =
    (expiresAt - now).coerceAtLeast(0).let { millis -> (millis + 999) / 1_000 }

private val createdFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS", Locale.ROOT)

@Composable
internal fun GradeShareListings(
    listings: List<GradeShareListing>?,
    now: Long,
    full: Boolean,
    loadFailed: Boolean,
    enabled: Boolean,
    onRefresh: () -> Unit,
    onSelect: (GradeShareListing) -> Unit,
) {
    Text("有效链接", style = MaterialTheme.typography.labelLarge)
    when {
        loadFailed -> {
            Text("无法读取有效链接")
            TextButton(enabled = enabled, onClick = onRefresh) { Text("重试") }
        }
        listings == null -> Text("正在获取有效链接…")
        listings.isEmpty() -> Text("暂无有效链接")
    }
    if (full) Text(GRADE_SHARE_LIMIT_MESSAGE, color = MaterialTheme.colorScheme.error)
    listings.orEmpty().forEach { listing ->
        val seconds = gradeShareRemainingSeconds(listing.link.expiresAt, now)
        OutlinedButton(enabled = enabled, onClick = { onSelect(listing) }, modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("${listing.scope} · ${listing.format.label}")
                Text("${listing.creationLabel} · 剩余 ${seconds / 60} 分 ${seconds % 60} 秒",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
