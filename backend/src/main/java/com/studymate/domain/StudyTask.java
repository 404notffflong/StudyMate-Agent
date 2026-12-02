package com.studymate.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.fasterxml.jackson.annotation.JsonIgnore;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@TableName("study_tasks")
public class StudyTask {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Long goalId;
    private Long planId;
    private LocalDate taskDate;
    private String title;
    private String description;
    private String stage;
    private Integer estimatedMinutes;
    private Integer actualMinutes;
    private String priority;
    private String status;
    private LocalDateTime createdAt;
    private String checkedSteps;
    @JsonIgnore
    private String stepSettings;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDate completedOn;

    public void trackCompletion(String previousStatus, LocalDate today) {
        if (!"DONE".equals(status)) completedOn = null;
        else if (!"DONE".equals(previousStatus)) completedOn = today;
    }

    public record Step(String key, String text, boolean done, Integer pomodoroMinutes) {}
    private record StepSettings(String text, int pomodoroMinutes) {}
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, StepSettings>> STEP_SETTINGS = new TypeReference<>() {};

    private Map<String, StepSettings> readStepSettings() {
        return stepSettings == null || stepSettings.isBlank() ? Map.of() : JSON.readValue(stepSettings, STEP_SETTINGS);
    }

    public void updateStepSettings(String key, String text, int minutes) {
        Map<String, StepSettings> settings = new HashMap<>(readStepSettings());
        settings.put(key, new StepSettings(text, minutes));
        stepSettings = JSON.writeValueAsString(settings);
    }

    public List<Step> getChecklist() {
        String body = Objects.toString(description, "").split("产出[：:]", 2)[0].trim();
        String[] pieces;
        if (body.matches("(?s).*[①-⑳].*")) {
            String[] parts = body.split("[①-⑳]");
            pieces = Arrays.copyOfRange(parts, Math.min(1, parts.length), parts.length);
        } else {
            pieces = body.split("[；;\\n]+|(?:^|\\s+)[0-9]{1,2}[、.)]\\s+");
        }
        List<String> labels = Arrays.stream(pieces).map(String::trim)
                .map(label -> label.replaceFirst("[；;。]+$", "").trim()).filter(label -> !label.isEmpty()).toList();
        if (labels.isEmpty()) labels = List.of(title);
        Set<String> checked = new HashSet<>(Arrays.asList(Objects.toString(checkedSteps, "").split(",")));
        Map<String, Integer> occurrences = new HashMap<>();
        var settings = readStepSettings();
        List<Step> result = new ArrayList<>();
        for (String label : labels) {
            int occurrence = occurrences.merge(label, 1, Integer::sum);
            String key = UUID.nameUUIDFromBytes((label + "\n" + occurrence).getBytes(StandardCharsets.UTF_8)).toString();
            boolean done = "DONE".equals(status) || checked.contains(String.valueOf(result.size()));
            StepSettings saved = settings.get(key);
            result.add(new Step(key, saved == null ? label : saved.text(), done,
                    saved == null ? null : saved.pomodoroMinutes()));
        }
        return result;
    }

    public void applyChecks(Set<String> keys) {
        List<Step> steps = getChecklist();
        List<String> indices = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            if (keys.contains(steps.get(i).key())) indices.add(String.valueOf(i));
        }
        checkedSteps = String.join(",", indices);
        status = indices.size() == steps.size() ? "DONE" : indices.isEmpty() ? "TODO" : "IN_PROGRESS";
    }

    public Set<String> completedKeys() {
        return getChecklist().stream().filter(Step::done).map(Step::key).collect(Collectors.toSet());
    }
}
