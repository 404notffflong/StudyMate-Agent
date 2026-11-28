package com.studymate.api;

import com.studymate.api.ApiDtos.ChatAttachmentView;
import com.studymate.service.ChatAttachmentService;
import com.studymate.service.ChatAttachmentService.StoredAttachment;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/assistant/attachments")
public class ChatAttachmentController {
    private final ChatAttachmentService attachments;

    public ChatAttachmentController(ChatAttachmentService attachments) {
        this.attachments = attachments;
    }

    @PostMapping
    public ChatAttachmentView upload(Authentication authentication, @RequestParam("file") MultipartFile file) {
        return attachments.upload(uid(authentication), file);
    }

    @GetMapping("/{id}/preview")
    public ResponseEntity<byte[]> preview(Authentication authentication, @PathVariable long id) {
        StoredAttachment attachment = attachments.findOwned(uid(authentication), id);
        if (attachment.fileData() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "这个附件没有图片预览");
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(attachment.mimeType()))
                .cacheControl(CacheControl.noCache())
                .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(attachment.fileData().length))
                .header("X-Content-Type-Options", "nosniff")
                .body(attachment.fileData());
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(Authentication authentication, @PathVariable long id) {
        attachments.deleteUnlinked(uid(authentication), id);
        return Map.of("message", "附件已移除");
    }

    private long uid(Authentication authentication) {
        return ((Number) authentication.getPrincipal()).longValue();
    }
}
