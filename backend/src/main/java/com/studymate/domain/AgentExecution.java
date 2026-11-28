package com.studymate.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@TableName("agent_executions")
public class AgentExecution {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String executionType;
    private String status;
    private String inputSummary;
    private String outputSummary;
    private Long durationMs;
    private LocalDateTime createdAt;
}
