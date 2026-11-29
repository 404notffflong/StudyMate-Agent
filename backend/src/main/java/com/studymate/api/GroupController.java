package com.studymate.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.studymate.domain.*;
import com.studymate.mapper.*;
import jakarta.validation.Valid;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/groups")
public class GroupController {
    private final StudyGroupMapper groups;
    private final GroupMemberMapper members;
    private final GroupMessageMapper messages;
    private final GroupFileMapper files;
    private final GroupMemberStateMapper states;
    private final UserMapper users;
    private final StudyRecordMapper records;
    private final StudyTaskMapper tasks;
    private final SecureRandom random = new SecureRandom();
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    public GroupController(StudyGroupMapper groups, GroupMemberMapper members,
                           GroupMessageMapper messages, GroupFileMapper files,
                           GroupMemberStateMapper states,
                           UserMapper users, StudyRecordMapper records, StudyTaskMapper tasks) {
        this.groups = groups;
        this.members = members;
        this.messages = messages;
        this.files = files;
        this.states = states;
        this.users = users;
        this.records = records;
        this.tasks = tasks;
    }

    public record CreateGroupRequest(@NotBlank @Size(max = 120) String name, Boolean publicJoin, @Min(2) @Max(500) Integer memberLimit) {}
    public record JoinGroupRequest(@NotBlank @Size(max = 16) String inviteCode) {}
    public record MessageRequest(@NotBlank @Size(max = 2000) String content) {}
    public record ReadRequest(@NotNull Long lastMessageId) {}
    public record MuteRequest(@NotNull Boolean muted) {}
    public record GroupView(Long id, String name, String inviteCode, String role, int memberCount, int unreadCount, boolean muted, Object createdAt) {}
    public record MemberView(Long userId, String username, String displayName, String role, Object joinedAt) {}
    public record RankRow(Long userId, String displayName, int minutes, int completed, int score) {}
    public record MessageView(Long id, Long userId, String displayName, String content, Object createdAt) {}
    public record FileView(Long id, String fileName, String mimeType, long sizeBytes, Long userId, String displayName, Object createdAt) {}
    public record GroupDetail(GroupView group, List<MemberView> members, List<RankRow> ranking) {}

    @PostMapping
    @Transactional
    public GroupView create(Authentication auth, @Valid @RequestBody CreateGroupRequest request) {
        long uid = userId(auth);
        StudyGroup group = new StudyGroup();
        group.setName(request.name().trim());
        group.setOwnerId(uid);
        group.setPublicJoin(Boolean.TRUE.equals(request.publicJoin()));
        group.setMemberLimit(request.memberLimit());
        group.setInviteCode(newInviteCode());
        group.setCreatedAt(LocalDateTime.now());
        groups.insert(group);
        GroupMember owner = new GroupMember();
        owner.setGroupId(group.getId());
        owner.setUserId(uid);
        owner.setRole("LEADER");
        owner.setJoinedAt(LocalDateTime.now());
        members.insert(owner);
        return groupView(group, "LEADER", 1, 0, false);
    }

    @Transactional
    @PostMapping("/join")
    public GroupView join(Authentication auth, @Valid @RequestBody JoinGroupRequest request) {
        long uid = userId(auth);
        String code = request.inviteCode().trim().toUpperCase(Locale.ROOT);
        StudyGroup group = groups.selectOne(Wrappers.<StudyGroup>lambdaQuery()
                .eq(StudyGroup::getInviteCode, code).last("FOR UPDATE"));
        if (group == null) throw badRequest("邀请码无效");
        return addMember(uid, group);
    }

    private StudyGroup lockGroup(Long id) {
        StudyGroup group = groups.selectOne(Wrappers.<StudyGroup>lambdaQuery().eq(StudyGroup::getId, id).last("FOR UPDATE"));
        if (group == null) throw notFound("小组不存在");
        return group;
    }

    public record PublicGroup(Long id, String name, int memberCount, Integer memberLimit) {}

    @GetMapping("/public")
    public List<PublicGroup> plaza() {
        return groups.selectList(Wrappers.<StudyGroup>lambdaQuery().eq(StudyGroup::getPublicJoin, true))
                .stream().map(g -> new PublicGroup(g.getId(), g.getName(), memberCount(g.getId()), g.getMemberLimit())).toList();
    }

    @Transactional
    @PostMapping("/{id}/join")
    public GroupView joinPublic(Authentication auth, @PathVariable Long id) {
        StudyGroup group = lockGroup(id);
        if (!Boolean.TRUE.equals(group.getPublicJoin())) throw badRequest("该小组需要邀请码");
        return addMember(userId(auth), group);
    }

