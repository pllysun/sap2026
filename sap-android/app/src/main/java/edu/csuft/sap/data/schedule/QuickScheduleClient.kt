package edu.csuft.sap.data.schedule

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

internal val PORTAL_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

internal data class PortalWeek(val monday: LocalDate) {
    val sunday: LocalDate get() = monday.plusDays(6)

    fun previous() = PortalWeek(monday.minusWeeks(1))

    fun next() = PortalWeek(monday.plusWeeks(1))

    companion object {
        fun containing(now: Instant) = onDate(now.atZone(PORTAL_ZONE).toLocalDate())

        fun onDate(date: LocalDate) =
            PortalWeek(date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
    }
}

internal data class PortalCourse(
    val date: String,
    val name: String,
    val teacher: String,
    val location: String,
    val startTime: String,
    val endTime: String,
    val sections: String,
    val eventId: String? = null,
    val startNode: Int? = null,
    val endNode: Int? = null,
)

internal class PortalSession(
    val identity: String,
    val token: String,
    val label: String? = null,
    val revision: String? = null,
)

internal class PortalSmsChallenge(val mobile: String, val nonce: String)

internal data class PortalIdentity(val id: String, val label: String)

internal enum class PortalMfaMethod(
    val label: String,
    val path: String,
    val availabilityField: String,
    val contactField: String,
) {
    PHONE("安全手机", "securephone", "mfaTypeSecurePhone", "securePhone"),
    EMAIL("安全邮箱", "secureemail", "mfaTypeSecureEmail", "secureEmail"),
}

internal class PortalMfaChallenge(
    val login: PortalLoginResult.VerifyMfa,
    val method: PortalMfaMethod,
    val contact: String,
    val server: HttpUrl,
    val gid: String,
)

internal sealed interface PortalLoginResult {
    class Authenticated(val session: PortalSession) : PortalLoginResult
    class ChooseIdentity(val cid: String, val identities: List<PortalIdentity>) : PortalLoginResult
    class VerifyMfa(val methods: List<PortalMfaMethod>, val state: String, val credentials: FormBody) : PortalLoginResult
}

internal open class PortalRequestException(
    val userMessage: String,
    val sessionExpired: Boolean = false,
) : IOException(userMessage)

internal class PortalMfaException(message: String, val restartLogin: Boolean) : PortalRequestException(message)

internal class PortalMfaUnboundException(val method: PortalMfaMethod) :
    PortalRequestException("学校账号未绑定${method.label}，请到学校校园门户核实")

/** Uses its own HTTP client, independent of SAP credentials, logging and interceptors. */
internal class QuickScheduleClient(
    private val http: OkHttpClient,
    private val deviceId: String,
    private val deviceInfo: String,
) {
    suspend fun login(username: String, password: String): PortalLoginResult {
        val config = loginConfigs().get("loginPageConfig").obj()
        if (config == null) throw PortalRequestException("学校登录配置异常，请稍后重试")

        val detection = authData(call(
            authUrl("mfa/detect"),
            FormBody.Builder().add("username", username).add("deviceId", deviceId).build(),
        ).obj())
        val state = detection.text("state")
        val needsMfa = detection.flag("need")
        val methods = if (needsMfa) {
            PortalMfaMethod.entries.filter { detection.flag(it.availabilityField) }
                .ifEmpty { throw PortalRequestException("学校未提供安全手机或安全邮箱验证，请到学校校园门户核实") }
        } else emptyList()
        if (needsMfa && state.isBlank()) throw mfaLoginExpired()

        val key = if (config.flag("encryptEnabled", default = true)) {
            val raw = call(authUrl("jwt/publicKey"))
            val json = raw.obj()
            val pem = if (json == null) parse(raw).textValue().ifBlank { raw } else authDataValue(json).textValue()
            decodePublicKey(pem)
        } else null
        val credentials = loginForm()
            .add("username", key?.let { encrypt(it, username) } ?: username)
            .add("password", key?.let { encrypt(it, password) } ?: password)
            .add("mfaState", state)
            .build()
        return if (needsMfa) PortalLoginResult.VerifyMfa(methods, state, credentials) else submitPassword(credentials)
    }

    suspend fun initMfa(login: PortalLoginResult.VerifyMfa, method: PortalMfaMethod): PortalMfaChallenge {
        require(method in login.methods)
        val url = authUrl("mfa/initByType/${method.path}").newBuilder()
            .addQueryParameter("state", login.state)
            .build()
        val result = call(url, onMfaExpiry = ::mfaLoginExpired).obj()
        if (result.mfaExpired()) throw mfaLoginExpired()
        val data = authData(result, "学校暂时无法初始化二次验证，请重试或重新登录")
        val contact = data.text(method.contactField).ifBlank { throw PortalMfaUnboundException(method) }
        val server = data.text("attestServerUrl").toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.port == 443 && it.host.endsWith(".csuft.edu.cn") &&
                it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null
        } ?: throw PortalRequestException("学校返回的二次验证地址无效，请重新登录")
        return PortalMfaChallenge(login, method, contact, server, data.requiredField("gid"))
    }

