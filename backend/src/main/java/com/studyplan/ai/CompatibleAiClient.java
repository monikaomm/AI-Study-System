package com.studyplan.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.config.AppProperties;

/** Chat Completions 兼容协议，适用于支持文本/视觉输入的服务商。 */
public class CompatibleAiClient {
    private final AppProperties.Ai config;
    private final ObjectMapper json;
    private final Clock clock;
    private final URI endpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final AtomicLong successes = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();
    private final AtomicInteger inFlight = new AtomicInteger();
    private LocalDate budgetDate;
    private int used;

    public CompatibleAiClient(AppProperties props, ObjectMapper json, Clock clock) {
        this.config = props.getAi();
        this.json = json;
        this.clock = clock;
        if (config.getEndpoint() == null || config.getApiKey() == null || config.getApiKey().isBlank()
                || config.getModel() == null || config.getModel().isBlank()
                || config.getVisionModel() == null || config.getVisionModel().isBlank()) {
            throw new IllegalStateException("真实 AI 需要 AI_ENDPOINT、AI_API_KEY、AI_MODEL、AI_VISION_MODEL");
        }
        endpoint = URI.create(config.getEndpoint());
        boolean local = "127.0.0.1".equals(endpoint.getHost()) || "localhost".equals(endpoint.getHost());
        if (!"https".equals(endpoint.getScheme()) && !(local && "http".equals(endpoint.getScheme()))) {
            throw new IllegalStateException("AI_ENDPOINT 必须使用 HTTPS（本机测试除外）");
        }
    }

    public String complete(String model, Object content, Duration timeout) {
        reserveCall();
        inFlight.incrementAndGet();
        try {
            String payload = json.writeValueAsString(Map.of("model", model, "stream", false,
                    "max_tokens", 2048, "messages", List.of(Map.of("role", "user", "content", content))));
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(timeout)
                    .header("Authorization", "Bearer " + config.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            HttpResponse<java.io.InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new AiUnavailableException("AI 服务返回 HTTP " + response.statusCode());
                }
                byte[] bytes = body.readNBytes(262145);
                if (bytes.length > 262144) throw new AiUnavailableException("AI 响应过大");
                String text = json.readTree(bytes).at("/choices/0/message/content").asText("").trim();
                if (text.isEmpty()) throw new AiUnavailableException("AI 没有返回有效内容");
                successes.incrementAndGet();
                return text;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failures.incrementAndGet();
            throw new AiUnavailableException("AI 调用已取消");
        } catch (Exception e) {
            failures.incrementAndGet();
            // 不记录请求正文、密钥或供应商完整错误响应。
            throw new AiUnavailableException(e instanceof AiUnavailableException ? e.getMessage() : "AI 服务暂时不可用");
        } finally {
            inFlight.decrementAndGet();
        }
    }

    private synchronized void reserveCall() {
        LocalDate today = LocalDate.now(clock);
        if (!today.equals(budgetDate)) { budgetDate = today; used = 0; }
        if (used >= config.getDailyCallLimit()) throw new AiUnavailableException("今日 AI 调用额度已用完");
        used++;
    }

    public synchronized Map<String, Object> health() {
        return Map.of("successes", successes.get(), "failures", failures.get(), "inFlight", inFlight.get(),
                "todayCalls", LocalDate.now(clock).equals(budgetDate) ? used : 0,
                "dailyLimit", config.getDailyCallLimit(), "model", config.getModel(), "visionModel", config.getVisionModel());
    }
}