    @Transactional
    @DeleteMapping("/{id}/members/{uid}")
    public void removeMember(Authentication auth, @PathVariable Long id, @PathVariable Long uid) {
        StudyGroup group = lockGroup(id);
        long actor = userId(auth);
        if (uid.equals(group.getOwnerId()) || (actor != uid && actor != group.getOwnerId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权移除此成员");
        members.deleteById(requireMember(uid, id).getId());
        states.delete(Wrappers.<GroupMemberState>lambdaQuery().eq(GroupMemberState::getGroupId,id).eq(GroupMemberState::getUserId,uid));
    }

    @Transactional
    @DeleteMapping("/{id}")
    public void dissolve(Authentication auth, @PathVariable Long id) {
        if (lockGroup(id).getOwnerId() != userId(auth)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "仅组长可解散");
        states.delete(Wrappers.<GroupMemberState>lambdaQuery().eq(GroupMemberState::getGroupId,id));
        members.delete(Wrappers.<GroupMember>lambdaQuery().eq(GroupMember::getGroupId,id));
        messages.delete(Wrappers.<GroupMessage>lambdaQuery().eq(GroupMessage::getGroupId,id));
        files.delete(Wrappers.<GroupFile>lambdaQuery().eq(GroupFile::getGroupId,id));
        groups.deleteById(id);
        var directory = storageRoot().resolve(String.valueOf(id));
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() {
                        try {
                            org.springframework.util.FileSystemUtils.deleteRecursively(directory);
                        } catch (IOException ex) {
                            org.slf4j.LoggerFactory.getLogger(GroupController.class).warn("无法清理小组资料目录 {}", directory, ex);
                        }
                    }
                });
    }

    private GroupView addMember(long uid, StudyGroup group) {
        GroupMember existing = member(uid, group.getId());
        if (existing != null) return groupView(group, existing.getRole(), memberCount(group.getId()), unreadCount(uid, group.getId()), state(uid, group.getId()).getMuted() == Boolean.TRUE);
        if (group.getMemberLimit() != null && memberCount(group.getId()) >= group.getMemberLimit()) throw badRequest("小组人数已满");
        GroupMember row = new GroupMember();
        row.setGroupId(group.getId());
        row.setUserId(uid);
        row.setRole("MEMBER");
        row.setJoinedAt(LocalDateTime.now());
        members.insert(row);
        return groupView(group, "MEMBER", memberCount(group.getId()), 0, false);
    }

    @GetMapping
    public List<GroupView> list(Authentication auth) {
        long uid = userId(auth);
        List<GroupMember> joined = members.selectList(Wrappers.<GroupMember>lambdaQuery()
                .eq(GroupMember::getUserId, uid));
        if (joined.isEmpty()) return List.of();
        Map<Long, StudyGroup> byId = groups.selectBatchIds(joined.stream().map(GroupMember::getGroupId).toList())
                .stream().collect(Collectors.toMap(StudyGroup::getId, g -> g));
        return joined.stream()
                .filter(m -> byId.containsKey(m.getGroupId()))
                .map(m -> groupView(byId.get(m.getGroupId()), m.getRole(), memberCount(m.getGroupId()),
                        unreadCount(uid, m.getGroupId()), state(uid, m.getGroupId()).getMuted() == Boolean.TRUE))
                .sorted(Comparator.comparing(GroupView::id))
                .toList();
    }

    @GetMapping("/{id}/avatar-versions")
    public Map<Long,String> avatarVersions(Authentication auth, @PathVariable Long id) {
        requireMember(userId(auth), id);
        var ids = members.selectList(Wrappers.<GroupMember>lambdaQuery().eq(GroupMember::getGroupId,id))
                .stream().map(GroupMember::getUserId).toList();
        return users.selectList(Wrappers.<UserAccount>lambdaQuery().select(UserAccount::getId, UserAccount::getAvatarUpdatedAt)
                .in(UserAccount::getId, ids)).stream().collect(Collectors.toMap(UserAccount::getId,
                        u -> Objects.toString(u.getAvatarUpdatedAt(), "")));
    }

    @GetMapping("/{id}/members/{memberId}/avatar")
    public ResponseEntity<byte[]> memberAvatar(Authentication auth, @PathVariable Long id,
                                               @PathVariable Long memberId) {
        requireMember(userId(auth), id);
        if (member(memberId, id) == null) throw notFound("找不到小组成员");
        UserAccount user = users.selectById(memberId);
        if (user == null || user.getAvatarData() == null) return ResponseEntity.noContent().build();
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .contentType(MediaType.parseMediaType(user.getAvatarMime())).body(user.getAvatarData());
    }

