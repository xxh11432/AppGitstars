# GitStars 服务端仓库数据全盘重构需求开发文档

> **版本**：V1.0 评审稿  
> **日期**：2026-12-25  
> **适用对象**：产品、后端（Spring Boot）、AI 服务（FastAPI + Qdrant）、前端（Next.js）、Android 客户端、运维  
> **核对基线**：线上公开 API `https://www.gitstars.cn`（2026-12-25 实测）· 服务端源码 `xxh11432/GitStarts@main` · 客户端 `AppGitstars`（Java 17 / Room / Gson 白名单）

---

## 1. 文档背景与产品目标

### 1.1 为什么要全盘更新

GitStars 当前面向的是“可自托管的成熟开源成品选型”，但产品目标人群已明确聚焦为：**正在学习或寻找 Agent、后端开发、全栈开发方向的在校大学生与研究生**。这类用户的核心诉求是：

1. **能下载到本地跑起来、拆开读代码、改造成简历/毕设/实验项目的仓库**，而不是动辄十万星、工程庞大、只适合生产直接部署的成熟 SaaS/框架/资源合集（awesome-list、面经、书单）。
2. **紧跟 AI Coding 生态的实用 Skill 资产**（如 Claude Code `SKILL.md`、Codex Skill、MCP Server、Agent Workflow / Harness），帮助学生提高学习与开发效率。
3. **少量高信噪比的本周/本月热门风向标**，只需告诉学生“最近什么在火”，而不让巨型老牌仓库霸占主列表和 AI 检索召回池。

### 1.2 核心建设目标（North Star）

- **数据池重构**：保持生产服务器 **3,000 仓总规模预算不变**（适配 2 GB 内存档），重构为 **“可学习项目（80%）+ 热门 Skill/MCP（13.3%）+ 少量热门风向标（6.7%）”** 三池模型。
- **榜单重构**：用 **真实 Star 日快照差分** 替代当前伪周/月榜（`pushed_at` 筛选后按总星排），上线三大可学习赛道榜 + 热门 Skill 榜 + 限量本周/本月热门榜。
- **质量修根**：同步修复现网 `Categorizer` 子串误判、`TagService` 全局 slug 冲突（`C/C++/C#` 撞车）、噪声/同义词标签污染、收藏外键悬空等存量缺陷。
- **零感知切换**：基于 **Staging 影子表 + `in_catalog` 软可见性 + Qdrant 新集合切换 + Redis 键版本化** 实现全盘更新，**网页端与 Android 端全程不停机、历史收藏与对比链接零丢失、异常可秒级回滚**。

### 1.3 非目标（本期不做）

- 不改造用户登录、配额账本、短信/邮箱/GitHub OAuth 体系。
- 不对用户开放后台运营审核 UI（本期通过脚本/CLI 产出质量审计报告 + `GET /api/ops/catalog/status` 观测）。
- 不物理删除任何被 `favorites` 引用的历史仓库记录。
- 不在 2 GB 生产单机上部署第二套 MySQL / Qdrant 双活集群。

---

## 2. 现网数据与代码基线审计（实测问题清单）

2026-12-25 对 `https://www.gitstars.cn` 公开只读接口与 `GitStarts` 主分支代码核对，确认以下事实问题：

### 2.1 现网数据分布严重偏离目标人群

| 指标 | 2026-12-25 实测值 | 问题诊断 |
| --- | --- | --- |
| 总仓库数 | `3,000`（`min_stars=16`, `max_stars=570,947`） | 上限无控制，超大成熟项目与列表仓占据头部 |
| 分类分布 | 人工智能 `1,095`（36.5%）、其他 `686`（22.9%）、前端 `332`（11.1%）、后端 `236`（7.9%）、开发工具 `190`（6.3%）、DevOps `180`（6.0%）、移动 `108`、数据库 `62`（2.1%）、数据科学 `46`、安全 `35`、游戏 `30` | **AI 占比畸高且混入大量非 AI 项目**；后端仅 7.9%、全栈无独立分类 |
| 平台分布 | 其他 `2,751`（**91.7%**）、Linux `80`、Android `65`、macOS `34`、Windows `31`、iOS `24`、扩展 `14`、HarmonyOS `1` | 平台维度几乎失效 |
| 总榜 Top 15 | `build-your-own-x` (570k)、`awesome` (558k)、`public-apis` (506k)、`freeCodeCamp` (460k)、`free-programming-books` (404k)、`openclaw` (396k)、`system-design-primer` (381k)、`developer-roadmap` (374k)、`coding-interview-university` (366k)、`awesome-selfhosted` (349k) 等 | 绝大多数为**书单/合集/导航/超成熟平台**，无法下载运行做开发学习 |
| 周榜 Top 10 | 与总榜 Top 10 几乎完全一致 | **假周榜**：只要近 7 天有 push，按累计 Star 排序，永远被老牌巨兽占满 |
| 噪声/碎片标签 | `hacktoberfest` (263)、`self-hosted` (423) vs `selfhosted` (162)、`ai-agents` (149) vs `agent` (69) vs `agents` (59) vs `ai-agent` (57) | 同义标签割裂严重，干扰筛选和推荐 |
| Skill 生态 | 已有 `mattpocock/skills` (356k)、`obra/superpowers` (343k)、`affaan-m/ECC` (328k)、`mcp` topic 153 个、`claude-code` 125 个、`codex` 84 个，但与普通项目混排 | **缺少 Skill 分类与结构化识别** |
| 新晋榜混杂噪声 | 出现 `liuda30201/AI-Coding`（福利中转导航）、空描述仓库、纯知识图谱等 | 缺少代码仓与运行门槛校验 |

### 2.2 已定位的服务端代码根因

| 模块 / 文件 | 根因说明 | 本次必改 |
| --- | --- | --- |
| `SyncService.java` | `TIER_STARS_PRIMARY=5000`、`APPLICATION_TOPICS` 偏向成熟 self-hosted 成品，且 `APPLICATION_NEGATIVE_FILTERS` **排除了 `-topic:boilerplate -topic:template -topic:framework`**，恰好把学生最需要的 Starter / 全栈模板挡在门外 | **重写分层采集策略** |
| `RankService.java` | `weekly`/`monthly` 仅做 `pushed_at >= now - 7d/30d` 后 `ORDER BY stars DESC`；无历史快照表，无法计算真实增速 | **新增日快照表与差分榜单** |
| `Categorizer.java` | `lower.contains("ai")` 无词边界匹配，导致 `container`、`email`、`train`、`main`、`detail`、`chain`、`available` 等均被归入 `人工智能`（如 `free-programming-books`、`developer-roadmap` 被标为 AI，`sindresorhus/awesome`、`awesome-selfhosted` 被标为后端，`zeabur` 被标为数据库） | **改用正则词边界 + 规则权重** |
| `TagService.java` & `tags` 表 | `tags.slug` 全局唯一且未按 `type` 隔离；`Categorizer.slugify()` 把非字母数字替换为 `-` 并去尾，导致 **`C` (68)、`C++` (121)、`C#` (65) 全部撞车为 slug `c`**；且 `language=Java` 会吞掉 `topic=java` | **修正语言特例 slug + `uk_type_slug`** |
| `MetaService.java` & `RepositoryMapper.java` | `countByCategory/Language/Platform` 和 `selectTopTopics` 扫描全表无目录状态过滤 | **过滤 `in_catalog = 1` + 别名归一化** |
| `FavoriteService.java` | `list()` 和 `update()` 依赖 `repositories` 表存在对应 `id`，物理删除仓库会导致用户收藏静默消失或报错 | **采用 `in_catalog` 软下线保底** |
| `docker-compose.yml` | **单机 2 GB 内存极限配置**：MySQL `288m`（buffer pool `64M`, `max_connections=50`）、Redis `64m`（`48mb`）、Qdrant `160m`（`on_disk=true`）、Backend `400m`（`-Xmx192m`, SerialGC）、LLM `224m`、Worker `192m`、Frontend `400m`（堆上限 `256m`）、Nginx `32m` | **迁移方案必须严控内存与并发** |
| `llm-service/worker/summarize.py` | 摘要 Prompt 侧重“成熟产品评估”，缺少“本地运行难度、前置技术、学习价值、Skill 类型”维度 | **升级摘要 Prompt 与 Qdrant Payload** |

