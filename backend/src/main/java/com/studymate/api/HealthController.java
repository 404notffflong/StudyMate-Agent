package com.studymate.api;

import com.studymate.service.AgentClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

@RestController
public class HealthController {
    private final AgentClient agent;

    public HealthController(AgentClient agent) {
        this.agent = agent;
    }

    @GetMapping("/healthz")
    public Map<String, String> health() {
        return Map.of("status", "ok", "service", "studymate-api");
    }

    @GetMapping("/api/agent/status")
    public Map<String, Object> agentStatus() {
        try {
            Map<String, Object> health = agent.health();
            boolean configured = Boolean.TRUE.equals(health.get("modelEnabled"));
            return Map.of("provider", configured ? "deepseek" : "unconfigured",
                    "configured", configured,
                    "model", health.getOrDefault("model", "deepseek-flash"));
        } catch (Exception ex) {
            return Map.of("provider", "unconfigured", "configured", false, "model", "deepseek-flash");
        }
    }
}
