package com.stockpulse.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class HttpLlmGateway implements LlmGateway {
    private static final int MAX_RESPONSE_BYTES = 1_000_000;
    private final LlmProperties config;
    private final ObjectMapper mapper;
    private final HttpClient client;

    @Autowired
    public HttpLlmGateway(LlmProperties config, ObjectMapper mapper) {
        this(config, mapper, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
    }

    HttpLlmGateway(LlmProperties config, ObjectMapper mapper, HttpClient client) {
        this.config = config;
        this.mapper = mapper;
        this.client = client;
    }

    @Override
    public String generate(String prompt) {
        if (!config.isConfigured()) throw AdvisorException.permanent("LLM provider configuration is incomplete");
        boolean gemini = config.getProvider().equals("gemini");
        boolean liteLlm = config.getProvider().equals("litellm");
        String base = config.getBaseUrl().replaceAll("/+$", "");
        String path = gemini
                ? "/v1beta/models/" + URLEncoder.encode(config.getModel(), StandardCharsets.UTF_8) + ":generateContent"
                : config.getProvider().equals("groq") ? "/openai/v1/chat/completions" : "/v1/chat/completions";
        Object payload = gemini
                ? Map.of("contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))))
                : liteLlm
                    ? Map.of("model", config.getModel(), "messages", List.of(Map.of("role", "user", "content", prompt)))
                    : Map.of("model", config.getModel(), "messages", List.of(Map.of("role", "user", "content", prompt)),
                            "temperature", 0);
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path))
                    .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json");
            if (gemini) request.header("x-goog-api-key", config.getApiKey());
            else if (!config.getApiKey().isBlank()) request.header("Authorization", "Bearer " + config.getApiKey());
            if (liteLlm) request.header("product", config.getProduct());
            HttpResponse<byte[]> response = client.send(
                    request.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(payload))).build(),
                    info -> new LimitedBodySubscriber(info.statusCode()));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw statusFailure(response.statusCode());
            }
            if (response.body().length > MAX_RESPONSE_BYTES) throw AdvisorException.permanent("LLM response exceeds size limit");
            JsonNode root = mapper.readTree(response.body());
            if (root == null) throw new AdvisorException("LLM provider response is empty");
            JsonNode text = gemini ? root.path("candidates").path(0).path("content").path("parts").path(0).path("text")
                    : root.path("choices").path(0).path("message").path("content");
            if (!text.isTextual() || text.textValue().isBlank()) {
                throw new AdvisorException("LLM provider response has no content");
            }
            return text.textValue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AdvisorException("LLM request interrupted", exception);
        } catch (JsonProcessingException exception) {
            throw new AdvisorException("LLM provider returned invalid JSON", exception);
        } catch (IOException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof ResponseTooLargeException oversized) {
                    if (oversized.status < 200 || oversized.status >= 300) {
                        throw statusFailure(oversized.status);
                    }
                    throw AdvisorException.permanent("LLM response exceeds size limit");
                }
            }
            throw new AdvisorException("LLM request failed", exception);
        }
    }

    private static AdvisorException statusFailure(int status) {
        String message = "LLM provider returned HTTP " + status;
        return status == 408 || status == 429 || status >= 500
                ? new AdvisorException(message) : AdvisorException.permanent(message);
    }

    private static class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
            private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
            private final int status;
            private Flow.Subscription subscription;
            private long bytes;
            private boolean stopped;

            LimitedBodySubscriber(int status) { this.status = status; }
            @Override public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
            @Override public void onSubscribe(Flow.Subscription value) {
                subscription = value;
                delegate.onSubscribe(value);
            }
            @Override public void onNext(List<ByteBuffer> buffers) {
                if (stopped) return;
                for (ByteBuffer buffer : buffers) bytes += buffer.remaining();
                if (bytes > MAX_RESPONSE_BYTES) {
                    stopped = true;
                    subscription.cancel();
                    delegate.onError(new ResponseTooLargeException(status));
                } else {
                    delegate.onNext(buffers);
                }
            }
            @Override public void onError(Throwable error) {
                if (!stopped) { stopped = true; delegate.onError(error); }
            }
            @Override public void onComplete() {
                if (!stopped) { stopped = true; delegate.onComplete(); }
        }
    }

    private static class ResponseTooLargeException extends IOException {
        private final int status;
        ResponseTooLargeException(int status) {
            super("LLM response exceeds size limit");
            this.status = status;
        }
    }
}