    suspend fun sendMfaCode(challenge: PortalMfaChallenge) {
        if (guardMfa(challenge, "send").text("code") != "0") {
            throw PortalRequestException("学校暂未发送验证码，请稍后重试")
        }
    }

    suspend fun verifyMfa(challenge: PortalMfaChallenge, code: String): PortalLoginResult {
        val result = guardMfa(challenge, "valid", code)
        if (result.text("code") != "0" || result.get("data").obj()?.text("status") != "2") {
            throw PortalRequestException("验证码验证失败，请核对验证码后重试")
        }
        return try {
            submitPassword(challenge.login.credentials)
        } catch (e: PortalRequestException) {
            throw PortalMfaException(e.userMessage, restartLogin = true)
        } catch (_: IOException) {
            throw PortalMfaException("学校登录未完成，请重新登录", restartLogin = true)
        }
    }

    private suspend fun guardMfa(challenge: PortalMfaChallenge, action: String, code: String? = null): JsonObject {
        val url = challenge.server.newBuilder()
            .addPathSegments("api/guard/${challenge.method.path}/$action")
            .build()
        val body = JsonObject().apply {
            addProperty("gid", challenge.gid)
            code?.let { addProperty("code", it) }
        }.toString().toRequestBody(JSON)
        val result = call(url, body, onMfaExpiry = ::mfaChallengeExpired).obj()
            ?: throw PortalRequestException("学校二次验证响应异常，请稍后重试")
        if (result.mfaExpired()) throw mfaChallengeExpired()
        return result
    }

    private suspend fun submitPassword(credentials: FormBody) = loginResult(
        call(authUrl("password/passwordLogin"), credentials).obj(),
        "学校认证失败，请检查账号和密码后重试",
    )

    suspend fun sendSms(mobile: String): PortalSmsChallenge {
        val config = loginConfigs().get("loginModeConfig").obj()
        if (config?.flag("authenticationSmsCodeEnabled") != true) {
            throw PortalRequestException("学校当前未开放短信验证码登录")
        }
        val initial = authData(call(authUrl("passwordless/smsInit")).obj()).requiredField("nonce")
        val form = FormBody.Builder().add("mobile", mobile).add("nonce", initial).build()
        val response = call(authUrl("passwordless/smsSend"), form).obj()
        val sent = authData(response, "学校暂未发送验证码，请核对学校账号绑定的手机号后重试")
        return PortalSmsChallenge(mobile, sent.requiredField("nonce"))
    }

    suspend fun loginWithSms(challenge: PortalSmsChallenge, code: String): PortalLoginResult {
        val form = loginForm().add("mobile", challenge.mobile).add("smscode", code).add("nonce", challenge.nonce).build()
        return loginResult(
            call(authUrl("passwordless/smsLogin"), form).obj(),
            "验证码验证失败，请检查验证码或重新获取",
        )
    }

    suspend fun chooseIdentity(choice: PortalLoginResult.ChooseIdentity, identity: PortalIdentity): PortalSession {
        require(identity in choice.identities)
        val form = FormBody.Builder().add("accountId", identity.id).add("cid", choice.cid).build()
        val data = authData(call(authUrl("login/accountChoose"), form).obj(), "选择学校门户身份失败，请重新登录")
        val token = data.requiredField("idToken")
        val confirmed = confirmedPortalIdentity(data, token)
        if (confirmed != null && confirmed != identity.id) {
            throw PortalRequestException("学校确认的身份与选择不一致，请重新登录")
        }
        return PortalSession(confirmed ?: identity.id, token, identity.label)
    }

    private suspend fun loginConfigs() = authData(call(authUrl("login/configs")).obj())

    private fun loginForm() = FormBody.Builder().add("appId", "APP_ID").add("deviceId", deviceId)
        .add("osType", "android").add("geo", "")

    private fun loginResult(result: JsonObject?, failure: String): PortalLoginResult {
        val data = result?.get("data").obj()
        return when (result?.text("code")) {
            "0" -> {
                val token = data?.requiredField("idToken") ?: throw PortalRequestException(failure)
                val identity = confirmedPortalIdentity(data, token) ?: "local:${UUID.randomUUID()}"
                PortalLoginResult.Authenticated(PortalSession(identity, token, data.text("name", "userName", "accountName").ifBlank { null }))
            }
            "100000" -> parseIdentityChoices(data)
            else -> throw PortalRequestException(failure)
        }
    }

