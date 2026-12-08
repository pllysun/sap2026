
from pathlib import Path
p=Path("app/src/main/java/edu/csuft/sap/di/Graph.kt")
s=p.read_text(encoding="utf-8")
line="                .followRedirects(false)"
assert s.count(line)==1
s=s.replace(line, "                .addInterceptor(Issue46PortalTransport())\n"+line)
p.write_text(s,encoding="utf-8")
p.with_name("Issue46PortalTransport.kt").write_text(r'''package edu.csuft.sap.di

import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

/** Temporary device fixture. Every school request ends here. */
class Issue46PortalTransport : Interceptor {
    private val initialFetches = AtomicInteger()
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        check(request.header("sap-token") == null)
        val form = request.body as? FormBody
        fun field(name: String): String? =
            form?.let { body -> (0 until body.size).firstOrNull { body.name(it) == name }?.let(body::value) }
        val body = when (request.url.encodedPath) {
            "/token/login/configs" -> """{"code":0,"data":{"loginPageConfig":{"encryptEnabled":false},"loginModeConfig":{"authenticationSmsCodeEnabled":true}}}"""
            "/token/mfa/detect" -> """{"code":0,"data":{"need":false,"state":"fixture"}}"""
            "/token/password/passwordLogin" -> {
                check(field("username") == "480001")
                if (field("password") == "portalpass") """{"code":0,"data":{"accountId":"portal-480001","idToken":"initial-session"}}"""
                else """{"code":1}"""
            }
            "/token/passwordless/smsInit" -> """{"code":0,"data":{"nonce":"fixture-1"}}"""
            "/token/passwordless/smsSend" -> {
                check(field("mobile") in setOf("13800000000", "13800000001"))
                """{"code":0,"data":{"nonce":"\${field("mobile")}"}}"""
            }
            "/token/passwordless/smsLogin" -> {
                check(field("mobile") == field("nonce"))
                if (field("smscode") == "123456") """{"code":0,"data":{"accountId":"portal-480001","idToken":"renewed-session"}}"""
                else """{"code":1}"""
            }
            "/portal-api/v1/calendar/share/schedule/getEvents" -> {
                val token = request.header("X-Id-Token")
                check(token == "initial-session" || token == "renewed-session")
                val date = LocalDate.parse(request.url.queryParameter("startDate")!!).plusDays(1)
                if (token == "initial-session" && initialFetches.incrementAndGet() > 1) """{"code":401}"""
                else """{"code":0,"data":{"schedule":{"$date":{"calendarList":[{"id":"fixture-course","title":"数据结构","address":"明理楼101","startTime":"08:00:00","endTime":"09:40:00","remark":"节次：1-2节"}]}}}}"""
            }
            else -> error("Unexpected fixture path: \${request.url.encodedPath}")
        }
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
            .message("Fixture").body(body.toResponseBody()).build()
    }
}
'''.replace(r'\$','$'),encoding="utf-8")

