package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.dto.GradeDto

/** 身份在读取成绩时固定。即使切回同一账号，也不能继续写入上次选择的文件。 */
class GradeExportSession internal constructor(
    private val owner: String,
    internal val academicAccount: String,
    private val contextVersion: Long,
    val grades: List<GradeDto>,
) {
    internal fun isCurrent(
        displayed: GradeExportSession?,
        currentOwner: String,
        currentAccount: String?,
        currentVersion: Long,
        authorized: Boolean,
    ): Boolean =
        displayed === this && authorized && owner.isNotBlank() && owner != "_" &&
            owner == currentOwner && academicAccount == currentAccount && contextVersion == currentVersion
}
