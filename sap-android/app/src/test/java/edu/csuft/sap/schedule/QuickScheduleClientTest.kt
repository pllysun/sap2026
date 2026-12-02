package edu.csuft.sap.data.schedule

import com.google.gson.JsonParser
import java.security.KeyPairGenerator
import java.time.Instant
import java.time.LocalDate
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
import okio.Buffer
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
                "2026-12-07":{"calendarList":[{"id":"evt-42","title":"数据结构","address":"明理楼101","remark":"任课教师：陈老师；节次：1-2节","startTime":"08:00:00","endTime":"09:40:00"}]}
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
        assertEquals("evt-42", courses.single().eventId)
    }

    @Test fun aSuccessfulEmptyWeekDiffersFromAMalformedSchedule() = runBlocking {
        val week = PortalWeek.containing(Instant.parse("2026-12-01T04:00:00Z"))
        val session = PortalSession("identity", "fixture-token")
        for (response in listOf(
            """{"code":0,"data":null}""",
            """{"code":0,"data":{"schedule":{}}}""",
            """{"code":"0","data":null}""",
            """{"code":0,"data":{"schedule":{"2026-12-01":{"calendarList":[]}}}}""",
        )) {
            assertEquals(response, emptyList<PortalCourse>(), client(mutableListOf(), response).fetchWeek(session, week))
        }
    }

    @Test fun unrecognizableScheduleResponsesNeverBecomeASuccessfulEmptyWeek() = runBlocking {
        val week = PortalWeek(LocalDate.of(2026, 11, 30))
        val session = PortalSession("identity", "fixture-token")
        for (response in listOf(
            """{"code":0}""",
            """{"data":null}""",
            """{"code":0,"data":{}}""",
            """{"code":0,"data":{"schedule":null}}""",
            """{"code":0,"data":{"schedule":[]}}""",
            """{"code":0,"data":{"schedule":[{}]}}""",
            """{"data":{"schedule":[]}}""",
            """{"code":0,"data":{"schedule":{"error":"unavailable"}}}""",
            """{"code":0,"data":{"schedule":{"2026-12-01":{"calendarList":{}}}}}""",
            """{"code":0,"data":{"schedule":{"2026-12-01":{"calendarList":[{}]}}}}""",
        )) {
            val client = client(mutableListOf(), response)
            val error = runCatching { client.fetchWeek(session, week) }.exceptionOrNull() as? PortalRequestException
            assertEquals(response, "学校返回的课表格式异常", error?.userMessage)
        }
    }

    @Test fun keepsStructuredPeriodsWhenThePortalAlsoSendsClockTimes() = runBlocking {
        val client = client(
            mutableListOf(),
            """{"code":0,"data":{"schedule":{"2026-12-01":{"calendarList":[
                {"title":"数据库","startTime":"08:05:00","endTime":"09:35:00","startUnit":1,"endUnit":2}
            ]}}}}""",
        )
        val week = PortalWeek(LocalDate.of(2026, 11, 30))
        val course = client.fetchWeek(PortalSession("identity", "fixture-token"), week).single()
        val defaults = course.resolveTiming(Periods.DEFAULT)
        val customized = Periods.DEFAULT.map { if (it.node == 2) it.copy(end = "09:50") else it }

        assertEquals(1..2, defaults.nodes)
        assertEquals("08:05–09:35", defaults.time.label())
        assertEquals("08:05–09:50", course.resolveTiming(customized).time.label())
    }

    @Test fun readsClockAliasesEvenWhenAnotherFieldContainsAPeriodNumber() = runBlocking {
        val client = client(
            mutableListOf(),
            """{"code":0,"data":{"schedule":{"2026-12-01":{"calendarList":[
                {"title":"数据库","startUnit":1,"endUnit":2,"startSection":"08:05","endSection":"09:35"},
                {"title":"数据结构","startTime":3,"endTime":4,"startUnit":"10:05","endUnit":"11:35"}
            ]}}}}""",
        )
        val courses = client.fetchWeek(
            PortalSession("identity", "fixture-token"),
            PortalWeek(LocalDate.of(2026, 11, 30)),
        )

        val timing = courses.map { it.resolveTiming(Periods.DEFAULT) }
        assertEquals(listOf(1..2, 3..4), timing.map { it.nodes })
        assertEquals(listOf("08:05–09:35", "10:05–11:35"), timing.map { it.time.label() })
    }

    @Test fun scheduleAuthenticationFailuresRequestRelogin() = runBlocking {
        val week = PortalWeek(LocalDate.of(2026, 11, 30))
        val session = PortalSession("identity", "fixture-token")
        for (status in listOf(401, 403)) {
            val httpFailure = client(mutableListOf(), "{}") { status }
            val portalFailure = client(mutableListOf(), """{"code":$status,"data":null}""")
            for (client in listOf(httpFailure, portalFailure)) {
                val failure = runCatching { client.fetchWeek(session, week) }.exceptionOrNull() as PortalRequestException
                assertTrue(failure.sessionExpired)
            }
        }
    }

    @Test fun identicalCredentialsWithoutAConfirmedIdentityDoNotMergeRecords() = runBlocking {
        val mfa = """{"code":0,"data":{"mfaEnabled":false,"state":"fixture-state"}}"""
        val signedIn = """{"code":0,"data":{"idToken":"fixture-token","username":"student"}}"""
        val client = client(mutableListOf(), PASSWORD_CONFIG, mfa, signedIn, PASSWORD_CONFIG, mfa, signedIn)

        val first = (client.login("student", "fixture-password") as PortalLoginResult.Authenticated).session
        val second = (client.login("student", "fixture-password") as PortalLoginResult.Authenticated).session

        assertTrue(first.identity.startsWith("local:"))
        assertTrue(second.identity.startsWith("local:"))
        assertFalse(first.identity == second.identity)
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

    @Test fun theSchoolCanOfferOnlySecurityPhoneAndAcceptACodeAfterAWrongAttempt() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(requests, PASSWORD_CONFIG,
            """{"code":0,"data":{"need":true,"state":"mfa-state","mfaTypeSecurePhone":true,"mfaTypeSecureEmail":false}}""",
            PHONE_INIT, CODE_SENT, """{"code":0,"data":{"status":1}}""", CODE_VERIFIED,
            """{"code":0,"data":{"accountId":"student-1","idToken":"mfa-token"}}""", EMPTY_WEEK)

        val login = client.login("student", "fixture-password") as PortalLoginResult.VerifyMfa
        assertEquals(listOf(PortalMfaMethod.PHONE), login.methods)
        assertEquals(listOf("/token/login/configs", "/token/mfa/detect"), requests.map { it.url.encodedPath })

        val challenge = client.initMfa(login, login.methods.single())
        assertEquals("138****0000", challenge.contact)
        assertEquals("mfa-state", requests.last().url.queryParameter("state"))
        client.sendMfaCode(challenge)
        val failure = runCatching { client.verifyMfa(challenge, "000000") }.exceptionOrNull() as PortalRequestException
        assertTrue(failure.userMessage.contains("核对验证码"))
        assertFalse(failure is PortalMfaException)
        assertEquals("/guard/api/guard/securephone/valid", requests.last().url.encodedPath)
        assertEquals("phone-gid", requests.last().jsonField("gid"))
        assertEquals("000000", requests.last().jsonField("code"))

        val session = (client.verifyMfa(challenge, "123456") as PortalLoginResult.Authenticated).session
        val password = requests.last()
        assertEquals("/token/password/passwordLogin", password.url.encodedPath)
        assertEquals("mfa-state", password.field("mfaState"))
        assertEquals("fixture-password", password.field("password"))
        client.fetchWeek(session, PortalWeek(LocalDate.of(2026, 11, 30)))
        assertEquals("mfa-token", requests.last().header("X-Id-Token"))
    }

    @Test fun anExpiredEmailChallengeCanBeReissuedAndThenContinueToIdentitySelection() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(requests, PASSWORD_CONFIG,
            """{"code":0,"data":{"need":true,"state":"email-state","mfaTypeSecurePhone":true,"mfaTypeSecureEmail":true}}""",
            EMAIL_INIT, CODE_SENT, CHALLENGE_EXPIRED, EMAIL_INIT.replace("email-gid", "renewed-gid"),
            CODE_SENT, CODE_VERIFIED,
            """{"code":100000,"data":{"cid":"fixture-cid","accounts":[{"id":"b","name":"研究生"}]}}""")

        val login = client.login("student", "fixture-password") as PortalLoginResult.VerifyMfa
        assertEquals(listOf(PortalMfaMethod.PHONE, PortalMfaMethod.EMAIL), login.methods)
        val first = client.initMfa(login, PortalMfaMethod.EMAIL)
        assertEquals("s***@example.com", first.contact)
        client.sendMfaCode(first)
        val failure = runCatching { client.verifyMfa(first, "123456") }.exceptionOrNull() as PortalMfaException
        assertFalse(failure.restartLogin)
        assertTrue(failure.userMessage.contains("过期"))
        assertEquals("/guard/api/guard/secureemail/valid", requests.last().url.encodedPath)

        val renewed = client.initMfa(login, PortalMfaMethod.EMAIL)
        assertEquals("/token/mfa/initByType/secureemail", requests.last().url.encodedPath)
        assertEquals("email-state", requests.last().url.queryParameter("state"))
        client.sendMfaCode(renewed)
        assertEquals("/guard/api/guard/secureemail/send", requests.last().url.encodedPath)
        assertEquals("renewed-gid", requests.last().jsonField("gid"))
        val choice = client.verifyMfa(renewed, "Ab123C") as PortalLoginResult.ChooseIdentity
        assertEquals("研究生", choice.identities.single().label)
        assertEquals("Ab123C", requests[requests.lastIndex - 1].jsonField("code"))
        assertEquals("email-state", requests.last().field("mfaState"))
    }

    @Test fun anExpiredSchoolLoginStateReturnsTheUserToPasswordLogin() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(requests, PASSWORD_CONFIG,
            """{"code":0,"data":{"need":true,"state":"expired-state","mfaTypeSecureEmail":"true"}}""",
            CHALLENGE_EXPIRED, responseCode = { if ("initByType" in it.url.encodedPath) 400 else 200 })

        val login = client.login("student", "fixture-password") as PortalLoginResult.VerifyMfa
        assertEquals(listOf(PortalMfaMethod.EMAIL), login.methods)
        val failure = runCatching { client.initMfa(login, login.methods.single()) }.exceptionOrNull() as PortalMfaException

        assertTrue(failure.restartLogin)
        assertTrue(failure.userMessage.contains("重新登录"))
        assertEquals("/token/mfa/initByType/secureemail", requests.last().url.encodedPath)
    }

    @Test fun theSchoolCanReportThatAnOfferedMethodHasNoBoundContact() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(requests, PASSWORD_CONFIG,
            """{"code":0,"data":{"need":true,"state":"mfa-state","mfaTypeSecurePhone":true}}""",
            """{"code":0,"data":{"securePhone":null}}""")

        val login = client.login("student", "fixture-password") as PortalLoginResult.VerifyMfa
        val failure = runCatching { client.initMfa(login, login.methods.single()) }.exceptionOrNull()
            as PortalMfaUnboundException

        assertEquals(PortalMfaMethod.PHONE, failure.method)
        assertTrue(failure.userMessage.contains("未绑定安全手机"))
        assertEquals("/token/mfa/initByType/securephone", requests.last().url.encodedPath)
    }

    @Test fun theAppRejectsAnAttestationServerOutsideTheSchoolDomain() = runBlocking {
        val requests = mutableListOf<Request>()
        val client = client(requests, PASSWORD_CONFIG,
            """{"code":0,"data":{"need":true,"state":"mfa-state","mfaTypeSecurePhone":true}}""",
            PHONE_INIT.replace("attest.csuft.edu.cn", "attest.example.com"))

        val login = client.login("student", "fixture-password") as PortalLoginResult.VerifyMfa
        val failure = runCatching { client.initMfa(login, login.methods.single()) }.exceptionOrNull()

        assertTrue(failure is PortalRequestException)
        assertTrue(requests.all { it.url.host == "cas.csuft.edu.cn" })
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

    private fun Request.jsonField(name: String): String {
        val buffer = Buffer()
        requireNotNull(body).writeTo(buffer)
        return JsonParser.parseString(buffer.readUtf8()).asJsonObject.get(name).asString
    }

    private fun client(
        requests: MutableList<Request>,
        vararg bodies: String,
        responseCode: (Request) -> Int = { 200 },
    ): QuickScheduleClient {
        val responses = bodies.iterator()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            response(request, responses.next(), responseCode(request))
        }.build()
        return QuickScheduleClient(http, "fixture-device", """{"system":"android"}""")
    }

    private fun response(request: Request, body: String, status: Int = 200): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
            .body(body.toResponseBody()).build()

    private companion object {
        const val PASSWORD_CONFIG = """{"code":0,"data":{"loginPageConfig":{"encryptEnabled":false}}}"""
        const val PHONE_INIT = """{"code":0,"data":{"securePhone":"138****0000","gid":"phone-gid","attestServerUrl":"https://attest.csuft.edu.cn/guard"}}"""
        const val EMAIL_INIT = """{"code":0,"data":{"secureEmail":"s***@example.com","gid":"email-gid","attestServerUrl":"https://attest.csuft.edu.cn/guard"}}"""
        const val CODE_SENT = """{"code":0,"data":{}}"""
        const val CODE_VERIFIED = """{"code":0,"data":{"status":2}}"""
        const val CHALLENGE_EXPIRED = """{"code":1,"data":{"result":"expired"}}"""
        const val SMS_CONFIG = """{"code":0,"data":{"loginModeConfig":{"authenticationSmsCodeEnabled":true}}}"""
        const val SMS_INIT = """{"code":0,"data":{"nonce":"initial-nonce"}}"""
        const val SMS_SENT = """{"code":0,"data":{"nonce":"rotated-nonce"}}"""
        const val EMPTY_WEEK = """{"code":0,"data":{"schedule":{}}}"""
    }
}
