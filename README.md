# StudyMate Agent

**[打开 StudyMate 在线学习工作台](http://39.107.50.254/)**

StudyMate 是一个开源 AI 学习工作台，帮助你管理学习目标、安排任务和复盘进度。

## 在线使用

直接打开上方链接即可在浏览器使用，无需下载、安装或配置。注册一个账号就能使用完整的计划、任务、助手、知识库与复盘功能。

## 完整项目功能

- **学习计划**：根据目标、期限和已有任务生成或调整计划，给其他进行中的目标预留时间。调整可逐项对比和确认。
- **学习任务**：在总周视图查看多个目标的安排，勾选小任务，用番茄钟记录专注时间。
- **学习助手**：结合当前目标和进度答疑，支持附件和可管理的长期记忆。
- **资料知识库**：对可检索的 PDF 提问，查看回答引用的文档和页码。
- **复盘与协作**：查看个人周报和下一步建议，加入学习小组共享消息和资料。支持日历导出和可选邮件提醒。

计划生成由 LangGraph 串联学习进度分析、模型规划、教学复核和规则校验。日期、单目标时长、跨目标总时长和任务数量由程序校验。

## 一起开发

想一起参与开发，先拿到源码在本地跑起来：

1. 在仓库页面点 **Code → Download ZIP** 下载源码压缩包；也可以从 [GitHub Releases](https://github.com/404notffflong/StudyMate-Agent/releases) 下载 `Source code (zip)` / `Source code (tar.gz)`。
2. 或者直接克隆仓库：

```bash
git clone https://github.com/404notffflong/StudyMate-Agent.git
```

3. 按下面的「本地运行」步骤启动项目，改好代码后提交 Pull Request，或联系仓库维护者合并你的改动。

## 本地运行（仅面向一起开发的开发者）

> 以下步骤仅面向想在本机跑代码、参与开发的开发者；这里出现的 `localhost` 是开发者自己电脑上的地址，与线上公网地址无关。普通用户直接访问上方公网链接即可，无需阅读本部分。

需要 **JDK 25、Python 3.11+、Node.js 22.18+**。在下载或克隆后的项目根目录打开 PowerShell。
运行 AI 功能时请使用自己的模型 API Key。

### 1. 配置自己的 DeepSeek 密钥

```powershell
Copy-Item .env.example .env
notepad.exe .env
```

已有 `.env` 时直接编辑，避免覆盖本地配置。把自己从模型服务商取得的密钥填到下面这一项，并确认 `DEEPSEEK_MODEL` 是该账号可调用的模型 ID。

```dotenv
DEEPSEEK_API_KEY=
```

也可以先启动并注册，在侧边栏底部的 **账户菜单 → 设置 → AI 模型** 中添加并选择自己的模型。未配置模型时，可以使用账号、目标管理和已有任务等功能。AI 计划、助手对话和资料问答需要可用的模型配置。调用外部模型时，相关对话、学习上下文或检索到的资料片段会发送到所配置的服务商。

### 2. 启动项目

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\start.ps1
```

首次运行会安装依赖，并在需要时下载 Maven。出现 `StudyMate Agent is ready` 后，打开 [http://localhost:5173](http://localhost:5173) 并注册本地账号。默认使用 H2，本地数据保存在 `backend/data/`。

停止所有本地服务：

```powershell
.\stop.ps1
```

### 3. 生成第一份计划

在 **学习目标** 中新建目标并生成计划。可以在 **提醒与日历 → 每天的学习总量** 设置所有目标合计的分钟数和任务数。进入 **学习计划 → 总周视图**，即可查看所有已启用计划的安排。

## 项目结构

| 目录 | 用途 |
| --- | --- |
| `frontend/` | Vue 3、Element Plus、Pinia 和 Vue Router |
| `backend/` | Spring Boot、Spring Security、MyBatis-Plus 和业务 API |
| `agent-service/` | FastAPI、LangGraph 和模型调用 |
| `database/` | MySQL 初始化脚本 |
| `docs/` | 需求、架构、数据模型和接口文档 |

本地开发时，前端用 `5173`、Java API 用 `8080`、Python Agent 用 `8001`。可参考 [系统架构](docs/architecture.md)、[接口说明](docs/api-documentation.md) 和 [数据模型](docs/database-design.md)。

## 可选配置

- **部署配置**：仓库提供 Docker Compose 和 `.env.production.example`。部署前填写自己的 `DB_PASSWORD`、`MYSQL_ROOT_PASSWORD`、模型密钥和站点地址。Docker Compose 要求两个数据库密码均非空。已有 MySQL 数据卷沿用初始化时的账户密码，如果需要更换，请先在数据库内修改密码。
- **邮件提醒**：在 `.env` 填写 SMTP 配置并重启，在提醒设置中填写收件地址后开启。
- **知识库**：单份可检索 PDF 最大 20 MB、最多 300 页。扫描版需先做 OCR。

## 发布前检查

`.env.example` 和 `.env.production.example` 是配置模板，API Key 字段应保持空白。真实凭据放在本地 `.env`，通过网页保存的模型配置可能存放在本地数据库中。发布时只提交源码和模板，排除 `backend/data/`、`.run/` 以及本地日志。Git 忽略规则对已跟踪的文件和旧提交不生效，打包整个目录也不会自动使用这些规则。

首次提交前检查 `git status --short` 和 `git diff --cached --stat`，再确认暂存区没有凭据或个人数据。若真实密钥曾经进入提交或公开分享，应到服务商后台撤销旧密钥并生成新的密钥。

## 许可证

项目源码采用 [MIT 许可证](LICENSE)。
