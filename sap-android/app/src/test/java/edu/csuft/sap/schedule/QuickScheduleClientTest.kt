package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class QuickScheduleClientTest {
    @Test fun passwordLoginImmediatelyFetchesTheBeijingWeekFromTheSchoolPortal() {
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

        val session = client.login("student", "fixture-password")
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

    @Test fun aSuccessfulEmptyWeekDiffersFromAMissingSchedule() {
        val client = client(
            mutableListOf(),
            """{"code":0,"data":{"schedule":{}}}""",
            """{"code":0,"data":{}}""",
        )
        val week = PortalWeek.containing(Instant.parse("2026-12-01T04:00:00Z"))
        val session = PortalSession("identity", "fixture-token")

        assertEquals(emptyList<PortalCourse>(), client.fetchWeek(session, week))
        assertThrows(PortalRequestException::class.java) { client.fetchWeek(session, week) }
    }

    private fun client(requests: MutableList<Request>, vararg bodies: String): QuickScheduleClient {
        val responses = bodies.iterator()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(responses.next().toResponseBody()).build()
        }.build()
        return QuickScheduleClient(http, "fixture-device", """{"system":"android"}""")
    }
}
