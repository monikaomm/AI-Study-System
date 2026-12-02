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
        return completeWith(null, null, model, content, timeout, null);
    }

    public String completeWith(String overrideEndpoint, String overrideKey, String model, Object content,
                               Duration timeout) {
        return completeWith(overrideEndpoint, overrideKey, model, content, timeout, null);
    }

    /**
     * 指定端点与密钥调用：老师自带 key 时走他自己的额度，null 表示用全局配置。
     * 联网搜索（enable_search）只在走全局配置时附加，避免把百炼专有参数发给别家。
     */
    /**
     * @param thinking enabled / disabled / null（null 表示不传，跟服务商默认走）
     */
    public String completeWith(String overrideEndpoint, String overrideKey, String model, Object content,
                               Duration timeout, String thinking) {
        reserveCall();
        inFlight.incrementAndGet();
        try {
            URI target = endpoint;
            boolean useLocal = overrideKey == null || overrideKey.isBlank();
            if (!useLocal) {
                if (overrideEndpoint == null || overrideEndpoint.isBlank()) {
                    throw new AiUnavailableException("自带的 AI 配置缺少接口地址");
                }
                target = URI.create(overrideEndpoint);
                if (!"https".equals(target.getScheme())) {
                    throw new AiUnavailableException("自带的 AI 接口地址必须是 https");
                }
            }
            Map<String, Object> payloadMap = new java.util.LinkedHashMap<>();
            payloadMap.put("model", model);
            payloadMap.put("stream", false);
            payloadMap.put("max_tokens", config.getMaxTokens());
            payloadMap.put("messages", List.of(Map.of("role", "user", "content", content)));
            if (thinking != null && !thinking.isBlank()) {
                // DeepSeek / 通义都认这一套；识别时关掉能省掉一半 token
                payloadMap.put("thinking", Map.of("type", thinking));
            }
            // enable_search 是百炼专有参数：只有全局配置且端点确实是百炼时才带
            if (useLocal && config.isEnableSearch() && target.getHost() != null
                    && target.getHost().contains("dashscope")) {
                // 百炼联网搜索：兼容模式下这两个字段放在请求体顶层
                payloadMap.put("enable_search", true);
                payloadMap.put("search_options", Map.of("search_strategy", config.getSearchStrategy()));
            }
            String payload = json.writeValueAsString(payloadMap);
            HttpRequest request = HttpRequest.newBuilder(target).timeout(timeout)
                    .header("Authorization", "Bearer " + (useLocal ? config.getApiKey() : overrideKey.trim()))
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