    suspend fun fetchWeek(session: PortalSession, week: PortalWeek): List<PortalCourse> {
        // The portal takes padded bounds. Only the seven days of the requested week enter the cache.
        val url = PORTAL_EVENTS.newBuilder()
            .addQueryParameter("startDate", week.monday.minusDays(1).toString())
            .addQueryParameter("endDate", week.sunday.plusDays(1).toString())
            .addQueryParameter("reqType", "DateView")
            .addQueryParameter("random_number", System.currentTimeMillis().toString())
            .build()
        val result = call(url, token = session.token).obj() ?: throw invalidSchedule()
        val code = result.text("code")
        when (if (result.has("code")) code else "0") {
            "401", "403" -> throw expired()
            "0" -> Unit
            else -> throw PortalRequestException("学校校园门户暂时无法提供课表")
        }
        val data = result.get("data")
        // The portal returns an explicit null data field with code 0 for a week with no events.
        if (code == "0" && data?.isJsonNull == true) return emptyList()
        val schedule = data.obj()?.get("schedule").obj() ?: throw invalidSchedule()
        if (schedule.keySet().any { runCatching { LocalDate.parse(it) }.isFailure }) throw invalidSchedule()
        return (0L..6L).flatMap { shift ->
            val date = week.monday.plusDays(shift).toString()
            val entry = schedule.get(date) ?: return@flatMap emptyList()
            val list = parseEmbedded(entry.obj()?.get("calendarList"))
                ?.takeIf { it.isJsonArray }?.asJsonArray ?: throw invalidSchedule()
            list.map { value ->
                val course = value.obj()?.takeUnless { it.entrySet().isEmpty() } ?: throw invalidSchedule()
                val remark = course.text("remark")
                PortalCourse(
                    date = date,
                    name = course.text("title", "name", "courseName", "KCMC", "kcmc").ifBlank { "未命名课程" },
                    teacher = course.text("teacherString", "teacherName", "teacher", "JSXM")
                        .ifBlank { remarkField(remark, "任课教师") },
                    location = course.text("address", "roomString", "classroom", "room", "JASMC"),
                    startTime = course.timeValue("startTime", "startUnit", "startSection"),
                    endTime = course.timeValue("endTime", "endUnit", "endSection"),
                    sections = remarkField(remark, "节次"),
                    eventId = course.text("id", "eventId", "scheduleId").ifBlank { null },
                    startNode = course.nodeValue("startSection", "startUnit", "startTime"),
                    endNode = course.nodeValue("endSection", "endUnit", "endTime"),
                )
            }
        }
    }

    private fun authUrl(path: String) = CAS.resolve(path)!!

    private suspend fun call(
        url: HttpUrl,
        body: RequestBody? = null,
        token: String? = null,
        onMfaExpiry: (() -> PortalMfaException)? = null,
    ): String =
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder().url(url)
                .header("Accept", "application/json")
                .header("Accept-Language", "zh-CN")
                .header("Cache-Control", "no-store")
                .header("X-Terminal-Info", "app")
                .header("X-Device-Infos", deviceInfo)
                .apply {
                    body?.let { post(it) }
                    token?.let { header("X-Id-Token", it) }
                }.build()
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            if (token != null && it.code in listOf(401, 403)) throw expired()
                            if (!it.isSuccessful) {
                                if (onMfaExpiry != null &&
                                    (it.code == 410 || it.body?.string().orEmpty().obj().mfaExpired())
                                ) throw onMfaExpiry()
                                throw PortalRequestException("学校服务暂时无法完成请求")
                            }
                            it.body?.string().orEmpty()
                        }
                    })
                }
            })
        }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val CAS = "https://cas.csuft.edu.cn/token/".toHttpUrl()
        val PORTAL_EVENTS =
            "https://portal.csuft.edu.cn/portal-api/v1/calendar/share/schedule/getEvents".toHttpUrl()
    }
}

private fun JsonObject?.mfaExpired(): Boolean = this?.get("data").obj()?.text("result") == "expired"

private fun mfaLoginExpired() = PortalMfaException("学校二次验证已失效，请重新登录", restartLogin = true)

private fun mfaChallengeExpired() =
    PortalMfaException("验证码挑战已过期，请重新获取验证码", restartLogin = false)

private fun authDataValue(result: JsonObject?, failure: String = "学校服务暂时无法完成认证"): JsonElement {
    if (result?.text("code") != "0") throw PortalRequestException(failure)
    return result.get("data") ?: throw PortalRequestException("学校认证响应缺少数据")
}

