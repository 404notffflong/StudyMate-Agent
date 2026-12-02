package com.studymate.api;

import jakarta.validation.constraints.*;
import java.util.List;

public final class ApiDtos {
    private ApiDtos() {}
    public record UserView(Long id, String username, String email, String avatarVersion) {}
    public record AuthResponse(String token, UserView user) {}
    public record RegisterRequest(@NotBlank @Size(min = 3, max = 80) String username,
                                  @NotBlank @Size(min = 8, max = 100) String password,
                                  @Email @Size(max = 160) String email) {}
    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}
    public record PasswordChangeRequest(@NotBlank String currentPassword,
                                        @NotBlank @Size(min = 8, max = 100) String newPassword) {}
    public record GoalRequest(@NotBlank @Size(max = 180) String title,
                              @Size(max = 2000) String description,
                              @NotBlank String startDate,
                              @NotBlank String deadline,
                              @NotNull @Min(15) @Max(720) Integer dailyMinutes,
                              @Size(max = 120) String currentLevel,
                              @Size(max = 500) String expectedOutcome) {}
    public record GenerateRequest(@NotNull Long goalId, @Size(max = 1600) String feedback) {}
    public record StepRequest(@NotBlank String key, @NotNull Boolean done) {}
    public record StepSettingsRequest(@NotBlank @Size(max = 2000) String text,
                                      @NotNull @Min(1) @Max(120) Integer pomodoroMinutes) {}
    public record TaskStatusRequest(@NotBlank String status, @Min(0) @Max(720) Integer actualMinutes) {}
    public record TaskUpdateRequest(@NotBlank @Size(max = 240) String title,
                                    @Size(max = 2000) String description,
                                    String taskDate,
                                    @Size(max = 120) String stage,
                                    @Min(15) @Max(720) Integer estimatedMinutes,
                                    String priority,
                                    String status) {}
    public record RecordRequest(@NotNull Long taskId, String studyDate,
                                @NotNull @Min(1) @Max(720) Integer durationMinutes,
                                @Size(max = 1000) String notes) {}
    public record ChatRequest(@Size(max = 4000) String text, List<Long> attachmentIds, Boolean allowWrite) {}
    public record ChatEditRequest(@Size(max = 4000) String text) {}
    public record PlanTask(String taskDate, String title, String description, String stage,
                           Integer estimatedMinutes, String priority) {}
    public record ScheduleMove(Long taskId, java.time.LocalDate date, int minutes) {}
    public record ScheduleAdvice(List<ScheduleMove> moves, String summary, Integer todayLimit) {}
    public record DayLoad(int minutes, int count, int goalMinutes) {
        DayLoad add(int duration, boolean sameGoal) {
            return new DayLoad(minutes + duration, count + 1, goalMinutes + (sameGoal ? duration : 0));
        }
    }
    public record PlanningCapacity(int minutesLimit, int taskLimit, java.util.Map<java.time.LocalDate, DayLoad> days) {}
    public record PlanDraft(String summary, String provider, List<PlanTask> tasks,
                            List<String> stages, List<String> trace) {}
    public record PlanView(Object plan, List<?> tasks, List<String> trace) {}
    public record ExecutionView(Long id, String executionType, String status,
                                String inputSummary, String outputSummary,
                                Long durationMs, Object createdAt) {}
    public record ChatReply(String reply, String provider, List<ChatMessageView> history, MemoryUpdateView memoryUpdate) {}
    public record ChatMessageView(Long id, String role, String content, Object createdAt, List<ChatAttachmentView> attachments) {}
    public record ChatAttachmentView(Long id, String fileName, String mimeType, boolean image) {}
    public record MemoryUpdateView(String status, String message) {}
    public record SettingsView(String theme, Long modelId, ModelView defaultModel) {}
    public record ModelView(Long id, String name, String provider, String baseUrl, String model, String protocol,
                            String apiKey, boolean configured, boolean active, String status, Object updatedAt) {}
    public record ModelTestView(boolean success, String message) {}
    public record SettingsRequest(String theme, Long modelId) {}
    public record ModelRequest(@Size(max = 40) String provider,
                               @NotBlank @Size(max = 80) String name,
                               @NotBlank @Size(max = 255) String baseUrl,
                               @NotBlank @Size(max = 120) String model,
                               @Size(max = 30) String protocol,
                               @Size(max = 300) String apiKey) {}
    public record Overview(int activeGoals, int totalTasks, int completedTasks, int todayTasks,
                           int todayCompleted, int totalStudyMinutes, int weekStudyMinutes,
                           int completionRate, List<DailyStat> week) {}
    public record DailyStat(String date, int minutes, int completed) {}
    public record ErrorResponse(String message) {}
}