---

## 3. 目标数据体系设计（三池架构 + 量化口径）

### 3.1 总量预算与三池分配

为避免在 2 GB 服务器上放大 MySQL、Qdrant、BM25 内存和 LLM 灌库成本，首期维持 **3,000 个生效目录仓库**（`in_catalog = 1`）：

| 池标识 (`pool_type`) | 目标数量 | 占比 | 核心定位 | Star 参考区间 | 活跃窗口 | 是否建全量 README 向量 |
| --- | --- | --- | --- | --- | --- | --- |
| `learnable` | **2,400** | 80.0% | 可本地运行部署、适合阅读/二开/毕设/求职的实战项目 | `80 ~ 30,000`（甜点 `300 ~ 10,000`） | 近 365 天有 push（优先 180 天） | **是**（核心 RAG 池） |
| `skill` | **400** | 13.3% | 热门 Agent Skill、Claude Code / Codex 技能包、MCP Server、Workflow Harness | `>= 50`（不设硬上限，热门优先） | 近 180 天有 push | **是**（Skill 专属召回） |
| `trending` | **200** | 6.7% | 少量本周/本月热门项目风向标（按真实 Star 增速入选） | `>= 200` 或近 30 天创建且增速靠前 | 近 30 天有 push | **仅建摘要 chunk**（省内存与 Token） |
| `legacy`（仅 `in_catalog=0`） | 仅保留被收藏引用行 | — | 旧版下线但有用户收藏的历史仓，防止用户数据悬空 | 不限 | 不再同步更新 | **否**（切换稳定后清理） |

> **多标签复用规则（避免数据重复）**：  
> `pool_type` 为主互斥字段（用于占比统计与主库隔离）。若一个 `learnable` 或 `skill` 仓库同时进入本周/本月风向标，**不复制记录**，而是设置布尔标记 `is_hot_featured = 1` 并写入真实增速字段；风向标榜单直接汇总 `pool_type = 'trending' OR is_hot_featured = 1`。

---

### 3.2 Pool A：`learnable`（可学习项目）细化配额与准入规则

#### A1. 三大核心赛道配额（2,400 仓）

| 赛道 (`track`) | 目标量 | 主力语言配比建议 | 重点主题覆盖 |
| --- | --- | --- | --- |
| `agent`（AI Agent 与大模型应用） | **850** | Python (55%)、TypeScript (30%)、Go/Rust (15%) | ReAct/Multi-Agent 最小实现、RAG 检索增强实战、Tool Calling、Agent Memory、Prompt/Agent Eval、Workflow 编排 Demo、本地 Ollama/vLLM 应用、MCP 应用端、Coding Agent 小型原型 |
| `backend`（后端工程与架构实战） | **750** | Go (30%)、Java/Spring Boot (25%)、Python/FastAPI (20%)、Node/TS (15%)、Rust (10%) | RBAC 权限后台、短链/秒杀/IM 即时通讯/任务调度、API 网关、RPC/微服务教学项目、认证授权（OAuth/JWT）、消息队列/缓存/玩具数据库实现、可观测性小工程 |
| `fullstack`（全栈与可二开实战） | **800** | TypeScript/Next.js/React (45%)、Vue+Java/Go/Python (35%)、其他全栈 (20%) | Docker Compose 一键跑全栈、知识库/笔记/看板/博客/论坛/商城/协作面板、AI SaaS Starter Kit、前后端分离毕设/简历模板、Supabase/FastAPI/SpringBoot 全栈脚手架 |

> 注：一个项目可兼属多个赛道，使用 `track` 存主赛道（单选统计），`tracks`（JSON 数组，如 `["agent","fullstack"]`）存多赛道标签（支持筛选匹配）。

#### A2. 硬性准入与排除规则

**准入（必须同时满足）**：
1. `archived == false` 且 `disabled == false` 且 `fork == false`。
2. `pushed_at` 在最近 **365 天内**（`agent` 赛道收紧为 **180 天内**，避免过时 SDK 教程）。
3. **非空真实代码仓**：主语言非空且不在纯文档/标记语言黑名单（排除 `Markdown`, `TeX`, `Text`, `null`）；`diskUsage` 位于 `100 KB ~ 153,600 KB (150 MB)`（防空仓库及动辄数 GB 的超大单体仓库）。
4. **Star 区间过滤**：`80 <= stars <= 30,000`（仅当 `has_docker_compose == true` 或命中高质量教学白名单时，可放宽上限至 `50,000`；`80 ~ 200` 区间仅限近 180 天活跃且本地运行信号 ≥ 3 分的项目）。
5. **至少具备一项可运行/可部署证据**：依赖清单（`package.json` / `pyproject.toml` / `requirements.txt` / `go.mod` / `pom.xml` / `build.gradle*` / `Cargo.toml` / `Gemfile`）或 `Dockerfile` / `docker-compose.yml`。

**硬排除（命中任一条直接拒绝进入 `learnable`）**：
- **清单/电子书/资料/面试合集**：仓库名或 topic 匹配 `(?i)\b(awesome|awesome-list|roadmap|interview|books?|ebooks?|tutorial-list|public-apis|cheatsheet|cheat-sheet|study-notes|dotfiles|collection|curated|papers?)\b`，或描述中命中“面经 / 电子书 / 学习路线 / 合集 / 资源导航 / 公益中转 / 签到福利”。
- **超成熟巨型基础架构与大厂商业核心**：`stars > 30,000`（除白名单外），或知名巨型底层 org（如 `torvalds/linux`、`kubernetes/*`、`apache/*`、`facebook/*`、`chromium/*`、`tensorflow/*`、`pytorch/*`、`golang/go`、`rust-lang/rust`、`nodejs/node`）。
- **已闭源/仅安装包分发/纯前端静态落地页**：无源代码清单且仅 Release 二进制或纯 `HTML/CSS` 模板。
- **不再排除** `template` / `boilerplate` / `starter`（**修正旧策略错误**！只要有真实代码与本地运行步骤，Starter/Boilerplate 正是大学生最需要的脚手架），仅排除空仓库脚手架（`diskUsage < 100 KB` 或 README 无运行命令）。

#### A3. 本地可运行信号探测（GraphQL 批量零浪费）

每次采集使用 **GitHub GraphQL 批量别名查询（每批 50 仓）**，一次性获取：
- `diskUsage`、`isArchived`、`isFork`、`isTemplate`、`defaultBranchRef.name`、`latestRelease { tagName publishedAt }`
- 根目录文件列表 `object(expression: "HEAD:") { ... on Tree { entries { name type } } }`

自动解析并持久化以下布尔字段与 `local_signals` JSON：

| 信号字段 | 检测规则（根目录文件名或 README 关键词） | 权重分（满分 35） |
| --- | --- | --- |
| `has_docker_compose` | `docker-compose.yml` / `docker-compose.yaml` / `compose.yml` / `compose.yaml` | +10 |
| `has_dockerfile` | `Dockerfile` / `dockerfile` | +5 |
| `has_env_example` | `.env.example` / `.env.sample` / `.env.template` | +5 |
| `has_manifest` | `package.json` / `pyproject.toml` / `requirements.txt` / `go.mod` / `pom.xml` / `build.gradle` / `build.gradle.kts` / `Cargo.toml` | +6 |
| `has_tests` | 根目录含 `test` / `tests` / `__tests__` / `spec` / `src/test` | +4 |
| `has_readme_setup` | README 前 8KB 命中 `quick start` / `getting started` / `local development` / `installation` / `docker compose up` / `npm run dev` / `本地运行` / `快速开始` / `部署` | +5 |
| `deploy_mode`（派生枚举） | 有 compose → `docker-compose`；仅 Dockerfile → `docker`；有 web/api 框架清单 → `local-dev`；有 CLI 入口 → `local-cli`；多者兼备 → `hybrid` | 展示与筛选 |

