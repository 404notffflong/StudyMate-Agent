package com.studymate.domain;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@TableName("user_settings")
public class UserSetting {
    @TableId
    private Long userId;
    private String theme;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Long modelId;
    private LocalDateTime updatedAt;
}
