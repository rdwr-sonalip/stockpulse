package com.stockpulse.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CloudLlmGatewayTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void geminiUsesProviderPathApiKeyAndPrompt() throws Exception {
        LlmProperties properties = properties("gemini");
        HttpClient client = responding(200,
                "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"gemini advice\"}]}}]}");
        HttpLlmGateway gateway = new HttpLlmGateway(properties, mapper, client);

        assertEquals("gemini advice", gateway.generate("sample prompt"));
        HttpRequest request = sentRequest(client);
        assertEquals("https://example.test/v1beta/models/test-model:generateContent", request.uri().toString());
        assertEquals("POST", request.method());
        assertEquals("test-key", request.headers().firstValue("x-goog-api-key").orElseThrow());
        assertFalse(request.uri().toString().contains("test-key"));
        assertFalse(request.headers().firstValue("Authorization").isPresent());
        assertEquals("sample prompt", body(request).path("contents").path(0).path("parts").path(0).path("text").asText());
    }

    @Test
    void groqUsesBearerTokenModelAndPrompt() throws Exception {
        HttpClient client = responding(200, "{\"choices\":[{\"message\":{\"content\":\"groq advice\"}}]}");
        HttpLlmGateway gateway = new HttpLlmGateway(properties("groq"), mapper, client);

        assertEquals("groq advice", gateway.generate("sample prompt"));
        HttpRequest request = sentRequest(client);
        assertEquals("https://example.test/openai/v1/chat/completions", request.uri().toString());
        assertEquals("Bearer test-key", request.headers().firstValue("Authorization").orElseThrow());
        JsonNode payload = body(request);
        assertEquals("test-model", payload.path("model").asText());
        assertEquals("user", payload.path("messages").path(0).path("role").asText());
        assertEquals("sample prompt", payload.path("messages").path(0).path("content").asText());
        assertEquals(0, payload.path("temperature").asInt());
    }

    @Test
    void liteLlmUsesProductHeaderAndOpenAiCompatiblePayload() throws Exception {
        LlmProperties properties = properties("litellm");
        properties.setProduct("PC1");
        HttpClient client = responding(200, "{\"choices\":[{\"message\":{\"content\":\"advice\"}}]}");
        HttpLlmGateway gateway = new HttpLlmGateway(properties, mapper, client);

        assertEquals("advice", gateway.generate("sample prompt"));
        HttpRequest request = sentRequest(client);
        assertEquals("https://example.test/v1/chat/completions", request.uri().toString());
        assertEquals("Bearer " + properties.getApiKey(), request.headers().firstValue("Authorization").orElseThrow());
        assertEquals("PC1", request.headers().firstValue("product").orElseThrow());
        assertTrue(request.headers().firstValue("Cookie").isEmpty());
        JsonNode payload = body(request);
        assertEquals("test-model", payload.path("model").asText());
        assertEquals("sample prompt", payload.path("messages").path(0).path("content").asText());
        assertFalse(payload.has("temperature"));
    }

    @Test
    void liteLlmRequiresHttpsCredentialsAndValidProduct() {
        LlmProperties properties = properties("litellm");
        assertFalse(properties.isConfigured());
        properties.setProduct("PC1");
        assertTrue(properties.isConfigured());
        properties.setProduct("PC1\r\nInjected: value");
        assertFalse(properties.isConfigured());
        properties.setProduct("PC1");
        properties.setApiKey("");
        assertFalse(properties.isConfigured());
        properties.setApiKey("test-key");
        properties.setBaseUrl("http://example.test");
        assertFalse(properties.isConfigured());
    }

    @Test
    void cloudErrorsAndInvalidResponsesAreExplicit() throws Exception {
        for (String provider : new String[] {"gemini", "groq"}) {
            AdvisorException status = assertThrows(AdvisorException.class, () ->
                    new HttpLlmGateway(properties(provider), mapper, responding(429, "{}")).generate("prompt"));
            assertTrue(status.getMessage().contains("429"));
            AdvisorException malformed = assertThrows(AdvisorException.class, () ->
                    new HttpLlmGateway(properties(provider), mapper, responding(200, "{")).generate("prompt"));
            assertTrue(malformed.getMessage().contains("invalid JSON"));
            assertTrue(malformed.isRetryable());
            AdvisorException noContent = assertThrows(AdvisorException.class, () ->
                    new HttpLlmGateway(properties(provider), mapper, responding(200, "{}")).generate("prompt"));
            assertTrue(noContent.getMessage().contains("no content"));
            LlmProperties incomplete = properties(provider);
            incomplete.setApiKey("");
            AdvisorException configuration = assertThrows(AdvisorException.class, () ->
                    new HttpLlmGateway(incomplete, mapper, mock(HttpClient.class)).generate("prompt"));
            assertFalse(configuration.isRetryable());
        }

    }

    @Test
    void classifiesHttpFailuresAndTransportErrors() throws Exception {
        for (int status : new int[] {400, 401, 403, 404, 422}) {
            AdvisorException error = assertThrows(AdvisorException.class, () ->
                    new HttpLlmGateway(properties("groq"), mapper, responding(status, "{}")).generate("prompt"));
            assertFalse(error.isRetryable(), "HTTP " + status);
        }
        for (int status : new int[] {408, 429, 500, 503}) {
            AdvisorException error = assertThrows(AdvisorException.class, () ->
                    new HttpLlmGateway(properties("groq"), mapper, responding(status, "{}")).generate("prompt"));
            assertTrue(error.isRetryable(), "HTTP " + status);
        }
        HttpClient client = mock(HttpClient.class);
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new java.net.http.HttpTimeoutException("timeout"));
        AdvisorException timeout = assertThrows(AdvisorException.class, () ->
                new HttpLlmGateway(properties("groq"), mapper, client).generate("prompt"));
        assertTrue(timeout.isRetryable());
    }

    private LlmProperties properties(String provider) {
        LlmProperties properties = new LlmProperties();
        properties.setProvider(provider);
        properties.setBaseUrl("https://example.test/");
        properties.setModel("test-model");
        properties.setApiKey("test-key");
        return properties;
    }

    @SuppressWarnings("unchecked")
    private HttpClient responding(int status, String body) throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
        return client;
    }

    private HttpRequest sentRequest(HttpClient client) throws Exception {
        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(client).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        return captor.getValue();
    }

    private JsonNode body(HttpRequest request) throws Exception {
        CompletableFuture<byte[]> result = new CompletableFuture<>();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer buffer) {
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            @Override public void onError(Throwable error) { result.completeExceptionally(error); }
            @Override public void onComplete() { result.complete(bytes.toByteArray()); }
        });
        return mapper.readTree(result.get(5, TimeUnit.SECONDS));
    }
}
