package com.studymate.api;

import com.studymate.service.MemoryService;
import com.studymate.service.MemoryService.MemoryDraft;
import com.studymate.service.MemoryService.MemoryItem;
import com.studymate.service.MemoryService.MemoryStatusView;
import com.studymate.service.ModelConfigurationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/memories")
public class MemoryController {
    private final MemoryService memories;
    private final ModelConfigurationService modelConfigurations;
    private final JdbcTemplate jdbc;

    public MemoryController(MemoryService memories, ModelConfigurationService modelConfigurations, JdbcTemplate jdbc) {
        this.memories = memories;
        this.modelConfigurations = modelConfigurations;
        this.jdbc = jdbc;
    }

    @GetMapping
    public MemoryPage list(Authentication authentication) {
        long uid = uid(authentication);
        return new MemoryPage(memories.list(uid), memories.status(uid), conversationCount(uid));
    }

    @PostMapping
    public MemoryItem create(Authentication authentication, @RequestBody MemoryRequest request) {
        return memories.createCustom(uid(authentication), request.title(), request.content());
    }

    @PutMapping("/{id}")
    public MemoryItem update(Authentication authentication, @PathVariable long id, @RequestBody MemoryRequest request) {
        return memories.update(uid(authentication), id, request.title(), request.content());
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(Authentication authentication, @PathVariable long id) {
        memories.delete(uid(authentication), id);
        return Map.of("message", "这条记忆已单独删除，聊天记录未改变");
    }

    @PostMapping("/generate")
    public MemoryPreview generate(Authentication authentication) {
        long uid = uid(authentication);
        return new MemoryPreview(memories.generatePreview(uid, modelConfigurations.forUser(uid)), conversationCount(uid));
    }

    @PostMapping("/generated")
    public MemoryPage confirmGenerated(Authentication authentication, @RequestBody GeneratedMemoryRequest request) {
        long uid = uid(authentication);
        List<MemoryItem> items = memories.confirmGenerated(uid, request.memories());
        return new MemoryPage(items, memories.status(uid), conversationCount(uid));
    }

    @PostMapping("/auto-retry")
    public MemoryPage retryAutomaticUpdate(Authentication authentication) {
        long uid = uid(authentication);
        memories.autoUpdate(uid, modelConfigurations.forUser(uid));
        return list(authentication);
    }

    private int conversationCount(long uid) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM chat_messages WHERE user_id = ? AND deleted_at IS NULL", Integer.class, uid);
        return count == null ? 0 : count;
    }

    private long uid(Authentication authentication) {
        return ((Number) authentication.getPrincipal()).longValue();
    }

    public record MemoryRequest(String title, String content) {}
    public record GeneratedMemoryRequest(List<MemoryDraft> memories) {}
    public record MemoryPage(List<MemoryItem> items, MemoryStatusView status, int conversationCount) {}
    public record MemoryPreview(List<MemoryDraft> items, int conversationCount) {}
}
