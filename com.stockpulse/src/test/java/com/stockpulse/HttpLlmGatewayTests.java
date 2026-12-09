package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockpulse.ai.AdvisorException;
import com.stockpulse.ai.HttpLlmGateway;
import com.stockpulse.ai.LlmProperties;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class HttpLlmGatewayTests {
    @Test
    void oversizedErrorResponsesUseHttpStatusForClassification() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        for (int status : new int[] {401, 429, 503}) {
            server.createContext("/" + status + "/v1/chat/completions", exchange -> {
                byte[] response = new byte[1_000_001];
                exchange.sendResponseHeaders(status, response.length);
                try (var output = exchange.getResponseBody()) { output.write(response); }
                catch (java.io.IOException ignored) {
                    // The client may cancel after the size limit.
                }
            });
        }
        server.start();
        try {
            LlmProperties properties = new LlmProperties();
            properties.setProvider("ollama");
            properties.setModel("test-model");
            HttpLlmGateway gateway = new HttpLlmGateway(properties, new ObjectMapper());
            for (int status : new int[] {401, 429, 503}) {
                properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/" + status);
                AdvisorException error = assertThrows(AdvisorException.class, () -> gateway.generate("prompt"));
                assertEquals("LLM provider returned HTTP " + status, error.getMessage());
                assertEquals(status != 401, error.isRetryable());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void oversizedResponseIsRejected() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] response = new byte[1_000_001];
            java.util.Arrays.fill(response, (byte) 'x');
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) { output.write(response); }
            catch (java.io.IOException ignored) {
                // The gateway may close the connection as soon as the limit is exceeded.
            }
        });
        server.start();
        try {
            LlmProperties properties = new LlmProperties();
            properties.setProvider("ollama");
            properties.setModel("test-model");
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            HttpLlmGateway gateway = new HttpLlmGateway(properties, new ObjectMapper());
            AdvisorException exception = assertThrows(AdvisorException.class, () -> gateway.generate("prompt"));
            assertTrue(exception.getMessage().contains("exceeds size limit")
                    || (exception.getCause() != null
                        && exception.getCause().getMessage().contains("exceeds size limit")));
            assertFalse(exception.isRetryable());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void ollamaRequestExtractsResponseAndRejectsBadStatus() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> requestBody = new AtomicReference<>();
        server.createContext("/v1/chat/completions", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"model output\"}}]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) { output.write(response); }
        });
        server.createContext("/error/v1/chat/completions", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
        try {
            LlmProperties properties = new LlmProperties();
            properties.setProvider("ollama");
            properties.setModel("test-model");
            properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            HttpLlmGateway gateway = new HttpLlmGateway(properties, new ObjectMapper());
            assertEquals("model output", gateway.generate("sample prompt"));
            assertTrue(requestBody.get().contains("sample prompt"));
            properties.setBaseUrl(properties.getBaseUrl() + "/error");
            assertThrows(AdvisorException.class, () -> gateway.generate("prompt"));
        } finally {
            server.stop(0);
        }
    }
}