#### A4. 可学习性评分 `learn_score`（0–100）

用于默认排序与候选质量分层（写入 `repositories.learn_score`，支持 SQL 直接索引排序）：

```text
learn_score = LocalRun(0~35) + ScopeFit(0~20) + Freshness(0~15)
            + StarSweetSpot(0~15) + DocsAndLicense(0~10) + TestBonus(0~5)
```

| 维度 | 满分 | 计算公式 / 分档 |
| --- | --- | --- |
| `LocalRun` | 35 | 见 A3 表格合计（上限 35） |
| `ScopeFit`（代码体量适中） | 20 | `diskUsage`: `1MB~30MB` → 20；`30MB~80MB` → 15；`300KB~1MB` → 14；`80MB~150MB` → 8；其余 → 3 |
| `Freshness`（近况） | 15 | `pushed_at` ≤ 30天 → 15；≤ 90天 → 12；≤ 180天 → 8；≤ 365天 → 4；> 365天 → 0 |
| `StarSweetSpot`（甜点曲线） | 15 | `500~5,000` → 15；`200~500` 或 `5,000~12,000` → 12；`12,000~20,000` → 8；`80~200` → 7；`20,000~30,000` → 4；`>30,000` → 1 |
| `DocsAndLicense` | 10 | 有 `license`（非 NOASSERTION）+4；有清晰 `description`（≥20 字符）+3；`README` 长度在 `1KB~40KB` 适中区间 +3 |
| `TestBonus`（工程规范） | 5 | `has_tests` +3；有 `Makefile` / `.github` / `.devcontainer` +2 |

> **学习难度分级 `difficulty`（规则推导，供筛选与卡片徽章）**：
> - `beginner`：`diskUsage < 10MB` 且语言单一且（`stars < 3,000` 或描述/topic 含 `starter`/`minimal`/`tutorial`/`demo`/`example`/`simple`/`toy`）且非分布式多服务。
> - `advanced`：`diskUsage > 40MB` 或命中 `distributed`/`microservice`/`kubernetes`/`compiler`/`database-engine`/`multi-agent`/`kernel`/`runtime`。
> - `intermediate`：其余默认档。

---

### 3.3 Pool B：`skill`（热门 Skill / MCP / Workflow 池，400 仓）

#### B1. 子类型枚举 `skill_kind`

| `skill_kind` | 含义 | 典型识别特征 |
| --- | --- | --- |
| `skill_pack` | 多技能合集 / 技能库（如开发、写作、研究、产品流程技能集） | 根目录含 `skills/` 且有 `SKILL.md`，或 topic 含 `agent-skills` / `claude-skills` / `codex-skills` |
| `single_skill` | 单个垂直场景 Skill（代码审查、排障、逆向、前端设计、论文检索等） | 根目录含 `SKILL.md`（或 `SKILL.md` 在一级子目录），描述含 `Claude Code skill` / `Codex skill` / `agent skill` |
| `mcp_server` | 可在本地 Claude / Cursor / Codex / Cherry Studio 挂载运行的 MCP Server | 存在 `mcp.json` / `server.json`，或 topic 含 `mcp` / `mcp-server` / `model-context-protocol`，且包含可运行服务清单 |
| `coding_harness` | AI 编程代理工作流规则 / Hooks / Subagents / Rules 套件 | 存在 `.claude-plugin/` / `.cursor/rules` / `.codex/` / `AGENTS.md` 规则包，topic 含 `claude-code` / `codex` / `cursor-rules` / `agent-workflow` |

#### B2. 准入与过滤
- `stars >= 50`、`archived == false`、`disabled == false`、`pushed_at` 在近 **180 天内**。
- 严格剔除：API 中转站/公益站导航/账号拼车/纯 Prompt 复制粘贴 txt 合集（描述命中“中转站 / 公益站 / 免费额度 / 注册福利 / 签到”等直接过滤）、无 README 或 README < 300 字符仓库。
- 允许 `skill` 池保留高星头部项目（如 `mattpocock/skills`、`obra/superpowers`、`affaan-m/ECC`），让用户在“热门 Skill 榜”看到行业标杆。

---

### 3.4 Pool C：`trending`（少量热门仓库风向标池，200 仓）

- **定位**：纯粹向学生同步“本周/本月社区什么最火”，默认榜单只展示 **本周 Top 20 / 本月 Top 30**，不挤占“探索”页的默认 `learnable` 检索池。
- **采集来源**（合规优先，避免依赖反爬破解）：
  1. **主力源（官方 API）**：基于 GitHub Search API 分两路召回：
     - 近 7 天创建的高星新仓：`created:>={now-7d} stars:>=50 archived:false`（按 `stars desc` 取 Top 100）
     - 近 30 天创建的高星新仓：`created:>={now-30d} stars:>=150 archived:false`（按 `stars desc` 取 Top 150）
     - 与现有 `learnable` / `skill` 池每日快照差分 Top 100 合并去重。
  2. **可选增强源**：可在后续评估接入公开稳定的 RSS/聚合 API（仅白名单配置，遇到限流或校验直接跳过，不降级强爬）。
- **相关性筛选**：保留 AI / Agent / 后端 / 全栈 / 开发工具 / 系统工程 / 开源新范式；过滤无关内容（如盗版资源、影视导航、纯事件营销、非技术榜单）。
- **增速计算核心**：新建快照表 `repo_star_snapshots`，按日记录真实 `stars`。

---

## 4. 真实增速榜单与分类标签修复方案

### 4.1 真实周榜 / 月榜算法（新增 `repo_star_snapshots`）

