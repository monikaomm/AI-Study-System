package com.studyplan.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.config.AppProperties;
import com.sun.net.httpserver.HttpServer;

class CompatibleAiClientTest {
    private HttpServer server;
    private AppProperties props;
    private CompatibleAiClient client;
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicReference<String> request = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private int status = 200;
    private String response = "{\"choices\":[{\"message\":{\"content\":\"先分析条件，再列方程。\"}}]}";

    @BeforeEach
    void startLocalProvider() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        props = new AppProperties();
        props.getAi().setEndpoint("http://127.0.0.1:" + server.getAddress().getPort() + "/chat/completions");
        props.getAi().setApiKey("test-provider-key");
        props.getAi().setModel("text-test");
        props.getAi().setVisionModel("vision-test");
        client = new CompatibleAiClient(props, json, Clock.systemUTC());
    }

    @AfterEach
    void stopProvider() { if (server != null) server.stop(0); }

    @Test
    void sendsCompatibleRequestAndParsesAnswer() throws Exception {
        assertThat(client.complete("text-test", "一道题", Duration.ofSeconds(2))).contains("列方程");
        assertThat(authorization.get()).isEqualTo("Bearer test-provider-key");
        assertThat(json.readTree(request.get()).path("model").asText()).isEqualTo("text-test");
        assertThat(client.health().get("successes")).isEqualTo(1L);
    }

    @Test
    void providerErrorsDoNotExposeItsResponseOrKey() {
        status = 401;
        response = "private-provider-debug-and-key";
        assertThatThrownBy(() -> client.complete("text-test", "题目", Duration.ofSeconds(2)))
                .isInstanceOf(AiUnavailableException.class).hasMessage("AI 服务返回 HTTP 401");
        assertThat(client.health().get("failures")).isEqualTo(1L);
    }

    @Test
    void dailyBudgetPreventsAdditionalRequests() {
        props.getAi().setDailyCallLimit(1);
        client.complete("text-test", "第一题", Duration.ofSeconds(2));
        assertThatThrownBy(() -> client.complete("text-test", "第二题", Duration.ofSeconds(2)))
                .isInstanceOf(AiUnavailableException.class).hasMessageContaining("额度");
        assertThat(client.health().get("todayCalls")).isEqualTo(1);
    }

    @Test
    void emptyAnswersAreFailures() {
        response = "{\"choices\":[]}";
        assertThatThrownBy(() -> client.complete("text-test", "题目", Duration.ofSeconds(2)))
                .isInstanceOf(AiUnavailableException.class).hasMessageContaining("有效内容");
    }

    @Test
    void ocrSendsImageBytesToVisionModelAndSupportsNoText() throws Exception {
        response = "{\"choices\":[{\"message\":{\"content\":\"NO_TEXT\"}}]}";
        OcrService ocr = new CompatibleAiConfiguration().compatibleOcr(client, props);
        assertThat(ocr.recognize(new byte[] {(byte)0x89, 0x50, 0x4e, 0x47}, "image.png")).isEmpty();
        var sent = json.readTree(request.get());
        assertThat(sent.path("model").asText()).isEqualTo("vision-test");
        assertThat(sent.at("/messages/0/content/1/image_url/url").asText()).startsWith("data:image/png;base64,");
    }
}
