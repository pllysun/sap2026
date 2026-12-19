package com.sap.service;

import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.conn.DnsResolver;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.message.BasicHeader;
import org.apache.http.message.BasicStatusLine;
import org.apache.http.HttpVersion;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HomeworkImageTransportTest {
    // 地址解析和 HTTP 响应都使用本地替身。
    private static final String IMAGE = "https://images.example.org/lesson/picture";
    private final HomeworkImageFetcher fetcher = new HomeworkImageFetcher(
            host -> new java.net.InetAddress[]{java.net.InetAddress.getByName("8.8.8.8")});
    private final HttpClientBuilder builder = mock(HttpClientBuilder.class, RETURNS_SELF);
    private final CloseableHttpClient client = mock(CloseableHttpClient.class);

    private CloseableHttpResponse response(int status) {
        var response = mock(CloseableHttpResponse.class);
        when(response.getStatusLine()).thenReturn(new BasicStatusLine(HttpVersion.HTTP_1_1, status, ""));
        return response;
    }

    @Test
    void followsRelativeRedirectAndInfersTypeFromImageBytes() throws Exception {
        var redirect = response(302);
        when(redirect.getFirstHeader("Location")).thenReturn(new BasicHeader("Location", "diagram.jpg"));
        byte[] bytes = new byte[]{-1, -40, -1, 0, 1};
        var ok = response(200);
        when(ok.getEntity()).thenReturn(new ByteArrayEntity(bytes));
        when(client.execute(any(HttpGet.class))).thenReturn(redirect, ok);
        when(builder.build()).thenReturn(client);
        try (var clients = mockStatic(HttpClients.class)) {
            clients.when(HttpClients::custom).thenReturn(builder);
            var image = fetcher.fetch(IMAGE, System.nanoTime() + Duration.ofSeconds(30).toNanos());
            assertArrayEquals(bytes, image.bytes());
            assertEquals("image/jpeg", image.contentType());
            var requests = ArgumentCaptor.forClass(HttpGet.class);
            verify(client, times(2)).execute(requests.capture());
            assertEquals("/lesson/diagram.jpg", requests.getValue().getURI().getPath());
            var dns = ArgumentCaptor.forClass(DnsResolver.class);
            verify(builder, times(2)).setDnsResolver(dns.capture());
            assertEquals("8.8.8.8", dns.getValue().resolve("images.example.org")[0].getHostAddress());
            assertThrows(java.net.UnknownHostException.class, () -> dns.getValue().resolve("other.example.org"));
            verify(redirect).close();
            verify(ok).close();
        }
    }

    @Test
    void unresolvedHomeworkImageStopsBeforeCreatingClient() {
        var offline = new HomeworkImageFetcher(host -> { throw new java.net.UnknownHostException(host); });
        try (var clients = mockStatic(HttpClients.class)) {
            var error = assertThrows(IllegalArgumentException.class, () -> offline.fetch(IMAGE, Long.MAX_VALUE));
            assertInstanceOf(java.net.UnknownHostException.class, error.getCause());
            clients.verifyNoInteractions();
        }
    }

    @Test
    void handlesDualStackImageHostsAndAbsentDnsResultsWithoutStartingDownloads() throws Exception {
        String url = "https://images.example.org/lesson.jpg";
        var ipv4 = java.net.InetAddress.getByName("8.8.8.8");
        var ipv6 = java.net.InetAddress.getByName("2001:4860:4860::8888");
        assertEquals(url, HomeworkImageFetcher.validateUrl(url, host -> new java.net.InetAddress[]{ipv4, ipv6}).toString());
        assertThrows(IllegalArgumentException.class, () -> HomeworkImageFetcher.validateUrl(url, host -> new java.net.InetAddress[0]));
        for (String fixture : java.util.List.of("198.51.100.1", "203.0.113.1", "2001:db8::1")) {
            var documentationOnly = java.net.InetAddress.getByName(fixture);
            assertThrows(IllegalArgumentException.class, () -> HomeworkImageFetcher.validateUrl(url,
                    host -> new java.net.InetAddress[]{ipv4, documentationOnly}));
        }
    }

    @Test
    void stopsAtRedirectLimitAndEnforcesSizeEvenWithoutContentLength() throws Exception {
        var redirect = response(302);
        when(redirect.getFirstHeader("Location")).thenReturn(new BasicHeader("Location", "moved.jpg"));
        var streamed = response(200);
        var body = mock(org.apache.http.HttpEntity.class);
        when(body.getContentLength()).thenReturn(-1L);
        when(body.getContent()).thenReturn(new java.io.ByteArrayInputStream(new byte[HomeworkImageFetcher.MAX_BYTES + 1]));
        when(streamed.getEntity()).thenReturn(body);
        when(client.execute(any(HttpGet.class))).thenReturn(redirect, redirect, redirect, redirect, streamed);
        when(builder.build()).thenReturn(client);
        try (var clients = mockStatic(HttpClients.class)) {
            clients.when(HttpClients::custom).thenReturn(builder);
            assertEquals("Too many redirects", assertThrows(IOException.class, () -> fetcher.fetch(IMAGE, Long.MAX_VALUE)).getMessage());
            verify(redirect, times(4)).close();
            assertTrue(assertThrows(IOException.class, () -> fetcher.fetch(IMAGE, Long.MAX_VALUE)).getMessage().contains("8 MB"));
            verify(streamed).close();
        }
    }

    @Test
    void failedOrOversizeResponsesAreClosedAndNeverReturnedAsPictures() throws Exception {
        var tooLarge = response(200);
        var largeBody = mock(org.apache.http.HttpEntity.class);
        when(largeBody.getContentLength()).thenReturn((long) HomeworkImageFetcher.MAX_BYTES + 1);
        when(tooLarge.getEntity()).thenReturn(largeBody);
        var invalid = response(200);
        when(invalid.getEntity()).thenReturn(new ByteArrayEntity(new byte[]{3, 2, 1}));
        var redirect = response(301);
        var missing = response(404);
        when(client.execute(any(HttpGet.class))).thenReturn(tooLarge, invalid, redirect, missing);
        when(builder.build()).thenReturn(client);
        try (var clients = mockStatic(HttpClients.class)) {
            clients.when(HttpClients::custom).thenReturn(builder);
            for (var response : java.util.List.of(tooLarge, invalid, redirect, missing)) {
                assertThrows(IOException.class, () -> fetcher.fetch(IMAGE, Long.MAX_VALUE));
                verify(response).close();
            }
            verify(largeBody, never()).getContent();
            assertThrows(IOException.class, () -> fetcher.fetch(IMAGE, System.nanoTime()));
            verify(client, times(4)).execute(any(HttpGet.class));
        }
    }
}
