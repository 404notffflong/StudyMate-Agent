package com.studymate.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class IntegrationController {
    private static final DateTimeFormatter ICS_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private final JdbcTemplate jdbc;

    @Value("${spring.mail.host:}")
    private String smtpHost;

    public IntegrationController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/settings")
    public PreferenceView settings(Authentication authentication) {
        long uid = userId(authentication);
        List<PreferenceView> rows = jdbc.query("""
                SELECT daily_budget_minutes, daily_task_limit, reminder_enabled, reminder_email, reminder_time, updated_at
                FROM user_preferences WHERE user_id = ?
                """, (rs, row) -> new PreferenceView(rs.getInt("daily_budget_minutes"), rs.getInt("daily_task_limit"),
                rs.getBoolean("reminder_enabled"), rs.getString("reminder_email"),
                rs.getString("reminder_time"), rs.getTimestamp("updated_at").toLocalDateTime(),
                smtpHost != null && !smtpHost.isBlank()), uid);
        if (!rows.isEmpty()) return rows.getFirst();
        jdbc.update("INSERT INTO user_preferences (user_id) VALUES (?)", uid);
        return new PreferenceView(180, 5, false, "", "08:00", LocalDateTime.now(), smtpHost != null && !smtpHost.isBlank());
    }

    @PutMapping("/settings")
    public PreferenceView updateSettings(Authentication authentication,
                                         @Valid @RequestBody PreferenceRequest request) {
        long uid = userId(authentication);
        String email = request.reminderEmail() == null ? "" : request.reminderEmail().trim();
        if (request.reminderEnabled() && email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "启用邮件提醒前，请填写接收邮箱。");
        }
        if (request.reminderEnabled() && (smtpHost == null || smtpHost.isBlank())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "邮件服务尚未配置，请先在服务端配置 SMTP 并重启应用。");
        }
        int updated = jdbc.update("""
                UPDATE user_preferences
                SET daily_budget_minutes = COALESCE(?,daily_budget_minutes), daily_task_limit = COALESCE(?,daily_task_limit), reminder_enabled = ?, reminder_email = ?, reminder_time = ?, updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ?
                """, request.dailyBudgetMinutes(), request.dailyTaskLimit(), request.reminderEnabled(), email,
                request.reminderTime(), uid);
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO user_preferences (user_id, daily_budget_minutes, daily_task_limit, reminder_enabled, reminder_email, reminder_time)
                    VALUES (?, COALESCE(?,180), COALESCE(?,5), ?, ?, ?)
                    """, uid, request.dailyBudgetMinutes(), request.dailyTaskLimit(), request.reminderEnabled(), email, request.reminderTime());
        }
        return settings(authentication);
    }

    @GetMapping(value = "/calendar/export.ics", produces = "text/calendar")
    public ResponseEntity<byte[]> exportCalendar(Authentication authentication,
                                                  @RequestParam(required = false) LocalDate from,
                                                  @RequestParam(required = false) LocalDate to) {
        long uid = userId(authentication);
        LocalDate start = from == null ? LocalDate.now() : from;
        LocalDate end = to == null ? start.plusDays(30) : to;
        if (end.isBefore(start) || end.isAfter(start.plusDays(90))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "日历导出范围需在 1 到 90 天之间。");
        }
        List<CalendarTask> rows = jdbc.query("""
                SELECT t.id, t.task_date, t.title, t.description, t.estimated_minutes, g.title AS goal_title
                FROM study_tasks t
                JOIN study_plans p ON p.id = t.plan_id AND p.user_id = t.user_id AND p.status = 'ACTIVE'
                JOIN study_goals g ON g.id = t.goal_id AND g.user_id = t.user_id
                WHERE t.user_id = ? AND t.task_date BETWEEN ? AND ?
                ORDER BY t.task_date, t.id
                """, (rs, row) -> new CalendarTask(rs.getLong("id"), rs.getDate("task_date").toLocalDate(),
                rs.getString("title"), rs.getString("description"), rs.getInt("estimated_minutes"),
                rs.getString("goal_title")), uid, start, end);
        StringBuilder ics = new StringBuilder("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//StudyMate Agent//Learning Calendar//ZH\r\nCALSCALE:GREGORIAN\r\nMETHOD:PUBLISH\r\n");
        for (CalendarTask task : rows) {
            ics.append("BEGIN:VEVENT\r\n")
                    .append("UID:studymate-").append(task.id()).append("@local\r\n")
                    .append("DTSTAMP:").append(LocalDateTime.now(ZoneId.of("UTC")).format(DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'"))).append("\r\n")
                    .append("DTSTART;VALUE=DATE:").append(task.date().format(ICS_DATE)).append("\r\n")
                    .append("DTEND;VALUE=DATE:").append(task.date().plusDays(1).format(ICS_DATE)).append("\r\n")
                    .append("SUMMARY:").append(escapeIcs(task.goalTitle() + " · " + task.title())).append("\r\n")
                    .append("DESCRIPTION:").append(escapeIcs((task.description() == null ? "" : task.description())
                            + "\n预计学习 " + task.minutes() + " 分钟")).append("\r\n")
                    .append("END:VEVENT\r\n");
        }
        ics.append("END:VCALENDAR\r\n");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/calendar; charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=studymate-calendar.ics")
                .body(ics.toString().getBytes(StandardCharsets.UTF_8));
    }

    private String escapeIcs(String value) {
        return value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replace("\r", "").replace("\n", "\\n");
    }

    private long userId(Authentication authentication) {
        return ((Number) authentication.getPrincipal()).longValue();
    }

    public record PreferenceRequest(@jakarta.validation.constraints.Min(15) @jakarta.validation.constraints.Max(1440) Integer dailyBudgetMinutes,
                                    @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(50) Integer dailyTaskLimit, boolean reminderEnabled,
                                    @Email(message = "请输入有效的接收邮箱") String reminderEmail,
                                    @NotBlank(message = "请设置每日提醒时间")
                                    @Pattern(regexp = "([01]\\d|2[0-3]):[0-5]\\d", message = "提醒时间格式应为 HH:mm")
                                    String reminderTime) {}
    public record PreferenceView(int dailyBudgetMinutes, int dailyTaskLimit, boolean reminderEnabled,
                                 String reminderEmail, String reminderTime, Object updatedAt,
                                 boolean emailConfigured) {}
    private record CalendarTask(long id, LocalDate date, String title, String description,
                                int minutes, String goalTitle) {}
}
