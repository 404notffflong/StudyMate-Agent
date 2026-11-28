# 数据模型

| 表 | 用途 | 用户隔离关键字段 |
| --- | --- | --- |
| users | 账号、密码哈希与显示名 | id |
| study_goals | 学习方向、周期和时间限制 | user_id |
| study_plans | 计划版本、状态、摘要与生成来源 | user_id、goal_id |
| study_tasks | 日期化任务、时长、优先级和状态 | user_id、goal_id、plan_id |
| study_records | 实际学习时长和备注 | user_id、task_id |
| conversations | 每个用户的助手会话 | user_id |
| chat_messages | 按角色保存的对话消息 | user_id、conversation_id |
| agent_executions | 规划/调整类型、结果和耗时 | user_id |

## 状态

- 目标：ACTIVE、ARCHIVED。
- 计划：DRAFT、ACTIVE、ARCHIVED。同一目标只应有一个 ACTIVE 计划。
- 任务：TODO、IN_PROGRESS、DONE、SKIPPED。
- Agent 执行：COMPLETED。

## 持久化规则

本机默认 H2 文件模式，数据库文件位于 backend/data。MySQL 表结构由 database/schema.sql 提供，服务启动时也会幂等创建表。密码字段保存 BCrypt 哈希。所有涉及业务数据的读取与修改都同时按 user_id 和实体 ID 过滤；数据库不把对话内容发送给模型，除非配置 DeepSeek 并主动使用助手。

计划切换在一个数据库事务中完成：旧活动版本归档，新版本启用。调整草案本身不改变活动版本。
