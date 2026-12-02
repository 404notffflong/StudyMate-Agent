package com.studymate.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.studymate.api.ApiDtos.*;
import com.studymate.domain.*;
import com.studymate.mapper.*;
import com.studymate.service.AgentClient;
import com.studymate.service.ChatAttachmentService;
import com.studymate.service.ChatAttachmentService.StoredAttachment;
import com.studymate.service.MemoryService;
import com.studymate.service.ModelConfigurationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.server.ResponseStatusException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.BiConsumer;

@RestController
@RequestMapping("/api")
public class StudyMateController {
    private final StudyGoalMapper goals;
    private final StudyPlanMapper plans;
    private final StudyTaskMapper tasks;
    private final StudyRecordMapper records;
    private final ConversationMapper conversations;
    private final ChatMessageMapper messages;
    private final AgentExecutionMapper executions;
    private final ModelConfigurationService modelConfigurations;
    private final MemoryService memories;
    private final ChatAttachmentService attachments;
    private final AgentClient agent;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private final Map<String, ChatJob> chatJobs = new ConcurrentHashMap<>();

    public StudyMateController(StudyGoalMapper goals, StudyPlanMapper plans, StudyTaskMapper tasks,
                               StudyRecordMapper records, ConversationMapper conversations,
                               ChatMessageMapper messages, AgentExecutionMapper executions,
                               ModelConfigurationService modelConfigurations, MemoryService memories,
                               ChatAttachmentService attachments, AgentClient agent,
                               PlatformTransactionManager transactionManager, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.goals = goals;
        this.plans = plans;
        this.tasks = tasks;
        this.records = records;
        this.conversations = conversations;
        this.messages = messages;
        this.executions = executions;
        this.modelConfigurations = modelConfigurations;
        this.memories = memories;
        this.attachments = attachments;
        this.agent = agent;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @GetMapping("/goals")
    public List<StudyGoal> listGoals(Authentication auth) {
        return goals.selectList(Wrappers.<StudyGoal>lambdaQuery()
                .eq(StudyGoal::getUserId, userId(auth))
                .ne(StudyGoal::getStatus, "ARCHIVED")
                .orderByDesc(StudyGoal::getCreatedAt));
    }

    private void validateGoalText(String title, String description) {
        if (title == null || title.codePoints().noneMatch(Character::isLetter))
            throw badRequest("目标名称需要写明学习内容，例如「30 天掌握 Python 基础」");
        if (description != null && !description.isBlank() && description.codePoints().noneMatch(Character::isLetter))
            throw badRequest("目标描述需要说明学习内容，也可以留空");
    }

    @PostMapping("/goals")
    public StudyGoal createGoal(Authentication auth, @Valid @RequestBody GoalRequest request) {
        validateGoalText(request.title(), request.description());
        LocalDate start = parseDate(request.startDate());
        LocalDate deadline = parseDate(request.deadline());
        if (deadline.isBefore(start)) throw badRequest("截止日期必须不早于开始日期");
        StudyGoal goal = new StudyGoal();
        goal.setUserId(userId(auth));
        goal.setTitle(request.title().trim());
        goal.setDescription(blankToEmpty(request.description()));
        goal.setStartDate(start);
        goal.setDeadline(deadline);
        goal.setDailyMinutes(request.dailyMinutes());
        goal.setCurrentLevel(blankDefault(request.currentLevel(), "未填写"));
        goal.setExpectedOutcome(blankToEmpty(request.expectedOutcome()));
        goal.setStatus("ACTIVE");
        goal.setCreatedAt(LocalDateTime.now());
        goals.insert(goal);
        return goal;
    }

    @PutMapping("/goals/{id}")
    @Transactional
    public StudyGoal updateGoal(Authentication auth, @PathVariable Long id,
                                @Valid @RequestBody GoalRequest request) {
        StudyGoal goal = lockGoal(userId(auth), id);
        validateGoalText(request.title(), request.description());
        LocalDate start = parseDate(request.startDate());
        LocalDate deadline = parseDate(request.deadline());
        if (deadline.isBefore(start)) throw badRequest("截止日期必须不早于开始日期");
        goal.setTitle(request.title().trim());
        goal.setDescription(blankToEmpty(request.description()));
        goal.setStartDate(start);
        goal.setDeadline(deadline);
        goal.setDailyMinutes(request.dailyMinutes());
        goal.setCurrentLevel(blankDefault(request.currentLevel(), "未填写"));
        goal.setExpectedOutcome(blankToEmpty(request.expectedOutcome()));
        goals.updateById(goal);
        return goal;
    }

    @DeleteMapping("/goals/{id}")
    @Transactional
    public Map<String, String> archiveGoal(Authentication auth, @PathVariable Long id) {
        Long uid = userId(auth);
        StudyGoal goal = lockGoal(uid, id);
        goal.setStatus("ARCHIVED");
        goals.updateById(goal);
        plans.update(null, Wrappers.<StudyPlan>lambdaUpdate().set(StudyPlan::getStatus, "ARCHIVED")
                .eq(StudyPlan::getUserId, uid).eq(StudyPlan::getGoalId, id).eq(StudyPlan::getStatus, "ACTIVE"));
        return Map.of("message", "目标已归档");
    }

    @GetMapping("/goals/archived")
    public List<StudyGoal> archivedGoals(Authentication auth) {
        return goals.selectList(Wrappers.<StudyGoal>lambdaQuery().eq(StudyGoal::getUserId, userId(auth))
                .eq(StudyGoal::getStatus, "ARCHIVED").orderByDesc(StudyGoal::getId));
    }

    @DeleteMapping("/goals/{id}/permanent")
    @Transactional
    public void deleteGoal(Authentication auth, @PathVariable Long id) {
        Long uid = userId(auth);
        StudyGoal goal = goals.selectOne(Wrappers.<StudyGoal>lambdaQuery().eq(StudyGoal::getUserId, uid)
                .eq(StudyGoal::getId, id).last("FOR UPDATE"));
        if (goal == null) throw notFound("没有找到这个学习目标");
        tasks.selectList(Wrappers.<StudyTask>lambdaQuery().select(StudyTask::getId)
                .eq(StudyTask::getUserId, uid).eq(StudyTask::getGoalId, id).last("FOR UPDATE"));
        jdbc.update("DELETE FROM study_records WHERE user_id=? AND task_id IN (SELECT id FROM study_tasks WHERE user_id=? AND goal_id=?)", uid, uid, id);
        jdbc.update("DELETE FROM plan_feedback WHERE user_id=? AND plan_id IN (SELECT id FROM study_plans WHERE user_id=? AND goal_id=?)", uid, uid, id);
        tasks.delete(Wrappers.<StudyTask>lambdaQuery().eq(StudyTask::getUserId, uid).eq(StudyTask::getGoalId, id));
        plans.delete(Wrappers.<StudyPlan>lambdaQuery().eq(StudyPlan::getUserId, uid).eq(StudyPlan::getGoalId, id));
        goals.deleteById(id);
    }

    @GetMapping("/plans")
    public List<StudyPlan> listPlans(Authentication auth, @RequestParam(required = false) Long goalId) {
        var query = Wrappers.<StudyPlan>lambdaQuery().eq(StudyPlan::getUserId, userId(auth));
        if (goalId != null) query.eq(StudyPlan::getGoalId, goalId);
        return plans.selectList(query.orderByDesc(StudyPlan::getCreatedAt));
    }

    @GetMapping("/plans/{id}")
    public PlanView getPlan(Authentication auth, @PathVariable Long id) {
        return getPlan(userId(auth), id);
    }

    private PlanView getPlan(Long uid, Long id) {
        StudyPlan plan = requirePlan(uid, id);
        List<StudyTask> planTasks = tasks.selectList(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getUserId, uid).eq(StudyTask::getPlanId, id)
                .orderByAsc(StudyTask::getTaskDate).orderByAsc(StudyTask::getId));
        List<String> trace = jdbc.queryForList("SELECT message FROM plan_workflow_steps WHERE plan_id=? ORDER BY step_index", String.class, id);
        return new PlanView(plan, planTasks, trace);
    }

    @PostMapping("/agent/plans/generate")
    public PlanView generatePlan(Authentication auth, @Valid @RequestBody GenerateRequest request) {
        return generatePlanForUser(userId(auth), request.goalId(), (step, message) -> {});
    }

    @PostMapping("/agent/plans/adjust")
    public PlanView adjustPlan(Authentication auth, @Valid @RequestBody GenerateRequest request) {
        return adjustPlanForUser(userId(auth), request.goalId(), request.feedback(), (step, message) -> {});
    }