    @GetMapping("/{id}")
    public GroupDetail detail(Authentication auth, @PathVariable Long id) {
        long uid = userId(auth);
        GroupMember me = requireMember(uid, id);
        StudyGroup group = groups.selectById(id);
        List<GroupMember> rows = members.selectList(Wrappers.<GroupMember>lambdaQuery()
                .eq(GroupMember::getGroupId, id).orderByAsc(GroupMember::getId));
        Map<Long, UserAccount> userMap = userMap(rows.stream().map(GroupMember::getUserId).distinct().toList());
        List<MemberView> memberViews = rows.stream().map(m -> {
            UserAccount user = userMap.get(m.getUserId());
            return new MemberView(m.getUserId(), user == null ? "" : user.getUsername(),
                    displayName(user, m.getUserId()), m.getRole(), m.getJoinedAt());
        }).toList();
        return new GroupDetail(groupView(group, me.getRole(), rows.size(), unreadCount(uid, id), state(uid, id).getMuted() == Boolean.TRUE), memberViews, ranking(rows, userMap));
    }

    @GetMapping("/{id}/messages")
    public List<MessageView> listMessages(Authentication auth, @PathVariable Long id,
                                          @RequestParam(defaultValue = "0") long after) {
        requireMember(userId(auth), id);
        List<GroupMessage> rows = messages.selectList(Wrappers.<GroupMessage>lambdaQuery()
                .eq(GroupMessage::getGroupId, id).gt(GroupMessage::getId, after)
                .orderBy(true, after > 0, GroupMessage::getId).last("LIMIT 100"));
        if (after == 0) Collections.reverse(rows);
        if (rows.isEmpty()) return List.of();
        Map<Long, UserAccount> userMap = userMap(rows.stream().map(GroupMessage::getUserId).distinct().toList());
        return rows.stream().map(m -> new MessageView(m.getId(), m.getUserId(),
                displayName(userMap.get(m.getUserId()), m.getUserId()), m.getContent(), m.getCreatedAt())).toList();
    }

    @PostMapping("/{id}/messages")
    public MessageView send(Authentication auth, @PathVariable Long id,
                            @Valid @RequestBody MessageRequest request) {
        long uid = userId(auth);
        requireMember(uid, id);
        GroupMessage row = new GroupMessage();
        row.setGroupId(id);
        row.setUserId(uid);
        row.setContent(request.content().trim());
        row.setCreatedAt(LocalDateTime.now());
        messages.insert(row);
        GroupMemberState s = state(uid, id);
        s.setLastReadMessageId(row.getId());
        states.updateById(s);
        UserAccount user = users.selectById(uid);
        return new MessageView(row.getId(), uid, displayName(user, uid), row.getContent(), row.getCreatedAt());
    }

    @PutMapping("/{id}/read")
    public Map<String, Object> markRead(Authentication auth, @PathVariable Long id,
                                        @Valid @RequestBody ReadRequest request) {
        long uid = userId(auth);
        requireMember(uid, id);
        GroupMemberState s = state(uid, id);
        long current = s.getLastReadMessageId() == null ? 0 : s.getLastReadMessageId();
        s.setLastReadMessageId(Math.max(current, request.lastMessageId()));
        states.updateById(s);
        return Map.of("lastReadMessageId", s.getLastReadMessageId());
    }

    @PutMapping("/{id}/mute")
    public Map<String, Object> setMute(Authentication auth, @PathVariable Long id,
                                       @Valid @RequestBody MuteRequest request) {
        long uid = userId(auth);
        requireMember(uid, id);
        GroupMemberState s = state(uid, id);
        s.setMuted(request.muted());
        states.updateById(s);
        return Map.of("muted", request.muted());
    }

    @GetMapping("/{id}/files")
    public List<FileView> listFiles(Authentication auth, @PathVariable Long id) {
        requireMember(userId(auth), id);
        List<GroupFile> rows = files.selectList(Wrappers.<GroupFile>lambdaQuery()
                .eq(GroupFile::getGroupId, id).orderByDesc(GroupFile::getId));
        if (rows.isEmpty()) return List.of();
        Map<Long, UserAccount> userMap = userMap(rows.stream().map(GroupFile::getUserId).distinct().toList());
        return rows.stream().map(f -> fileView(f, userMap)).toList();
    }

