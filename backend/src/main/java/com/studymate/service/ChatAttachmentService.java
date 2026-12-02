package com.studymate.service;

import com.studymate.api.ApiDtos.ChatAttachmentView;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ChatAttachmentService {
    private static final Logger log = LoggerFactory.getLogger(ChatAttachmentService.class);
    private static final long MAX_SIZE = 5L * 1024 * 1024;
    private static final Set<String> TEXT_EXTENSIONS = Set.of(
            "txt", "md", "csv", "json", "log", "java", "py", "js", "ts", "html", "css", "xml", "yml", "yaml");
    private final JdbcTemplate jdbc;

    public ChatAttachmentService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ChatAttachmentView upload(long userId, MultipartFile file) {
        if (file.isEmpty() || file.getSize() > MAX_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件不能为空，且单个文件不能超过 5 MB。");
        }
        String fileName = file.getOriginalFilename() == null ? "附件" : file.getOriginalFilename().trim();
        if (fileName.length() > 255) fileName = fileName.substring(fileName.length() - 255);
        try {
            byte[] bytes = file.getBytes();
            String imageMime = detectImageMime(bytes);
            String mime;
            String text = null;
            byte[] data = null;
            if (imageMime != null) {
                mime = imageMime;
                data = bytes;
            } else if (fileName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                if (bytes.length < 5 || !"%PDF-".equals(new String(bytes, 0, 5, StandardCharsets.US_ASCII))) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PDF 文件内容无效，请重新选择。");
                }
                mime = "application/pdf";
                text = extractPdf(bytes);
            } else if (isTextFile(fileName, file.getContentType())) {
                mime = file.getContentType() == null || file.getContentType().isBlank()
                        ? "text/plain; charset=UTF-8" : file.getContentType();
                text = normalize(new String(bytes, StandardCharsets.UTF_8));
                if (text.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文本附件没有可读取的内容。");
            } else {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "支持 PNG、JPEG、WebP、GIF、PDF 和常见文本文件，单个不超过 5 MB。");
            }
            KeyHolder key = new GeneratedKeyHolder();
            String finalFileName = fileName;
            String finalMime = mime;
            String finalText = text == null ? null : abbreviate(text, 12000);
            byte[] finalData = data;
            jdbc.update(connection -> {
                PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO chat_attachments (user_id, file_name, mime_type, file_data, text_content)
                        VALUES (?, ?, ?, ?, ?)
                        """, new String[]{"id"});
                statement.setLong(1, userId);
                statement.setString(2, finalFileName);
                statement.setString(3, finalMime);
                statement.setBytes(4, finalData);
                statement.setString(5, finalText);
                return statement;
            }, key);
            long id = Objects.requireNonNull(key.getKey()).longValue();
            return new ChatAttachmentView(id, finalFileName, finalMime, finalData != null);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件读取失败，请检查文件后重试。", ex);
        } catch (RuntimeException ex) {
            log.error("Chat attachment persistence failed", ex);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "附件保存失败，请稍后重试。", ex);
        }
    }

    public List<StoredAttachment> ownedUnlinked(long userId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        List<Long> distinct = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (distinct.size() > 4 || distinct.size() != ids.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "每次最多发送 4 个不同附件。");
        }
        List<StoredAttachment> result = new ArrayList<>();
        for (long id : distinct) {
            StoredAttachment attachment = findOwned(userId, id);
            if (attachment.messageId() != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件已经随其他消息发送，请重新选择。");
            }
            result.add(attachment);
        }
        return result;
    }

    public void linkToMessage(long userId, long messageId, List<StoredAttachment> attachments) {
        for (StoredAttachment attachment : attachments) {
            jdbc.update("UPDATE chat_attachments SET message_id = ? WHERE id = ? AND user_id = ? AND message_id IS NULL",
                    messageId, attachment.id(), userId);
        }
    }

    public List<ChatAttachmentView> forMessage(long userId, long messageId) {
        return jdbc.query("""
                SELECT id, file_name, mime_type, file_data FROM chat_attachments WHERE user_id = ? AND message_id = ? ORDER BY id
                """, (rs, row) -> new ChatAttachmentView(rs.getLong("id"), rs.getString("file_name"),
                rs.getString("mime_type"), rs.getBytes("file_data") != null), userId, messageId);
    }

    public StoredAttachment findOwned(long userId, long id) {
        List<StoredAttachment> rows = jdbc.query("""
                SELECT id, user_id, message_id, file_name, mime_type, file_data, text_content
                FROM chat_attachments WHERE id = ? AND user_id = ?
                """, (rs, row) -> new StoredAttachment(rs.getLong("id"), rs.getLong("user_id"),
                (Long) rs.getObject("message_id"), rs.getString("file_name"), rs.getString("mime_type"),
                rs.getBytes("file_data"), rs.getString("text_content")), id, userId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "附件不存在或不属于当前账号");
        return rows.getFirst();
    }

    public List<StoredAttachment> payloadsForMessage(long userId, long messageId) {
        return jdbc.query("""
                SELECT id, user_id, message_id, file_name, mime_type, file_data, text_content
                FROM chat_attachments WHERE user_id = ? AND message_id = ? ORDER BY id
                """, (rs, row) -> new StoredAttachment(rs.getLong("id"), rs.getLong("user_id"),
                rs.getLong("message_id"), rs.getString("file_name"), rs.getString("mime_type"),
                rs.getBytes("file_data"), rs.getString("text_content")), userId, messageId);
    }

    public void deleteUnlinked(long userId, long id) {
        if (jdbc.update("DELETE FROM chat_attachments WHERE id = ? AND user_id = ? AND message_id IS NULL", id, userId) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "附件已发送或不存在，不能单独移除。");
        }
    }

    public List<Map<String, Object>> payloads(List<StoredAttachment> attachments) {
        return attachments.stream().map(item -> {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("name", item.fileName());
            payload.put("mimeType", item.mimeType());
            payload.put("text", item.textContent() == null ? "" : item.textContent());
            if (item.fileData() != null) payload.put("imageData", Base64.getEncoder().encodeToString(item.fileData()));
            return payload;
        }).toList();
    }

    private String extractPdf(byte[] bytes) {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            if (document.getNumberOfPages() < 1 || document.getNumberOfPages() > 50) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "聊天 PDF 附件需为 1–50 页。");
            }
            String text = normalize(new PDFTextStripper().getText(document));
            if (text.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "PDF 中没有可读取文本，扫描件请先进行 OCR。");
            return text;
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PDF 无法解析，请检查是否损坏或加密。", ex);
        }
    }

    private boolean isTextFile(String name, String mime) {
        String extension = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        return TEXT_EXTENSIONS.contains(extension) || (mime != null && mime.startsWith("text/"));
    }

    private String normalize(String value) {
        return value.replace('\r', '\n').replaceAll("[\\t ]+", " ").replaceAll("\\n{3,}", "\n\n").trim();
    }

    private String abbreviate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private String detectImageMime(byte[] bytes) {
        if (bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4e && bytes[3] == 0x47) return "image/png";
        if (bytes.length >= 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8 && (bytes[2] & 0xff) == 0xff) return "image/jpeg";
        if (bytes.length >= 6 && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F') return "image/gif";
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') return "image/webp";
        return null;
    }

    public record StoredAttachment(Long id, Long userId, Long messageId, String fileName,
                                   String mimeType, byte[] fileData, String textContent) {}
}
