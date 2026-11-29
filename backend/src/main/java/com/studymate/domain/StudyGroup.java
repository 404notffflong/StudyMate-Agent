package com.studymate.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@TableName("study_groups")
public class StudyGroup {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Boolean publicJoin;
    private Integer memberLimit;
    private String name;
    private Long ownerId;
    private String inviteCode;
    private LocalDateTime createdAt;
}
