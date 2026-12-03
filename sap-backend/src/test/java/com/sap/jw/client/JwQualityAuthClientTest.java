package com.sap.jw.client;

import com.sap.jw.config.JwProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JwQualityAuthClientTest {

    @Test
    void completesEvaluationLoginWhenSchoolRedirectsToCampusOnlyOrigins() throws Exception {
        HttpServer proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try (Socket campus = new Socket()) {
            // Hold the campus address without listening so a direct connection fails immediately.
            campus.bind(new InetSocketAddress("127.0.0.1", 0));
            String proxyBase = base(proxy);
            String directBase = "http://127.0.0.1:" + campus.getLocalPort();
            AtomicReference<String> exchangedQuery = new AtomicReference<>();
            proxy.createContext("/cas/toUrl", request ->
                    redirect(request, directBase + "/cas/login?service=school"));
            proxy.createContext("/cas/login", request ->
                    redirect(request, directBase + "/callback?userToken=test%2Ba%26b"));
            proxy.createContext("/callback", request -> respond(request, 200, ""));
            proxy.createContext("/api/manage/cas/doLogin", request -> {
                exchangedQuery.set(request.getRequestURI().getRawQuery());
                respond(request, 200, """
                        {"code":200,"data":{"accessToken":"test-access"}}
                        """);
            });
            proxy.createContext("/api/evaluation/tasks", request -> {
                boolean authorized = "Bearertest-access".equals(request.getRequestHeaders().getFirst("Authorization"));
                respond(request, authorized ? 200 : 403, """
                        {"code":200}
                        """);
            });
            proxy.start();

            JwHttpSession session = new JwHttpSession(3);
            session.configureRoute(new JwHttpSession.Route(true, proxyBase, proxyBase + "/cas/login",
                    proxyBase, proxyBase, proxyBase, "test-cas", proxyBase + "/home",
                    directBase, directBase, directBase));
            JwQualitySession quality = new JwQualityAuthClient(new JwProperties()).login(session);

            assertEquals(200, quality.post("/evaluation/tasks", Map.of()).getIntValue("code"));
            assertEquals("userToken=test%2Ba%26b", exchangedQuery.get());
        } finally {
            proxy.stop(0);
        }
    }

    private static String base(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static void redirect(HttpExchange request, String location) throws IOException {
        request.getResponseHeaders().set("Location", location);
        request.sendResponseHeaders(302, -1);
        request.close();
    }

    private static void respond(HttpExchange request, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        request.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) request.getResponseBody().write(bytes);
        request.close();
    }
}
