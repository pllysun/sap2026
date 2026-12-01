package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.CountDownLatch
import javax.crypto.Cipher
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickScheduleClientTest {
    @Test fun passwordLoginImmediatelyFetchesTheBeijingWeekFromTheSchoolPortal() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(
            requests,
            """{"code":0,"data":{"loginPageConfig":{"encryptEnabled":false}}}""",
            """{"code":0,"data":{"mfaEnabled":false,"state":"fixture-state"}}""",
            """{"code":0,"data":{"accountId":"identity-1","idToken":"fixture-token"}}""",
            """{"code":0,"data":{"schedule":{
                "2026-12-06":{"calendarList":[{"title":"数据库","startTime":"08:00:00","endTime":"09:40:00"}]},
                "2026-12-07":{"calendarList":[{"title":"数据结构","address":"明理楼101","remark":"任课教师：陈老师；节次：1-2节","startTime":"08:00:00","endTime":"09:40:00"}]}
            }}}""",
        )

        val session = (client.login("student", "fixture-password") as PortalLoginResult.Authenticated).session
        val week = PortalWeek.containing(Instant.parse("2026-12-06T16:00:00Z"))
        val courses = client.fetchWeek(session, week)

        assertEquals("2026-12-07", week.monday.toString())
        assertEquals(listOf("cas.csuft.edu.cn", "cas.csuft.edu.cn", "cas.csuft.edu.cn", "portal.csuft.edu.cn"),
            requests.map { it.url.host })
        val passwordRequest = requests[2]
        assertFalse(passwordRequest.url.toString().contains("fixture-password"))
        val fields = passwordRequest.body as FormBody
        assertEquals("fixture-password", (0 until fields.size).first { fields.name(it) == "password" }.let(fields::value))
        assertEquals("identity-1", session.identity)
        assertEquals("fixture-token", requests.last().header("X-Id-Token"))
        assertEquals("2026-12-06", requests.last().url.queryParameter("startDate"))
        assertEquals("2026-12-14", requests.last().url.queryParameter("endDate"))
        assertEquals(LocalDate.of(2026, 12, 7), LocalDate.parse(courses.single().date))
        assertEquals("数据结构", courses.single().name)
        assertEquals("陈老师", courses.single().teacher)
    }

    @Test fun aSuccessfulEmptyWeekDiffersFromAMalformedSchedule() = runBlocking {
        val client = client(
            mutableListOf(),
            """{"code":0,"data":{"schedule":{}}}""",
            """{"code":0,"data":{}}""",
            """{"code":0,"data":{"schedule":{"error":"unavailable"}}}""",
        )
        val week = PortalWeek.containing(Instant.parse("2026-12-01T04:00:00Z"))
        val session = PortalSession("identity", "fixture-token")

        assertEquals(emptyList<PortalCourse>(), client.fetchWeek(session, week))
        repeat(2) {
            assertTrue(runCatching { client.fetchWeek(session, week) }.exceptionOrNull() is PortalRequestException)
        }
    }

    @Test fun theSchoolRsaPemEncryptsBothLoginFields() = runBlocking {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = "-----BEGIN PUBLIC KEY-----\n" + Base64.getEncoder().encodeToString(keys.public.encoded) +
            "\n-----END PUBLIC KEY-----\n"
        val requests = mutableListOf<Request>()
        val client = client(
            requests,
            """{"code":0,"data":{"loginPageConfig":{"encryptEnabled":true}}}""",
            """{"code":0,"data":{"state":"fixture-state"}}""",
            pem,
            """{"code":0,"data":{"accountId":"student-1","idToken":"fixture-token"}}""",
        )

        client.login("fixture-student", "fixture-password")

        fun decrypt(value: String): String {
            assertTrue(value.startsWith("__RSA__"))
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(Cipher.DECRYPT_MODE, keys.private) }
            return cipher.doFinal(Base64.getDecoder().decode(value.removePrefix("__RSA__"))).toString(Charsets.UTF_8)
        }
        val request = requests.last()
        assertEquals("fixture-student", decrypt(request.field("username")))
        assertEquals("fixture-password", decrypt(request.field("password")))
        assertEquals("fixture-state", request.field("mfaState"))
    }

    @Test fun smsUsesTheNonceReturnedBySendAndCanOpenAWeekForASingleIdentity() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(requests, SMS_CONFIG, SMS_INIT, SMS_SENT,
            """{"code":0,"data":{"accountId":"student-1","idToken":"single-identity-token"}}""", EMPTY_WEEK)

        val challenge = client.sendSms("13800000000")
        val session = (client.loginWithSms(challenge, "123456") as PortalLoginResult.Authenticated).session
        client.fetchWeek(session, PortalWeek(LocalDate.of(2026, 11, 30)))

        assertEquals("initial-nonce", requests[2].field("nonce"))
        assertEquals("rotated-nonce", requests[3].field("nonce"))
        assertEquals("single-identity-token", requests[4].header("X-Id-Token"))
        assertEquals("student-1", session.identity)
    }

    @Test fun thePortalIssuesASessionOnlyAfterTheUserConfirmsAnIdentity() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(requests, SMS_CONFIG, SMS_INIT, SMS_SENT,
            """{"code":100000,"data":{"cid":"fixture-cid","accounts":[{"id":"a","name":"本科生"},{"id":"b","name":"研究生"}]}}""",
            """{"code":0,"data":{"accountId":"b","idToken":"selected-identity-token"}}""",
            """{"code":0,"data":{"schedule":{"2026-12-01":{"calendarList":[{"title":"研究生课程"}]}}}}""")

        val challenge = client.sendSms("13800000000")
        val choices = client.loginWithSms(challenge, "123456") as PortalLoginResult.ChooseIdentity
        assertEquals(listOf("本科生", "研究生"), choices.identities.map { it.label })
        assertEquals("/token/passwordless/smsLogin", requests.last().url.encodedPath)
        assertEquals(4, requests.size)

        val selected = client.chooseIdentity(choices, choices.identities.last())
        val week = PortalWeek.containing(Instant.parse("2026-12-01T11:00:00Z"))
        val courses = client.fetchWeek(selected, week)
        assertEquals("b", requests[4].field("accountId"))
        assertEquals("fixture-cid", requests[4].field("cid"))
        assertEquals("b", selected.identity)
        assertEquals("selected-identity-token", requests.last().header("X-Id-Token"))
        assertEquals("研究生课程", courses.single().name)
        assertEquals("2026-12-01", courses.single().date)
    }

    @Test fun sameNameIdentitiesAreDistinguishableAndMismatchedCasIdentityIsRejected() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(requests, SMS_CONFIG, SMS_INIT, SMS_SENT,
            """{"code":100000,"data":{"cid":"fixture-cid","accounts":[{"id":"a","name":"同一姓名"},{"id":"b","name":"同一姓名"}]}}""",
            """{"code":0,"data":{"accountId":"a","idToken":"other-identity-token"}}""")
        val challenge = client.sendSms("13800000000")
        val choices = client.loginWithSms(challenge, "123456") as PortalLoginResult.ChooseIdentity

        assertEquals(listOf("同一姓名 · a", "同一姓名 · b"), choices.identities.map { it.label })
        val failure = runCatching { client.chooseIdentity(choices, choices.identities.last()) }.exceptionOrNull()

        assertTrue(failure is PortalRequestException)
        assertEquals("/token/login/accountChoose", requests.last().url.encodedPath)
    }

    @Test fun cancellingDuringConfigurationDoesNotSendAnSms() = runBlocking {
        val firstRequest = CompletableDeferred<Unit>()
        val allowResponse = CountDownLatch(1)
        val requests = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request().url.encodedPath
            firstRequest.complete(Unit)
            allowResponse.await()
            response(chain.request(), SMS_CONFIG)
        }.build()
        val client = QuickScheduleClient(http, "fixture-device", """{"system":"android"}""")
        val login = launch { client.sendSms("13800000000") }
        try {
            firstRequest.await()
            login.cancelAndJoin()
            assertEquals(listOf("/token/login/configs"), requests)
        } finally {
            allowResponse.countDown()
        }
    }

    private fun Request.field(name: String): String {
        val form = body as FormBody
        return (0 until form.size).first { form.name(it) == name }.let(form::value)
    }

    private fun client(requests: MutableList<Request>, vararg bodies: String): QuickScheduleClient {
        val responses = bodies.iterator()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            response(request, responses.next())
        }.build()
        return QuickScheduleClient(http, "fixture-device", """{"system":"android"}""")
    }

    private fun response(request: Request, body: String): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody()).build()

    private companion object {
        const val SMS_CONFIG = """{"code":0,"data":{"loginModeConfig":{"authenticationSmsCodeEnabled":true}}}"""
        const val SMS_INIT = """{"code":0,"data":{"nonce":"initial-nonce"}}"""
        const val SMS_SENT = """{"code":0,"data":{"nonce":"rotated-nonce"}}"""
        const val EMPTY_WEEK = """{"code":0,"data":{"schedule":{}}}"""
    }
}
