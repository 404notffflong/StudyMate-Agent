package com.studymate.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Component
public class StudyReminderScheduler {
    private static final Logger log = LoggerFactory.getLogger(StudyReminderScheduler.class);
    private static final ZoneId APP_ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate jdbc;
    private final ObjectProvider<JavaMailSender> senderProvider;

    @Value("${spring.mail.host:}")
    private String smtpHost;

    @Value("${SMTP_FROM:${spring.mail.username:}}")
    private String fromAddress;

    public StudyReminderScheduler(JdbcTemplate jdbc, ObjectProvider<JavaMailSender> senderProvider) {
        this.jdbc = jdbc;
        this.senderProvider = senderProvider;
    }

    @Scheduled(cron = "0 * * * * *", zone = "Asia/Shanghai")
    public void sendDailyReminders() {
        JavaMailSender sender = senderProvider.getIfAvailable();
        if (sender == null || smtpHost == null || smtpHost.isBlank()) return;
        String currentTime = java.time.LocalTime.now(APP_ZONE).format(DateTimeFormatter.ofPattern("HH:mm"));
        List<Map<String, Object>> users = jdbc.queryForList("""
                SELECT user_id, reminder_email
                FROM user_preferences
                WHERE reminder_enabled = TRUE AND reminder_time = ? AND reminder_email IS NOT NULL
                """, currentTime);
        LocalDate today = LocalDate.now(APP_ZONE);
        for (Map<String, Object> user : users) {
            long userId = ((Number) user.get("user_id")).longValue();
            String email = String.valueOf(user.get("reminder_email"));
            Integer sent = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM notification_events
                    WHERE user_id = ? AND task_date = ? AND event_type = 'DAILY_STUDY'
                    """, Integer.class, userId, today);
            if (sent != null && sent > 0) continue;
            List<Map<String, Object>> tasks = jdbc.queryForList("""
                    SELECT t.title, t.estimated_minutes, g.title AS goal_title
                    FROM study_tasks t
                    JOIN study_plans p ON p.id = t.plan_id AND p.user_id = t.user_id AND p.status = 'ACTIVE'
                    JOIN study_goals g ON g.id = t.goal_id AND g.user_id = t.user_id
                    WHERE t.user_id = ? AND t.task_date = ? AND t.status NOT IN ('DONE', 'SKIPPED')
                    ORDER BY CASE t.priority WHEN 'HIGH' THEN 1 WHEN 'MEDIUM' THEN 2 ELSE 3 END, t.id
                    """, userId, today);
            if (tasks.isEmpty()) continue;
            try {
                StringBuilder body = new StringBuilder("今天的学习安排：\n\n");
                int totalMinutes = 0;
                for (Map<String, Object> task : tasks) {
                    int minutes = ((Number) task.get("estimated_minutes")).intValue();
                    totalMinutes += minutes;
                    body.append("• ").append(task.get("goal_title")).append("：")
                            .append(task.get("title")).append("（").append(minutes).append(" 分钟）\n");
                }
                body.append("\n预计共 ").append(totalMinutes)
                        .append(" 分钟。完成后记得在 StudyMate 中记录进度。");
                SimpleMailMessage message = new SimpleMailMessage();
                if (fromAddress != null && !fromAddress.isBlank()) message.setFrom(fromAddress);
                message.setTo(email);
                message.setSubject("StudyMate · 今天的学习提醒");
                message.setText(body.toString());
                sender.send(message);
                jdbc.update("""
                        INSERT INTO notification_events (user_id, task_date, event_type)
                        VALUES (?, ?, 'DAILY_STUDY')
                        """, userId, today);
            } catch (Exception ex) {
                log.warn("Study reminder could not be delivered for local user id {}", userId, ex);
            }
        }
    }
}
