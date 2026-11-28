package com.studymate.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

@Service
public class MemoryService {
    private static final Pattern SECRET = Pattern.compile(
            "(?i)(sk-[a-z0-9_-]{6,}|bearer\\s+\\S+|api[_ -]?key\\s*[:=]|password\\s*[:=]|密码\\s*[:：=]|密钥\\s*[:：=])");
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final AgentClient agent;

    public MemoryService(JdbcTemplate jdbc, TransactionTemplate transactions, AgentClient agent) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.agent = agent;
    }

    public List<MemoryItem> list(long userId) {
        return jdbc.query("""
                SELECT id, title, content, source, created_at, updated_at FROM ai_memories
                WHERE user_id = ? ORDER BY updated_at DESC, id DESC
                """, (rs, row) -> new MemoryItem(rs.getLong("id"), rs.getString("title"),
                rs.getString("content"), rs.getString("source"),
                rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("updated_at").toLocalDateTime()), userId);
    }

    public MemoryStatusView status(long userId) {
        List<MemoryStatusView> rows = jdbc.query("""
                SELECT last_status, last_error, updated_at FROM ai_memory_status WHERE user_id = ?
                """, (rs, row) -> new MemoryStatusView(rs.getString("last_status"),
                rs.getString("last_error"), rs.getTimestamp("updated_at").toLocalDateTime()), userId);
        return rows.isEmpty() ? new MemoryStatusView("IDLE", null, null) : rows.getFirst();
    }

    public MemoryItem createCustom(long userId, String title, String content) {
        MemoryDraft draft = validate(title, content);
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO ai_memories (user_id, title, content, source) VALUES (?, ?, ?, 'CUSTOM')
                    """, new String[]{"id"});
            statement.setLong(1, userId);
            statement.setString(2, draft.title());
            statement.setString(3, draft.content());
            return statement;
        }, key);
        return getOwned(userId, Objects.requireNonNull(key.getKey()).longValue());
    }

    public MemoryItem update(long userId, long id, String title, String content) {
        getOwned(userId, id);
        MemoryDraft draft = validate(title, content);
        // A user-edited AI memory becomes a custom memory so later automatic compression cannot overwrite the edit.
        jdbc.update("""
                UPDATE ai_memories SET title = ?, content = ?, source = 'CUSTOM', updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND user_id = ?
                """, draft.title(), draft.content(), id, userId);
        return getOwned(userId, id);
    }

    public void delete(long userId, long id) {
        if (jdbc.update("DELETE FROM ai_memories WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "记忆不存在或不属于当前账号");
        }
    }

    public List<MemoryDraft> generatePreview(long userId, Map<String, Object> modelConfig) {
        return generate(userId, modelConfig, "rebuild");
    }

    public List<MemoryItem> confirmGenerated(long userId, List<MemoryDraft> drafts) {
        replaceAiMemories(userId, sanitizeDrafts(drafts));
        return list(userId);
    }

    public MemoryStatusView autoUpdate(long userId, Map<String, Object> modelConfig) {
        updateStatus(userId, "UPDATING", null);
        try {
            List<MemoryDraft> drafts = generate(userId, modelConfig, "update");
            if (!drafts.isEmpty()) replaceAiMemories(userId, drafts);
            updateStatus(userId, "SUCCESS", null);
            return status(userId);
        } catch (ResponseStatusException ex) {
            String message = ex.getReason() == null ? "记忆更新失败，请稍后重试。" : ex.getReason();
            updateStatus(userId, "FAILED", message);
            throw ex;
        } catch (Exception ex) {
            String message = "记忆更新失败，请检查模型配置后重试。";
            updateStatus(userId, "FAILED", message);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, message, ex);
        }
    }

    public List<Map<String, String>> context(long userId) {
        return list(userId).stream().limit(8).map(item -> Map.of(
                "title", item.title(), "content", abbreviate(item.content(), 600))).toList();
    }

    private List<MemoryDraft> generate(long userId, Map<String, Object> modelConfig, String mode) {
        List<Map<String, String>> history = recentHistory(userId);
        if (history.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "还没有可用于整理记忆的对话。");
        List<Map<String, String>> existing = list(userId).stream()
                .map(item -> Map.of("title", item.title(), "content", item.content())).toList();
        Map<String, Object> result = agent.summarizeMemories(history, existing, mode, modelConfig);
        Object raw = result.get("memories");
        if (!(raw instanceof List<?> values)) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型没有返回可保存的记忆内容，请重试。");
        }
        List<MemoryDraft> drafts = new ArrayList<>();
        for (Object value : values) {
            if (!(value instanceof Map<?, ?> map)) continue;
            String title = String.valueOf(map.get("title") == null ? "学习记忆" : map.get("title"));
            String content = String.valueOf(map.get("content") == null ? "" : map.get("content"));
            if (title.isBlank() || content.isBlank() || SECRET.matcher(title + "\n" + content).find()) continue;
            drafts.add(new MemoryDraft(abbreviate(title.trim(), 120), abbreviate(content.trim(), 2000)));
            if (drafts.size() == 8) break;
        }
        return drafts;
    }

    private List<Map<String, String>> recentHistory(long userId) {
        List<Map<String, String>> rows = new ArrayList<>(jdbc.query("""
                SELECT role, content FROM chat_messages WHERE user_id = ? AND deleted_at IS NULL ORDER BY id DESC LIMIT 40
                """, (rs, row) -> Map.of("role", rs.getString("role"),
                "content", abbreviate(rs.getString("content"), 1200)), userId));
        Collections.reverse(rows);
        return rows;
    }

    private void replaceAiMemories(long userId, List<MemoryDraft> drafts) {
        List<MemoryDraft> safeDrafts = sanitizeDrafts(drafts);
        transactions.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM ai_memories WHERE user_id = ? AND source = 'AI'", userId);
            for (MemoryDraft draft : safeDrafts) {
                jdbc.update("INSERT INTO ai_memories (user_id, title, content, source) VALUES (?, ?, ?, 'AI')",
                        userId, draft.title(), draft.content());
            }
        });
    }

    private List<MemoryDraft> sanitizeDrafts(List<MemoryDraft> drafts) {
        if (drafts == null) return List.of();
        return drafts.stream().filter(Objects::nonNull).limit(8).map(draft -> validate(draft.title(), draft.content())).toList();
    }

    private MemoryDraft validate(String title, String content) {
        String safeTitle = title == null ? "" : title.trim();
        String safeContent = content == null ? "" : content.trim();
        if (safeTitle.isEmpty() || safeTitle.length() > 120 || safeContent.isEmpty() || safeContent.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "记忆标题需为 1–120 字，内容需为 1–2000 字。");
        }
        if (SECRET.matcher(safeTitle + "\n" + safeContent).find()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请不要把 API key、密码或其他机密保存为记忆。");
        }
        return new MemoryDraft(safeTitle, safeContent);
    }

    private MemoryItem getOwned(long userId, long id) {
        List<MemoryItem> rows = jdbc.query("""
                SELECT id, title, content, source, created_at, updated_at FROM ai_memories WHERE id = ? AND user_id = ?
                """, (rs, row) -> new MemoryItem(rs.getLong("id"), rs.getString("title"),
                rs.getString("content"), rs.getString("source"),
                rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("updated_at").toLocalDateTime()), id, userId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "记忆不存在或不属于当前账号");
        return rows.getFirst();
    }

    private void updateStatus(long userId, String status, String error) {
        String safeError = error == null || error.isBlank() ? null : abbreviate(error, 500);
        int updated = jdbc.update("""
                UPDATE ai_memory_status SET last_status = ?, last_error = ?, updated_at = CURRENT_TIMESTAMP WHERE user_id = ?
                """, status, safeError, userId);
        if (updated == 0) jdbc.update("""
                INSERT INTO ai_memory_status (user_id, last_status, last_error) VALUES (?, ?, ?)
                """, userId, status, safeError);
    }

    private String abbreviate(String value, int max) {
        return value == null ? "" : value.length() <= max ? value : value.substring(0, max);
    }

    public record MemoryDraft(String title, String content) {}
    public record MemoryItem(Long id, String title, String content, String source, Object createdAt, Object updatedAt) {}
    public record MemoryStatusView(String status, String error, Object updatedAt) {}
}
