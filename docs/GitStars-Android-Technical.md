# GitStars 安卓客户端技术设计说明书

> 登录方案已更新为 GitHub OAuth 和邮箱验证码。本文旧登录与配对章节仅供历史追溯，当前流程和回调配置见 [README](../README.md#环境)。

V1.2 评审稿，2026 年 12 月 24 日。适用于 Android、后端、运维与测试人员。业务范围参见配套需求规格说明书 F01 至 F11，测试编号沿用 A01 至 A15。

## 1. 技术决策与系统边界

安卓业务代码统一使用 Java。建议以 Java 17、XML、ViewBinding 和 AndroidX 构建客户端，复用现有 GitStars 网关、业务服务与 AI 服务。优先验证手机号验证码、微信授权、会话跨路径传递和 POST 流式输出，再开发依赖身份的页面。

本文依据本地 GitStars 仓库提交 42a0451 静态核对。第 3、5、6 节列出现有接口，第 4 节明确区分网页现状与待开发的登录方案。客户端组件、缓存时间、超时及发布安排均为拟议设计，尚未建立 Android 工程或对生产环境发起联调。

### 请求流向

App 经同一个 HTTPS 主机请求 Nginx。/api/ 由 Spring Boot 处理，负责用户、会话、仓库、收藏、历史与额度。/ai/ 由网关先校验会话，再将可信用户标识传给 FastAPI，服务端完成模型调用、向量召回和结果保存。客户端只解析对外数据。

网关禁止公开 /api/internal/。App 不生成 X-User-Id、不访问内部鉴权路径，也不连接 MySQL、Redis、Qdrant 或模型供应商。仓库来源、权限、扣额及跨设备数据以服务端为准。仓库采集和索引继续使用既有任务。

### 工程基线

建议应用标识 cn.gitstars.app，minSdk 26。compileSdk 与 targetSdk 按建项时稳定 SDK 和目标渠道要求确定。使用 Gradle Wrapper、Groovy DSL 和版本目录，选定与 Android Gradle Plugin 兼容的 JDK、Gradle 和依赖版本后锁定。Java 源码和目标兼容级别设为 17，低版本系统 API 单独校验。

首版采用单 app 模块。启用 ViewBinding 和 BuildConfig，Hilt、Room 使用 Java annotationProcessor。UI 使用 Material Components 的 Material 3 主题，依赖库内部可使用 Kotlin，客户端业务源文件统一为 .java。测试、预发布和正式环境分别注入固定基址，应用 ID、签名及本地存储隔离。

## 2. 客户端结构与生命周期

采用 MVVM 和 Repository 分层。用户操作经 ViewModel 调用数据仓库，结果通过 LiveData 交给视图。Glide 加载头像，私有头像禁用磁盘缓存，换号后清除界面上的旧图。页面之间只共享确有跨页需求的状态。

| 模块 | 主要类型 | 责任与约束 |
| --- | --- | --- |
| ui | MainActivity、各页 Fragment | 承载底部导航、视图绑定、用户输入和渲染。 |
| ui 各功能包 | ViewModel、UiState | 保存页面状态，校验输入，协调取消和重试。 |
| data.repository | RepoRepository、AccountRepository、AiRepository | 调用接口、合并缓存、转换业务模型。 |
| data.api | Retrofit 接口、DTO、Gson 适配器 | 处理 JSON、字段别名、可空值及分页。 |
| network | SessionStore、CsrfProvider、StreamClient | 管理 Cookie、写请求令牌和流式事件。 |
| data.local | Room、DAO、缓存实体 | 只缓存允许持久化的公开数据，按版本迁移。 |
| di、widget | Hilt 模块、通用视图 | 注入依赖，复用仓库卡片、错误页和证据面板。 |

### 导航与状态归属

MainActivity 持有 NavHostFragment 和 BottomNavigationView。五个根图对应发现、探索、AI 助手、对比和我的。Navigation Component 保存各图状态。详情只传 owner 和 repo，历史只传记录 ID，避免向 Bundle 写入整份 README、消息或对比矩阵。

普通页面用 Fragment 级 ViewModel，对比篮用 Activity 级 ViewModel，生成任务用导航图级 ViewModel。Fragment 通过 viewLifecycleOwner 观察 LiveData，在 onDestroyView 释放绑定。离开视图不因旋转取消流，明确停止、移除导航图或注销时取消关联任务。

UiState 区分初始、加载、内容、空、部分失败和错误。内容态额外携带刷新标记、分页状态、数据时间和来源。单次导航使用带消费标记的事件，旋转后不重复弹出登录或删除确认。SavedStateHandle 仅保留非敏感定位信息。进程终止后由服务端记录恢复可见内容，未发送的私人草稿只在内存中保存。

### 并发规则

Retrofit 使用异步 Call，Room 与解析任务进入有界 ExecutorService。流事件按请求串行归并，主线程只接收不可变快照。禁止直接对每个 delta 调用 LiveData.postValue，连续投递可能合并并丢掉文本。先累加到缓冲区，约每 50 毫秒提交一次完整快照，终态前强制刷新。

## 3. 公开接口与列表实现

下表均为现有 GET 路径，无需登录。Retrofit 基址使用以斜线结尾的网关根地址。仓库全名拆成两个路径段，分别编码。禁止把 owner/repo 整体编码成单段。只接受两个非空段，拒绝点目录、额外斜线、反斜线和控制字符。

| 请求 | 返回与调用规则 |
| --- | --- |
| /api/meta | categories、languages、topics、platforms 均含 name、slug、count。分类和语言用 name，平台用 slug，主题按服务端标识提交。 |
| /api/repos | 查询字段 q、category、language、topic、platform、license。排序字段 sort、order，分页 page、size。返回 items、total、page、size。 |
| /api/repos/rank | type 取 total、weekly、monthly、active、new。可带 language、topic、limit，返回数组。limit 为 1 至 100，越界回到 20。 |
| /api/repos/{owner}/{repo} | 返回 RepoResponse。404 时保留原站跳转，不继续请求收藏状态。 |
| /api/repos/{owner}/{repo}/readme | 返回 fullName、summary、sourceUrl。summary 可空，独立加载，避免列表预取。 |
| /api/repos/similar/{owner}/{repo} | 返回仓库数组，默认 limit 为 6。失败只影响相关推荐。 |

列表例子为 GET /api/repos?q=notes&language=Java&platform=android&sort=active&order=desc&page=1&size=20。按 RepoService.sortColumn 核对，排序取 stars、forks、pushedAt、created 或 active（响应时间字段仍叫 createdAt），方向 asc 或 desc。周榜和月榜依据推送时间筛选，再按累计 Star 排序。README 中的 trend 与当前 RankService 分支不一致，首版使用源码中的枚举。

RepoResponse 用 Long 接收 id，用 Integer 接收可空统计值。以 fullName 关联列表、收藏和对比。简介依次取 repoSummary、description、空态。优先展示 platforms，缺失时回退 platform。最新版本读取 latestReleaseTag 和 latestReleaseAt。pushedAt、createdAt 为无偏移时间，确认服务器时区前不自行追加 UTC 标记。

搜索输入防抖 350 毫秒。把全部条件、排序和账号代次组成请求标识，变化时取消旧 Call 并递增序号。只有序号仍匹配的响应可以更新页面。首次 page 为 1，size 为 20。按 fullName 去重，收到空页或 page × size 达到 total 后停止。失败不增加页码。使用 ListAdapter 和 DiffUtil 增量更新。

## 4. 手机号验证码、微信授权登录与账号绑定

### 现状与实施范围

Android 提供手机号验证码和微信授权登录。网页保留 GitHub 登录，账号设置新增已登录用户绑定手机号和微信身份的入口。移动端直接请求 GitStars 服务，微信授权使用微信开放平台 Android SDK。手机号验证码由服务端调用短信服务商发送。应用不申请短信读取权限，不在客户端保存短信或微信服务端密钥。

当前 UserService 按 provider 与 provider_uid 查找网页用户，GitHub 登录可能刷新 users.email。该字段属于用户资料，不能作为已验证的登录身份。现有 users.provider 与 users.provider_uid 若只能保存单一身份，需要迁移为多身份映射后再接入。原有 GET /api/auth/csrf、GET /api/auth/me 和 POST /api/auth/logout 继续复用。

网页端的跨端范围需要明确。旧网页用户可登录原账号后绑定手机号或微信，再用同一账号进入 App。由手机号或微信新建的 App 账号若需直接登录网页，网页还要提供相同登录方式，或提供已认证的 GitHub 身份绑定流程。

### 拟新增的 API

以下路径统一省略 /api 前缀。POST 均发送 JSON 和 CSRF 头。登录和注册面向未登录用户，身份绑定仅对已登录且近期完成身份验证的账号开放。客户端不传 userId。

| 请求 | 返回与调用规则 |
| --- | --- |
| POST /auth/phone/send | 传 phoneE164。腾讯云确认受理后返回 202，含 challengeId、expiresIn 和 retryAfter，时间单位为秒。已绑定和未绑定号码的响应一致。冷却期或业务限流返回 429 和 retryAfter，短信服务不可用返回通用 503。 |
| POST /auth/phone/verify | 传 challengeId 和字符串 code。绑定身份时设置会话 Cookie 并返回 authenticated。未绑定时返回 registration_required 和短期 registrationTicket。 |
| POST /auth/phone/register | 用户明确确认后传 registrationTicket。事务内创建用户和手机号身份，成功返回 201 和会话 Cookie。身份已绑定时返回 409。 |
| POST /auth/wechat/start | 返回短期一次性 state。未登录时用于登录授权，服务端记录用途和到期时间。 |
| POST /auth/wechat/exchange | 传微信回调的 code 和 state。服务端校验并消费 state，再向微信兑换身份。已绑定时签发会话，未绑定时返回 registration_required 和短期 registrationTicket。 |
| POST /auth/wechat/register | 用户明确确认后传 registrationTicket。事务内创建用户和微信身份，成功返回 201 和会话 Cookie。身份已绑定时返回 409。 |
| POST /account/phone/send | 已登录网页端提交 phoneE164。挑战同时绑定当前用户和会话，返回格式与登录发码一致。 |
| POST /account/phone/bind | 提交 challengeId 和 code。验证后为当前用户添加手机号身份，成功返回 204。身份或账号已有其他绑定时返回 409。 |
| POST /account/wechat/start | 已登录且近期验证的用户申请绑定。服务端返回绑定用途的短期 state，并关联当前用户与会话。 |
| POST /account/wechat/bind | 提交微信回调 code 和 state。服务端校验并原子消费授权状态，成功绑定后返回 204。身份已属于其他账号时返回 409。 |

手机号发码字段为 phoneE164，验证使用 challengeId 与 code，微信兑换提交 code 与 state。模拟测试在运行时生成测试值。验证码是字符串并保留前导零。所有身份响应禁用缓存。400 表示输入无效、验证码错误或 state 不匹配，409 表示身份绑定冲突，429 携带重试等待时间，短信服务或微信兑换服务不可用时返回 503。失败时不显示服务商原始错误。

### 验证码与微信授权安全

服务端用安全随机数生成 6 位短信验证码，建议 5 分钟有效、60 秒内禁止重复发送，同一挑战最多校验 5 次。按手机号、来源 IP、设备信号和全站发送量限流。Redis 存放挑战标识、用途、规范化手机号、绑定用户与会话、到期时间、错误计数及服务端密钥派生的验证码校验值。校验和消费必须原子执行，重发成功后作废同用途旧码。登录码和绑定码不可互用。服务端发码失败时不暴露运营商原始错误。

微信 AppID、AppSecret 和服务端调用凭据仅保存在部署环境的密钥配置中。Android 仅接收 SDK 回调的一次性 code 和 state，并将其发送给 GitStars 后端。服务端用对应 AppID 兑换 code，校验错误状态，读取 OpenID，并在有可靠 UnionID 时保存供同一开放平台内关联使用。微信 access token 不返回 App，也不写日志。

state 由服务端生成并短期保存在 Redis，分别绑定登录或身份绑定用途。绑定 state 同时关联当前用户与会话。交换时原子校验并消费 state，拒绝错配、过期和重放。微信 code 只使用一次。App 按微信开放平台登记的包名和签名配置 SDK 回调。只申请业务所需的微信授权范围。授权取消回到登录页，不能生成会话。

### 腾讯云 SMS 接入约定

短信发送由后端调用腾讯云 SMS `SendSms`，Android 不集成腾讯云 SDK，也不接收或保存腾讯云凭据。服务端部署环境保存 `TENCENTCLOUD_SECRET_ID`、`TENCENTCLOUD_SECRET_KEY`、`TENCENTCLOUD_SMS_SDK_APP_ID`、`TENCENTCLOUD_SMS_SIGN_NAME`、`TENCENTCLOUD_SMS_TEMPLATE_ID` 和 `TENCENTCLOUD_SMS_REGION`。SecretId 使用仅允许发送短信的 CAM 子账号或角色，SecretKey 通过密钥管理或部署平台注入，禁止写入代码、镜像、配置仓库、普通日志和接口响应。

短信模板由腾讯云审核通过后固定使用。模板正文只包含验证码和有效期等必要变量，例如“您的登录验证码为{1}，{2}分钟内有效，请勿泄露”。服务端把 6 位验证码和有效分钟数按 `TemplateParamSet` 传入，手机号以 E.164 格式放入 `PhoneNumberSet`，签名使用已审核的 `SignName`，请求使用配置的 `SmsSdkAppId`、`TemplateId` 和地域。逐条核对 `SendStatusSet` 的发送状态，不能只依据 HTTP 成功判断短信已受理。不要把验证码拼接到模板外，也不要因为腾讯云返回成功就提前建立登录会话，只有后续 `verify` 成功才建立会话。

每个 challenge 只允许一次有效发送结果。服务端先写入挑战和 60 秒重发锁，再调用 `SendSms`。腾讯云明确返回失败时，使本次 challenge 失效并返回统一的 503，不能把腾讯云 `RequestId`、错误详情或手机号注册状态返回给客户端。请求结果超时且无法确认是否送达时，不自动重发，作废本次 challenge 并要求等待冷却后重新申请，避免重复短信；收到成功响应后才返回 `challengeId` 和服务端计算的 `expiresIn`。同一手机号、IP、设备信号和全站发送量仍由 GitStars 限流，不能依赖腾讯云频控替代业务限流。

腾讯云 SDK 的异常和错误码统一映射为客户端可处理的 `invalid_input`、`rate_limited`、`sms_unavailable` 或通用失败码。只有服务端能确认请求尚未发送时才允许重试一次，结果不明确时禁止自动重试。客户端不自动重试发码，用户须等待服务端返回的 `retryAfter`。日志只记录脱敏手机号、耗时、结果类别和可用的内部请求编号，过滤验证码、完整手机号、SecretId、SecretKey、模板参数及腾讯云原始错误。

手机号规范化为 E.164，服务端唯一约束与登录查找采用同一规范。手机号属于敏感个人信息，按隐私说明最小化使用并限制访问，数据库加密保存号码，日志不记录完整号码。验证码、微信 code、state、OpenID、注册票据和会话 Cookie 不写普通日志或客户端磁盘。测试环境使用隔离号码、微信测试应用和虚构数据。

registrationTicket 只绑定已验证的手机号或微信身份、注册用途和当前流程，建议 5 分钟内一次有效，不授予业务权限。用户选择使用已有网页账号时丢弃票据，引导其登录原账号并绑定身份，再回 App 登录。重复点击或请求超时先核实当前会话与身份映射，不能自动重复开户。

### 数据与身份兼容

建议新增统一 user_identities 表，字段包括 user_id、provider、issuer、provider_uid、verified_at 和 created_at。user_id 关联 users.id，provider 表示 github、phone 或 wechat。微信 issuer 使用 AppID，provider_uid 使用 OpenID。手机号 issuer 固定为 e164，provider_uid 保存规范化号码，手机号原文按敏感数据加密保存。对 provider、issuer 和 provider_uid 建唯一约束，同一 users.id 可以关联多个不同身份。

迁移现有 GitHub provider 与 provider_uid 时保持 users.id 不变，并回填 GitHub 身份映射。禁止根据 users.email、昵称或头像自动创建手机号或微信绑定。新账号和第一条身份映射在同一事务创建。身份已绑定其他账号时拒绝覆盖，不自动合并。删除账号时同步清理身份映射、未完成挑战和会话。用户注销后重新注册不能访问旧数据。

现有控制器及 InternalController 的会话检查依赖 OAuth2UserPrincipal。建议抽取统一的业务身份接口，提供 userId、nickname 和 avatarUrl，由 GitHub、手机号和微信登录共享。同步调整所有身份注入点与网关会话检查。OpsController 仍限定经过 GitHub 验证的运维身份，禁止使用手机号、微信标识、昵称或邮箱前缀匹配运维白名单。

### 会话建立与客户端状态

SecurityConfig 只向匿名用户放行登录、验证、注册和微信授权所需的精确路径，保留 CSRF 保护。身份验证成功后轮换会话 ID，显式保存 SecurityContext。配置默认会话名 GS_SESSION、Path=/、HttpOnly、SameSite=Lax，超时默认 7 天。生产验证 HTTPS 与 Secure，确保同一会话可访问 /api/ 和 /ai/。

PhoneLoginViewModel 管理手机号输入、发码、等待、验证码校验、待确认注册、成功与失败。WechatLoginViewModel 管理 SDK 启动、回调、用户取消、后端兑换和失败状态。倒计时使用服务端返回值和单调时钟计算。换手机号时清除旧挑战并忽略迟到响应。短信验证码、微信 code、state 和注册票据不写入磁盘或 SavedStateHandle。成功后重新获取 CSRF 令牌并调用 /api/auth/me，确认 userId 后恢复页面。

### 客户端会话管理

使用自定义 OkHttp CookieJar，遵循域、路径、Secure、过期和删除语义。仅将本站会话按约定持久化，使用 Android Keystore 管理 AES-GCM 密钥，每次加密生成独立随机 IV。密文放在应用私有且排除备份的目录。解密失败清空并请求登录。图片请求使用独立无会话客户端。

包括匿名发码在内的 /api 写请求先 GET /api/auth/csrf，接收 token 并保存 XSRF-TOKEN Cookie，发送 X-XSRF-TOKEN 头。并发获取合并为一次。登录、退出或会话轮换时废弃旧令牌。403 可能表示权限不足，只有确定是 CSRF 拒绝且原操作未执行时才允许刷新一次，禁止盲目重放删除请求。

## 5. 账号、收藏和历史接口

下表为现有接口，路径统一省略 /api 前缀。除分享读取和防伪令牌入口外，以下业务调用需要有效会话。列表默认 page=1、size=20。路径中的 id 指目标业务记录 ID，不能用仓库 ID 代替收藏 ID。

| 请求 | 返回与调用规则 |
| --- | --- |
| GET /auth/me、GET /quota | 前者含 id、nickname、avatarUrl、quota。后者含 chat、compare 和 resetAt。每种额度含 used 与 limit。 |
| POST /auth/logout | 发送 CSRF 头，服务端使会话失效。请求结束后清除本地登录态。 |
| GET /favorites/status | 参数 fullName，返回 favorited、id、note。 |
| GET /favorites/statuses | fullNames 为逗号分隔字符串，每批最多 50 项，返回按全名索引的状态表。 |
| GET、POST /favorites | GET 返回分页收藏。POST 传 fullName、note，结果含 id、repo、note、createdAt、updatedAt。 |
| PATCH、DELETE /favorites/{id} | PATCH 只传 note。DELETE 成功返回 ok。备注先检查 String.length() 不超过 500。 |
| GET、POST /ideas | 列表或创建。新建传 rawText，可带 title 和 structured。匹配已自动保存时避免再次创建。 |
| GET、PATCH /ideas/{id} | 详情含 revision。修改仅支持 title 和 structured，不覆盖原始 rawText。编辑入口属于 P1。 |
| GET /conversations | 获取当前用户会话摘要分页。 |
| GET、DELETE /conversations/{id} | 详情含 conversation 和 messages。消息含 id、role、content、refs、createdAt。删除后刷新列表。 |
| GET /comparisons | 对比历史可传 ideaId，摘要含 repoKeys、schemaVersion、shared。 |
| GET、DELETE /comparisons/{id} | 结果含 result、schemaVersion 和可空 shareToken。未知版本提示更新，禁止错误套用旧字段。 |
| POST /comparisons/{id}/share | 从响应 token 构造同站 /compare/s/{token} 网页链接。 |
| POST /comparisons/{id}/share/revoke | 成功后清除本机分享状态，验证旧链接失效。 |
| GET /comparisons/share/{token} | 允许匿名，只读视图含 repoKeys、schemaVersion、result、createdAt。 |
| DELETE /account | 已确认才发送。服务端清理账号并退出。超时进入待核实状态，不重复删除。 |

收藏状态以当前用户加仓库全名为索引，写操作按仓库串行。列表批量查询结果晚于用户操作时，由本地操作序号决定是否接收。写入超时先查 status 核实。缓存的 comparisonId 可能对应已删除记录，分享前需确认详情仍归当前用户且可读。

## 6. AI 流式接口与重试语义

使用与 REST 共用会话的 OkHttp 客户端构建 POST 请求，发送 application/json，Accept 为 text/event-stream。通过 okhttp-sse 的 EventSource.Factory 接收事件。网关会话验证沿用 Cookie。请求体使用 UTF-8，避免在 URL 中携带问题或私有标识。

建议连接超时 10 秒，普通请求读取超时 25 秒。流连接独立设置超时策略，关闭自动重试，使用应用层无事件计时器，建议 300 秒并与网关和模型任务时限联调。HTTP 非成功响应先解析错误体，200 仍需校验媒体类型。错误体限长，禁止将整段 HTML 写入界面或日志。

### F07 对话

POST /ai/chat/stream。首轮请求示例为 {"turnId":"a501e0ed-51dc-4091-9a9c-0f1b13388127","persistUser":true,"messages":[{"role":"user","content":"推荐可离线使用的笔记项目"}]}。

每轮生成新的 UUID，turnId 最大长度 64。续聊附 conversationId，按需带 ideaId。messages 保留最近的完整问答与当前用户消息，共 1 至 40 条。role 仅 user 或 assistant，content 长度 1 至 8,000 个字符。不将错误提示、未完成的回复或本地工具状态回传为历史。

| 事件 | 客户端处理 |
| --- | --- |
| meta | 保存 conversationId、requestId，识别 resumed、replay。会话标识可能为空。 |
| status、tool | 根据 stage 更新进度，工具结果只展示必要状态，避免展示内部参数。 |
| repos、delta | items 按 fullName 合并，text 按顺序追加。indexed 为 false 时不承诺站内详情可用。 |
| done、error | done 更新会话和耗时，刷新额度。error 按 code 和 message 处理，保留部分文本。 |

同一轮断流后保留 turnId、原始消息与已知 conversationId。若用户消息已入库，重试设 persistUser=false。确认未入库则保留 true，由服务端去重。首包前断开且无会话 ID 时先核对历史，无法确认则提示用户，禁止后台自动补发。回放时重建当前回答，不能在残留文本后直接拼接整份结果。

### F08 匹配

POST /ai/match。示例为 {"rawText":"找支持离线编辑的 Android 笔记项目","limit":5}。至少传 ideaId、rawText、structured 中的一项。rawText 上限 4,000 字符，limit 为 1 至 10。复用旧想法时仅传对应标识和数量，编辑原文则发起新请求。

status.stage 包含 filtering、retrieving、reranking。parsed 含 requirement 和可空 ideaId。必要条件 must、偏好 should、排除 exclude 分开呈现。解析 searchQuery、subQuestions、normalizedTerms 时兼容 search_query、sub_questions、normalized_terms，使用 Gson 的 SerializedName.alternate。条件值按 JSON 类型保留。

candidate 读取 repo、fit、breakdown、reasons、risks、conditions、evidence。按返回顺序展示，fit 乘 100 后作为参考值，不重新排序。条件状态 hit、miss、unknown 分开处理。done 返回 total、tookMs、ideaId、cached。缓存回放可能跳过 status，total 为 0 是合法结果。

### F09 至 F11 对比

POST /ai/compare。示例为 {"rawText":"比较本地部署难度","repoKeys":["team-a/notes","team-b/memo"],"force":false}。仓库名仅示意，联调使用实际已收录仓库。提交前按全名去重，保留服务端原有大小写和选择次序。除 2 至 4 个仓库外，还需 ideaId、rawText 或 structured 之一，文本最长 4,000 字符。

| 事件 | 客户端处理 |
| --- | --- |
| plan | 读取 dimensions、repos、schemaVersion、cached，依照服务端顺序建立矩阵。 |
| cell | 以 dimensionKey 和 repoKey 组成唯一键，重复到达时覆盖。保存 value、confidence、evidence。 |
| verdict | 展示 recommended、reasons、caveats。推荐列表为空时保留证据与注意事项。 |
| done | 读取 comparisonId、generatedAt、cached、tookMs。ID 为空时保留当前结果，禁止云端分享。 |
| error | 标为失败或部分结果。保留已返回单元格，允许用户手动恢复。 |

当前 v1 的维度键为 positioning、tech_stack、deploy、features、license、activity、extensibility、risks。按 plan 的 label 渲染。证据含 section、snippet、sourceUrl、chunkType。证据列表为空或内容不足时，显示“信息不足”，不单凭置信度推导事实。

断流恢复先查历史。无完整记录时，允许按原需求与仓库顺序重新提交，保持 force=false，由服务端判断缓存或断点。匹配共享 chat 额度，对比使用 compare 额度。两个接口均先探测可用缓存。取消、失败、部分产出如何结算由服务端决定，终态后重新获取 /api/quota。

## 7. 本地数据、容错与安全

### 缓存与隔离

| 对象 | 存储和清理规则 |
| --- | --- |
| 公开列表 | Room 按公开榜单类型、页码、位置和 fullName 建索引，记录 fetchedAt，建议 10 分钟刷新。含用户关键词的搜索结果仅存内存。 |
| 仓库与筛选项 | 仓库按 fullName 存储，建议 1 小时刷新。筛选元数据 10 分钟刷新。离线可读旧值并显示时间。 |
| 收藏与会话 | P0 私人内容只在当前账号内存中使用，切换账号清空。离线收藏另行评审加密与删除策略。 |
| 凭据与事务 | 会话密文与公开库分离。CSRF 令牌、短信验证码、微信 code、state、注册票据与分享令牌仅驻留内存，失效即清理。 |

Room 以事务替换榜单顺序及对应仓库快照。建议最多保留 500 个公开仓库，按最后访问时间淘汰并清理无效关联。数据库升级导出 schema，验证逐版本迁移。断网时只读公开缓存，禁用离线写队列。退出或换号立即递增账号代次，取消旧请求，清空私人状态并丢弃迟到响应，隔离旧 CookieJar。

### 故障处理

| 信号 | 处理动作 |
| --- | --- |
| 400 或 422 | 校验条件和字段长度，定位输入。FastAPI 的 detail 可能为数组，提供可读兜底。 |
| 401 或 403 | 401 合并为一次重新登录提示。403 分辨 CSRF 与权限问题，不能反复拉起登录。 |
| 404 | 记录不可用或分享失效。移除无效入口，避免泄露他人记录是否存在。 |
| 429 | code 为 quota_exceeded 时显示 used、limit、resetAt。网关限流按 Retry-After 或短暂退避处理。 |
| 网络错误或 5xx | 公开 GET 最多自动重试一次并带随机退避。写入先核实结果。AI 由用户决定是否重试。 |
| 流意外关闭 | 未收到 done 或 error 的 EOF 标为中断。主动停止后忽略取消引起的失败回调。 |

每个流请求绑定唯一序号。串行状态机从连接中进入接收中，最终进入完成、中断、失败或已取消之一。终态只执行一次。忽略未知事件并计数，关键载荷畸形时保留已读内容并提示格式异常。切换页签后允许当前任务继续，进程退后台不承诺持续生成。

### 隐私与发布安全

仅申请 INTERNET，确需网络状态提示时增加 ACCESS_NETWORK_STATE。正式包禁明文流量、信任所有证书的调试代码和请求正文日志。外链仅允许校验后的 HTTPS 地址，由外部浏览器处理。Markdown 禁止执行 HTML 脚本和任意 URI，远程图片默认不自动加载。分享使用 ACTION_SEND 与系统选择器。

日志只保留接口模板、状态码、耗时、事件类型和可用请求编号。过滤 Cookie、CSRF、完整手机号、短信验证码、微信 code、state、OpenID、注册票据、分享 token、正文和用户输入。核查账号删除后的其他设备会话、AI 缓存和历史分享是否仍可访问。若服务端未覆盖全部会话撤销，需在上线前补齐服务端失效机制并回归。

## 8. 测试、联调与发布

### 测试分层

Java 单测覆盖输入边界、分页去重、请求代次、备注长度、条件类型、矩阵合并和终态幂等。MockWebServer 构造延迟响应、401、403、两类 429、分块中文、多行 data、未知事件、缺少 done、重复 cell、空 comparisonId 和验证码过期、重放、限流与注册并发冲突。使用测试凭据和虚构数据。

Espresso 与 ActivityScenario 验证旋转、多返回栈、字体放大、深色模式与空态。预发布真机验证短信收发、微信授权回调、微信未安装或用户取消、系统分享、弱网切换、进程回收、重新登录及双端同步。至少覆盖 API 26、Android 12 和目标系统版本。验证切换应用期间的倒计时恢复、换手机号、验证码过期与重放、state 错配与重放、绑定冲突、不同账号隔离及手机号和微信用户的 AI 权限。

### 建议实施顺序

| 阶段 | 开发与依赖 | 退出条件 |
| --- | --- | --- |
| M0 工程与验证 | 新建 Java 工程、配置腾讯云 SMS 测试应用、签名和模板，验证短信投递、微信授权配置和 POST 流。 | 腾讯云 SMS 测试配置可用，能核对 `SendSms` 成功与失败映射，公开请求可达，模拟流可中止，标明后端缺口。 |
| M1 公开浏览 | 接入元数据、榜单、搜索、详情、公开缓存。 | A01、A02 通过，飞行模式可读已缓存榜单。 |
| M2 身份与收藏 | 交付手机号和微信登录、网页身份绑定、会话与收藏。 | A03、A04、A11、A13 至 A15 通过，两个路径共用有效会话。 |
| M3 对话与匹配 | 接通事件归并、额度、会话与想法历史。 | A05、A06 通过，同轮重试核对服务端用量。 |
| M4 对比与管理 | 对比篮、证据、分享撤销、记录和账号删除。 | A07 至 A10、A12 通过，匿名视图无私人数据。 |
| M5 发布复核 | 完整回归、性能、签名、隐私和分发。 | A01 至 A15 和非功能目标有记录，阻断缺陷清零。 |

建项后在工程根目录执行 gradlew.bat testDebugUnitTest lintDebug assembleDebug，连接测试设备后执行 gradlew.bat connectedDebugAndroidTest。正式包使用独立签名配置生成，签名材料不入库。开启 R8 后复测泛型、Gson 字段名、Retrofit 注解与 Room 迁移。命令为计划步骤，本稿未执行应用构建。

先部署统一身份映射表、短信服务、微信开放平台服务端配置和网页绑定入口，保留原有 GitHub 网页登录。小范围分发后观察短信送达率、验证码完成率、微信授权成功率、首事件耗时、断流率和崩溃。严重异常时暂停分发，关闭受影响入口并保留公开浏览。已安装版本通过更高 versionCode 的修复包更新，数据库迁移必须可向前兼容。

## 9. 联调样例与源码索引

### 首轮联调脚本

以下数据用于本地模拟。接入预发布环境时，用实际接口返回的用户、想法和仓库标识替换样例值。使用独立测试账号记录初始额度，不在生产账号上验证删除。

| 阶段 | 输入与前置条件 | 应核对的结果 |
| --- | --- | --- |
| 游客浏览 | 清空测试会话，读取 /api/meta 与总榜，选两个不同的已收录仓库。 | 公开请求返回 200，/api/auth/me 返回 401。游客可保留对比篮。 |
| 手机登录验收 | 用隔离测试号码收码并登录，读取身份和额度，再次提交旧验证码。 | 旧码被拒绝。原会话可查看收藏并启动 AI。日志无完整手机号和验证码。 |
| 微信登录验收 | 使用微信开放平台测试应用登录，重复提交授权 code 或错配 state。 | 授权身份只登录已绑定账号，重放和 state 错配被拒绝。日志无 code、state 和 OpenID。 |
| 匹配解析 | 模拟 parsed 的 requirement 中含 {"goal":"离线笔记","sub_questions":["offline notes"]}。 | 改成 subQuestions 再跑一次。两次均保留同一个子问题。 |
| 对话断流 | 模拟 delta 的数据先为 {"text":"离"}，再为 {"text":"线"}，随后直接断开连接。 | 界面显示“离线”且标为中断。回放同一轮后文本只有一份。 |
| 对比归并 | 模拟 2 个仓库、8 个维度，乱序发送 16 个单元格，再更新其中一个并发送 done。 | 最终进度为 16/16，更新覆盖对应单元格。若 comparisonId 为空则不显示分享按钮。 |
| 私人数据 | 账号甲保存备注与对比，在网页刷新。撤销分享后切换为账号乙。 | 网页可见甲的变更，匿名旧链接不可用，乙无法读取甲的记录。 |

每次联调记录应用构建号、服务提交、设备系统、网络类型、操作时间、脱敏请求编号、预期结果和实际结果。出现异常时优先核对网关响应码、请求是否带本站会话、流式响应类型和末次事件，再定位客户端渲染问题。

### 代码核对入口

在 GitStars 仓库的 backend/src/main/java/com/githubstars 下，查阅 controller 中的 RepoController、AuthController、FavoriteController、ComparisonController，以及 service 中的 RankService、RepoService、AccountService。账号兼容性核对 deploy/init.sql、UserService、OAuth2UserPrincipal、InternalController 和 OpsController。会话配置见 SecurityConfig、backend/src/main/resources/application.yml 和 nginx/nginx.conf。

AI 请求约束查阅 llm-service/app/schemas 下的 chat.py、match.py、compare.py，额度与错误分支查阅同名 api 文件。事件、缓存与保存逻辑查阅 graphs 下的 react_executor.py、match_graph.py、compare_graph.py。网页消费样例位于 frontend/lib 下的 client.ts、chat.ts、match.ts、compare.ts。联调前用实际部署版本再次核对。