```sql
-- 每日快照（仅保留近 45 天，3,000 * 45 ≈ 13.5 万行，InnoDB 约 10 MB）
CREATE TABLE IF NOT EXISTS repo_star_snapshots (
    repo_id       BIGINT NOT NULL,
    snapshot_date DATE NOT NULL,
    stars         INT NOT NULL,
    forks         INT NOT NULL DEFAULT 0,
    open_issues   INT NOT NULL DEFAULT 0,
    PRIMARY KEY (repo_id, snapshot_date),
    KEY idx_date (snapshot_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

**每日批算逻辑**（`SnapshotJob`，每天 02:30 使用 GraphQL 50 仓/批，60 次请求完成 3,000 仓采集）：
1. 写入当日 `(repo_id, CURDATE(), stars, forks, open_issues)`（`INSERT ... ON DUPLICATE KEY UPDATE`）。
2. 回填 `repositories` 冗余字段：
   - **真实 7 日增量**：`star_delta_7d = today.stars - snapshot(today - 7d).stars`（`delta_source = 'snapshot'`）。
   - **真实 30 日增量**：`star_delta_30d = today.stars - snapshot(today - 30d).stars`（`delta_source = 'snapshot'`）。
   - **冷启动兜底（切换后前 7~30 天无对应历史快照时）**：
     - 若仓龄 `<= 90` 天：`estimated_delta_7d = ROUND(stars / GREATEST(DATEDIFF(NOW(), created_at), 1) * 7)`，标记 `delta_source = 'estimated'`。
     - 若仓龄 `> 90` 天：不强造假增量，`star_delta_7d = NULL`、`delta_source = 'pending'`，展示时退回 `heat_score` 并标明“快照累计中”。
3. 清理 `snapshot_date < CURDATE() - INTERVAL 45 DAY` 的过期行。
4. 综合热度 `velocity_score`（防止老牌高星仓仅靠微幅增长霸榜）：
   - `velocity_score = ROUND(LOG10(GREATEST(star_delta_7d, 0) + 1) * 100 * 0.7 + LOG10(GREATEST(star_delta_30d, 0) + 1) * 100 * 0.3)`。

### 4.2 `Categorizer.java` 与标签系统根治

1. **修复误分类**：
   - 将原 `lower.contains(keyword)` **全部改为词边界正则匹配** `\b(keyword)\b`（中文关键词直接匹配，英文短词 `ai`, `ml`, `go`, `ci`, `db`, `ui` 强制词边界！）。
   - **优先按 `pool_type` 与 `track` 判定**：
     - `skill` 池统一归入新分类 `Agent Skill`（或 `人工智能` 细分 `skill_kind`）；
     - `learnable` 池按权重打分（`topics` 权重 3 > `description` 权重 2 > `language` 权重 1）取最高分分类，彻底解决“描述里出现 `contain` / `email` / `main` 被判为 AI”的问题。
   - **明确扩展分类集**（贴合学生认知）：`AI Agent`、`后端开发`、`全栈开发`、`前端开发`、`Agent Skill`、`开发工具`、`DevOps`、`数据库`、`安全`、`移动开发`、`其他`。
2. **修复 `tags.slug` 冲突**：
   - `slugifyLanguage(name)` 增加显式映射表：
     - `C++` → `cpp`、`C#` → `csharp`、`F#` → `fsharp`、`Objective-C` → `objective-c`、`PLSQL` → `plsql`、`Shell` → `shell`、`Jupyter Notebook` → `jupyter-notebook`。
   - `tags` 表索引升级：新增 `UNIQUE KEY uk_type_slug (type, slug)`（并在旧 `slug` 唯一索引确认无查询依赖后再移除），彻底隔离 `category` / `language` / `topic` 命名空间（解决 `language=Java` 吞掉 `topic=java`）。
3. **Topic 同义词归一化与噪声黑名单**：
   - 配置 `topic_aliases.json`（或 DB 表）：
     - `selfhosted` → `self-hosted`
     - `ai-agent` / `agents` / `agent` → `ai-agents`
     - `golang` → `go`
     - `nextjs` → `next-js`（保留显示名 `Next.js`）
     - `nodejs` → `node-js`
     - `model-context-protocol` → `mcp`
     - `claude-skills` / `claude-code-skill` / `agent-skill` → `agent-skills`
   - 噪声黑名单（不入 `/api/meta` Top 50 展示）：`hacktoberfest`, `open-source`, `opensource`, `awesome`, `awesome-list`, `github`, `free`, `curated`, `first-timers-only`。

---

## 5. 数据库、向量库与服务改造清单

### 5.1 MySQL 增量 Schema（Online Expand，向后兼容）

> MySQL 8.0 在当前 `repositories`（约 3,000 行）上执行 `ADD COLUMN ... NULL / DEFAULT` 耗时毫秒级，零停机风险。禁止在本阶段执行 `DROP COLUMN` 或重命名既有列！

```sql
-- 1. repositories 扩列
ALTER TABLE repositories
  ADD COLUMN pool_type          VARCHAR(16)  NOT NULL DEFAULT 'learnable' COMMENT 'learnable|skill|trending',
  ADD COLUMN track              VARCHAR(24)  NULL COMMENT '主赛道：agent|backend|fullstack',
  ADD COLUMN tracks             JSON         NULL COMMENT '多赛道标签数组',
  ADD COLUMN skill_kind         VARCHAR(24)  NULL COMMENT 'skill_pack|single_skill|mcp_server|coding_harness',
  ADD COLUMN difficulty         VARCHAR(16)  NULL COMMENT 'beginner|intermediate|advanced',
  ADD COLUMN deploy_mode        VARCHAR(24)  NULL COMMENT 'docker-compose|docker|local-dev|local-cli|hybrid',
  ADD COLUMN learn_score        INT          NOT NULL DEFAULT 0 COMMENT '可学习性评分 0-100',
  ADD COLUMN is_hot_featured    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否同步登上本周/本月风向标',
  ADD COLUMN size_kb            INT          NULL COMMENT 'GitHub diskUsage (KB)',
  ADD COLUMN is_fork            TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN is_template        TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN has_docker_compose TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN has_dockerfile     TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN has_env_example    TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN has_manifest       TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN has_tests          TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN has_readme_setup   TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN local_signals      JSON         NULL COMMENT '可运行探测明细 JSON',
  ADD COLUMN star_delta_7d      INT          NULL COMMENT '7日Star增量',
  ADD COLUMN star_delta_30d     INT          NULL COMMENT '30日Star增量',
  ADD COLUMN delta_source       VARCHAR(16)  NOT NULL DEFAULT 'pending' COMMENT 'snapshot|estimated|pending',
  ADD COLUMN velocity_score     INT          NOT NULL DEFAULT 0 COMMENT '近期增速分',
  ADD COLUMN last_snapshot_date DATE         NULL,
  ADD COLUMN in_catalog         TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '1=当前生效目录 0=影子或下线保留',
  ADD COLUMN catalog_version    INT          NOT NULL DEFAULT 1 COMMENT '数据批次版本号',
  ADD COLUMN exclude_reason     VARCHAR(64)  NULL COMMENT '下线/剔除原因审计',
  ADD INDEX idx_catalog_pool_learn (in_catalog, pool_type, learn_score, id),
  ADD INDEX idx_catalog_track_learn (in_catalog, track, learn_score, id),
  ADD INDEX idx_catalog_hot_delta7 (in_catalog, is_hot_featured, star_delta_7d, id),
  ADD INDEX idx_catalog_velocity (in_catalog, velocity_score, id);

-- 2. 快照表（见 4.1）
-- 3. 批次审计表
CREATE TABLE IF NOT EXISTS catalog_batches (
    id              BIGINT PRIMARY KEY AUTO_INCREMENT,
    catalog_version INT NOT NULL UNIQUE,
    status          VARCHAR(24) NOT NULL COMMENT 'staging|auditing|shadow_loaded|active|rolled_back|failed',
    qdrant_coll     VARCHAR(64) NULL,
    total_repos     INT DEFAULT 0,
    learnable_count INT DEFAULT 0,
    skill_count     INT DEFAULT 0,
    trending_count  INT DEFAULT 0,
    report_json     MEDIUMTEXT NULL,
    started_at      DATETIME NOT NULL,
    cutover_at      DATETIME NULL,
    rolled_back_at  DATETIME NULL,
    notes           VARCHAR(500) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 4. 影子暂存表（结构克隆关键元数据，避免探索期污染 repositories 主表）
CREATE TABLE IF NOT EXISTS repo_catalog_stage (
    full_name       VARCHAR(255) PRIMARY KEY,
    catalog_version INT NOT NULL,
    pool_type       VARCHAR(16) NOT NULL,
    track           VARCHAR(24) NULL,
    tracks          JSON NULL,
    skill_kind      VARCHAR(24) NULL,
    difficulty      VARCHAR(16) NULL,
    deploy_mode     VARCHAR(24) NULL,
    learn_score     INT NOT NULL DEFAULT 0,
    is_hot_featured TINYINT(1) NOT NULL DEFAULT 0,
    raw_json        MEDIUMTEXT NOT NULL COMMENT 'GitHub 原始字段 + 探测信号 JSON',
    audit_status    VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT 'pending|approved|rejected',
    reject_reason   VARCHAR(128) NULL,
    collected_at    DATETIME NOT NULL,
    KEY idx_ver_pool (catalog_version, pool_type, audit_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 5. 旧数据回滚备份表（切换前执行一次 CREATE TABLE ... AS SELECT）
-- repositories_backup_v1 (记录切换前 full_name, in_catalog, catalog_version, category, heat_score)
```

