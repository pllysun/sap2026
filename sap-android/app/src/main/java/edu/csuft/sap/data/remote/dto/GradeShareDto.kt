package edu.csuft.sap.data.remote.dto

data class GradeShareDto(
    val id: String,
    val path: String,
    val createdAt: Long,
    val expiresAt: Long,
    val scope: String? = null,
    val format: String? = null,
)
