package com.studymate.api;

import com.studymate.service.AgentClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.sql.PreparedStatement;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeController {
    private static final int CHUNK_SIZE = 1200;
    private static final Pattern TERM = Pattern.compile("[\\p{IsHan}]+|[a-zA-Z0-9]{2,}");
    private final JdbcTemplate jdbc;
    private final AgentClient agent;

    public KnowledgeController(JdbcTemplate jdbc, AgentClient agent) {
        this.jdbc = jdbc;
        this.agent = agent;
    }

    @PostMapping("/documents")
    @Transactional
    public DocumentView upload(Authentication authentication, @RequestParam("file") MultipartFile file) {
        long uid = userId(authentication);
        String fileName = Optional.ofNullable(file.getOriginalFilename()).orElse("学习资料.pdf");
        if (file.isEmpty() || file.getSize() > 20L * 1024 * 1024) throw badRequest("PDF 文件为空或超过 20 MB。");
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".pdf")) throw badRequest("目前仅支持 PDF 资料。");
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length < 5 || !new String(bytes, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) {
                throw badRequest("文件内容不是有效 PDF。");
            }
            try (PDDocument pdf = Loader.loadPDF(bytes)) {
                int pages = pdf.getNumberOfPages();
                if (pages < 1 || pages > 300) throw badRequest("PDF 页数需在 1 到 300 页之间。");
                KeyHolder key = new GeneratedKeyHolder();
                String safeName = fileName.length() > 255 ? fileName.substring(fileName.length() - 255) : fileName;
                jdbc.update(connection -> {
                    PreparedStatement statement = connection.prepareStatement(
                            "INSERT INTO knowledge_documents (user_id, file_name, page_count, chunk_count) VALUES (?, ?, ?, 0)",
                            new String[]{"id"});
                    statement.setLong(1, uid);
                    statement.setString(2, safeName);
                    statement.setInt(3, pages);
                    return statement;
                }, key);
                long documentId = Objects.requireNonNull(key.getKey()).longValue();
                int chunks = 0;
                PDFTextStripper stripper = new PDFTextStripper();
                for (int page = 1; page <= pages; page++) {
                    stripper.setStartPage(page);
                    stripper.setEndPage(page);
                    String text = normalize(stripper.getText(pdf));
                    for (String part : split(text)) {
                        jdbc.update("INSERT INTO knowledge_chunks (document_id, user_id, page_number, chunk_index, content) VALUES (?, ?, ?, ?, ?)",
                                documentId, uid, page, chunks, part);
                        chunks++;
                    }
                }
                if (chunks == 0) {
                    throw badRequest("PDF 中没有可检索文本。扫描版 PDF 需要先进行 OCR 识别。");
                }
                jdbc.update("UPDATE knowledge_documents SET chunk_count = ? WHERE id = ? AND user_id = ?",
                        chunks, documentId, uid);
                return new DocumentView(documentId, safeName, pages, chunks, null);
            }
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取 PDF，请检查文件是否损坏或加密。", ex);
        }
    }

    @GetMapping("/documents")
    public List<DocumentView> documents(Authentication authentication) {
        return jdbc.query("""
                SELECT id, file_name, page_count, chunk_count, created_at
                FROM knowledge_documents WHERE user_id = ? ORDER BY created_at DESC
                """, (rs, row) -> new DocumentView(rs.getLong("id"), rs.getString("file_name"),
                rs.getInt("page_count"), rs.getInt("chunk_count"), rs.getTimestamp("created_at").toLocalDateTime()),
                userId(authentication));
    }

    @DeleteMapping("/documents/{id}")
    @Transactional
    public Map<String, String> delete(Authentication authentication, @PathVariable long id) {
        long uid = userId(authentication);
        if (jdbc.queryForObject("SELECT COUNT(*) FROM knowledge_documents WHERE id = ? AND user_id = ?",
                Integer.class, id, uid) == 0) throw notFound();
        jdbc.update("DELETE FROM knowledge_chunks WHERE document_id = ? AND user_id = ?", id, uid);
        jdbc.update("DELETE FROM knowledge_documents WHERE id = ? AND user_id = ?", id, uid);
        return Map.of("message", "资料和对应的索引片段已删除");
    }

    @PostMapping("/ask")
    public Map<String, Object> ask(Authentication authentication, @Valid @RequestBody AskRequest request) {
        long uid = userId(authentication);
        if (request.documentId() != null && jdbc.queryForObject(
                "SELECT COUNT(*) FROM knowledge_documents WHERE id = ? AND user_id = ?",
                Integer.class, request.documentId(), uid) == 0) throw notFound();
        String scope = request.documentId() == null ? "" : " AND d.id = ?";
        Object[] parameters = request.documentId() == null ? new Object[]{uid} : new Object[]{uid, request.documentId()};
        List<Chunk> chunks = jdbc.query("""
                SELECT c.id, c.document_id, d.file_name, c.page_number, c.content
                FROM knowledge_chunks c
                JOIN knowledge_documents d ON d.id = c.document_id AND d.user_id = c.user_id
                WHERE c.user_id = ?""" + scope + """

                ORDER BY d.created_at DESC, c.document_id, c.page_number
                LIMIT 1200
                """, (rs, row) -> new Chunk(rs.getLong("id"), rs.getLong("document_id"),
                rs.getString("file_name"), rs.getInt("page_number"), rs.getString("content")), parameters);
        if (chunks.isEmpty()) throw badRequest("请先上传一份可检索的 PDF 资料。");
        List<ScoredChunk> ranked = rank(request.question(), chunks).stream().limit(6).toList();
        List<Map<String, String>> sources = ranked.stream().map(item -> Map.of(
                "name", item.chunk().fileName(),
                "page", Integer.toString(item.chunk().page()),
                "text", item.chunk().text())).toList();
        Map<String, Object> answer = new LinkedHashMap<>(agent.answerFromKnowledge(request.question(), sources));
        answer.put("retrievedCount", sources.size());
        answer.put("retrieval", "BM25 + 中文字词 N-gram");
        answer.put("sourceScores", ranked.stream().map(item -> Map.of(
                "document", item.chunk().fileName(),
                "page", item.chunk().page(),
                "score", Math.round(item.score() * 100.0) / 100.0)).toList());
        return answer;
    }

    private List<ScoredChunk> rank(String query, List<Chunk> chunks) {
        if (chunks.isEmpty()) return List.of();
        List<String> queryTerms = terms(query);
        if (queryTerms.isEmpty()) return List.of();
        List<Map<String, Integer>> frequencies = chunks.stream().map(chunk -> frequencies(chunk.text())).toList();
        Map<String, Integer> documentFrequency = new HashMap<>();
        for (Map<String, Integer> frequency : frequencies) {
            frequency.keySet().forEach(term -> documentFrequency.merge(term, 1, Integer::sum));
        }
        double averageLength = Math.max(1.0, frequencies.stream().mapToInt(map -> map.values().stream().mapToInt(Integer::intValue).sum()).average().orElse(1));
        List<ScoredChunk> result = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            Map<String, Integer> frequency = frequencies.get(i);
            int length = frequency.values().stream().mapToInt(Integer::intValue).sum();
            double score = 0;
            for (String term : queryTerms) {
                int tf = frequency.getOrDefault(term, 0);
                if (tf == 0) continue;
                int df = documentFrequency.getOrDefault(term, 0);
                double idf = Math.log(1 + (chunks.size() - df + 0.5) / (df + 0.5));
                score += idf * (tf * 2.2) / (tf + 1.2 * (0.25 + 0.75 * length / averageLength));
            }
            if (score > 0) result.add(new ScoredChunk(chunks.get(i), score));
        }
        result.sort(Comparator.comparingDouble(ScoredChunk::score).reversed());
        return result;
    }

    private Map<String, Integer> frequencies(String text) {
        Map<String, Integer> result = new HashMap<>();
        for (String term : terms(text)) result.merge(term, 1, Integer::sum);
        return result;
    }

    private List<String> terms(String text) {
        List<String> result = new ArrayList<>();
        Matcher matcher = TERM.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            if (!token.isEmpty() && Character.UnicodeScript.of(token.charAt(0)) == Character.UnicodeScript.HAN) {
                for (int i = 0; i < token.length() - 1; i++) result.add(token.substring(i, i + 2));
                if (token.length() < 2) result.add(token);
            } else {
                result.add(token);
            }
        }
        return result;
    }

    private List<String> split(String text) {
        if (text.isBlank()) return List.of();
        List<String> result = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + CHUNK_SIZE);
            if (end < text.length()) {
                int boundary = text.lastIndexOf(' ', end);
                if (boundary > start + CHUNK_SIZE / 2) end = boundary;
            }
            String part = text.substring(start, end).trim();
            if (!part.isEmpty()) result.add(part);
            if (end == text.length()) break;
            start = Math.max(start + 1, end - 150);
        }
        return result;
    }

    private String normalize(String text) {
        return text.replace('\r', '\n').replaceAll("[\\t ]+", " ").replaceAll("\\n{3,}", "\\n\\n").trim();
    }

    private long userId(Authentication authentication) {
        return ((Number) authentication.getPrincipal()).longValue();
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "没有找到这份知识库资料");
    }

    public record AskRequest(@NotBlank String question, Long documentId) {}
    public record DocumentView(Long id, String fileName, int pageCount, int chunkCount, Object createdAt) {}
    private record Chunk(Long id, Long documentId, String fileName, int page, String text) {}
    private record ScoredChunk(Chunk chunk, double score) {}
}