> **tags 唯一键迁移注意**：先查旧索引名 `SHOW INDEX FROM tags`，新增 `uk_type_slug (type, slug)`，完成代码升级且修复 `C`/`C++`/`C#` slug 后，再删除旧的单列 `slug` 唯一索引。

### 5.2 Qdrant 集合与向量流水线改造

- **新集合命名**：保留现网 `repo_chunks` 不动（用于回滚）；新建 **`repo_chunks_v2`**（同维 `1024`、`BAAI/bge-m3`、Cosine、`on_disk=true`）。
- **低内存保护**：针对 `qdrant` 160m 内存限制，评估开启 `QDRANT_QUANTIZATION_ENABLED=true`（INT8 标量量化 + `rescore=true`），并对 `trending` 池（200 仓）仅写入 `repo_summary` chunk（不切全量 README 分块），将总向量数控制在旧集合同等或更低水位。
- **新增 Payload 字段与索引**（修改 `llm-service/app/clients/vector.py`）：
  - `pool_type` (`KEYWORD`)
  - `track` (`KEYWORD`)
  - `difficulty` (`KEYWORD`)
  - `skill_kind` (`KEYWORD`)
  - `has_docker_compose` (`BOOL`)
  - `learn_score` (`INTEGER`)
  - `in_catalog` (`BOOL`)
- **升级 `RepoSummarizer` Prompt**（`llm-service/worker/summarize.py`）：
  - 在原有 ≤500 字符英文摘要中，显式要求标注：
    1. 产品形态：`learning-project / starter-kit / agent-skill / mcp-server / coding-harness / trending-app`；
    2. 适合人群与学习点（例如“minimal ReAct loop for studying tool calling”或“Spring Boot RBAC + JWT + Redis reference”）；
    3. 本地运行方式与门槛（Docker Compose / local CLI / API Key 依赖）；
    4. 难度、Star/活跃度、许可证。
- **RAG 与 AI 工具适配**（`llm-service/app/tools/repo_tools.py`、`match_graph.py`）：
  - 所有语义检索默认附加 `in_catalog = true`。
  - 意图路由规则：
    - 提到“学习/练手/源码/部署到本地/毕设/简历/复现” → 默认加过滤 `pool_type = learnable`；
    - 提到“skill / SKILL.md / claude code / codex / mcp / cursor rules” → 优先加过滤 `pool_type = skill`；
    - 提到“最近火/本周热门/本月热榜” → 调用新版 `trending_weekly` / `trending_monthly` 或 `skill_hot`。
  - 缓存版本递增：切换时将 `MATCH_CACHE_VERSION` 由 `v7` 升至 `v8`，防止旧匹配缓存把下线仓库推荐给用户。

### 5.3 Backend 内部服务改造要点

- **全量查询守卫**：`RepoService.listRepos`、`RepoBm25Index.build`、`RankService.computeRank`、`RepoService.similarPool`、`MetaService.meta`、`RepositoryMapper.countBy*`、`TagMapper.selectTopTopics` **全部加上 `in_catalog = 1` 过滤**（可由配置开关 `app.catalog.filter-in-catalog=true` 控制，灰度前关闭、切流时开启）。
- **单仓详情与收藏兜底**：`RepoService.getRepo` 和 `FavoriteService.list` **不加 `in_catalog = 1` 过滤**；若仓库 `in_catalog == 0`，正常返回基础详情并附加 `inCatalog: false`、`legacyNote: "该仓库为早期历史收录，已移出当前主目录"`，保障旧链接和历史收藏永不 404！
- **BM25 热更新**：在 `RepoBm25Index` 暴露 `invalidate()`，切换事务完成后立即触发无锁双缓冲重建（3,000 行耗时 `< 200ms`）。
- **Redis Cache Key 版本化**：引入 `app.catalog.cache-prefix`（例如 `v2`），将 `meta:facets:v2` → `meta:facets:v3`、`rank:*` → `rank:v2:*`、`repo:similar:*` → `repo:similar:v2:*`，切换瞬间只需改版本号即可**零 `KEYS *` 阻塞全量刷新缓存**！
- **SyncScheduler 升级**：
  - 关闭旧的“高星基石 5000+ 无差别拉取”策略；
  - 新调度节奏（保护 GitHub Token 5,000 req/hr 配额）：
    - `snapshotJob`（每日 02:30）：GraphQL 批量刷新全库 `3,000` 仓 Star/Fork/PushedAt/Archived，写 `repo_star_snapshots` 并重算 `star_delta_7d/30d` 与 `velocity_score`；
    - `trendingRefreshJob`（每日 03:30）：拉取近 7/30 天高增速开发者新仓候选，经黑名单过滤后动态更新 `trending` 池（上限 200）及 `is_hot_featured` 标记；
    - `skillRefreshJob`（每周日 04:00）：增量发现新热门 `SKILL.md` / `mcp-server` / `coding_harness`，维持 400 仓动态优胜劣汰；
    - `learnableRefreshJob`（每周三 04:00）：按 `agent`/`backend`/`fullstack` 三轨道配额补齐新优质可学习仓，淘汰 `archived=1` 或连续 18 个月无 push 且低收藏的冷仓（软下线 `in_catalog=0`）。

---

## 6. 对外 API 契约变更设计（100% 向后兼容）

> Android 端 `RepoJson.java` 使用显式白名单解析，Web 端 TS 接口忽略多余字段。因此**所有既有接口路径保持不变、新增字段均可选**，旧版网页与旧版 App 无需强更即可无缝兼容。

### 6.1 `GET /api/meta`（向后兼容扩展）

- 既有字段 `categories`、`languages`、`topics`、`platforms`：仅统计 `in_catalog = 1`；修复 `C/C++/C#` slug 与同义/噪声 topic。
- 新增可选字段：
  - `pools`: `[{ "name": "可学习项目", "slug": "learnable", "count": 2400 }, ...]`
  - `tracks`: `[{ "name": "AI Agent", "slug": "agent", "count": 850 }, ...]`
  - `difficulties`: `beginner / intermediate / advanced`
  - `deployModes`: `docker-compose / docker / local-dev / local-cli / hybrid`
  - `skillKinds`: `skill_pack / single_skill / mcp_server / coding_harness`
  - `catalogVersion`: `2`
  - `snapshotDate`: `"2026-12-25"`

### 6.2 `GET /api/repos`（筛选与排序增强）

新增可选 Query 参数（不传时默认查 `in_catalog = 1` 且 `pool = learnable`？**兼容提示**：首期切换阶段若旧前端未加 Tab，默认查 `in_catalog = 1` 全三池、`sort=learnScore` 或 `stars`；新版前后端上线后由页面显式传 `pool=learnable`）：

| 参数 | 取值 | 说明 |
| --- | --- | --- |
| `pool` | `learnable` / `skill` / `trending` / `all` | 按池筛选 |
| `track` | `agent` / `backend` / `fullstack` | 可学习赛道筛选（匹配 `track` 或 `tracks`） |
| `difficulty` | `beginner` / `intermediate` / `advanced` | 难度筛选 |
| `deployMode` | `docker-compose` / `docker` / `local-dev` / `local-cli` / `hybrid` | 本地运行模式筛选 |
| `skillKind` | `skill_pack` / `single_skill` / `mcp_server` / `coding_harness` | Skill 子类型筛选 |
| `hasDockerCompose` | `true` / `false` | 仅看支持一键 compose 仓 |
| `minLearnScore` | `0~100` | 学习分下限 |
| `minStars` / `maxStars` | 正整数 | Star 区间筛选 |
| `sort` | 新增 `learnScore` / `starDelta7d` / `starDelta30d` / `velocity`（保留 `stars`/`forks`/`pushedAt`/`created`/`active`） | 保持追加唯一键 `id` 次排序，杜绝翻页重复/漏项 |