    @PostMapping(value = "/agent/plans/generate/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter generatePlanStream(Authentication auth, @Valid @RequestBody GenerateRequest request) {
        Long uid = userId(auth);
        SseEmitter emitter = new SseEmitter(300_000L);
        Thread.startVirtualThread(() -> {
            try {
                emitStatus(emitter, "start", "正在读取学习目标和历史进度");
                PlanView result = generatePlanForUser(uid, request.goalId(), (step, message) -> emitStatus(emitter, step, message));
                emitter.send(SseEmitter.event().name("result").data(result));
                emitter.complete();
            } catch (Exception ex) {
                emitError(emitter, ex);
            }
        });
        return emitter;
    }

    @PostMapping(value = "/agent/plans/adjust/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter adjustPlanStream(Authentication auth, @Valid @RequestBody GenerateRequest request) {
        Long uid = userId(auth);
        SseEmitter emitter = new SseEmitter(300_000L);
        Thread.startVirtualThread(() -> {
            try {
                emitStatus(emitter, "start", "正在检查未完成任务和学习节奏");
                PlanView result = adjustPlanForUser(uid, request.goalId(), request.feedback(), (step, message) -> emitStatus(emitter, step, message));
                emitter.send(SseEmitter.event().name("result").data(result));
                emitter.complete();
            } catch (Exception ex) {
                emitError(emitter, ex);
            }
        });
        return emitter;
    }

    @PostMapping("/plans/{id}/confirm")
    @Transactional
    public PlanView confirmPlan(Authentication auth, @PathVariable Long id) {
        Long uid = userId(auth);
        StudyPlan plan = requirePlan(uid, id);
        lockGoal(uid, plan.getGoalId());
        plan = lockPlan(uid, id);
        if ("ACTIVE".equals(plan.getStatus())) return getPlan(auth, id);
        if (!"DRAFT".equals(plan.getStatus())) throw badRequest("只可以启用计划草案");
        plans.update(null, Wrappers.<StudyPlan>lambdaUpdate().set(StudyPlan::getStatus, "ARCHIVED")
                .eq(StudyPlan::getUserId, uid).eq(StudyPlan::getGoalId, plan.getGoalId())
                .eq(StudyPlan::getStatus, "ACTIVE"));
        plan.setStatus("ACTIVE");
        plans.updateById(plan);
        return getPlan(auth, id);
    }

