# API 接口说明

业务接口使用 JSON。除健康检查、注册和登录外，需要 `Authorization: Bearer {token}`。错误响应包含可读的 `message`。

## 账号、目标与任务

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | /api/auth/register | 注册并登录 |
| POST | /api/auth/login | 登录 |
| GET | /api/auth/me | 获取当前账号 |
| POST | /api/auth/logout | 退出 |
| GET / POST | /api/goals | 查询 / 创建目标 |
| PUT / DELETE | /api/goals/{id} | 修改 / 归档目标 |
| GET | /api/plans | 查询计划版本 |
| GET | /api/plans/{id} | 查询计划和任务 |
| POST | /api/plans/{id}/confirm | 确认并启用草案 |
| GET | /api/tasks/today | 查询今天任务 |
| GET | /api/tasks | 查询活动计划任务，可用 from、to、goalId、status 筛选 |
| PUT | /api/tasks/{id}/status | 更新状态和实际时长 |
| GET / POST | /api/study-records | 查询 / 新增学习记录 |
| GET | /api/statistics/overview | 概览与周统计 |

## Agent 与资料库

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| POST | /api/agent/plans/generate/stream | 生成计划并实时接收 Agent 节点状态 |
| POST | /api/agent/plans/adjust/stream | 动态调整并实时接收节点状态 |
| GET / POST | /api/agent/chat | 查询 / 发送学习助手对话 |
| POST | /api/agent/chat/stream | SSE 对话状态和最终回复 |
| GET | /api/agent/executions | 最近执行记录 |
| GET | /api/agent/status | DeepSeek 配置状态和模型名，不返回密钥 |
| POST | /api/knowledge/documents | multipart/form-data 上传 PDF |
| GET | /api/knowledge/documents | 当前用户资料列表 |
| DELETE | /api/knowledge/documents/{id} | 删除资料及索引 |
| POST | /api/knowledge/ask | 检索资料并请求 DeepSeek 回答 |
| GET | /api/recommendations | 多因子学习推荐及节奏信号 |
| GET | /api/reports/weekly | 生成周报告数据 |
| GET / PUT | /api/settings | 查询 / 更新提醒和每日学习总量设置 |
| GET | /api/calendar/export.ics | 导出当前计划 ICS 文件 |

## 常用请求体

生成计划：`{ "goalId": 1 }`

任务状态：`{ "status": "DONE", "actualMinutes": 60 }`

知识库提问：`{ "question": "解释这份资料中的核心定义" }`

设置：`{ "dailyBudgetMinutes": 180, "dailyTaskLimit": 5, "reminderEnabled": false, "reminderEmail": "", "reminderTime": "08:00" }`

## Agent 服务

FastAPI 独立提供 `GET /health`、`POST /plan/generate/stream`、`POST /plan/adjust/stream`、`POST /chat`、`POST /rag/answer`、`POST /recommend` 和 `POST /analyze`。Agent 只处理 Java 传来的当前账号所需数据，不直接访问数据库。