### 6.3 `GET /api/repos/rank`（新老榜单矩阵）

| `type` | 兼容状态 | 口径说明 | 推荐展示条数 |
| --- | --- | --- | --- |
| `total` | 保留兼容 | `in_catalog = 1` 且 `pool_type = 'learnable'`（避免巨兽霸屏）下按 `learn_score DESC, stars DESC` 或按配置保留 `stars` | 20 |
| `weekly` | 保留兼容（升级） | 优先按真实 `star_delta_7d DESC`（冷启动期回退估算/活跃，并返回 `deltaSource`） | 20 |
| `monthly` | 保留兼容（升级） | 优先按真实 `star_delta_30d DESC` | 20 |
| `active` | 保留兼容 | 按 `heat_score DESC, id DESC` | 20 |
| `new` | 保留兼容 | 近 90 天创建且 `in_catalog = 1` 按 `created_at DESC` | 20 |
| `learn_agent` | **新增** | `pool_type = 'learnable'` 且命中 `agent` 赛道，按 `learn_score DESC, velocity_score DESC, stars DESC` | 30 |
| `learn_backend` | **新增** | `pool_type = 'learnable'` 且命中 `backend` 赛道，同上 | 30 |
| `learn_fullstack` | **新增** | `pool_type = 'learnable'` 且命中 `fullstack` 赛道，同上 | 30 |
| `skill_hot` | **新增** | `pool_type = 'skill'`，按 `velocity_score DESC, stars DESC` | 20–30 |
| `trending_weekly` | **新增** | `pool_type = 'trending' OR is_hot_featured = 1`，按 `star_delta_7d DESC`（含 `deltaSource`） | **20** |
| `trending_monthly` | **新增** | `pool_type = 'trending' OR is_hot_featured = 1`，按 `star_delta_30d DESC` | **30** |

### 6.4 `GET /api/repos/rank/overview`（新增首屏聚合接口）

一次请求返回首页/移动端「精选」所需全部模块（显著降低 2 GB 服务器并发请求数，Redis 缓存 10 分钟）：

```json
{
  "catalogVersion": 2,
  "snapshotDate": "2026-12-25",
  "deltaMode": "snapshot",
  "learnAgent": [ ...6 ],
  "learnBackend": [ ...6 ],
  "learnFullstack": [ ...6 ],
  "hotSkills": [ ...10 ],
  "trendingWeekly": [ ...10 ],
  "trendingMonthly": [ ...10 ]
}
```

### 6.5 `RepoResponse` 新增可选字段

```json
{
  "poolType": "learnable",
  "track": "agent",
  "tracks": ["agent", "fullstack"],
  "skillKind": null,
  "difficulty": "beginner",
  "deployMode": "docker-compose",
  "learnScore": 86,
  "isHotFeatured": true,
  "starDelta7d": 420,
  "starDelta30d": 1580,
  "deltaSource": "snapshot",
  "sizeKb": 6420,
  "localSignals": {
    "hasDockerCompose": true,
    "hasDockerfile": true,
    "hasEnvExample": true,
    "hasManifest": true,
    "hasTests": true,
    "hasReadmeSetup": true
  },
  "inCatalog": true,
  "legacyNote": null
}
```

### 6.6 `GET /api/ops/catalog/status`（仅运维白名单）

沿用 `OPS_GITHUB_LOGINS` 权限校验，返回：`activeVersion`、`poolCounts`、`trackCounts`、`lastSnapshotDate`、`deltaCoveragePct`、`qdrantCollection`、`lastBatchStatus`、`legacyFavoritedCount`。

---

## 7. 全盘更新零停机实施方案（适配 2 GB 单机架构）

### 7.1 总体架构流程图

```mermaid
flowchart LR
  P0["Phase 0: 备份与冻结旧同步"] --> P1["Phase 1: Online DDL 扩列与建新表"]
  P1 --> P2["Phase 2: 离线或影子采集 3000 仓至 stage 表"]
  P2 --> A{"数据质量审计签字"}
  A -- 不通过 --> P2
  A -- 通过 --> P3["Phase 3: 写入影子态 in_catalog=0 (v2)"]
  P3 --> P4["Phase 4: 预建 Qdrant repo_chunks_v2 并限速灌库"]
  P4 --> P5["Phase 5: 部署兼容代码并低峰原子切换"]
  P5 --> P6["Phase 6: 冒烟验收, 观察 7 天后清理旧数据"]
  P5 -. 异常 .-> RB["秒级回滚至 v1 + repo_chunks"]
```

### 7.2 分阶段执行步骤与零影响保障

| 阶段 | 执行位置与关键动作 | 对现网网页影响 | 保护措施 / 熔断阈值 |
| --- | --- | --- | --- |
| **Phase 0**<br>备份与冻结 | 1. `mysqldump` 全量备份（尤其 `users`、`user_identities`、`favorites`、`comparisons`、`conversations`、`ideas`、`repositories`）<br>2. 记录旧集合 `repo_chunks` 点数、`.env`、`redis` RDB<br>3. `SYNC_ENABLED=false`、`WORKER_ENABLED=false` 重载后台任务（不重启 frontend/nginx） | **0 影响** | 校验备份文件可恢复；冻结防止旧 `SyncScheduler` 再次写入巨无霸 |
| **Phase 1**<br>Online DDL | 执行 5.1 增列、`repo_star_snapshots`、`catalog_batches`、`repo_catalog_stage` 及 `repositories_backup_v1` 快照表 | **近乎 0 影响**（3,000 行毫秒级） | 低峰执行；不删不改任何现有列和索引 |
| **Phase 2**<br>影子采集与清洗 | **强烈推荐在本地开发机或 CI Runner 运行 Python/Java 离线采集器**，产出 `catalog_v2.jsonl` + `audit_report.json`；审核通过后再导入服务器 `repo_catalog_stage`。若必须在服务器跑，限并发 1、限速 25 Search req/min、2000 GraphQL pts/hr | **0 影响**（离线机跑完全不占服务器 CPU/RAM） | 人工抽检 100 条（Agent/Backend/Fullstack/Skill/Trending 各 20 条），mislabel 率 `< 5%`、awesome/书单泄露率 `0%` 才放行 |
| **Phase 3**<br>ID 对齐与影子入库 | 1. 按 `full_name` 与现有 `repositories` 对齐，保留重叠仓原 `id`<br>2. 先发兼容后端代码（`filter-in-catalog=false` 时行为同旧版，但新增写逻辑安全）<br>3. 对纯新增仓以 **`in_catalog=0, catalog_version=2`** 批量限速 INSERT（**每批 50 行，间隔 200ms**） | **0 影响**（旧查询仍只暴露旧数据，但须先开启新仓隐藏或直接 `in_catalog=0`） | 监控 MySQL 连接数 `< 40`、`frontend` 5xx `< 0.5%`、宿主机可用内存 `> 150 MB` |
| **Phase 4**<br>Qdrant `v2` 灌库 | 1. 新建 `repo_chunks_v2`（1024 维 `bge-m3`，`on_disk=true`，建议开 `INT8` 量化）<br>2. **复用重叠仓未变 SHA 的已有 `repo_documents`**（省 Token 与 GitHub 额度）<br>3. 仅对新增仓分批抓 README → 翻译 → 新版摘要（`SUMMARY_BACKFILL_RPS=0.6`）→ Embedding（`batch=16`）→ 写入 `repo_chunks_v2`<br>4. 优先完成每赛道 Top 100（共 400 仓）验证 RAG，再灌满余下仓 | **极低影响**（不改动线上正在服务的 `repo_chunks`） | `ingest-worker` 独立容器限 `192m` 内存；遇到供应商 429 指数退避；磁盘余量检查 `> 2 GB` |
| **Phase 5**<br>低峰原子切换<br>（建议 03:00） | 1. 启动前验证 `repo_chunks_v2` 点数与 `stage` 仓覆盖率 ≥ 95%<br>2. 单事务切换 MySQL `in_catalog`、`catalog_version=2`、新分类/新标签/新评分<br>3. 更新环境变量：`CATALOG_FILTER_IN_CATALOG=true`、`CATALOG_CACHE_PREFIX=v2`、`QDRANT_COLLECTION=repo_chunks_v2`、`MATCH_CACHE_VERSION=v8`、`SYNC_MODE=v2`<br>4. 依次滚动重启 `backend`（`healthcheck` 通过后）→ `llm-service`（`healthcheck` 通过后）→ 触发 `RepoBm25Index.invalidate()`<br>5. Nginx `proxy_next_upstream` 容忍短闪断，frontend/mysql/redis 全程不重启 | **浏览极短暂波动 < 5~15 秒**，AI 请求短窗内避开凌晨 03:00 | 若任意健康检查失败或 5xx > 1%，立即执行 7.3 回滚 |
| **Phase 6**<br>观察与收尾 | 1. 执行自动化冒烟测试（见第 9 节 D01–D16）<br>2. 保持旧 `repo_chunks` 与 `repositories_backup_v1` **7 天热备期**<br>3. 第 7 天复核无异常后：清理无收藏引用的 `in_catalog=0` 行冗余 `repo_documents` / `repo_tags`、删除旧 `repo_chunks` 集合、移除旧 `tags.slug` 单列唯一索引、恢复 `SYNC_ENABLED=true`（新版调度） | **0 影响** | 保留 `favorites` 引用的所有 `legacy` 行永不物理删除 |

