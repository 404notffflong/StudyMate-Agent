package com.studymate.domain;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@TableName("custom_models")
public class CustomModel {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String name;
    private String provider;
    private String baseUrl;
    private String model;
    private String apiKey;
    private String protocol;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
