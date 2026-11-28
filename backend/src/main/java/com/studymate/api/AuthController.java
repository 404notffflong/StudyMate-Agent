package com.studymate.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.studymate.domain.UserAccount;
import com.studymate.mapper.UserMapper;
import com.studymate.security.AuthSessionStore;
import jakarta.validation.Valid;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static com.studymate.api.ApiDtos.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserMapper users;
    private final PasswordEncoder passwordEncoder;
    private final AuthSessionStore sessions;

    public AuthController(UserMapper users, PasswordEncoder passwordEncoder, AuthSessionStore sessions) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
    }

    @PostMapping("/register")
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        String username = request.username().trim();
        if (username.length() < 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名至少需要 3 个字符");
        }
        if (users.selectCount(Wrappers.<UserAccount>lambdaQuery()
                .eq(UserAccount::getUsername, username)) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "这个用户名已被使用");
        }
        UserAccount user = new UserAccount();
        user.setUsername(username);
        user.setEmail(request.email());
        // Keep the legacy non-null column compatible with existing databases.
        user.setDisplayName(username);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setCreatedAt(LocalDateTime.now());
        try {
            users.insert(user);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "这个用户名已被使用");
        }
        return createResponse(user);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        UserAccount user = users.selectOne(Wrappers.<UserAccount>lambdaQuery()
                .eq(UserAccount::getUsername, request.username().trim()));
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码不正确");
        }
        return createResponse(user);
    }

    @GetMapping("/me")
    public UserView me(Authentication authentication) {
        Long userId = (Long) authentication.getPrincipal();
        UserAccount user = users.selectById(userId);
        return view(user);
    }

    @PutMapping("/avatar")
    public UserView updateAvatar(Authentication authentication, @RequestParam("file") MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 2L * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "头像图片不能为空，且不能超过 2 MB。");
        }
        try {
            byte[] bytes = file.getBytes();
            String mime = detectImageMime(bytes);
            if (mime == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持 PNG、JPEG、WebP 或 GIF 图片。");
            }
            UserAccount user = users.selectById((Long) authentication.getPrincipal());
            user.setAvatarData(bytes);
            user.setAvatarMime(mime);
            user.setAvatarUpdatedAt(LocalDateTime.now());
            users.updateById(user);
            return view(user);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取这张图片，请重新选择。", ex);
        }
    }

    @GetMapping("/avatar")
    public ResponseEntity<byte[]> avatar(Authentication authentication) {
        UserAccount user = users.selectById((Long) authentication.getPrincipal());
        if (user == null || user.getAvatarData() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "尚未设置自定义头像");
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(user.getAvatarMime()))
                .cacheControl(org.springframework.http.CacheControl.noCache())
                .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(user.getAvatarData().length))
                .body(user.getAvatarData());
    }

    @DeleteMapping("/avatar")
    public UserView removeAvatar(Authentication authentication) {
        UserAccount user = users.selectById((Long) authentication.getPrincipal());
        user.setAvatarData(null);
        user.setAvatarMime(null);
        user.setAvatarUpdatedAt(LocalDateTime.now());
        users.update(null, Wrappers.<UserAccount>lambdaUpdate()
                .eq(UserAccount::getId, user.getId())
                .set(UserAccount::getAvatarData, null)
                .set(UserAccount::getAvatarMime, null)
                .set(UserAccount::getAvatarUpdatedAt, user.getAvatarUpdatedAt()));
        return view(user);
    }

    @PutMapping("/password")
    public void changePassword(Authentication authentication, @Valid @RequestBody PasswordChangeRequest request) {
        UserAccount user = users.selectById((Long) authentication.getPrincipal());
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "当前密码不正确");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        users.updateById(user);
    }

    @PostMapping("/logout")
    public void logout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        if (authorization != null && authorization.startsWith("Bearer ")) {
            sessions.remove(authorization.substring(7).trim());
        }
    }

    private AuthResponse createResponse(UserAccount user) {
        return new AuthResponse(sessions.create(user.getId()), view(user));
    }

    private UserView view(UserAccount user) {
        String avatarVersion = user.getAvatarUpdatedAt() == null ? null
                : String.valueOf(user.getAvatarUpdatedAt().toInstant(ZoneOffset.UTC).toEpochMilli());
        return new UserView(user.getId(), user.getUsername(), user.getEmail(), avatarVersion);
    }

    private String detectImageMime(byte[] bytes) {
        if (bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4e && bytes[3] == 0x47) return "image/png";
        if (bytes.length >= 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8 && (bytes[2] & 0xff) == 0xff) return "image/jpeg";
        if (bytes.length >= 6 && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F') return "image/gif";
        if (bytes.length >= 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') return "image/webp";
        return null;
    }
}