> **Qdrant 切换避坑说明**：Qdrant 不支持物理集合与同名 Alias 并存。因此本期切换直接把 `QDRANT_COLLECTION` 从 `repo_chunks` 切到 `repo_chunks_v2`（无需先删旧集合，回滚只需改回变量重启 `llm-service`）；后续 V3 再使用 `repo_chunks_active` Alias 模式。

### 7.3 秒级回滚预案（保留 7 天）

1. **MySQL 恢复**：依据 `repositories_backup_v1` 单事务还原 `in_catalog`、`catalog_version`、`category`、`heat_score`，并将本次纯新增行（`catalog_version = 2` 且不在备份表内）置 `in_catalog = 0`。
2. **Qdrant 与缓存恢复**：`.env` 改回 `QDRANT_COLLECTION=repo_chunks`、`CATALOG_CACHE_PREFIX=v1`、`MATCH_CACHE_VERSION=v7`，滚动重启 `backend` 和 `llm-service`。
3. **验证**：访问 `/api/meta`、`/api/repos/rank?type=total`、`/ai/health` 确认恢复至原基线。

### 7.4 资源与 API 成本预估

| 资源项 | 计算口径 | 预估消耗 / 周期 |
| --- | --- | --- |
| GitHub Search API | 约 40–60 组发现查询（每组 1–3 页） | ~120 次请求（按 25 req/min 约 **5 分钟**） |
| GitHub GraphQL API | 3,000 仓 ÷ 50 仓/批（含根目录文件树 + Release + DiskUsage） | **60 次请求**（消耗 ~60–120 点 / 5,000 小时额度） |
| GitHub README REST | 假设旧库重叠 800~1,200 仓且 SHA 未变可复用；仅新增约 1,800~2,200 仓 | ~2,000 次请求（1 小时额度内安全完成） |
| LLM 摘要生成 | ~2,000 新仓 ×（~1,200 input + ~200 output tokens） | **~2.8M tokens**；按 `0.6 rps` 串行约 **55 分钟** |
| LLM 英文翻译 | 仅针对非英文/混排 README（预计约 25%~35%，即 ~600 仓） | ~1.5M tokens（受现有 `README_TRANSLATE_PAGE_SIZE` 限流保护） |
| Embedding (`bge-m3`) | ~2,000 新仓 × 平均 ~6 chunks（`trending` 仅 1 chunk） | ~1.2 万 chunks（`batch=16` 约 750 次 API 调用，20~30 分钟） |
| MySQL 磁盘增量 | `repo_star_snapshots` 45 天约 10 MB + 扩列/暂存表约 25 MB | **< 40 MB** |
| Qdrant 磁盘/内存 | 新旧双集合并存 7 天期间注意磁盘预留；单集合 INT8 量化后约 80~120 MB | 切换前确认宿主机剩余磁盘 `>= 3 GB` |

---

## 8. 前后端与 AI 服务适配清单

### 8.1 Web 端（Next.js `GitStarts/frontend`）

- **P0（随 Phase 5 同步上线）**：
  - 首页 `app/page.tsx`：移除旧的“总星标 Top 9”展示，替换为 **「可学习精选（Agent / 后端 / 全栈）+ 热门 Skill + 本周风向标（少量）」**（调用 `fetchRankOverview`）。
  - 榜单页 `app/rank/page.tsx`：Tab 重构为：`Agent 可学` / `后端可学` / `全栈可学` / `热门 Skill` / `本周热榜 (Top 20)` / `本月热榜 (Top 30)`；对 `deltaSource='estimated'` 显示“估算”小角标与口径提示，对 `'pending'` 显示“快照累计中”。
  - 卡片组件：新增难度徽章（`入门/进阶/深入`）、本地运行徽章（`Docker Compose` / `本地运行`）与 7 日增速胶囊（`+420/周`）。
  - 旧收藏页 `/me/favorites`：对 `inCatalog === false` 显示“历史收录”浅灰标记，保留备注编辑与取消收藏功能。
- **P1（切换后 1~2 周迭代）**：
  - 探索页 `/repos` 增加 `池类型 / 赛道 / 难度 / 部署方式 / 仅看 Docker Compose` 筛选条件。
  - 详情页增加“本地运行准备清单”（展示 `localSignals` 检测结果）与“学习建议”。

### 8.2 Android 端（`AppGitstars`，对齐 `docs/frontend/README.md` V2 规范）

- **P0（无需发版即可兼容）**：
  - 既有 `RepoJson.java` 白名单安全忽略新增字段，老包可直接消费新数据。
- **P1（发版升级）**：
  - 扩展 `Repo.java`、`RepoJson.java` 解析 `poolType`、`track`、`difficulty`、`deployMode`、`learnScore`、`skillKind`、`starDelta7d`、`deltaSource`、`localSignals`、`inCatalog`。
  - 对齐 V2 设计稿 4 栏中的「精选」分段标签：`Agent / 后端 / 全栈 / Skill / 热榜`。
  - 对齐「搜索」2 列 Bento 场景入口（如“Docker 一键跑”、“入门 Agent”、“Java/Go 后端”、“热门 MCP/Skill”）。
  - `ExploreQuery` 增加对应筛选参数并同步升级 `PublicCache` Room Schema（保留迁移测试）。

---

## 9. 验收标准矩阵（D01–D16）

