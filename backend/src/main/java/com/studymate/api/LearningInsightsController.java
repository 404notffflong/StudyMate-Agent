package com.studymate.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.studymate.domain.*;
import com.studymate.mapper.*;
import com.studymate.service.AgentClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api")
public class LearningInsightsController {
    private final StudyGoalMapper goals;
    private final StudyPlanMapper plans;
    private final StudyTaskMapper tasks;
    private final StudyRecordMapper records;
    private final AgentClient agent;
    private final JdbcTemplate jdbc;

    public LearningInsightsController(StudyGoalMapper goals, StudyPlanMapper plans, StudyTaskMapper tasks,
                                      StudyRecordMapper records, AgentClient agent, JdbcTemplate jdbc) {
        this.goals = goals;
        this.plans = plans;
        this.tasks = tasks;
        this.records = records;
        this.agent = agent;
        this.jdbc = jdbc;
    }

    @GetMapping("/recommendations")
    public Map<String, Object> recommendations(Authentication authentication) {
        long uid = userId(authentication);
        List<StudyGoal> userGoals = goals.selectList(Wrappers.<StudyGoal>lambdaQuery()
                .eq(StudyGoal::getUserId, uid).eq(StudyGoal::getStatus, "ACTIVE"));
        List<StudyRecord> recentRecords = records.selectList(Wrappers.<StudyRecord>lambdaQuery()
                .eq(StudyRecord::getUserId, uid).orderByDesc(StudyRecord::getStudyDate).last("LIMIT 60"));
        List<Map<String, Object>> recordData = recentRecords.stream().map(record -> {
            Map<String, Object> row = new HashMap<>();
            row.put("studyDate", record.getStudyDate());
            row.put("durationMinutes", record.getDurationMinutes() == null ? 0 : record.getDurationMinutes());
            row.put("notes", record.getNotes() == null ? "" : record.getNotes());
            return row;
        }).toList();
        List<Map<String, Object>> results = new ArrayList<>();
        List<Map<String, Object>> signals = new ArrayList<>();
        for (StudyGoal goal : userGoals) {
            List<Long> activePlanIds = plans.selectList(Wrappers.<StudyPlan>lambdaQuery()
                            .eq(StudyPlan::getUserId, uid).eq(StudyPlan::getGoalId, goal.getId())
                            .eq(StudyPlan::getStatus, "ACTIVE"))
                    .stream().map(StudyPlan::getId).toList();
            List<StudyTask> currentTasks = activePlanIds.isEmpty() ? List.of()
                    : tasks.selectList(Wrappers.<StudyTask>lambdaQuery().eq(StudyTask::getUserId, uid)
                    .in(StudyTask::getPlanId, activePlanIds));
            List<Map<String, Object>> taskData = currentTasks.stream().map(this::taskData).toList();
            Map<String, Object> result = agent.recommend(goal, taskData, recordData);
            Object items = result.get("recommendations");
            if (items instanceof List<?> rows) {
                for (Object item : rows) {
                    if (item instanceof Map<?, ?> raw) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        raw.forEach((key, value) -> row.put(String.valueOf(key), value));
                        row.put("goalId", goal.getId());
                        row.put("goalTitle", goal.getTitle());
                        results.add(row);
                    }
                }
            }
            if (result.get("signals") instanceof Map<?, ?> row) {
                Map<String, Object> signal = new LinkedHashMap<>();
                row.forEach((key, value) -> signal.put(String.valueOf(key), value));
                signal.put("goalTitle", goal.getTitle());
                signals.add(signal);
            }
        }
        results.sort(Comparator.comparingDouble(row -> -((Number) row.getOrDefault("score", 0)).doubleValue()));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("items", results.stream().limit(12).toList());
        response.put("signals", signals);
        response.put("method", "多因子排序：截止紧迫度、逾期风险、目标优先级、任务时长适配、近期执行动量");
        response.put("recordCount", recentRecords.size());
        if (!recentRecords.isEmpty()) {
            response.put("recordStart", recentRecords.getLast().getStudyDate());
            response.put("recordEnd", recentRecords.getFirst().getStudyDate());
        }
        return response;
    }

    @GetMapping("/reports/weekly")
    public Map<String, Object> weeklyReport(Authentication authentication,
                                            @RequestParam(defaultValue = "true") boolean includeRecommendations) {
        long uid = userId(authentication);
        LocalDate today = LocalDate.now();
        LocalDate monday = today.with(DayOfWeek.MONDAY);
        List<StudyGoal> userGoals = goals.selectList(Wrappers.<StudyGoal>lambdaQuery()
                .eq(StudyGoal::getUserId, uid).eq(StudyGoal::getStatus, "ACTIVE"));
        List<StudyTask> taskRows = activeTasks(uid);
        List<StudyTask> weekCompleted = tasks.selectList(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getUserId, uid).eq(StudyTask::getStatus, "DONE")
                .between(StudyTask::getCompletedOn, monday, today));
        List<StudyRecord> weekRecords = records.selectList(Wrappers.<StudyRecord>lambdaQuery()
                .eq(StudyRecord::getUserId, uid).ge(StudyRecord::getStudyDate, monday)
                .le(StudyRecord::getStudyDate, today));
        int weekMinutes = weekRecords.stream().mapToInt(r -> r.getDurationMinutes() == null ? 0 : r.getDurationMinutes()).sum();
        int completed = (int) taskRows.stream().filter(t -> "DONE".equals(t.getStatus())).count();
        int completionRate = taskRows.isEmpty() ? 0 : Math.round(completed * 100f / taskRows.size());
        List<Map<String, Object>> daily = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate day = monday.plusDays(i);
            if (day.isAfter(today)) break;
            int minutes = weekRecords.stream().filter(r -> day.equals(r.getStudyDate()))
                    .mapToInt(r -> r.getDurationMinutes() == null ? 0 : r.getDurationMinutes()).sum();
            int done = (int) weekCompleted.stream().filter(t -> day.equals(t.getCompletedOn())).count();
            daily.add(Map.of("date", day.toString(), "minutes", minutes, "completedTasks", done));
        }
        List<Map<String, Object>> goalProgress = userGoals.stream().map(goal -> {
            long total = taskRows.stream().filter(t -> goal.getId().equals(t.getGoalId())).count();
            long done = taskRows.stream().filter(t -> goal.getId().equals(t.getGoalId()) && "DONE".equals(t.getStatus())).count();
            return Map.<String, Object>of("title", goal.getTitle(), "deadline", goal.getDeadline().toString(),
                    "completedTasks", done, "totalTasks", total,
                    "completionRate", total == 0 ? 0 : Math.round(done * 100f / total));
        }).toList();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("title", "StudyMate 本周学习报告");
        report.put("periodStart", monday.toString());
        report.put("periodEnd", today.toString());
        report.put("generatedAt", java.time.LocalDateTime.now().toString());
        report.put("weekStudyMinutes", weekMinutes);
        report.put("weekCompletedTasks", weekCompleted.size());
        report.put("undatedCompletedTasks", taskRows.stream().filter(t -> "DONE".equals(t.getStatus()) && t.getCompletedOn() == null).count());
        report.put("completedTasks", completed);
        report.put("totalTasks", taskRows.size());
        report.put("completionRate", completionRate);
        report.put("activeGoals", userGoals.size());
        report.put("daily", daily);
        report.put("goals", goalProgress);
        if (includeRecommendations) report.put("recommendations", recommendations(authentication).get("items"));
        report.put("summary", "本周真实记录 " + weekMinutes + " 分钟，当前计划完成率 " + completionRate
                + "%。报告只根据任务状态和学习记录生成。");
        return report;
    }

    private List<StudyTask> activeTasks(long uid) {
        List<Long> ids = plans.selectList(Wrappers.<StudyPlan>lambdaQuery().eq(StudyPlan::getUserId, uid)
                        .eq(StudyPlan::getStatus, "ACTIVE")).stream().map(StudyPlan::getId).toList();
        return ids.isEmpty() ? List.of() : tasks.selectList(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getUserId, uid).in(StudyTask::getPlanId, ids));
    }

    private Map<String, Object> taskData(StudyTask task) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", task.getId());
        row.put("title", task.getTitle());
        row.put("description", task.getDescription() == null ? "" : task.getDescription());
        row.put("taskDate", task.getTaskDate().toString());
        row.put("estimatedMinutes", task.getEstimatedMinutes() == null ? 0 : task.getEstimatedMinutes());
        row.put("actualMinutes", task.getActualMinutes() == null ? 0 : task.getActualMinutes());
        row.put("status", task.getStatus());
        row.put("priority", task.getPriority() == null ? "MEDIUM" : task.getPriority());
        return row;
    }

    private long userId(Authentication authentication) {
        return ((Number) authentication.getPrincipal()).longValue();
    }

}
