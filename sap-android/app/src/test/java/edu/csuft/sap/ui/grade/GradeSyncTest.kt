package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.ApiService
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.data.remote.normalizeJwMfaResponse
import edu.csuft.sap.data.repository.GradeSnapshot
import edu.csuft.sap.data.repository.JwRepository
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.time.Instant

class GradeSyncTest {
    @Test fun fullResponseContainsBothPagesAndAnErrorWithOnlyPageOneIsRejected() = runBlocking {
        val rows = (1..240).map { """{"courseName":"课程 $it","score":"及格"}""" }
        val repository = repository(
            """{"code":200,"data":[${rows.joinToString()}]}""",
            """{"code":500,"message":"缺页","data":[${rows.take(200).joinToString()}]}""",
        )
        val grades = (repository.grades("jw-a") as Outcome.Success).data.items
        assertEquals(240, grades.size)
        assertEquals("课程 240", grades.last().courseName)
        assertEquals(Outcome.Error("缺页", 500), repository.grades("jw-a"))
    }

    @Test fun onlyAnExplicitEmptyArrayMayClearTheCache() = runBlocking {
        val repository = repository(
            """{"code":200,"data":null}""",
            """{"code":200,"data":[{"courseName":"数据库","score":"及格"},null]}""",
            """{"code":200,"data":[{}]}""",
            """{"code":200,"data":[]}""",
        )
        repeat(3) { assertTrue(repository.grades("jw-a") is Outcome.Error) }
        assertEquals(Outcome.Success(GradeSnapshot(emptyList(), null)), repository.grades("jw-a"))
    }

    @Test fun originalScoresAndRepeatedAssessmentsAreDistinguishableInTheList() = runBlocking {
        val repository = repository(
            """{"code":200,"data":[
                {"courseName":"数据库","score":"72","examNature":"正考"},
                {"courseName":"数据库","score":"72","examNature":"补考"},
                {"courseName":"数据库","score":"72","examNature":"正考","flag":"重修"},
                {"courseName":"英语","score":"优秀"},{"courseName":"体育","score":"及格"},
                {"courseName":"算法","score":"缓考"},{"courseName":"网络","score":0,"flag":"缓考"}
            ]}""",
        )
        val grades = (repository.grades("jw-a") as Outcome.Success).data.items
        assertEquals(listOf("72", "72", "72", "优秀", "及格", "缓考", "0"), grades.map { it.score })
        assertTrue(grades[0].rowDetails().contains("正考"))
        assertTrue(grades[1].rowDetails().contains("补考"))
        assertTrue(grades[2].rowDetails().contains("正考") && grades[2].rowDetails().contains("重修"))
        assertTrue(grades.last().rowDetails().contains("缓考"))
    }

    @Test fun refreshTimestampAndVerificationAreReadFromTheGradeResponse() = runBlocking {
        val repository = repository(
            """{"code":200,"data":[],"refreshedAt":"2026-12-17T02:00:00Z"}""",
            """{"code":428,"data":{"challengeId":"grade-mfa","phone":"test"}}""",
        )
        val success = repository.grades("jw-a") as Outcome.Success
        assertEquals(Instant.parse("2026-12-17T02:00:00Z").toEpochMilli(), success.data.refreshedAt)
        val failure = repository.grades("jw-a") as Outcome.Error
        assertEquals(428, failure.code)
        assertEquals("grade-mfa", failure.jwChallenge?.challengeId)
    }

    @Test fun invalidServerRefreshTimeCannotReplaceTheCache() = runBlocking {
        val repository = repository(
            """{"code":200,"data":[],"refreshedAt":"invalid"}""",
            """{"code":200,"data":[],"refreshedAt":null}""",
        )
        repeat(2) { assertTrue(repository.grades("jw-a") is Outcome.Error) }
    }

    private fun repository(vararg replies: String): JwRepository {
        val responses = replies.iterator()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            check(request.url.encodedPath == "/api/jw/grades" && request.url.queryParameter("account") == "jw-a")
            val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(responses.next().toResponseBody()).build()
            normalizeJwMfaResponse(response) { _, _ -> }
        }.build()
        val api = Retrofit.Builder().baseUrl("https://fixture.invalid/").client(http)
            .addConverterFactory(GsonConverterFactory.create()).build().create(ApiService::class.java)
        return JwRepository(api)
    }
}
