package edu.csuft.sap.ui.grade

import edu.csuft.sap.data.remote.ApiClient
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.data.repository.JwRepository
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GradeShareApiTest {
    @Test
    fun deletesUsingTheManagementIdAndPinnedAccountToken() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 10000
            val captured = FutureTask {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val request = generateSequence { reader.readLine() }
                        .takeWhile { it.isNotEmpty() }.toList()
                    val body = """{"code":200,"data":null}"""
                    socket.getOutputStream().write(("HTTP/1.1 200 OK" +
                        "\r\nContent-Type: application/json\r\nContent-Length: " + body.length +
                        "\r\nConnection: close\r\n\r\n" + body).toByteArray())
                    request
                }
            }
            thread(isDaemon = true) { captured.run() }
            val api = ApiClient.create("http://127.0.0.1:" + server.localPort, { "other-auth" })
            val result = runBlocking {
                JwRepository(api).deleteGradeShare("pinned-auth", "fixture-account", "management123")
            }
            assertEquals(Outcome.Success(Unit), result)
            val request = captured.get()
            assertEquals("DELETE /api/jw/grade-shares/management123?account=fixture-account HTTP/1.1",
                request.first())
            assertTrue(request.any { it.equals("sap-token: pinned-auth", ignoreCase = true) })
            assertTrue(request.none { it.contains("other-auth") })
        }
    }
}
