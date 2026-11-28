package com.studymate.service;

import com.studymate.api.ApiDtos.PlanDraft;
import com.studymate.api.ApiDtos.PlanningCapacity;
import com.studymate.domain.StudyGoal;
import com.studymate.domain.StudyTask;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

@Service
public class AgentClient {
    private final RestClient client;
    private final ObjectMapper objectMapper;
    // Agent 服务(uviicorn/FastAPI)不支持 h2c 明文升级，JDK HttpClient 默认对 http:// 地址发起
    // Upgrade: h2c 探测，会导致请求体丢失、FastAPI 返回 422。强制 HTTP/1.1 并设置超时。
    private final HttpClient streamingClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10)).build();
    private final String agentUrl;

    public AgentClient(@Value("${studymate.agent-url:http://127.0.0.1:8001}") String agentUrl,
                       ObjectMapper objectMapper) {
        this.agentUrl = agentUrl;
        this.objectMapper = objectMapper;
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder()
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(Duration.ofSeconds(10))
                        .build());
        requestFactory.setReadTimeout(Duration.ofSeconds(120));
        this.client = RestClient.builder().baseUrl(agentUrl).requestFactory(requestFactory).build();
    }

    public PlanDraft generate(StudyGoal goal, Map<String, Object> modelConfig, PlanningCapacity capacity, BiConsumer<String, String> progress) {
        Map<String, Object> context = new java.util.HashMap<>(goalPayload(goal));
        context.put("capacity", capacity);
        Map<String, Object> payload = new java.util.HashMap<>(Map.of("goal", context));
        if (modelConfig != null) payload.put("modelConfig", modelConfig);
        return streamPlan("/plan/generate/stream", payload, progress);
    }

    public PlanDraft adjust(StudyGoal goal, List<StudyTask> tasks, String feedback, List<?> history, Map<String, Object> modelConfig, PlanningCapacity capacity, BiConsumer<String, String> progress) {
        List<Map<String, Object>> taskData = tasks.stream().map(t -> Map.<String, Object>of(
                "id", t.getId(),
                "title", t.getTitle(),
                "checklist", t.getChecklist(),
                "description", t.getDescription() == null ? "" : t.getDescription(),
                "taskDate", t.getTaskDate().toString(),
                "estimatedMinutes", t.getEstimatedMinutes(),
                "status", t.getStatus(),
                "actualMinutes", t.getActualMinutes() == null ? 0 : t.getActualMinutes(),
                "priority", t.getPriority() == null ? "MEDIUM" : t.getPriority())).toList();
        Map<String, Object> context = new java.util.HashMap<>(goalPayload(goal));
        context.put("capacity", capacity);
        context.put("learnerFeedback", feedback);
        context.put("recentConversation", history);
        Map<String, Object> payload = new java.util.HashMap<>(Map.of("goal", context, "tasks", taskData));
        if (modelConfig != null) payload.put("modelConfig", modelConfig);
        return streamPlan("/plan/adjust/stream", payload, progress);
    }

    private PlanDraft streamPlan(String path, Map<String, Object> payload, BiConsumer<String, String> progress) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(agentUrl + path))
                    .timeout(Duration.ofMinutes(5))
                    .header("Content-Type", "application/json")
                    .header("Accept", "text/event-stream")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(objectMapper.writeValueAsBytes(payload)))
                    .build();
            HttpResponse<InputStream> response = streamingClient.send(request,
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String body;
                try (InputStream stream = response.body()) {
                    body = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                }
                String message = "AI Agent 请求失败，请检查密钥、模型和账户额度。";
                try {
                    JsonNode detail = objectMapper.readTree(body).path("detail");
                    if (detail.isTextual()) message = detail.asText();
                } catch (Exception ignored) {}
                HttpStatus status = response.statusCode() == 503 || response.statusCode() == 429
                        ? HttpStatus.SERVICE_UNAVAILABLE : response.statusCode() == 504
                        ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY;
                throw new ResponseStatusException(status, message);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String event = "message";
                var data = new ArrayList<String>();
                String line;
                PlanDraft result = null;
                while ((line = reader.readLine()) != null) {
                    if (line.isEmpty()) {
                        if (!data.isEmpty()) {
                            String json = String.join("\n", data);
                            if ("status".equals(event)) {
                                JsonNode status = objectMapper.readTree(json);
                                progress.accept(status.path("step").asText("agent"), status.path("message").asText("多 Agent 正在协作"));
                            } else if ("complete".equals(event)) {
                                result = objectMapper.readValue(json, PlanDraft.class);
                            } else if ("error".equals(event)) {
                                String message = objectMapper.readTree(json).path("message").asText("Agent 工作流执行失败。");
                                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, message);
                            }
                        }
                        event = "message";
                        data.clear();
                    } else if (line.startsWith("event:")) {
                        event = line.substring(6).trim();
                    } else if (line.startsWith("data:")) {
                        data.add(line.substring(5).stripLeading());
                    }
                }
                if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "Agent 实时状态流结束，但没有生成计划结果。");
                return result;
            }
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "AI Agent 状态流连接失败，请确认 8001 端口服务正常。", ex);
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> health() {
        return invoke(() -> (Map<String, Object>) client.get().uri("/health")
                .retrieve().body(Map.class));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> chat(String text, List<Map<String, String>> history,
                                    Map<String, Object> context, Map<String, Object> modelConfig) {
        Map<String, Object> payload = new java.util.HashMap<>(Map.of("text", text, "history", history, "context", context));
        if (modelConfig != null) payload.put("modelConfig", modelConfig);
        return invoke(() -> (Map<String, Object>) client.post().uri("/chat")
                .body(payload)
                .retrieve().body(Map.class));
    }

    public com.studymate.api.ApiDtos.ScheduleAdvice scheduleAdvice(String text, Map<String,Object> context,
                                                                  Map<String,Object> modelConfig) {
        Map<String,Object> payload = new java.util.HashMap<>(Map.of("text", text, "context", context));
        if (modelConfig != null) payload.put("modelConfig", modelConfig);
        return invoke(() -> client.post().uri("/schedule/preview").body(payload).retrieve()
                .body(com.studymate.api.ApiDtos.ScheduleAdvice.class));
    }

    public CompletableFuture<Map<String, Object>> chatAsync(String text, List<Map<String, String>> history,
                                                             Map<String, Object> context, Map<String, Object> modelConfig,
                                                             List<Map<String, Object>> attachments) {
        Map<String, Object> payload = new java.util.HashMap<>(Map.of(
                "text", text, "history", history, "context", context, "attachments", attachments));
        if (modelConfig != null) payload.put("modelConfig", modelConfig);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(agentUrl + "/chat"))
                    .timeout(Duration.ofMinutes(3))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(objectMapper.writeValueAsBytes(payload)))
                    .build();
            return streamingClient.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
                    .thenApply(this::decodeChatResponse);
        } catch (Exception ex) {
            return CompletableFuture.failedFuture(new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "无法发起模型请求，请检查 Agent 服务。", ex));
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> testModel(Map<String, Object> modelConfig) {
        Map<String, Object> payload = modelConfig == null ? Map.of() : Map.of("modelConfig", modelConfig);
        return invoke(() -> (Map<String, Object>) client.post().uri("/model/test")
                .body(payload).retrieve().body(Map.class));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> summarizeMemories(List<Map<String, String>> history,
                                                  List<Map<String, String>> existing,
                                                  String mode, Map<String, Object> modelConfig) {
        Map<String, Object> payload = new java.util.HashMap<>(Map.of(
                "history", history, "existingMemories", existing, "mode", mode));
        if (modelConfig != null) payload.put("modelConfig", modelConfig);
        return invoke(() -> (Map<String, Object>) client.post().uri("/memory/summarize")
                .body(payload).retrieve().body(Map.class));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> decodeChatResponse(HttpResponse<byte[]> response) {
        String body = new String(response.body(), StandardCharsets.UTF_8);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            int code = response.statusCode();
            HttpStatus status = code == 503 || code == 429 ? HttpStatus.SERVICE_UNAVAILABLE
                    : code == 504 ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY;
            String detail = extractDetail(body);
            throw new ResponseStatusException(status, detail == null ? "模型请求失败，请检查配置和网络。" : detail);
        }
        try {
            return objectMapper.readValue(body, Map.class);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Agent 返回了无法解析的响应。", ex);
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> answerFromKnowledge(String question, List<Map<String, String>> sources) {
        return invoke(() -> (Map<String, Object>) client.post().uri("/rag/answer")
                .body(Map.of("question", question, "sources", sources))
                .retrieve().body(Map.class));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> recommend(StudyGoal goal, List<Map<String, Object>> tasks,
                                         List<Map<String, Object>> records) {
        return invoke(() -> (Map<String, Object>) client.post().uri("/recommend")
                .body(Map.of("goal", goalPayload(goal), "tasks", tasks, "records", records))
                .retrieve().body(Map.class));
    }

    private <T> T invoke(Supplier<T> action) {
        try {
            T result = action.get();
            if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Agent 返回空结果。");
            return result;
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            int code = ex.getStatusCode().value();
            HttpStatus status = code == 503 || code == 429 ? HttpStatus.SERVICE_UNAVAILABLE
                    : code == 504 ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY;
            String message = code == 503 || code == 401 || code == 403
                    ? "模型 API 未就绪：请检查 .env 中的密钥、模型和账户额度。"
                    : code == 504 ? "模型响应超时，请稍后重试。"
                    : code == 429 ? "模型请求频率或账户额度受限，请稍后重试。"
                    : "AI Agent 请求失败，请查看 Agent 服务日志。";
            String detail = extractDetail(ex.getResponseBodyAsString());
            if (detail != null) message = detail;
            throw new ResponseStatusException(status, message, ex);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "AI Agent 服务不可用，请确认 8001 端口服务正常。", ex);
        }
    }

    private String extractDetail(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            JsonNode node = objectMapper.readTree(body).path("detail");
            if (node.isTextual()) return safeDetail(node.asText());
            if (node.isArray() && node.size() > 0) {
                JsonNode first = node.get(0);
                String field = first.path("loc").isArray() && first.path("loc").size() > 1
                        ? first.path("loc").get(first.path("loc").size() - 1).asText() : "请求字段";
                String reason = first.path("msg").asText("格式不正确");
                return "请求参数 " + field + " " + reason + "，请检查后重试。";
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private String safeDetail(String value) {
        String sanitized = value
                .replaceAll("(?i)Bearer\\s+\\S+", "Bearer [已隐藏]")
                .replaceAll("(?i)(api[_ -]?key|token|secret|password)\\s*[:=]\\s*[^,;\\s]+", "$1=[已隐藏]")
                .replaceAll("\\bsk-[A-Za-z0-9_-]{6,}\\b", "[已隐藏]");
        return sanitized.length() > 500 ? sanitized.substring(0, 500) : sanitized;
    }

    private Map<String, Object> goalPayload(StudyGoal goal) {
        return Map.of(
                "id", goal.getId(),
                "title", goal.getTitle(),
                "description", goal.getDescription() == null ? "" : goal.getDescription(),
                "startDate", goal.getStartDate().toString(),
                "deadline", goal.getDeadline().toString(),
                "dailyMinutes", goal.getDailyMinutes(),
                "currentLevel", goal.getCurrentLevel() == null ? "未填写" : goal.getCurrentLevel(),
                "expectedOutcome", goal.getExpectedOutcome() == null ? "" : goal.getExpectedOutcome());
    }
}
