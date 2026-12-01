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
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

internal val PORTAL_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

internal data class PortalWeek(val monday: LocalDate) {
    val sunday: LocalDate get() = monday.plusDays(6)

    companion object {
        fun containing(now: Instant) = PortalWeek(
            now.atZone(PORTAL_ZONE).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
        )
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
)

internal class PortalSession(val identity: String, val token: String)

internal class PortalRequestException(
    val userMessage: String,
    val sessionExpired: Boolean = false,
) : IOException(userMessage)

/** Uses its own HTTP client, independent of SAP credentials, logging and interceptors. */
internal class QuickScheduleClient(
    private val http: OkHttpClient,
    private val deviceId: String,
    private val deviceInfo: String,
) {
    fun login(username: String, password: String): PortalSession {
        val config = authData(call(authUrl("login/configs")).obj()).get("loginPageConfig").obj()
        if (config == null) throw PortalRequestException("学校登录配置异常，请稍后重试")

        val detection = authData(call(
            authUrl("mfa/detect"),
            FormBody.Builder().add("username", username).add("deviceId", deviceId).build(),
        ).obj())
        if (detection.flag("mfaEnabled") && detection.flag("need")) {
            throw PortalRequestException("该学校账号需要二次验证，请使用无需二次验证的账号")
        }

        val key = if (config.flag("encryptEnabled", default = true)) {
            val raw = call(authUrl("jwt/publicKey"))
            val json = raw.obj()
            val pem = if (json == null) parse(raw).textValue().ifBlank { raw } else authDataValue(json).textValue()
            decodePublicKey(pem)
        } else null
        val credentials = FormBody.Builder()
            .add("username", key?.let { encrypt(it, username) } ?: username)
            .add("password", key?.let { encrypt(it, password) } ?: password)
            .add("appId", "APP_ID")
            .add("deviceId", deviceId)
            .add("osType", "android")
            .add("geo", "")
            .add("mfaState", detection.text("state"))
            .build()
        val result = call(authUrl("password/passwordLogin"), credentials).obj()
        if (result?.text("code") == "100000") {
            throw PortalRequestException("该学校账号需要选择门户身份，请使用可直接登录的账号")
        }
        val data = result?.get("data").obj()
        val token = data?.text("idToken").orEmpty()
        if (result?.text("code") != "0" || token.isBlank()) {
            throw PortalRequestException("学校认证失败，请检查账号和密码后重试")
        }
        return PortalSession(portalIdentity(data, token), token)
    }

    fun fetchWeek(session: PortalSession, week: PortalWeek): List<PortalCourse> {
        // The portal takes padded bounds. Only the seven days of the requested week enter the cache.
        val url = PORTAL_EVENTS.newBuilder()
            .addQueryParameter("startDate", week.monday.minusDays(1).toString())
            .addQueryParameter("endDate", week.sunday.plusDays(1).toString())
            .addQueryParameter("reqType", "DateView")
            .addQueryParameter("random_number", System.currentTimeMillis().toString())
            .build()
        val result = call(url, token = session.token).obj() ?: throw invalidSchedule()
        when (result.text("code")) {
            "401", "403" -> throw expired()
            "", "0" -> Unit
            else -> throw PortalRequestException("学校校园门户暂时无法提供课表")
        }
        val schedule = result.get("data").obj()?.get("schedule").obj() ?: throw invalidSchedule()
        return (0L..6L).flatMap { shift ->
            val date = week.monday.plusDays(shift).toString()
            val entry = schedule.get(date) ?: return@flatMap emptyList()
            val list = parseEmbedded(entry.obj()?.get("calendarList"))
                ?.takeIf { it.isJsonArray }?.asJsonArray ?: throw invalidSchedule()
            list.map { value ->
                val course = value.obj() ?: throw invalidSchedule()
                val remark = course.text("remark")
                PortalCourse(
                    date = date,
                    name = course.text("title", "name", "courseName", "KCMC", "kcmc").ifBlank { "未命名课程" },
                    teacher = course.text("teacherString", "teacherName", "teacher", "JSXM")
                        .ifBlank { remarkField(remark, "任课教师") },
                    location = course.text("address", "roomString", "classroom", "room", "JASMC"),
                    startTime = course.text("startTime", "startUnit", "startSection"),
                    endTime = course.text("endTime", "endUnit", "endSection"),
                    sections = remarkField(remark, "节次"),
                )
            }
        }
    }

    private fun authUrl(path: String) = CAS.resolve(path)!!

    private fun call(url: HttpUrl, form: FormBody? = null, token: String? = null): String {
        val request = Request.Builder().url(url)
            .header("Accept", "application/json")
            .header("Accept-Language", "zh-CN")
            .header("Cache-Control", "no-store")
            .header("X-Terminal-Info", "app")
            .header("X-Device-Infos", deviceInfo)
            .apply {
                form?.let { post(it) }
                token?.let { header("X-Id-Token", it) }
            }.build()
        return http.newCall(request).execute().use { response ->
            if (token != null && response.code in listOf(401, 403)) throw expired()
            if (!response.isSuccessful) throw PortalRequestException("学校服务暂时无法完成请求")
            response.body?.string().orEmpty()
        }
    }

    private companion object {
        val CAS = "https://cas.csuft.edu.cn/token/".toHttpUrl()
        val PORTAL_EVENTS =
            "https://portal.csuft.edu.cn/portal-api/v1/calendar/share/schedule/getEvents".toHttpUrl()
    }
}

private fun authDataValue(result: JsonObject?): JsonElement {
    if (result?.text("code") != "0") throw PortalRequestException("学校服务暂时无法完成认证")
    return result.get("data") ?: throw PortalRequestException("学校认证响应缺少数据")
}

private fun authData(result: JsonObject?): JsonObject = authDataValue(result).obj()
    ?: throw PortalRequestException("学校认证响应格式异常")

private fun decodePublicKey(value: String) = runCatching {
    val body = value.removePrefix("-----BEGIN PUBLIC KEY-----")
        .replace("-----END PUBLIC KEY-----", "").filterNot(Char::isWhitespace)
    KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(body)))
}.getOrElse { throw PortalRequestException("学校认证公钥格式异常") }

private fun encrypt(key: java.security.PublicKey, value: String): String {
    val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    return "__RSA__" + Base64.getEncoder().encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)))
}

private fun portalIdentity(data: JsonObject?, token: String): String {
    data?.text("accountId")?.takeIf(String::isNotBlank)?.let { return it }
    // Token claims come only from the successful TLS-authenticated CAS response.
    val claims = runCatching {
        val encoded = token.split('.').takeIf { it.size == 3 }?.get(1) ?: return@runCatching null
        Base64.getUrlDecoder().decode(encoded).toString(Charsets.UTF_8).obj()
    }.getOrNull()
    claims?.text("accountId")?.takeIf(String::isNotBlank)?.let { return it }
    return claims?.text("sub")?.takeIf(String::isNotBlank)?.let { "subject:$it" }
        ?: "local:${UUID.randomUUID()}"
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
private fun JsonObject.flag(key: String, default: Boolean = false): Boolean =
    text(key).lowercase().toBooleanStrictOrNull() ?: default
private fun invalidSchedule() = PortalRequestException("学校返回的课表格式异常")
private fun expired() = PortalRequestException("学校门户登录已失效，请重新登录", sessionExpired = true)
