package edu.csuft.sap.data.repository

import com.google.gson.JsonParser
import edu.csuft.sap.data.account.JwMfaState
import edu.csuft.sap.data.remote.ApiService
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.data.remote.apiData
import edu.csuft.sap.data.remote.apiUnit
import edu.csuft.sap.data.remote.dto.ApiResult
import edu.csuft.sap.data.remote.dto.BindRequest
import edu.csuft.sap.data.remote.dto.BindResult
import edu.csuft.sap.data.remote.dto.CaptchaRequest
import edu.csuft.sap.data.remote.dto.EvalAutoRequest
import edu.csuft.sap.data.remote.dto.EvalAnswerRequest
import edu.csuft.sap.data.remote.dto.EvalFormDto
import edu.csuft.sap.data.remote.dto.EvalOverviewDto
import edu.csuft.sap.data.remote.dto.EvalResultDto
import edu.csuft.sap.data.remote.dto.EvalSubmitRequest
import edu.csuft.sap.data.remote.dto.ExamDto
import edu.csuft.sap.data.remote.dto.GradeDto
import edu.csuft.sap.data.remote.dto.GradeShareDto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import edu.csuft.sap.data.remote.dto.JwAccountDto
import edu.csuft.sap.data.remote.dto.JwAccountRemarkRequest
import edu.csuft.sap.data.remote.dto.JwStatus
import edu.csuft.sap.data.remote.dto.ScheduleData
import edu.csuft.sap.data.remote.dto.TermDto
import retrofit2.HttpException
import java.time.Instant

data class GradeSnapshot(val items: List<GradeDto>, val refreshedAt: Long?)

/** 教务接口仓库。数据接口按 account(学号) 维度；account 为 null 时后端取默认学号。 */
class JwRepository(private val api: ApiService) {

    suspend fun status(): Outcome<JwStatus> = apiData { api.jwStatus() }

    suspend fun accounts(): Outcome<List<JwAccountDto>> = apiData { api.jwAccounts() }

    suspend fun updateRemark(account: String, remark: String?): Outcome<Unit> =
        apiUnit { api.updateJwAccountRemark(JwAccountRemarkRequest(account.trim(), remark)) }

    suspend fun bind(account: String, password: String): Outcome<BindResult> =
        apiData { api.jwBind(BindRequest(account.trim(), password)) }

    suspend fun bindCaptcha(challengeId: String, code: String): Outcome<BindResult> =
        apiData { api.jwBindCaptcha(CaptchaRequest(challengeId, code.trim())) }

    suspend fun bindMfa(challengeId: String, code: String): Outcome<BindResult> =
        apiData { api.jwBindMfa(CaptchaRequest(challengeId, code.trim())) }

    suspend fun bindMfaResend(challengeId: String): Outcome<BindResult> =
        apiData { api.jwBindMfaResend(CaptchaRequest(challengeId, "")) }

    suspend fun unbind(account: String): Outcome<Unit> = apiUnit { api.jwUnbind(account) }

    suspend fun schedule(account: String?, term: String?): Outcome<ScheduleData> =
        apiData { api.schedule(account, term) }

    suspend fun terms(account: String?): Outcome<List<TermDto>> = apiData { api.terms(account) }

    suspend fun grades(account: String?): Outcome<GradeSnapshot> {
        var challenge: JwMfaState.Challenge? = null
        val result = apiData<GradeSnapshot> {
            val response = try {
                api.grades(account)
            } catch (e: HttpException) {
                if (e.code() == 428) challenge = readGradeChallenge(e)
                throw e
            }
            val rows = response.data
            val refreshedAt = response.refreshedAt?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.let { runCatching { Instant.parse(it.asString).toEpochMilli().takeIf { at -> at > 0 } }.getOrNull() }
            when {
                response.code != 200 || rows == null -> ApiResult(response.code, response.message)
                // Gson 可将 null 元素读入非空列表；坏行或无效时间都不能覆盖旧缓存。
                rows.any { row: GradeDto? -> row?.courseName.isNullOrBlank() } ->
                    ApiResult(500, "成绩数据不完整，请重试")
                response.refreshedAt != null && refreshedAt == null ->
                    ApiResult(500, "成绩刷新时间无效，请重试")
                else -> ApiResult(200, response.message, GradeSnapshot(rows, refreshedAt))
            }
        }
        return if (result is Outcome.Error && challenge != null) result.copy(jwChallenge = challenge) else result
    }

    private fun readGradeChallenge(error: HttpException): JwMfaState.Challenge? = runCatching {
        val body = error.response()?.errorBody()?.use { it.string() } ?: return null
        val data = JsonParser.parseString(body).asJsonObject.getAsJsonObject("data")
        val id = data.get("challengeId").asString.takeIf(String::isNotBlank) ?: return null
        JwMfaState.Challenge(id, data.get("phone")?.takeUnless { it.isJsonNull }?.asString.orEmpty())
    }.getOrNull()

    internal suspend fun createGradeShare(
        token: String,
        account: String,
        format: String,
        filename: String,
        scope: String,
        content: ByteArray,
    ): Outcome<GradeShareDto> = apiData {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = content.size.toLong()

            // A network retry must not use a second slot after an uncertain response.
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.write(content) }
        }
        api.createGradeShare(token, account, format, filename, scope, body)
    }

    internal suspend fun gradeShares(token: String, account: String): Outcome<List<GradeShareDto>> =
        apiData { api.gradeShares(token, account) }

    internal suspend fun deleteGradeShare(token: String, account: String, id: String): Outcome<Unit> =
        apiUnit { api.deleteGradeShare(token, id, account) }

    suspend fun exams(account: String?, term: String?): Outcome<List<ExamDto>> =
        apiData { api.exams(account, term) }

    /** selector 传评教任务 id，可精确读取不同学年/轮次。 */
    suspend fun evalList(account: String?, selector: String?): Outcome<EvalOverviewDto> =
        apiData { api.evalList(account, selector) }

    suspend fun evalForm(account: String?, taskId: Long, courseId: Long): Outcome<EvalFormDto> =
        apiData { api.evalForm(account, taskId, courseId) }

    suspend fun evalSubmit(account: String?, taskId: Long, courseId: Long,
                           answers: List<EvalAnswerRequest>): Outcome<EvalResultDto> =
        apiData { api.evalSubmit(EvalSubmitRequest(account, taskId, courseId, answers)) }

    suspend fun evalAuto(account: String?, taskId: Long?,
                         comment: String?): Outcome<List<EvalResultDto>> =
        apiData { api.evalAuto(EvalAutoRequest(account, taskId, comment)) }
}
