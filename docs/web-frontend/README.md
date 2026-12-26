# GitStars Web 端 UI 重设计规范（V1 · Warm Paper & Carbon Ink）

> **设计方向**：暖纸编辑 × 炭墨工具（与 App 端 V3 视觉体系跨端统一，桌面端大幅做减法）  
> **交付日期**：2026-12-26  
> **状态**：独立高保真可交互原型已定稿，暂未改动 `D:\Documents\Java\GitStars\frontend` 工程源码

## 文件夹内容

| 文件 | 说明 |
| --- | --- |
| [index.html](./index.html) | 离线可直接打开的完整 Web 可交互原型（无外部 CDN、无 `100vh` 锁定；内置浅/深双色、`1440 / 1280 / 900 / 390` 视口切换、常规/骨架/空状态/额度已满、游客/已登录态、`⌘K` 搜索面板与全套业务抽屉） |
| [tokens.css](./tokens.css) | 独立 CSS Design Tokens（暖纸浅色 / 黑曜深色变量、字阶、圆角、细线与克制阴影，可 1:1 映射回 `globals.css`） |
| [README.md](./README.md) | 本文档：去 AI 味重构清单、导航收敛表、色彩对比度验证、页面要点与 Next.js 工程落地映射 |

---

## 一、「去 AI 味」核心重构清单

对比现有 `D:\Documents\Java\GitStars\frontend`，重点清除了以下典型模板化/AI 生成痕迹：

| 维度 | 现有 Web 端 | V1 新设计 |
| --- | --- | --- |
| 导航编号与装饰 | `00 首页 · 01 AI 对话 … 05 深度对比` + 黑方块选中态 + `Ledger` 副标 | 精简为 5 项纯文字（`发现 / 仓库 / 榜单 / 对话 / 对比`）+ `1.5px` 底线指示；`语义匹配` 收拢入对话工作台模式切换 |
| 英文斜杠眉题 | `00 / Overview`、`Facts / 事实`、`Ask / 描述你的需求`、`Try / 示例`、`Exhibit 01`、`Sample` | 全部移除，标题本身直接承担信息层级 |
| 纹理与硬阴影 | 点阵背景 `bg-dots-soft`、`hairline-grid`、硬偏移阴影 `shadow-hard`（`2px 2px 0`） | 暖纸纯底面 `#F8F6F1` / 黑曜 `#0C0C0E` + `1px` 低对比细线 + 极克制环境阴影 |
| 配色倾向 | 默认 IDE 亮蓝 `#2563EB` + 荧光黄高亮线 `.marker` | 炭墨主操作色 `#171614` / `#F2F0EB` + 极少量星标金点缀（占比 < 5%，用于星标、增量与差异标识） |
| 首页信息密度 | 左文右放 `Exhibit 01` 示例装饰卡 + 底部重复 `Flow 01–04` 框 | 左侧清爽标题 + 单一自然语言/搜仓复合输入条 + 真实精选列表、Skill 网格与趋势数据表 |
| 容器嵌套 | 大量 `rounded-xl border bg-card` 嵌套 `border`（卡片套卡片） | 用留白和 `1px` 底部分割线组织列表、筛选轨、详情事实栏与资产概览，仅必要交互块保留表面容器 |
| 辅助文案与徽章 | 过多大写等宽标签、`How to use` / `How to read` 占位侧栏 | 改为单行短提示与清晰的表格/详情结构，让开源项目数据本身成为主角 |

---

## 二、信息架构与导航收敛（零路由丢失）

顶栏从 6 项带编号入口收敛为 **5 项纯文字入口**，同时保留全部既有 Next.js 路由与 Catalog V2 能力：

```text
顶栏（56px）
├─ 发现       → /                  （复合输入：问 AI / 搜仓库；可学习精选、Skill、本周增速表、分类索引）
├─ 仓库       → /repos             （无边框筛选轨 + 卡片/列表切换 + Catalog V2 全维筛选）
│   └─ 详情   → /repos/[...name]   （README 摘要、本地运行准备清单、7D 趋势线、事实栏、相似项目）
├─ 榜单       → /rank              （Agent / 后端 / 全栈可学、热门 Skill、周/月热榜 + 语言筛选）
├─ 对话       → /chat & /match     （工作台顶栏分段切换：「对话」|「需求匹配」，零路由丢失）
└─ 对比       → /compare           （2–4 仓 8 维矩阵、只看差异、证据抽屉、导出 Markdown、只读分享）

右侧工具栏：搜索（⌘K） · 浅深切换 · 登录 / 个人菜单（/me 概览·收藏·对比·会话·想法·账号设置、/ops 成本看板）
全局悬浮层：悬浮对比坞（仅当 basket.length > 0 且不在对比页时出现）
```

