package com.sap.jw.client;

import com.sap.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwQualitySessionTest {
    private final JwHttpSession transport = mock(JwHttpSession.class);
    private final JwQualitySession quality = new JwQualitySession(transport, "https://example.invalid/", "fixture");

    @SuppressWarnings("unchecked")
    private static HttpResponse<String> response(int status, String body) {
        HttpResponse<String> r = mock(HttpResponse.class);
        when(r.statusCode()).thenReturn(status);
        when(r.body()).thenReturn(body);
        return r;
    }

    @Test void queryEncodesUnicodeAndKeepsExistingFiltersAndJsonKeepsAnswerText() throws Exception {
        Map<String,Object> params = new LinkedHashMap<>();
        params.put("type", "实验 A");
        params.put("unused", null);
        var ok = response(200, "{\"code\":200,\"data\":{\"count\":7}}");
        doReturn(ok).when(transport).post(
                eq("https://example.invalid/api/query?term=1&type=%E5%AE%9E%E9%AA%8C+A"), anyMap());
        assertEquals(7, quality.post("query?term=1",params).getJSONObject("data").getIntValue("count"));
        doReturn(ok).when(transport).postJson(eq("https://example.invalid/api/save"),
                eq("{\"answer\":\"实践 & 理论\"}"), anyMap());
        assertEquals(200, quality.postJson("/save", Map.of("answer","实践 & 理论")).getIntValue("code"));
        assertFalse(quality.isExpired(20));
    }

    @ParameterizedTest @ValueSource(strings = {"{\"code\":21325}", "{\"code\":21327}",
            "{\"code\":504}", "{\"message\":\"登录失效\"}"})
    void onlyKnownExpiryResponsesTriggerSessionRenewal(String body) throws Exception {
        doReturn(response(200,body)).when(transport).post(anyString(),anyMap());
        assertThrows(JwQualitySessionExpiredException.class, () -> quality.post("/list", null));
    }

    @Test void backendErrorsAndMalformedResponsesKeepDistinctUserMessages() throws Exception {
        doReturn(response(503,""), response(200,"<html>maintenance</html>"),
                response(200,"{\"code\":400,\"message\":\"超过评价时间\"}"),response(200,"null"))
                .when(transport).post(anyString(), anyMap());
        for (String detail : new String[]{"HTTP 503","格式异常","超过评价时间","操作失败"}) {
            var failure = assertThrows(BusinessException.class, () -> quality.post("list", Map.of("id",3)));
            assertTrue(failure.getMessage().contains(detail), failure::getMessage);
        }
    }

    @Test void noSilentRetriesOfUnconfirmedWrites() throws Exception {
        doReturn(response(401,"")).doThrow(new IOException()).when(transport).postJson(anyString(),anyString(),anyMap());
        assertThrows(JwQualitySessionExpiredException.class, () -> quality.postJson("save", Map.of()));
        assertThrows(BusinessException.class, () -> quality.postJson("save", Map.of()));
        verify(transport,times(2)).postJson(anyString(),anyString(),anyMap());
        doThrow(new IOException()).when(transport).post(anyString(),anyMap());
        assertThrows(BusinessException.class, () -> quality.post("list", Map.of()));
    }
}
