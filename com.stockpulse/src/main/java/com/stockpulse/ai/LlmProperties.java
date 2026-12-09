package com.stockpulse.ai;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "stockpulse.llm")
public class LlmProperties {
    private String provider = "";
    private String model = "";
    private String baseUrl = "";
    private String apiKey = "";
    private String product = "";

    public String getProvider() { return provider; }
    public void setProvider(String value) { provider = value; }
    public String getModel() { return model; }
    public void setModel(String value) { model = value; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String value) { baseUrl = value; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String value) { apiKey = value; }
    public String getProduct() { return product; }
    public void setProduct(String value) { product = value; }

    public boolean isConfigured() {
        if (provider == null || model == null || baseUrl == null || apiKey == null
                || model.isBlank() || baseUrl.isBlank()) return false;
        if (!provider.equals("groq") && !provider.equals("gemini")
                && !provider.equals("ollama") && !provider.equals("litellm")) return false;
        if (!provider.equals("ollama") && apiKey.isBlank()) return false;
        if (provider.equals("litellm") && (product == null || product.isBlank()
                || !product.matches("[\\x21-\\x7e]+"))) return false;
        try {
            URI uri = URI.create(baseUrl);
            return uri.getHost() != null && uri.getUserInfo() == null && uri.getQuery() == null
                    && uri.getFragment() == null && ("https".equals(uri.getScheme())
                    || ("ollama".equals(provider) && "http".equals(uri.getScheme())));
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