    @PostMapping(value = "/{id}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FileView upload(Authentication auth, @PathVariable Long id,
                           @RequestParam("file") MultipartFile file) throws IOException {
        long uid = userId(auth);
        requireMember(uid, id);
        if (file.isEmpty()) throw badRequest("文件内容为空");
        String original = file.getOriginalFilename();
        String fileName = original == null || original.isBlank()
                ? "未命名文件"
                : Paths.get(original.replace('\\', '/')).getFileName().toString();
        if (fileName.isBlank() || fileName.length() > 255) throw badRequest("文件名不合法");
        String storage = UUID.randomUUID().toString().replace("-", "");
        Path dir = storageRoot().resolve(String.valueOf(id));
        Files.createDirectories(dir);
        try (var in = file.getInputStream()) {
            Files.copy(in, dir.resolve(storage), StandardCopyOption.REPLACE_EXISTING);
        }
        GroupFile row = new GroupFile();
        row.setGroupId(id);
        row.setUserId(uid);
        row.setFileName(fileName);
        row.setMimeType(file.getContentType());
        row.setSizeBytes(file.getSize());
        row.setStorageName(storage);
        row.setCreatedAt(LocalDateTime.now());
        files.insert(row);
        return fileView(row, userMap(List.of(uid)));
    }