private fun authData(result: JsonObject?, failure: String = "学校服务暂时无法完成认证"): JsonObject =
    authDataValue(result, failure).obj()
    ?: throw PortalRequestException("学校认证响应格式异常")

private fun JsonObject.requiredField(key: String): String = text(key).ifBlank {
    throw PortalRequestException("学校认证响应缺少必要数据，请重新登录")
}

private fun parseIdentityChoices(data: JsonObject?): PortalLoginResult.ChooseIdentity {
    val failure = "学校未返回可选身份，请重新登录"
    val cid = data?.text("cid").orEmpty().ifBlank { throw PortalRequestException(failure) }
    val accounts = parseEmbedded(data?.get("accounts"))?.takeIf { it.isJsonArray }?.asJsonArray
        ?: throw PortalRequestException(failure)
    val identities = accounts.mapNotNull { entry ->
        val identity = entry.obj() ?: return@mapNotNull null
        val id = identity.text("id", "accountId").ifBlank { return@mapNotNull null }
        val name = identity.text("name", "userName")
        val description = identity.text("identityName", "roleName", "accountTypeName")
        val accountName = identity.text("accountName", "username", "code")
        val label = listOf(name, description, accountName).filter(String::isNotBlank).distinct().joinToString(" · ")
        PortalIdentity(id, label.ifBlank { id })
    }.distinctBy(PortalIdentity::id)
    if (identities.isEmpty()) throw PortalRequestException(failure)
    val labels = identities.groupingBy(PortalIdentity::label).eachCount()
    return PortalLoginResult.ChooseIdentity(cid, identities.map { option ->
        if (labels.getValue(option.label) == 1) option else option.copy(label = "${option.label} · ${option.id}")
    })
}

private fun decodePublicKey(value: String) = runCatching {
    val body = value.trim().removePrefix("-----BEGIN PUBLIC KEY-----")
        .replace("-----END PUBLIC KEY-----", "").filterNot(Char::isWhitespace)
    KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(body)))
}.getOrElse { throw PortalRequestException("学校认证公钥格式异常") }

private fun encrypt(key: java.security.PublicKey, value: String): String {
    val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    return "__RSA__" + Base64.getEncoder().encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)))
}

private fun confirmedPortalIdentity(data: JsonObject, token: String): String? {
    val accountId = data.text("accountId").takeIf(String::isNotBlank)
    // Token claims come only from the successful TLS-authenticated CAS response.
    val claims = runCatching {
        val encoded = token.split('.').takeIf { it.size == 3 }?.get(1) ?: return@runCatching null
        Base64.getUrlDecoder().decode(encoded).toString(Charsets.UTF_8).obj()
    }.getOrNull()
    val claimId = claims?.text("accountId")?.takeIf(String::isNotBlank)
    if (accountId != null && claimId != null && accountId != claimId) {
        throw PortalRequestException("学校返回的身份信息不一致，请重新登录")
    }
    return accountId ?: claimId
}

private fun remarkField(remark: String, label: String): String =
    remark.split(';', '；', '\n').firstNotNullOfOrNull { field ->
        val parts = field.split(':', '：', limit = 2)
        parts.getOrNull(1)?.trim()?.takeIf { parts.first().trim() == label }
    }.orEmpty()

private fun parse(value: String): JsonElement? = runCatching { JsonParser.parseString(value) }.getOrNull()
private fun parseEmbedded(value: JsonElement?): JsonElement? =
    if (value?.isJsonPrimitive == true && value.asJsonPrimitive.isString) parse(value.asString) else value
private fun String.obj() = parse(this).obj()
private fun JsonElement?.obj() = parseEmbedded(this)?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonElement?.textValue(): String = this?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
private fun JsonObject.text(vararg keys: String): String =
    keys.firstNotNullOfOrNull { get(it).textValue().takeIf(String::isNotBlank) }.orEmpty()
private fun JsonObject.timeValue(vararg keys: String): String =
    keys.firstNotNullOfOrNull { get(it).textValue().takeIf { value -> parseCourseClockTime(value) != null } }
        ?: text(*keys)
private fun JsonObject.nodeValue(vararg keys: String): Int? =
    keys.firstNotNullOfOrNull { get(it).textValue().toIntOrNull() }
private fun JsonObject.flag(key: String, default: Boolean = false): Boolean =
    text(key).lowercase().toBooleanStrictOrNull() ?: default
private fun invalidSchedule() = PortalRequestException("学校返回的课表格式异常")
private fun expired() = PortalRequestException("学校门户登录已失效，请重新登录", sessionExpired = true)