| 编号 | 验收维度 | 通过标准 |
| --- | --- | --- |
| D01 | 池配比准确性 | `in_catalog=1` 总量 `2,800 ~ 3,200`；`learnable` 约 2,400（各赛道 700~950）、`skill` 约 350~450、`trending` ≤ 200 |
| D02 | 学习池纯净度 | 随机抽样 100 条 `learnable`：awesome/书单/面经/导航/公益中转泄露率 **0%**；`stars > 50,000` 占比 **0%**；`has_manifest` 或 `has_docker*` 覆盖率 **100%** |
| D03 | 分类准确率 | 随机抽样 100 条人工复核分类与赛道，错标率 **`< 5%`**；`free-programming-books`、`developer-roadmap`、`coding-interview-university` 不再出现在主库或 AI 误标中 |
| D04 | Slug 唯一性 | `/api/meta` 中 `C`、`C++`、`C#` 具有三个不同 slug（`c`/`cpp`/`csharp`）；`language=Java` 与 `topic=java` 互不吞并 |
| D05 | 标签治理 | `/api/meta` Top 50 无 `hacktoberfest`、无同时出现 `self-hosted` 与 `selfhosted`、无 `agent/agents/ai-agent/ai-agents` 碎片 |
| D06 | Skill 池有效性 | 随机抽样 50 条 `skill`：100% 匹配 `skill_pack`/`single_skill`/`mcp_server`/`coding_harness` 之一，无广告导航仓 |
| D07 | 风向标克制性与真实性 | `trending_weekly` ≤ 20、`trending_monthly` ≤ 30；首日明确标注 `deltaSource`，运行满 7 天后 `deltaSource='snapshot'` 覆盖率 ≥ **95%** |
| D08 | 本地可运行信号 | 随机抽样 30 个标记 `has_docker_compose=true` 的仓库，GitHub 实际根目录 100% 存在 compose 文件 |
| D09 | 翻页稳定性 | `/api/repos` 在 `sort=learnScore` / `starDelta7d` 同分场景下连续翻 10 页无重复、无漏项 |
| D10 | 历史收藏完整性 | 切换前后测试账号全部旧 `favorites`（含下线仓）**100%** 可查可编辑可删；旧分享对比链接 `/compare/s/{token}` **100%** 可访问 |
| D11 | 零停机 SLO | Phase 0–4 期间 Web/App `5xx < 0.1%`；Phase 5 切换窗口 `5xx < 0.5%`，无连续 > 30s 不可用，无容器 OOM 重启 |
| D12 | 2 GB 内存健康度 | 全程监控 MySQL/Redis/Qdrant/Backend/LLM/Worker/Frontend 峰值内存均低于各自 `mem_limit`，宿主机 Swap 不持续飙升 |
| D13 | Qdrant 召回质量 | 构造 20 题学生基准集（含 8 道 Agent/RAG、6 道后端/全栈、6 道 Skill/MCP），Top 5 命中相关可学/Skill 仓比例 ≥ **85%**，且不推荐 `in_catalog=0` 仓 |
| D14 | AI 缓存隔离 | 切换后提交与旧测试相同的 `/ai/match` 请求，不返回旧缓存里的已下线巨型仓 |
| D15 | 回滚演练 | 在预发布/测试环境实测一次 7.3 回滚流程，耗时 `< 2 分钟` 且数据与集合完整恢复 |
| D16 | 端到端兼容性 | 切换后旧版 Android Debug/Release 包（不改代码）仍能正常加载榜单、搜索、详情、收藏 |

---

## 10. 风险与应对清单

| 风险 | 概率 | 影响 | 缓解策略 |
| --- | --- | --- | --- |
| 2 GB 服务器灌库期 OOM / Swap 卡死网页 | 高 | 高 | **离线机跑 Phase 2 采集**；`ingest-worker` 限速 + `192m` 上限；Qdrant 开 INT8 量化；实时盯 `docker stats` |
| GitHub Token 配额耗尽影响线上 README 摘要 | 中 | 中 | 后台任务单独立预算上限（≤ 2,500 req/hr），复用重叠仓未变 SHA 的已有文档，GraphQL 批量拉文件树省 10 倍请求 |
| LLM 摘要 API 限流（429）或超时拖长灌库 | 高 | 低 | 串行 `0.6 rps` + 指数退避；先灌每赛道 Top 100 优先可用，其余分 2~3 天后台补齐，不影响切流 |
| 旧 `tags.slug` 约束与新语言 slug 冲突 | 中 | 中 | 先上 `uk_type_slug` 与代码映射，全库回填后再删旧单列索引 |
| 冷启动前 7 天无真实周增/月增快照 | 确定 | 低 | 使用 `deltaSource="estimated"/"pending"` 显式区分并如实告知前端文案，绝不伪造“真实周增” |
| 过滤过严导致某细分赛道（如 Java 后端）凑不够目标量 | 中 | 低 | 配额弹性区间 `700~950`；预置分阶段放宽阈值（先放宽 `stars >= 50` 且 `pushed <= 540d`，绝不放宽“非资料合集”底线） |
| 误将成熟高星好学习项目（如 `tinygrad`、`mini-sglang`）截断 | 低 | 中 | 维护轻量手工白名单 `curated_whitelist.json`，白名单仓绕过 `max_stars` 上限但仍走质量校验 |

---

## 11. 排期计划（WBS · 约 4~6 周）

| 周次 | 阶段 | 核心交付 | 负责人角色 |
| --- | --- | --- | --- |
| **第 1 周** | 方案定稿 + DDL + 离线采集器 | 确认第 12 节待拍板项；完成 Phase 0 备份脚本、Phase 1 Online DDL；开发并调试三池采集器、GraphQL 文件树探测器、分类/Tag 修复器 | 后端 + 数据脚本 |
| **第 2 周** | 影子采集与质量审计 | 跑完 3,000 仓候选至 `stage` 表；人工抽检 100 条 + 调优黑/白名单与评分权重；完成 `repo_star_snapshots` 首日采集上线（**提前攒真实快照！**） | 数据 + 产品 |
| **第 3 周** | 后端 API 扩展 + 兼容发版 | 改造 `RankService`/`RepoService`/`MetaService`/`RepoBm25Index`/`Categorizer`/`TagService`；完成 D04/D05/D09/D10 单测；部署兼容版（默认不切流） | 后端 |
| **第 4 周** | AI 摘要升级 + Qdrant `v2` 灌库 | 升级 `summarize.py` 与 `vector.py`；创建 `repo_chunks_v2`；复用重叠仓文档，分批灌完 2,800 仓；完成 20 题 RAG 评测（D13） | AI / LLM 服务 |
| **第 5 周** | 前端适配 + 低峰原子切换 | 完成 Web 首页/榜单/卡片改造并在预发布联调；凌晨 03:00 执行 Phase 5 原子切换 + 全套冒烟测试（D01–D16） | 前端 + 后端 + 运维 |
| **第 6 周** | 观察收尾 + Android V2 接入 | 观察 7 天后清理旧集合与无引用文档、开启新版周期同步；Android 端按排期接入 P1 新筛选与徽章 | 全端 |

> **关键提效技巧**：**第 2 周就把 `repo_star_snapshots` 快照表和每日采集跑起来！** 这样等第 5 周正式切换时，已经攒够了 **14~21 天真实 Star 快照数据**，上线第一天就能直接给出真实的本周/本月热榜！

---

## 12. 实施前待确认决策项（请产品拍板）

1. **总量与三池配比**：是否采用 **`2,400` 可学习 + `400` Skill/MCP + `200` 热门风向标（共 3,000 仓）**？若服务器计划升级到 4 GB 内存，可扩至 `5,000` 仓。
2. **可学习池 Star 上限**：默认 `80 ~ 30,000`（带 compose 可放宽到 `50,000`），是否符合你对“不要太成熟已发布项目”的体感？需要再压到 `15,000` 还是 `20,000` 吗？
3. **三条学习赛道权重**：`agent 850 / backend 750 / fullstack 800` 是否需要向某个方向倾斜（例如 Java/Go 后端更重或 AI Agent 更重）？
4. **冷门下线旧仓保留期**：无用户收藏引用的下线旧仓，切换稳定后 **7 天** 还是 **30 天** 再清理其文档与向量？
5. **Phase 2 初始采集位置**：是否同意在 **你的本地开发机 / CI** 跑首次离线采集与报告审查，再导入生产服务器（最稳妥、对线上零压力）？
6. **风向标来源策略**：首期是否仅使用 **GitHub 官方 Search API + 每日快照差分**（最合规稳定），暂不引入第三方 Trending 爬虫？
7. **热门 Skill 范围**：除 Claude Code `SKILL.md` / Codex Skill / MCP Server 外，是否一并收录 Cursor Rules / Dify Workflow / Coze Plugin 等相关仓库？
