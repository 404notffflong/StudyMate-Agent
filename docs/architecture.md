# 系统架构

## 服务边界

~~~text
Vue 3 浏览器 —— REST / SSE、Bearer 令牌 —— Spring Boot API
                                                ├── H2 文件数据库或 MySQL
                                                ├── PDFBox 文本解析与索引
                                                ├── SMTP 邮件提醒
                                                └── ICS 日历导出
                                                     │内部 HTTP / SSE
                                                     ▼
                                             FastAPI + LangGraph Agent
                                                     │ DeepSeek API
                                                     ▼
                                                 DeepSeek
~~~

浏览器只访问 Spring Boot。Java API 验证 Bearer 令牌并按当前用户过滤业务数据，再把必要上下文传给 Agent。Agent 不连接数据库。DeepSeek Key 只存在服务端环境或 `.env`。

## 多 Agent 工作流

1. 学习者分析节点计算任务完成率、逾期和用时偏差。
2. 规划节点请求 DeepSeek 生成结构化安排。
3. 教学复核节点再次请求 DeepSeek 检查梯度和可执行性。
4. 规则节点校验任务日期、每日时间和字段。
5. Python Agent 通过 SSE 发送真实节点事件，Java 服务转发状态并将候选保存为 DRAFT。
6. 用户确认后，Java 事务内归档旧计划并启用新版本。

DeepSeek 不可用时明确失败，不回退到本地模拟内容。

## PDF RAG 与推荐

PDFBox 在 Java 服务中校验 PDF，逐页提取文本并写入用户范围内的文档和片段表。提问时用 BM25 与中文 N-gram 搜索相关片段，只将当前用户的检索结果送给 DeepSeek 回答并返回引用页码。PDF 片段会发送给 DeepSeek；扫描件需要先 OCR。

推荐按截止紧迫度、逾期风险、优先级、任务时长适配、完成进度缺口加权打分，并返回任务理由。报告统计实际任务状态与学习记录。提醒只有 SMTP 已配置且用户主动开启才发送。日历以 ICS 文件导入，不含第三方 OAuth 或双向同步。

## 本机部署

Windows `start.ps1` 从根目录 `.env` 读取配置，启动 Vue、Spring Boot 和 FastAPI。默认 H2 数据库存于 `backend/data`。MySQL 可选。更改 `.env` 后应重启服务。