---

## 三、色彩体系与实测对比度

完整变量见 [tokens.css](./tokens.css)。以下主要前景色/背景色对比度由脚本按 WCAG 2.1 相对亮度公式实测：

| Token | 暖纸浅色 | 黑曜深色 | 用途 |
| --- | --- | --- | --- |
| `--gs-canvas` | `#F8F6F1` | `#0C0C0E` | 页面主底面 |
| `--gs-surface` | `#FFFFFF` | `#141417` | 输入框、卡片、弹层、对比矩阵表 |
| `--gs-surface-muted` | `#F2EFE9` | `#1B1B1F` | 轻微底色、用户消息泡、代码/引用块 |
| `--gs-ink` | `#171614` | `#F2F0EB` | 标题、正文、主名称 |
| `--gs-ink-secondary` | `#524E48` | `#ACA89F` | 摘要、次级说明 |
| `--gs-ink-muted` | `#6C675E` | `#8C8981` | 辅助元信息、时间戳、表头 |
| `--gs-primary` / `--gs-primary-ink` | `#171614` / `#FAF9F6` | `#F2F0EB` / `#111113` | 主按钮、选中筹码、悬浮对比坞 |
| `--gs-gold-text` / `--gs-gold-bg` | `#855600` / `#FCF5E3` | `#F2C96B` / `#2A2110` | Star 增量、推荐标、对比差异行提示 |
| `--gs-ok` / `--gs-ok-bg` | `#135E46` / `#EAF3EE` | `#5BD4A5` / `#0F261E` | 条件满足、已检测到、已绑定 |
| `--gs-warn` / `--gs-warn-bg` | `#8A5400` / `#FAF2E0` | `#F0C060` / `#2B2110` | 额度提醒、估算提示 |
| `--gs-err` / `--gs-err-bg` | `#9E2B2B` / `#FAEEEE` | `#F28B82` / `#2E1717` | 条件未满足、危险操作、错误态 |

---

## 四、落地到 `D:\Documents\Java\GitStars\frontend` 的映射建议

确认视觉方向后，按以下最小范围增量替换即可，无需改动后端接口、SSE 契约或 `lib/*` 业务逻辑：

1. **主题与令牌**：用 `tokens.css` 的暖纸/黑曜色板替换 `app/globals.css` 中的 `:root` / `.dark` HSL 变量；移除 `.bg-dots`、`.bg-dots-soft`、`.hairline-grid`、`.marker` 及 `tailwind.config.ts` 的 `shadow-hard`。
2. **导航与外壳**：重构 `components/Navbar.tsx`、`components/nav-links.tsx`、`components/app-shell.tsx`（去编号、底线选中态、精简页脚）。
3. **首页**：精简 `app/page.tsx`、`components/ChatLauncher.tsx`（支持 `问 AI / 搜仓库` 双模）、移除 `components/sample-dossier.tsx` 与底部 `FLOW` 四格框，将 `learn_*` 改造成无外框三列索引、`trending_weekly` 改为细线数据表。
4. **列表与榜单**：将 `components/FilterBar.tsx` 改为无外框左侧筛选轨；重构 `components/repo-card.tsx` 与 `components/rank-row.tsx`（减少边框与嵌套圆角，统一 `tabular-nums`）。
5. **工作台与对比**：在 `components/chat/ChatWorkspace.tsx` 与 `app/match/page.tsx` 顶栏增加 `对话 | 需求匹配` 分段切换（保留 `/chat` 与 `/match` 双路由）；清理 `components/compare/CompareMatrix.tsx` 与 `components/match/CandidateCard.tsx` 中的 `E01` / `Exhibit` / `Decision matrix` 装饰文本。
6. **个人中心、详情与登录**：移除 `app/repos/[...fullName]/page.tsx`、`app/me/page.tsx`、`app/login/page.tsx`、`app/ops/page.tsx` 中的英文斜杠眉题，统一为下划线页签 + 细线表格布局；`app/login/page.tsx` 预留邮箱验证码入口样式与现有 GitHub OAuth 保持一致。
7. **验证门禁**：在 `frontend` 目录执行 `npm run build`、`node --test tests/*.test.cjs`，并人工核验 `1440 / 1280 / 900 / 390` 及浅/深双色与键盘焦点可达性。