    @DeleteMapping("/plans/{id}")
    @Transactional
    public Map<String, String> deletePlan(Authentication auth, @PathVariable Long id) {
        Long uid = userId(auth);
        StudyPlan plan = requirePlan(uid, id);
        goals.selectOne(Wrappers.<StudyGoal>lambdaQuery().eq(StudyGoal::getId, plan.getGoalId())
                .eq(StudyGoal::getUserId, uid).last("FOR UPDATE"));
        plan = lockPlan(uid, id);
        if (!"DRAFT".equals(plan.getStatus())) throw badRequest("只可以删除计划草案");
        tasks.delete(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getUserId, uid).eq(StudyTask::getPlanId, id));
        plans.deleteById(plan.getId());
        return Map.of("message", "计划草案已删除");
    }

    @GetMapping("/tasks/today")
    public List<StudyTask> todayTasks(Authentication auth) {
        return activeTasks(userId(auth), null).stream()
                .filter(t -> LocalDate.now().equals(t.getTaskDate()))
                .sorted(Comparator.comparing(StudyTask::getTaskDate).thenComparing(StudyTask::getId))
                .toList();
    }

    @GetMapping("/tasks")
    public List<StudyTask> listTasks(Authentication auth,
                                     @RequestParam(required = false) String from,
                                     @RequestParam(required = false) String to,
                                     @RequestParam(required = false) Long goalId,
                                     @RequestParam(required = false) String status) {
        return activeTasks(userId(auth), goalId).stream()
                .filter(t -> from == null || !t.getTaskDate().isBefore(parseDate(from)))
                .filter(t -> to == null || !t.getTaskDate().isAfter(parseDate(to)))
                .filter(t -> status == null || status.equals(t.getStatus()))
                .sorted(Comparator.comparing(StudyTask::getTaskDate).thenComparing(StudyTask::getId))
                .toList();
    }

    @PutMapping("/tasks/{id}")
    @Transactional
    public StudyTask updateTask(Authentication auth, @PathVariable Long id,
                                @Valid @RequestBody TaskUpdateRequest request) {
        Long uid = userId(auth);
        StudyTask task = tasks.selectOne(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getId, id).eq(StudyTask::getUserId, uid).last("FOR UPDATE"));
        if (task == null || activePlanIds(uid).stream().noneMatch(task.getPlanId()::equals)) {
            throw notFound("没有找到这项当前计划任务");
        }
        Set<String> checked = task.completedKeys();
        String previousStatus = task.getStatus();
        String oldDescription = task.getDescription();
        String oldTitle = task.getTitle();
        task.setTitle(request.title().trim());
        task.setDescription(blankToEmpty(request.description()));
        if (request.taskDate() != null && !request.taskDate().isBlank()) {
            task.setTaskDate(parseDate(request.taskDate()));
        }
        task.setStage(blankToEmpty(request.stage()));
        if (request.estimatedMinutes() != null) task.setEstimatedMinutes(request.estimatedMinutes());
        if (request.priority() != null && List.of("HIGH", "MEDIUM", "LOW").contains(request.priority())) {
            task.setPriority(request.priority());
        }
        boolean explicitStatus = request.status() != null && !request.status().equals(task.getStatus());
        if ((!Objects.equals(oldDescription, task.getDescription()) || !Objects.equals(oldTitle, task.getTitle())) && !checked.isEmpty()) {
            task.applyChecks(checked);
        }
        if (explicitStatus && List.of("TODO", "IN_PROGRESS", "DONE", "SKIPPED").contains(request.status())) {
            task.setCheckedSteps("");
            task.setStatus(request.status());
        }
        task.trackCompletion(previousStatus, LocalDate.now());
        tasks.updateById(task);
        return task;
    }

    @PutMapping("/tasks/{id}/checklist")
    @Transactional
    public StudyTask checkStep(Authentication auth, @PathVariable Long id, @Valid @RequestBody StepRequest request) {
        Long uid = userId(auth);
        StudyTask task = tasks.selectOne(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getId, id).eq(StudyTask::getUserId, uid).last("FOR UPDATE"));
        if (task == null || !activePlanIds(uid).contains(task.getPlanId())) throw notFound("找不到当前任务");
        if (task.getChecklist().stream().noneMatch(step -> step.key().equals(request.key())))
            throw badRequest("步骤已经修改，请刷新后再试");
        Set<String> checked = task.completedKeys();
        String previousStatus = task.getStatus();
        if (request.done()) checked.add(request.key()); else checked.remove(request.key());
        task.applyChecks(checked);
        task.trackCompletion(previousStatus, LocalDate.now());
        tasks.updateById(task);
        return task;
    }

    @PutMapping("/tasks/{id}/checklist/{key}")
    @Transactional
    public StudyTask updateStepSettings(Authentication auth, @PathVariable Long id, @PathVariable String key,
                                        @Valid @RequestBody StepSettingsRequest request) {
        Long uid = userId(auth);
        StudyTask task = tasks.selectOne(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getId, id).eq(StudyTask::getUserId, uid).last("FOR UPDATE"));
        if (task == null || !activePlanIds(uid).contains(task.getPlanId())) throw notFound("找不到当前任务");
        if (task.getChecklist().stream().noneMatch(step -> step.key().equals(key)))
            throw badRequest("步骤已经修改，请刷新后再试");
        task.updateStepSettings(key, request.text().trim(), request.pomodoroMinutes());
        tasks.updateById(task);
        return task;
    }

    @PutMapping("/tasks/{id}/status")
    @Transactional
    public StudyTask updateTaskStatus(Authentication auth, @PathVariable Long id,
                                      @Valid @RequestBody TaskStatusRequest request) {
        Long uid = userId(auth);
        StudyTask task = tasks.selectOne(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getId, id).eq(StudyTask::getUserId, uid).last("FOR UPDATE"));
        if (task == null || activePlanIds(uid).stream().noneMatch(task.getPlanId()::equals)) {
            throw notFound("没有找到这项当前计划任务");
        }
        if (!List.of("TODO", "IN_PROGRESS", "DONE", "SKIPPED").contains(request.status())) {
            throw badRequest("任务状态无效");
        }
        String previousStatus = task.getStatus();
        task.setCheckedSteps("");
        task.setStatus(request.status());
        task.trackCompletion(previousStatus, LocalDate.now());
        if (request.actualMinutes() != null) task.setActualMinutes(request.actualMinutes());
        tasks.updateById(task);
        return task;
    }

    @PostMapping("/study-records")
    @Transactional
    public StudyRecord createRecord(Authentication auth, @Valid @RequestBody RecordRequest request) {
        Long uid = userId(auth);
        StudyTask task = tasks.selectOne(Wrappers.<StudyTask>lambdaQuery()
                .eq(StudyTask::getId, request.taskId()).eq(StudyTask::getUserId, uid).last("FOR UPDATE"));
        if (task == null || activePlanIds(uid).stream().noneMatch(task.getPlanId()::equals)) {
            throw notFound("没有找到这项当前计划任务");
        }
        StudyRecord record = new StudyRecord();
        record.setUserId(uid);
        record.setTaskId(task.getId());
        record.setStudyDate(request.studyDate() == null ? LocalDate.now() : parseDate(request.studyDate()));
        record.setDurationMinutes(request.durationMinutes());
        record.setNotes(blankToEmpty(request.notes()));
        record.setCreatedAt(LocalDateTime.now());
        records.insert(record);
        task.setActualMinutes((task.getActualMinutes() == null ? 0 : task.getActualMinutes()) + request.durationMinutes());
        if ("TODO".equals(task.getStatus())) task.setStatus("IN_PROGRESS");
        tasks.updateById(task);
        return record;
    }

    public record PomodoroStats(int count, int minutes) {}

    @GetMapping("/study-records/pomodoro/today")
    public PomodoroStats todayPomodoro(Authentication auth) {
        List<StudyRecord> today = records.todayPomodoroRecords(List.of(userId(auth)));
        return new PomodoroStats(today.size(), today.stream().mapToInt(StudyRecord::getDurationMinutes).sum());
    }

    @GetMapping("/study-records")
    public List<StudyRecord> listRecords(Authentication auth,
                                         @RequestParam(required = false) Long taskId) {
        var query = Wrappers.<StudyRecord>lambdaQuery().eq(StudyRecord::getUserId, userId(auth));
        if (taskId != null) query.eq(StudyRecord::getTaskId, taskId);
        return records.selectList(query.orderByDesc(StudyRecord::getStudyDate).orderByDesc(StudyRecord::getId));
    }

    @GetMapping("/statistics/overview")
    public Overview overview(Authentication auth) {
        Long uid = userId(auth);
        List<StudyGoal> userGoals = goals.selectList(Wrappers.<StudyGoal>lambdaQuery()
                .eq(StudyGoal::getUserId, uid).ne(StudyGoal::getStatus, "ARCHIVED"));
        List<StudyTask> currentTasks = activeTasks(uid, null);
        LocalDate today = LocalDate.now();
        int complete = (int) currentTasks.stream().filter(t -> "DONE".equals(t.getStatus())).count();
        List<StudyRecord> allRecords = records.selectList(Wrappers.<StudyRecord>lambdaQuery()
                .eq(StudyRecord::getUserId, uid));
        LocalDate monday = today.with(DayOfWeek.MONDAY);
        int totalMinutes = allRecords.stream().mapToInt(r -> safe(r.getDurationMinutes())).sum();
        List<DailyStat> week = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate date = monday.plusDays(i);
            int minutes = allRecords.stream().filter(r -> date.equals(r.getStudyDate()))
                    .mapToInt(r -> safe(r.getDurationMinutes())).sum();
            int dayComplete = (int) currentTasks.stream()
                    .filter(t -> date.equals(t.getTaskDate()) && "DONE".equals(t.getStatus())).count();
            week.add(new DailyStat(date.toString(), minutes, dayComplete));
        }
        int weekMinutes = week.stream().mapToInt(DailyStat::minutes).sum();
        int todayTasks = (int) currentTasks.stream().filter(t -> today.equals(t.getTaskDate())).count();
        int todayDone = (int) currentTasks.stream().filter(t -> today.equals(t.getTaskDate())
                && "DONE".equals(t.getStatus())).count();
        int rate = currentTasks.isEmpty() ? 0 : Math.round(complete * 100f / currentTasks.size());
        return new Overview((int) userGoals.stream().filter(g -> "ACTIVE".equals(g.getStatus())).count(),
                currentTasks.size(), complete, todayTasks, todayDone, totalMinutes,
                weekMinutes, rate, week);
    }

    @GetMapping("/agent/chat")
    public List<ChatMessageView> chatHistory(Authentication auth) {
        return chatHistory(userId(auth));
    }

    private List<ChatMessageView> chatHistory(Long uid) {
        List<ChatMessage> rows = messages.selectList(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getUserId, uid).orderByAsc(ChatMessage::getId));
        return rows.stream().map(m -> new ChatMessageView(m.getId(), m.getRole(), m.getContent(),
                m.getCreatedAt(), attachments.forMessage(uid, m.getId()))).toList();
    }

    @DeleteMapping("/agent/chat/messages/{id}")
    @Transactional
    public Map<String, String> deleteChatMessage(Authentication auth, @PathVariable long id) {
        long uid = userId(auth);
        lockChat(uid);
        ChatMessage message = messages.selectById(id);
        if (message == null || !message.getUserId().equals(uid)) throw notFound("聊天消息不存在或不属于当前账号");
        messages.deleteById(id);
        return Map.of("message", "只删除了这条聊天记录，AI 长期记忆仍然保留");
    }

    @DeleteMapping("/agent/chat")
    @Transactional
    public Map<String, String> clearChatHistory(Authentication auth) {
        long uid = userId(auth);
        lockChat(uid);
        messages.delete(Wrappers.<ChatMessage>lambdaQuery().eq(ChatMessage::getUserId, uid));
        return Map.of("message", "只删除了聊天记录，AI 长期记忆仍然保留");
    }

    @PostMapping("/agent/chat")
    @Transactional
    public ChatReply chat(Authentication auth, @Valid @RequestBody ChatRequest request) {
        return chatForUser(userId(auth), request, message -> {});
    }

    @PostMapping(value = "/agent/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(Authentication auth, @Valid @RequestBody ChatRequest request) {
        Long uid = userId(auth);
        SseEmitter emitter = new SseEmitter(180_000L);
        Thread.startVirtualThread(() -> {
            try {
                ChatReply result = transactions.execute(status -> chatForUser(uid, request,
                        message -> emitStatus(emitter, "agent", message)));
                emitter.send(SseEmitter.event().name("result").data(result));
                emitter.complete();
            } catch (Exception ex) {
                emitError(emitter, ex);
            }
        });
        return emitter;
    }

    @PostMapping("/agent/chat/jobs")
    public ChatJobView startChatJob(Authentication auth, @Valid @RequestBody ChatRequest request) {
        return queueChat(userId(auth), request.text(), request.attachmentIds(), null);
    }

    @PostMapping("/agent/chat/messages/{id}/edit")
    public ChatJobView editChatMessage(Authentication auth, @PathVariable long id,
                                       @Valid @RequestBody ChatEditRequest request) {
        return queueChat(userId(auth), request.text(), null, id);
    }

    private void lockChat(Long uid) {
        lockSchedule(uid);
        if (chatJobs.values().stream().anyMatch(job -> job.userId == uid && "RUNNING".equals(job.status))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请等待回复结束或先停止生成。");
        }
    }

    private ChatJobView queueChat(long uid, String text, List<Long> attachmentIds, Long editedId) {
        long cutoff = System.currentTimeMillis() - 3_600_000L;
        chatJobs.entrySet().removeIf(entry -> entry.getValue().createdAt < cutoff
                && !"RUNNING".equals(entry.getValue().status));
        ChatJob job = new ChatJob(UUID.randomUUID().toString(), uid);
        PreparedChat prepared;
        try {
            prepared = transactions.execute(status -> {
                PreparedChat input = prepareChat(uid, text, attachmentIds, editedId, message -> {});
                job.history = chatHistory(uid);
                chatJobs.put(job.id, job);
                return input;
            });
        } catch (RuntimeException error) {
            chatJobs.remove(job.id);
            throw error;
        }
        try {
            job.upstream = agent.chatAsync(prepared.text(), prepared.history(), prepared.context(),
                    prepared.modelConfig(), attachments.payloads(prepared.attachments()));
            job.upstream.whenComplete((result, error) ->
                    Thread.startVirtualThread(() -> finishChatJob(job, prepared, result, error)));
        } catch (RuntimeException error) {
            finishChatJob(job, prepared, null, error);
        }
        return jobView(job);
    }

    @GetMapping("/agent/chat/jobs/{id}")
    public ChatJobView getChatJob(Authentication auth, @PathVariable String id) {
        return jobView(ownedJob(userId(auth), id));
    }

    @PostMapping("/agent/chat/jobs/{id}/stop")
    public ChatJobView stopChatJob(Authentication auth, @PathVariable String id) {
        ChatJob job = ownedJob(userId(auth), id);
        synchronized (job) {
            if (!"RUNNING".equals(job.status)) return jobView(job);
            if (job.assistantSaved) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "回复已经生成并保存，当前正在整理记忆，不能再停止。");
            }
            job.stopRequested = true;
            if (job.upstream != null) job.upstream.cancel(true);
            job.status = "STOPPED";
            return jobView(job);
        }
    }

    private ChatReply chatForUser(Long uid, ChatRequest request, Consumer<String> progress) {
        PreparedChat prepared = prepareChat(uid, request.text(), request.attachmentIds(), null, progress);
        Map<String, Object> result = awaitResult(agent.chatAsync(prepared.text(), prepared.history(),
                prepared.context(), prepared.modelConfig(), attachments.payloads(prepared.attachments())));
        ChatReply saved = saveAssistant(uid, prepared, result, progress);
        MemoryUpdateView memoryUpdate = updateMemorySafely(uid, prepared.modelConfig());
        progress.accept("回复已生成并保存到对话");
        return new ChatReply(saved.reply(), saved.provider(), chatHistory(uid), memoryUpdate);
    }

    private PreparedChat prepareChat(Long uid, String input, List<Long> attachmentIds, Long editedId,
                                     Consumer<String> progress) {
        long started = System.nanoTime();
        lockChat(uid);
        ChatMessage edited = null;
        if (editedId != null) {
            edited = messages.selectOne(Wrappers.<ChatMessage>lambdaQuery().eq(ChatMessage::getUserId, uid)
                    .eq(ChatMessage::getRole, "user").orderByDesc(ChatMessage::getId).last("LIMIT 1"));
            if (edited == null || !editedId.equals(edited.getId()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "只能编辑自己最新发送的一条消息。");
        }
        String text = input == null ? "" : input.trim();
        List<StoredAttachment> selectedAttachments = editedId == null
                ? attachments.ownedUnlinked(uid, attachmentIds) : attachments.payloadsForMessage(uid, editedId);
        if (text.isBlank() && selectedAttachments.isEmpty()) throw badRequest("请输入内容或选择至少一个附件。");
        if (text.isBlank()) text = "请阅读我发送的附件，并结合学习上下文提供帮助。";
        progress.accept("正在整理你的目标、任务、长期记忆和最近学习记录");
        Conversation conversation = conversations.selectOne(Wrappers.<Conversation>lambdaQuery()
                .eq(Conversation::getUserId, uid));
        if (conversation == null) {
            conversation = new Conversation();
            conversation.setUserId(uid);
            conversation.setTitle("学习助手");
            conversation.setCreatedAt(LocalDateTime.now());
            conversations.insert(conversation);
        }
        List<ChatMessage> recent = messages.selectList(Wrappers.<ChatMessage>lambdaQuery()
                .eq(ChatMessage::getUserId, uid).lt(editedId != null, ChatMessage::getId, editedId)
                .orderByDesc(ChatMessage::getId).last("LIMIT 10"));
        Collections.reverse(recent);
        List<Map<String, String>> history = recent.stream()
                .map(m -> Map.of("role", m.getRole(), "content", m.getContent())).toList();
        if (edited == null) {
            ChatMessage userMessage = addMessage(uid, conversation.getId(), "user", text);
            attachments.linkToMessage(uid, userMessage.getId(), selectedAttachments);
        } else {
            edited.setContent(text);
            messages.updateById(edited);
            messages.delete(Wrappers.<ChatMessage>lambdaQuery()
                    .eq(ChatMessage::getUserId, uid).eq(ChatMessage::getConversationId, conversation.getId())
                    .eq(ChatMessage::getRole, "assistant").gt(ChatMessage::getId, editedId));
        }
        List<StudyTask> currentTasks = activeTasks(uid, null);
        int completed = (int) currentTasks.stream().filter(t -> "DONE".equals(t.getStatus())).count();
        List<StudyGoal> userGoals = goals.selectList(Wrappers.<StudyGoal>lambdaQuery()
                .eq(StudyGoal::getUserId, uid).ne(StudyGoal::getStatus, "ARCHIVED"));
        var limits = dailyLimits(uid);
        var todayTasks = currentTasks.stream().filter(t -> LocalDate.now().equals(t.getTaskDate())
                && !"SKIPPED".equals(t.getStatus())).toList();
        List<Map<String, Object>> goalBriefs = userGoals.stream()
                .map(g -> {
                    Map<String, Object> item = new LinkedHashMap<String, Object>();
                    item.put("id", g.getId());
                    item.put("title", g.getTitle());
                    item.put("status", g.getStatus());
                    item.put("deadline", String.valueOf(g.getDeadline()));
                    item.put("dailyMinutes", g.getDailyMinutes());
                    return item;
                }).toList();
        List<Map<String, Object>> taskBriefs = currentTasks.stream()
                .sorted(Comparator.comparing(StudyTask::getTaskDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(80)
                .map(t -> {
                    Map<String, Object> item = new LinkedHashMap<String, Object>();
                    item.put("goalId", t.getGoalId());
                    item.put("title", t.getTitle());
                    item.put("status", t.getStatus());
                    item.put("taskDate", String.valueOf(t.getTaskDate()));
                    item.put("stage", t.getStage());
                    item.put("estimatedMinutes", t.getEstimatedMinutes());
                    return item;
                }).toList();
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("allowWrite", true);
        context.put("today", LocalDate.now().toString());
        context.put("openTasks", currentTasks.size() - completed);
        context.put("completedTasks", completed);
        context.put("dailyMinutes", limits.minutes());
        context.put("dailyTaskLimit", limits.tasks());
        context.put("todayScheduledMinutes", todayTasks.stream().mapToInt(t -> Math.max(safe(t.getActualMinutes()), safe(t.getEstimatedMinutes()))).sum());
        context.put("todayScheduledTasks", todayTasks.size());
        context.put("activeGoals", userGoals.stream().filter(g -> "ACTIVE".equals(g.getStatus()))
                .map(StudyGoal::getTitle).toList());
        context.put("goals", goalBriefs);
        context.put("tasks", taskBriefs);
        context.put("longTermMemory", memories.context(uid));
        Map<String, Object> modelConfig = modelConfig(uid);
        String modelName = modelConfig == null ? "DeepSeek" : String.valueOf(modelConfig.get("name"));
        progress.accept("上下文已准备，正在调用 " + modelName + " 学习助手");
        return new PreparedChat(started, conversation.getId(), text, history, context, modelConfig, selectedAttachments);
    }

    private Map<String, Object> awaitResult(CompletableFuture<Map<String, Object>> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof ResponseStatusException response) throw response;
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型调用失败，请稍后重试。", ex);
        }
    }

    private int writeMinutes(Object raw) {
        int minutes = Integer.parseInt(String.valueOf(raw));
        if (minutes < 15 || minutes > 720) throw badRequest("分钟数应在 15 至 720 之间");
        return minutes;
    }

    private String writeTitle(Object raw, int max) {
        if (!(raw instanceof String title) || title.isBlank() || title.length() > max)
            throw badRequest("助手返回的标题无效，请重试");
        return title.trim();
    }

    private String applyChatWrite(Long uid, Map<?,?> write) {
        lockSchedule(uid);
        boolean newGoal = write.get("goalId") == null;
        StudyGoal goal;
        if (newGoal) {
            goal = new StudyGoal();
            goal.setTitle(writeTitle(write.get("title"), 180));
            goal.setDeadline(parseDate(String.valueOf(write.get("deadline"))));
            goal.setStartDate(LocalDate.now());
            if (goal.getDeadline().isBefore(goal.getStartDate())) throw badRequest("目标截止日期已过");
            goal.setDailyMinutes(writeMinutes(write.get("dailyMinutes")));
            goal.setUserId(uid);
            goal.setStatus("ACTIVE");
            goal.setCreatedAt(LocalDateTime.now());
            goals.insert(goal);
        } else {
            goal = lockGoal(uid, Long.valueOf(String.valueOf(write.get("goalId"))));
            if (!"ACTIVE".equals(goal.getStatus())) throw badRequest("目标未启用");
        }
        if (!(write.get("tasks") instanceof List<?> items) || items.size() > 100)
            throw badRequest("任务列表无效");
        List<PlanTask> additions = new ArrayList<>();
        for (Object raw : items) {
            if (!(raw instanceof Map<?,?> item)) throw badRequest("任务格式无效");
            LocalDate day = parseDate(String.valueOf(item.get("date")));
            if (day.isBefore(LocalDate.now()) || day.isBefore(goal.getStartDate()) || day.isAfter(goal.getDeadline()))
                throw badRequest("任务日期超出目标范围");
            additions.add(new PlanTask(day.toString(), writeTitle(item.get("title"), 240), "", "学习与练习",
                    writeMinutes(item.get("minutes")), "MEDIUM"));
        }
        if (!additions.isEmpty()) {
            checkCapacity(uid, goal, List.of(), additions);
            StudyPlan plan = plans.selectOne(Wrappers.<StudyPlan>lambdaQuery().eq(StudyPlan::getGoalId, goal.getId())
                    .eq(StudyPlan::getUserId, uid).eq(StudyPlan::getStatus, "ACTIVE").orderByDesc(StudyPlan::getVersion).last("LIMIT 1"));
            if (plan == null) saveInitialPlan(uid, goal, new PlanDraft("学习助手创建", "assistant", additions, List.of(), List.of()));
            else for (PlanTask task : additions) insertTask(uid, goal, plan, task, parseDate(task.taskDate()), task.estimatedMinutes());
        }
        return (newGoal ? "已创建目标「" : "目标「") + goal.getTitle() + "」，已添加 " + additions.size() + " 项任务。";
    }

    private ChatReply saveAssistant(Long uid, PreparedChat prepared, Map<String, Object> result,
                                    Consumer<String> progress) {
        if (result == null) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型返回空结果，请重试。");
        String reply = String.valueOf(result.getOrDefault("reply", "我会结合你的目标和任务一起规划。"));
        String provider = String.valueOf(result.getOrDefault("provider", "deepseek"));
        if (Boolean.TRUE.equals(prepared.context().get("allowWrite")) && result.get("write") instanceof Map<?,?> write) {
            reply = applyChatWrite(uid, write);
        }
        addMessage(uid, prepared.conversationId(), "assistant", reply);
        recordExecution(uid, "CHAT", "COMPLETED", prepared.text(), provider + " 学习助手回复", prepared.started());
        progress.accept("回复已生成，正在更新长期记忆");
        return new ChatReply(reply, provider, List.of(), null);
    }

    private MemoryUpdateView updateMemorySafely(Long uid, Map<String, Object> modelConfig) {
        try {
            memories.autoUpdate(uid, modelConfig);
            return new MemoryUpdateView("SUCCESS", "长期记忆已自动更新");
        } catch (ResponseStatusException ex) {
            return new MemoryUpdateView("FAILED", "回复已保存，但记忆更新失败："
                    + (ex.getReason() == null ? "请在 AI 记忆中重试。" : ex.getReason()));
        } catch (Exception ex) {
            return new MemoryUpdateView("FAILED", "回复已保存，但记忆更新失败，请在 AI 记忆中重试。");
        }
    }

    private void finishChatJob(ChatJob job, PreparedChat prepared, Map<String, Object> result, Throwable error) {
        try {
            if (error != null) {
                synchronized (job) {
                    if (job.stopRequested || "STOPPED".equals(job.status)) return;
                    job.error = failureReason(error);
                    job.history = chatHistory(job.userId);
                    job.status = "FAILED";
                }
                return;
            }
            ChatReply saved;
            synchronized (job) {
                if (job.stopRequested || "STOPPED".equals(job.status)) return;
                saved = transactions.execute(status -> saveAssistant(job.userId, prepared, result, message -> {}));
                job.assistantSaved = true;
                job.reply = saved.reply();
                job.provider = saved.provider();
            }
            MemoryUpdateView memoryUpdate = updateMemorySafely(job.userId, prepared.modelConfig());
            synchronized (job) {
                job.memoryUpdate = memoryUpdate;
                job.history = chatHistory(job.userId);
                job.status = "COMPLETED";
            }
        } catch (Exception ex) {
            synchronized (job) {
                job.error = failureReason(ex);
                job.history = chatHistory(job.userId);
                job.status = "FAILED";
            }
        }
    }

    private ChatJob ownedJob(long uid, String id) {
        ChatJob job = chatJobs.get(id);
        if (job == null || job.userId != uid) throw notFound("生成任务不存在、已过期或不属于当前账号");
        return job;
    }

    private ChatJobView jobView(ChatJob job) {
        return new ChatJobView(job.id, job.status, job.reply, job.provider, job.error, job.history, job.memoryUpdate);
    }

    private String failureReason(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof ResponseStatusException response && response.getReason() != null) return response.getReason();
        if (cause instanceof java.util.concurrent.CancellationException) return "生成已停止";
        return "模型调用失败，请检查所选模型配置和网络后重试。";
    }

    private Map<String, Object> modelConfig(Long uid) {
        return modelConfigurations.forUser(uid);
    }

    private record PreparedChat(long started, long conversationId, String text,
                                List<Map<String, String>> history, Map<String, Object> context,
                                Map<String, Object> modelConfig, List<StoredAttachment> attachments) {}

    private static final class ChatJob {
        private final String id;
        private final long userId;
        private final long createdAt = System.currentTimeMillis();
        private volatile String status = "RUNNING";
        private volatile String reply;
        private volatile String provider;
        private volatile String error;
        private volatile List<ChatMessageView> history = List.of();
        private volatile MemoryUpdateView memoryUpdate;
        private volatile CompletableFuture<Map<String, Object>> upstream;
        private volatile boolean stopRequested;
        private volatile boolean assistantSaved;

        private ChatJob(String id, long userId) {
            this.id = id;
            this.userId = userId;
        }
    }

    public record ChatJobView(String id, String status, String reply, String provider, String error,
                              List<ChatMessageView> history, MemoryUpdateView memoryUpdate) {}

    @GetMapping("/agent/executions")
    public List<AgentExecution> listExecutions(Authentication auth) {
        return executions.selectList(Wrappers.<AgentExecution>lambdaQuery()
                .eq(AgentExecution::getUserId, userId(auth))
                .orderByDesc(AgentExecution::getCreatedAt).last("LIMIT 30"));
    }

    @GetMapping("/agent/executions/{id}")
    public AgentExecution getExecution(Authentication auth, @PathVariable Long id) {
        AgentExecution row = executions.selectOne(Wrappers.<AgentExecution>lambdaQuery()
                .eq(AgentExecution::getId, id).eq(AgentExecution::getUserId, userId(auth)));
        if (row == null) throw notFound("没有找到这次 Agent 执行记录");
        return row;
    }

    public record MoveRow(long taskId, long goalId, String goal, String title, LocalDate from, LocalDate to,
                          int oldMinutes, int minutes) {}
    public record ChatSchedule(String token, String summary, List<MoveRow> rows, Integer todayLimit) {}
    private record PendingSchedule(ChatSchedule preview, LocalDate day, long expiresAt) {}
    private final Map<Long, PendingSchedule> chatSchedules = new ConcurrentHashMap<>();

    @PostMapping("/agent/chat/messages/{id}/schedule")
    public ChatSchedule previewChatSchedule(Authentication auth, @PathVariable long id) {
        long uid = userId(auth);
        ChatMessage reply = messages.selectById(id);
        if (reply == null || !reply.getUserId().equals(uid) || !"assistant".equals(reply.getRole()))
            throw notFound("没有找到这条助手建议");
        ChatMessage prompt = messages.selectOne(Wrappers.<ChatMessage>lambdaQuery().eq(ChatMessage::getUserId, uid)
                .eq(ChatMessage::getConversationId, reply.getConversationId()).lt(ChatMessage::getId, id)
                .orderByDesc(ChatMessage::getId).last("LIMIT 1"));
        if (prompt == null || !"user".equals(prompt.getRole())) throw badRequest("请重新说明你的调整要求");
        LocalDate today = LocalDate.now();
        var active = activeTasks(uid, null);
        Map<Long, StudyGoal> goalMap = new HashMap<>();
        List<Map<String,Object>> schedule = new ArrayList<>();
        Map<Long,StudyTask> editable = new HashMap<>();
        for (StudyTask task : active) {
            if (task.getTaskDate().isBefore(today) || "SKIPPED".equals(task.getStatus())) continue;
            var goal = goalMap.computeIfAbsent(task.getGoalId(), key -> requireGoal(uid, key));
            boolean movable = replaceable(task);
            if (movable) editable.put(task.getId(), task);
            schedule.add(Map.of("taskId", task.getId(), "goal", goal.getTitle(), "title", task.getTitle(),
                    "date", task.getTaskDate(), "minutes", Math.max(safe(task.getEstimatedMinutes()),safe(task.getActualMinutes())),
                    "start", goal.getStartDate(), "deadline", goal.getDeadline(), "goalLimit", goal.getDailyMinutes(), "editable", movable));
        }
        if (editable.isEmpty()) return new ChatSchedule("", "当前没有可以调整的待开始任务。", List.of(), null);
        var limits = dailyLimits(uid);
        var advice = agent.scheduleAdvice(prompt.getContent(), Map.of("suggestion", reply.getContent(), "today", today,
                "tasks", schedule, "dailyMinutes", limits.minutes(), "dailyTaskLimit", limits.tasks()), modelConfig(uid));
        List<MoveRow> changes = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (var move : advice.moves()) {
            var task = editable.get(move.taskId());
            if (task == null || !seen.add(move.taskId())) throw badRequest("建议引用了不可调整的任务，请重新预览");
            if (task.getTaskDate().equals(move.date()) && task.getEstimatedMinutes() == move.minutes()) continue;
            changes.add(new MoveRow(task.getId(), task.getGoalId(), goalMap.get(task.getGoalId()).getTitle(),
                    task.getTitle(), task.getTaskDate(), move.date(), task.getEstimatedMinutes(), move.minutes()));
        }
        if (!changes.isEmpty()) validateChatMoves(uid, changes, active, advice.todayLimit());
        var preview = new ChatSchedule(UUID.randomUUID().toString(), advice.summary(), changes, advice.todayLimit());
        chatSchedules.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= System.currentTimeMillis());
        chatSchedules.put(uid, new PendingSchedule(preview, today, System.currentTimeMillis()+600_000));
        return preview;
    }

    private void validateChatMoves(long uid, List<MoveRow> changes, List<StudyTask> active, Integer todayLimit) {
        LocalDate today = LocalDate.now();
        Set<LocalDate> destinations = new HashSet<>();
        Map<Long,MoveRow> byId = new HashMap<>();
        var limits = dailyLimits(uid);
        Map<LocalDate,Integer> minutes = new HashMap<>(), counts = new HashMap<>();
        Map<Long, Map<LocalDate,Integer>> goalMinutes = new HashMap<>();
        for (var row : changes) {
            var goal = requireGoal(uid, row.goalId());
            if (row.to().isBefore(today) || row.to().isBefore(goal.getStartDate()) || row.to().isAfter(goal.getDeadline()))
                throw badRequest(row.goal()+" 的调整日期超出目标周期，请重新预览");
            byId.put(row.taskId(), row);
            destinations.add(row.to());
        }
        int found = 0;
        for (var task : active) {
            var row = byId.get(task.getId());
            if (row != null) {
                if (!replaceable(task) || !task.getTaskDate().equals(row.from()) || task.getEstimatedMinutes()!=row.oldMinutes()
                        || !task.getTitle().equals(row.title())) throw badRequest("任务已变更，请重新预览");
                found++;
            }
            if ("SKIPPED".equals(task.getStatus())) continue;
            LocalDate day = row == null ? task.getTaskDate() : row.to();
            int duration = row == null ? Math.max(safe(task.getActualMinutes()),safe(task.getEstimatedMinutes())) : row.minutes();
            minutes.merge(day, duration, Integer::sum);
            counts.merge(day, 1, Integer::sum);
            goalMinutes.computeIfAbsent(task.getGoalId(), key -> new HashMap<>()).merge(day, duration, Integer::sum);
        }
        if (found != changes.size()) throw badRequest("计划已变更，请重新预览");
        for (LocalDate day : destinations)
            if (minutes.get(day)>limits.minutes() || counts.get(day)>limits.tasks())
                throw badRequest(day+" 超出每天的学习总量，请调整所选任务");
        for (var row : changes)
            if (goalMinutes.get(row.goalId()).get(row.to()) > requireGoal(uid,row.goalId()).getDailyMinutes())
                throw badRequest(row.goal()+" 超出目标每日时长，请调整所选任务");
        if (todayLimit != null && minutes.getOrDefault(today,0)>todayLimit)
            throw badRequest("所选调整后今天仍超过 "+todayLimit+" 分钟，请重新选择或更改要求");
    }

    @PostMapping("/agent/chat/schedules/{token}")
    public Map<String,Object> confirmChatSchedule(Authentication auth, @PathVariable String token, @RequestBody Set<Long> ids) {
        long uid = userId(auth);
        var pending = chatSchedules.get(uid);
        if (pending == null || !pending.preview().token().equals(token) || !pending.day().equals(LocalDate.now())
                || pending.expiresAt() <= System.currentTimeMillis()) throw badRequest("预览已过期，请重新生成");
        var chosen = pending.preview().rows().stream().filter(row -> ids.contains(row.taskId())).toList();
        if (chosen.isEmpty() || chosen.size()!=ids.size()) throw badRequest("请选择预览中的任务");
        transactions.executeWithoutResult(status -> {
            lockSchedule(uid);
            tasks.selectList(Wrappers.<StudyTask>lambdaQuery().eq(StudyTask::getUserId,uid)
                    .in(StudyTask::getId, ids).orderByAsc(StudyTask::getId).last("FOR UPDATE"));
            validateChatMoves(uid, chosen, activeTasks(uid,null), pending.preview().todayLimit());
            for (var row : chosen) {
                tasks.update(null, Wrappers.<StudyTask>lambdaUpdate().eq(StudyTask::getId,row.taskId()).eq(StudyTask::getUserId,uid)
                        .set(StudyTask::getTaskDate,row.to()).set(StudyTask::getEstimatedMinutes,row.minutes()));
            }
        });
        chatSchedules.remove(uid,pending);
        return Map.of("updated",chosen.size());
    }

    private record DailyLimits(int minutes, int tasks) {}

    private DailyLimits dailyLimits(Long uid) {
        var limits = jdbc.query("SELECT daily_budget_minutes, daily_task_limit FROM user_preferences WHERE user_id=?",
                (rs, row) -> new DailyLimits(rs.getInt(1), rs.getInt(2)), uid);
        return limits.isEmpty() ? new DailyLimits(180, 5) : limits.getFirst();
    }

    private PlanningCapacity planningCapacity(Long uid, StudyGoal goal, Collection<Long> replaced) {
        var limit = dailyLimits(uid);
        Map<LocalDate, DayLoad> days = new TreeMap<>();
        for (StudyTask task : activeTasks(uid, null)) {
            LocalDate day = task.getTaskDate();
            if (day.isBefore(LocalDate.now()) || day.isAfter(goal.getDeadline()) || replaced.contains(task.getId())
                    || "SKIPPED".equals(task.getStatus())) continue;
            int duration = Math.max(safe(task.getActualMinutes()), safe(task.getEstimatedMinutes()));
            days.compute(day, (key, load) -> (load == null ? new DayLoad(0, 0, 0) : load)
                    .add(duration, goal.getId().equals(task.getGoalId())));
        }
        return new PlanningCapacity(limit.minutes(), limit.tasks(), days);
    }

    private void checkCapacity(Long uid, StudyGoal goal, Collection<Long> removed, List<PlanTask> added) {
        var capacity = planningCapacity(uid, goal, removed);
        for (PlanTask task : added) {
            LocalDate day = parseDate(task.taskDate());
            var load = capacity.days().getOrDefault(day, new DayLoad(0, 0, 0)).add(task.estimatedMinutes(), true);
            if (load.minutes() > capacity.minutesLimit() || load.count() > capacity.taskLimit()
                    || load.goalMinutes() > goal.getDailyMinutes())
                throw badRequest(day + " 的安排超过每日上限，请减少所选任务或重新生成预览");
            capacity.days().put(day, load);
        }
    }

    private void lockSchedule(Long uid) {
        jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, uid);
    }

    private PlanView generatePlanForUser(Long uid, Long goalId, BiConsumer<String, String> progress) {
        long started = System.nanoTime();
        StudyGoal goal = requireGoal(uid, goalId);
        validateGoalText(goal.getTitle(), goal.getDescription());
        checkDeadline(goal);
        StudyPlan existing = currentPlan(uid, goalId);
        if (existing != null) return getPlan(uid, existing.getId());
        PlanDraft draft = agent.generate(goal, modelConfig(uid), planningCapacity(uid, goal, Set.of()), progress);
        progress.accept("saving", "计划与教学复核完成，正在安排每日任务");
        return transactions.execute(status -> {
            lockSchedule(uid);
            if (!lockGoal(uid, goalId).equals(goal)) throw badRequest("目标已修改，请重新生成");
            StudyPlan existingPlan = currentPlan(uid, goalId);
            if (existingPlan != null) return getPlan(uid, existingPlan.getId());
            checkCapacity(uid, goal, Set.of(), draft.tasks());
            StudyPlan plan = saveInitialPlan(uid, goal, draft);
            recordExecution(uid, "GENERATE_PLAN", "COMPLETED", goal.getTitle(), draft.summary(), started);
            return getPlan(uid, plan.getId());
        });
    }

    private StudyPlan currentPlan(Long uid, Long goalId) {
        return plans.selectOne(Wrappers.<StudyPlan>lambdaQuery().eq(StudyPlan::getUserId, uid)
                .eq(StudyPlan::getGoalId, goalId).eq(StudyPlan::getStatus, "ACTIVE").last("LIMIT 1"));
    }

    private void checkDeadline(StudyGoal goal) {
        if (goal.getDeadline().isBefore(LocalDate.now())) throw badRequest("截止日期已过，请先更新目标的截止日期");
    }

    public record Feedback(String feedback, String reply) {}

    private List<Feedback> feedbackHistory(Long uid, Long planId) {
        return jdbc.query("SELECT feedback, reply FROM plan_feedback WHERE user_id=? AND plan_id=? ORDER BY id",
                (row, n) -> new Feedback(row.getString(1), row.getString(2)), uid, planId);
    }

    @GetMapping("/plans/{id}/feedback")
    public List<Feedback> planFeedback(Authentication auth, @PathVariable Long id) {
        Long uid = userId(auth);
        requirePlan(uid, id);
        return feedbackHistory(uid, id);
    }

    private boolean replaceable(StudyTask task) {
        return !task.getTaskDate().isBefore(LocalDate.now()) && "TODO".equals(task.getStatus())
                && safe(task.getActualMinutes()) == 0 && task.completedKeys().isEmpty();
    }

    private record Adjustment(String token, StudyGoal goal, Long planId, List<StudyTask> before,
                              List<Long> removed, List<PlanTask> proposed, String feedback,
                              String reply, String provider, List<String> trace, PlanningCapacity capacity, LocalDate day, long expiresAt) {}
    public record AdjustmentSelection(@NotNull Set<@NotNull Long> removeIds, @NotNull Set<@NotNull Integer> adoptIndexes) {}
    public record AdjustmentPreview(String token, List<StudyTask> removed, List<PlanTask> proposed, String reply, List<String> trace, int dailyLimit, Map<LocalDate, Integer> fixedMinutes, PlanningCapacity capacity) {}
    private final Map<Long, Adjustment> adjustments = new ConcurrentHashMap<>();

    @PostMapping(value = "/agent/plans/adjust/preview/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter previewAdjustment(Authentication auth, @Valid @RequestBody GenerateRequest request) {
        Long uid = userId(auth);
        SseEmitter emitter = new SseEmitter(300_000L);
        Thread.startVirtualThread(() -> {
            try {
                Adjustment proposal = prepareAdjustment(uid, request.goalId(), request.feedback(),
                        (step, message) -> emitStatus(emitter, step, message));
                adjustments.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= System.currentTimeMillis());
                adjustments.put(uid, proposal);
                List<StudyTask> removed = proposal.before().stream().filter(task -> proposal.removed().contains(task.getId())).toList();
                emitter.send(SseEmitter.event().name("result").data(
                        new AdjustmentPreview(proposal.token(), removed, proposal.proposed(), proposal.reply(), proposal.trace(),
                                proposal.goal().getDailyMinutes(), retainedMinutes(proposal.before(), proposal.removed()), proposal.capacity())));
                emitter.complete();
            } catch (Exception ex) {
                emitError(emitter, ex);
            }
        });
        return emitter;
    }

    @PostMapping("/plans/{id}/adjustments/{token}")
    public PlanView applyAdjustment(Authentication auth, @PathVariable Long id, @PathVariable String token,
                                    @Valid @RequestBody(required = false) AdjustmentSelection selection) {
        Long uid = userId(auth);
        Adjustment proposal = adjustments.get(uid);
        if (proposal == null || !proposal.token().equals(token) || !proposal.planId().equals(id)
                || proposal.expiresAt() <= System.currentTimeMillis()) {
            throw badRequest("预览已失效，请重新生成");
        }
        PlanView applied = applyAdjustment(uid, selection == null ? proposal : selectAdjustment(proposal, selection), System.nanoTime());
        adjustments.remove(uid, proposal);
        return applied;
    }

    private Map<LocalDate, Integer> retainedMinutes(List<StudyTask> before, Collection<Long> removed) {
        Map<LocalDate, Integer> minutes = new HashMap<>();
        for (StudyTask task : before) {
            if (!removed.contains(task.getId())) minutes.merge(task.getTaskDate(), safe(task.getEstimatedMinutes()), Integer::sum);
        }
        return minutes;
    }

    private Adjustment selectAdjustment(Adjustment proposal, AdjustmentSelection selection) {
        Set<Long> removed = selection.removeIds();
        Set<Integer> adopted = selection.adoptIndexes();
        if (!proposal.removed().containsAll(removed) || adopted.stream().anyMatch(i -> i < 0 || i >= proposal.proposed().size()))
            throw badRequest("选择的任务不属于本次预览");
        if (removed.isEmpty() && adopted.isEmpty()) throw badRequest("尚未选择任何调整");
        Map<LocalDate, Integer> minutes = retainedMinutes(proposal.before(), removed);
        List<PlanTask> proposed = new ArrayList<>();
        for (int i = 0; i < proposal.proposed().size(); i++) {
            if (!adopted.contains(i)) continue;
            PlanTask task = proposal.proposed().get(i);
            if (minutes.merge(parseDate(task.taskDate()), task.estimatedMinutes(), Integer::sum) > proposal.goal().getDailyMinutes())
                throw badRequest(task.taskDate() + " 超出每日时长，请减少当天采用的任务");
            proposed.add(task);
        }
        String reply = "已按你的选择移除 " + removed.size() + " 项原任务，新增 " + proposed.size() + " 项任务。";
        List<String> trace = new ArrayList<>(proposal.trace());
        trace.add(reply);
        return new Adjustment(proposal.token(), proposal.goal(), proposal.planId(), proposal.before(), List.copyOf(removed),
                proposed, proposal.feedback(), reply, proposal.provider(), trace, proposal.capacity(), proposal.day(), proposal.expiresAt());
    }

    private PlanView adjustPlanForUser(Long uid, Long goalId, String feedback, BiConsumer<String, String> progress) {
        long started = System.nanoTime();
        return applyAdjustment(uid, prepareAdjustment(uid, goalId, feedback, progress), started);
    }

    private Adjustment prepareAdjustment(Long uid, Long goalId, String feedback, BiConsumer<String, String> progress) {
        StudyGoal goal = requireGoal(uid, goalId);
        validateGoalText(goal.getTitle(), goal.getDescription());
        checkDeadline(goal);
        StudyPlan plan = currentPlan(uid, goalId);
        if (plan == null) throw badRequest("请先启用学习计划");
        List<StudyTask> before = tasks.selectList(Wrappers.<StudyTask>lambdaQuery().eq(StudyTask::getPlanId, plan.getId())
                .eq(StudyTask::getUserId, uid).orderByAsc(StudyTask::getId));
        String input = blankDefault(feedback, "根据当前进度调整接下来的安排");
        List<Feedback> history = feedbackHistory(uid, plan.getId());
        progress.accept("start", "正在结合你的反馈与学习进度调整安排");
        List<Long> removed = before.stream().filter(this::replaceable).map(StudyTask::getId).toList();
        PlanningCapacity capacity = planningCapacity(uid, goal, new HashSet<>(removed));
        PlanDraft draft = agent.adjust(goal, before, input, history.stream().skip(Math.max(0, history.size()-5)).toList(), modelConfig(uid), capacity, progress);
        LocalDate today = LocalDate.now();
        Map<LocalDate, Integer> used = new HashMap<>();
        for (StudyTask task : before) {
            if (!removed.contains(task.getId())) used.merge(task.getTaskDate(), task.getEstimatedMinutes(), Integer::sum);
        }
        List<PlanTask> proposed = new ArrayList<>();
        for (PlanTask item : draft.tasks()) {
            LocalDate day = parseDate(item.taskDate());
            if (day.isBefore(today) || day.isBefore(goal.getStartDate()) || day.isAfter(goal.getDeadline())) continue;
            int minutes = Math.max(15, safe(item.estimatedMinutes()));
            if (used.getOrDefault(day, 0) + minutes > goal.getDailyMinutes()) continue;
            proposed.add(new PlanTask(day.toString(), item.title(), item.description(), item.stage(), minutes, item.priority()));
            used.merge(day, minutes, Integer::sum);
        }
        if (proposed.isEmpty()) throw badRequest("当前时段没有可排入的新任务，请调整反馈或延长目标期限");
        String reply = blankDefault(draft.summary(), "已调整接下来的 " + proposed.size() + " 项任务。");
        List<String> trace = new ArrayList<>(draft.trace() == null ? List.of() : draft.trace());
        trace.add("调整预览：保留 " + (before.size() - removed.size()) + " 项已有任务，拟新增 " + proposed.size() + " 项。");
        return new Adjustment(UUID.randomUUID().toString(), goal, plan.getId(), before, removed, proposed,
                input, reply, draft.provider(), trace, capacity, today, System.currentTimeMillis() + 600_000L);
    }

    private PlanView applyAdjustment(Long uid, Adjustment proposal, long started) {
        return transactions.execute(status -> {
            lockSchedule(uid);
            StudyGoal goal = proposal.goal();
            if (!LocalDate.now().equals(proposal.day()) || !lockGoal(uid, goal.getId()).equals(goal))
                throw badRequest("日期或目标已变更，请重新生成预览");
            StudyPlan plan = lockPlan(uid, proposal.planId());
            if (!"ACTIVE".equals(plan.getStatus())) throw badRequest("计划已变更，请重新生成预览");
            List<StudyTask> current = tasks.selectList(Wrappers.<StudyTask>lambdaQuery().eq(StudyTask::getPlanId, plan.getId())
                    .eq(StudyTask::getUserId, uid).orderByAsc(StudyTask::getId).last("FOR UPDATE"));
            if (!current.equals(proposal.before())) throw badRequest("计划已被编辑，请根据最新进度重试");
            checkCapacity(uid, goal, proposal.removed(), proposal.proposed());
            for (PlanTask item : proposal.proposed()) {
                insertTask(uid, goal, plan, item, parseDate(item.taskDate()), item.estimatedMinutes());
            }
            for (Long id : proposal.removed()) tasks.deleteById(id);
            plan.setSummary(proposal.reply());
            plan.setProvider(proposal.provider());
            plans.updateById(plan);
            saveTrace(plan.getId(), proposal.trace());
            jdbc.update("INSERT INTO plan_feedback(user_id,plan_id,feedback,reply) VALUES (?,?,?,?)", uid, plan.getId(), proposal.feedback(), proposal.reply());
            recordExecution(uid, "ADJUST_PLAN", "COMPLETED", goal.getTitle(), "已调整 " + proposal.proposed().size() + " 项任务", started);
            return getPlan(uid, plan.getId());
        });
    }

    private void saveTrace(Long planId, List<String> trace) {
        jdbc.update("DELETE FROM plan_workflow_steps WHERE plan_id=?", planId);
        if (trace == null) return;
        for (int index = 0; index < trace.size(); index++) {
            jdbc.update("INSERT INTO plan_workflow_steps(plan_id,step_index,message) VALUES (?,?,?)",
                    planId, index, trace.get(index));
        }
    }

    private void emitStatus(SseEmitter emitter, String step, String message) {
        try {
            emitter.send(SseEmitter.event().name("status").data(Map.of("step", step, "message", message)));
        } catch (Exception ex) {
            throw new IllegalStateException("客户端已结束 Agent 状态流", ex);
        }
    }

    private void emitError(SseEmitter emitter, Exception ex) {
        String message = ex instanceof ResponseStatusException response && response.getReason() != null
                ? response.getReason() : "Agent 执行失败，请检查所选模型配置和服务状态。";
        try {
            emitter.send(SseEmitter.event().name("error").data(Map.of("message", message)));
        } catch (Exception ignored) {
        }
        emitter.complete();
    }

    private StudyPlan saveInitialPlan(Long uid, StudyGoal goal, PlanDraft draft) {
        if (draft == null || draft.tasks() == null || draft.tasks().isEmpty()) {
            throw badRequest("Agent 没有生成可用任务，请检查目标信息后重试");
        }
        goal = lockGoal(uid, goal.getId());
        Integer version = plans.selectList(Wrappers.<StudyPlan>lambdaQuery()
                        .eq(StudyPlan::getUserId, uid).eq(StudyPlan::getGoalId, goal.getId()))
                .stream().map(StudyPlan::getVersion).max(Integer::compareTo).orElse(0) + 1;
        StudyPlan plan = new StudyPlan();
        plan.setUserId(uid);
        plan.setGoalId(goal.getId());
        plan.setVersion(version);
        plan.setStatus("ACTIVE");
        plan.setSummary(draft.summary());
        plan.setProvider(blankDefault(draft.provider(), "local"));
        plan.setCreatedAt(LocalDateTime.now());
        plans.insert(plan);
        saveTrace(plan.getId(), draft.trace());
        for (PlanTask item : draft.tasks()) {
            LocalDate date = parseDate(item.taskDate());
            if (date.isBefore(LocalDate.now())) date = LocalDate.now();
            if (date.isBefore(goal.getStartDate())) date = goal.getStartDate();
            if (date.isAfter(goal.getDeadline())) date = goal.getDeadline();
            insertTask(uid, goal, plan, item, date, Math.max(15, Math.min(safe(item.estimatedMinutes()), goal.getDailyMinutes())));
        }
        return plan;
    }

    private void insertTask(Long uid, StudyGoal goal, StudyPlan plan, PlanTask item, LocalDate date, int minutes) {
        StudyTask task = new StudyTask();
        task.setUserId(uid);
        task.setGoalId(goal.getId());
        task.setPlanId(plan.getId());
        task.setTaskDate(date);
        task.setTitle(item.title());
        task.setDescription(blankToEmpty(item.description()));
        task.setStage(blankDefault(item.stage(), "学习与练习"));
        task.setEstimatedMinutes(minutes);
        task.setActualMinutes(0);
        task.setPriority(List.of("LOW", "MEDIUM", "HIGH").contains(item.priority()) ? item.priority() : "MEDIUM");
        task.setStatus("TODO");
        task.setCreatedAt(LocalDateTime.now());
        tasks.insert(task);
    }

    private ChatMessage addMessage(Long uid, Long conversationId, String role, String content) {
        ChatMessage message = new ChatMessage();
        message.setUserId(uid);
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setCreatedAt(LocalDateTime.now());
        messages.insert(message);
        return message;
    }

    private List<StudyTask> activeTasks(Long uid, Long goalId) {
        List<Long> ids = activePlanIds(uid);
        if (ids.isEmpty()) return List.of();
        var query = Wrappers.<StudyTask>lambdaQuery().eq(StudyTask::getUserId, uid).in(StudyTask::getPlanId, ids);
        if (goalId != null) query.eq(StudyTask::getGoalId, goalId);
        return tasks.selectList(query);
    }

    private List<Long> activePlanIds(Long uid) {
        List<Long> goalIds = goals.selectList(Wrappers.<StudyGoal>lambdaQuery().select(StudyGoal::getId)
                        .eq(StudyGoal::getUserId, uid).eq(StudyGoal::getStatus, "ACTIVE"))
                .stream().map(StudyGoal::getId).toList();
        if (goalIds.isEmpty()) return List.of();
        return plans.selectList(Wrappers.<StudyPlan>lambdaQuery()
                        .eq(StudyPlan::getUserId, uid).eq(StudyPlan::getStatus, "ACTIVE")
                        .in(StudyPlan::getGoalId, goalIds))
                .stream().map(StudyPlan::getId).toList();
    }

    private StudyGoal requireGoal(Long uid, Long id) {
        StudyGoal goal = goals.selectOne(Wrappers.<StudyGoal>lambdaQuery()
                .eq(StudyGoal::getId, id).eq(StudyGoal::getUserId, uid));
        if (goal == null || "ARCHIVED".equals(goal.getStatus())) throw notFound("没有找到这个学习目标");
        return goal;
    }

    private StudyGoal lockGoal(Long uid, Long id) {
        StudyGoal goal = goals.selectOne(Wrappers.<StudyGoal>lambdaQuery()
                .eq(StudyGoal::getId, id).eq(StudyGoal::getUserId, uid).last("FOR UPDATE"));
        if (goal == null || !"ACTIVE".equals(goal.getStatus())) throw notFound("没有找到进行中的学习目标");
        return goal;
    }

    private StudyPlan lockPlan(Long uid, Long id) {
        StudyPlan plan = plans.selectOne(Wrappers.<StudyPlan>lambdaQuery()
                .eq(StudyPlan::getId, id).eq(StudyPlan::getUserId, uid).last("FOR UPDATE"));
        if (plan == null) throw notFound("没有找到这版学习计划");
        return plan;
    }

    private StudyPlan requirePlan(Long uid, Long id) {
        StudyPlan plan = plans.selectOne(Wrappers.<StudyPlan>lambdaQuery()
                .eq(StudyPlan::getId, id).eq(StudyPlan::getUserId, uid));
        if (plan == null) throw notFound("没有找到这个学习计划");
        return plan;
    }

    private void recordExecution(Long uid, String type, String status, String input, String output, long started) {
        AgentExecution execution = new AgentExecution();
        execution.setUserId(uid);
        execution.setExecutionType(type);
        execution.setStatus(status);
        execution.setInputSummary(input);
        execution.setOutputSummary(output);
        execution.setDurationMs((System.nanoTime() - started) / 1_000_000);
        execution.setCreatedAt(LocalDateTime.now());
        executions.insert(execution);
    }

    private long userId(Authentication auth) {
        return (Long) auth.getPrincipal();
    }

    private int safe(Integer value) {
        return value == null ? 0 : value;
    }

    private LocalDate parseDate(String value) {
        try {
            return LocalDate.parse(value);
        } catch (Exception ex) {
            throw badRequest("日期格式应为 YYYY-MM-DD");
        }
    }

    private String blankToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private String blankDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