    @GetMapping("/{id}/files/{fileId}/download")
    public ResponseEntity<Resource> download(Authentication auth, @PathVariable Long id,
                                             @PathVariable Long fileId) {
        requireMember(userId(auth), id);
        GroupFile row = files.selectOne(Wrappers.<GroupFile>lambdaQuery()
                .eq(GroupFile::getId, fileId).eq(GroupFile::getGroupId, id));
        if (row == null) throw notFound("没有找到这个文件");
        Path path = storageRoot().resolve(String.valueOf(id)).resolve(row.getStorageName());
        if (!Files.isRegularFile(path)) throw notFound("文件内容已不存在");
        String encoded = URLEncoder.encode(row.getFileName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .body(new FileSystemResource(path));
    }

    @GetMapping("/{id}/files/{fileId}/preview")
    public ResponseEntity<Resource> preview(Authentication auth, @PathVariable Long id,
                                            @PathVariable Long fileId) {
        requireMember(userId(auth), id);
        GroupFile row = files.selectOne(Wrappers.<GroupFile>lambdaQuery()
                .eq(GroupFile::getId, fileId).eq(GroupFile::getGroupId, id));
        if (row == null) throw notFound("没有找到这个文件");
        Path path = storageRoot().resolve(String.valueOf(id)).resolve(row.getStorageName());
        if (!Files.isRegularFile(path)) throw notFound("文件内容已不存在");
        String encoded = URLEncoder.encode(row.getFileName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(previewMediaType(row))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''" + encoded)
                .body(new FileSystemResource(path));
    }

    private MediaType previewMediaType(GroupFile row) {
        String name = row.getFileName() == null ? "" : row.getFileName().toLowerCase(Locale.ROOT);
        String mime = row.getMimeType();
        if (mime != null && mime.startsWith("image/")) return MediaType.parseMediaType(mime);
        if (mime != null && "application/pdf".equals(mime)) return MediaType.APPLICATION_PDF;
        if (name.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return MediaType.IMAGE_JPEG;
        if (name.endsWith(".gif")) return MediaType.IMAGE_GIF;
        if (name.endsWith(".webp")) return MediaType.parseMediaType("image/webp");
        if (name.endsWith(".svg")) return MediaType.parseMediaType("image/svg+xml");
        if (name.endsWith(".pdf")) return MediaType.APPLICATION_PDF;
        if (mime != null && mime.startsWith("text/")) return MediaType.parseMediaType(mime);
        if (name.endsWith(".txt") || name.endsWith(".md") || name.endsWith(".csv")
                || name.endsWith(".json") || name.endsWith(".log")) return MediaType.TEXT_PLAIN;
        return MediaType.APPLICATION_OCTET_STREAM;
    }

    @DeleteMapping("/{id}/files/{fileId}")
    public Map<String, String> deleteFile(Authentication auth, @PathVariable Long id, @PathVariable Long fileId) {
        long uid = userId(auth);
        GroupMember me = requireMember(uid, id);
        GroupFile row = files.selectOne(Wrappers.<GroupFile>lambdaQuery()
                .eq(GroupFile::getId, fileId).eq(GroupFile::getGroupId, id));
        if (row == null) throw notFound("没有找到这个文件");
        if (!"LEADER".equals(me.getRole()) && !Objects.equals(row.getUserId(), uid)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有组长或上传者可以删除");
        }
        files.deleteById(fileId);
        try {
            Files.deleteIfExists(storageRoot().resolve(String.valueOf(id)).resolve(row.getStorageName()));
        } catch (IOException ignored) {
        }
        return Map.of("message", "文件已删除");
    }

    private List<RankRow> ranking(List<GroupMember> rows, Map<Long, UserAccount> userMap) {
        List<Long> ids = rows.stream().map(GroupMember::getUserId).distinct().toList();
        Map<Long, Integer> minutes = new HashMap<>();
        Map<Long, Integer> completed = new HashMap<>();
        for (StudyRecord record : records.selectList(Wrappers.<StudyRecord>lambdaQuery()
                .in(StudyRecord::getUserId, ids))) {
            minutes.merge(record.getUserId(), safe(record.getDurationMinutes()), Integer::sum);
        }
        for (StudyTask task : tasks.selectList(Wrappers.<StudyTask>lambdaQuery()
                .in(StudyTask::getUserId, ids).eq(StudyTask::getStatus, "DONE"))) {
            completed.merge(task.getUserId(), 1, Integer::sum);
        }
        return ids.stream().map(uid -> {
            int mins = minutes.getOrDefault(uid, 0);
            int done = completed.getOrDefault(uid, 0);
            return new RankRow(uid, displayName(userMap.get(uid), uid), mins, done, mins + done * 30);
        }).sorted(Comparator.comparingInt(RankRow::score).reversed()).toList();
    }

    private FileView fileView(GroupFile row, Map<Long, UserAccount> userMap) {
        return new FileView(row.getId(), row.getFileName(), row.getMimeType(),
                row.getSizeBytes() == null ? 0 : row.getSizeBytes(), row.getUserId(),
                displayName(userMap.get(row.getUserId()), row.getUserId()), row.getCreatedAt());
    }

    private GroupView groupView(StudyGroup group, String role, int count, int unreadCount, boolean muted) {
        return new GroupView(group.getId(), group.getName(), group.getInviteCode(), role, count, unreadCount, muted, group.getCreatedAt());
    }

    private GroupMemberState state(long uid, Long groupId) {
        GroupMemberState row = states.selectOne(Wrappers.<GroupMemberState>lambdaQuery()
                .eq(GroupMemberState::getGroupId, groupId).eq(GroupMemberState::getUserId, uid));
        if (row == null) {
            row = new GroupMemberState();
            row.setGroupId(groupId);
            row.setUserId(uid);
            row.setMuted(false);
            row.setLastReadMessageId(0L);
            states.insert(row);
        }
        return row;
    }

    private int unreadCount(long uid, Long groupId) {
        long lastRead = state(uid, groupId).getLastReadMessageId() == null ? 0 : state(uid, groupId).getLastReadMessageId();
        Long count = messages.selectCount(Wrappers.<GroupMessage>lambdaQuery()
                .eq(GroupMessage::getGroupId, groupId)
                .gt(GroupMessage::getId, lastRead)
                .ne(GroupMessage::getUserId, uid));
        return count == null ? 0 : count.intValue();
    }

    private int memberCount(Long groupId) {
        return Math.toIntExact(members.selectCount(Wrappers.<GroupMember>lambdaQuery()
                .eq(GroupMember::getGroupId, groupId)));
    }

    private Map<Long, UserAccount> userMap(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return users.selectBatchIds(ids).stream().collect(Collectors.toMap(UserAccount::getId, u -> u));
    }

    private String displayName(UserAccount user, Long uid) {
        return user == null || user.getUsername() == null || user.getUsername().isBlank()
                ? "成员 " + uid : user.getUsername();
    }

    private GroupMember member(long uid, Long groupId) {
        return members.selectOne(Wrappers.<GroupMember>lambdaQuery()
                .eq(GroupMember::getGroupId, groupId).eq(GroupMember::getUserId, uid));
    }

    private GroupMember requireMember(long uid, Long groupId) {
        GroupMember row = member(uid, groupId);
        if (row == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "你还不是这个小组的成员");
        return row;
    }

    private String newInviteCode() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder code = new StringBuilder(8);
            for (int i = 0; i < 8; i++) code.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
            String value = code.toString();
            if (groups.selectCount(Wrappers.<StudyGroup>lambdaQuery()
                    .eq(StudyGroup::getInviteCode, value)) == 0) return value;
        }
        throw new IllegalStateException("邀请码生成失败，请重试");
    }

    private Path storageRoot() {
        return Paths.get(System.getProperty("user.dir"), "data", "group-files");
    }

    private long userId(Authentication auth) {
        return (Long) auth.getPrincipal();
    }

    private int safe(Integer value) {
        return value == null ? 0 : value;
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
