# 多音频首页改造（T01~T05）独立验证报告

- 验证人：QA 工程师（严过关）
- 验证对象：分支 `feature/multi-audio-homepage`，HEAD `0ca0d78`（`81a9c2b → 0ca0d78`，5 个提交 T01~T05）
- 验证日期：2026-12-21
- 依据文档：`doc/plan/backend-arch-design.md`（§2.3 / §2.4 / §5 / §6 / §7.1~§7.6 / §8）、`doc/plan/prototype-homepage-a-v3.html`

---

## 1. 验证结论

**结论：PASS with issues**（首轮，0ca0d78）→ **复验后：PASS（1451f11 / ad1d5d3，D1~D4 全部修复并复验通过，见 §8）**

一句话摘要：**T01~T05 的全部核心能力（V3 迁移 + 空库/存量库升级 + 幂等、首页三频道 Tab/合集折叠展开/播放序列隔离/clickPlayer、合集 CRUD 接口、admin2 音乐表单 4 个新字段与合集管理页、XSS 转义、701px 以下响应式）均已实测通过，未发现 P0/P1 缺陷；首轮仅有 1 个「非本分支引入」的 P2 接口健壮性缺陷（`linkList` 省略时 500）与 3 个 P2/P3 体验瑕疵，另有一批「未做运行时验证」的既有功能（见 §6）。**

首轮（0ca0d78）发现：

- P0：0
- P1：0
- P2：3（D1 接口 500 预存在、D2 集序号 UI 钳制、D4 删除确认无条目数；另 D3 为 P2 体验缺口）
- P3：1（D5 排序口径差异，见 §5 偏差③）

**复验（1451f11 + ad1d5d3）结论：D1 / D2 / D3 / D4 全部 PASS（接口级 + 真实浏览器级，证据见 §8）；未发现新问题；D5 仍作为 P3 已知差异保留（未要求修复）。当前无未关闭的 P0/P1/P2 缺陷。**

---

## 2. 环境与验证方式

| 项 | 内容 |
|---|---|
| 仓库/分支 | `D:/code/woodwhales/woodwhales-music`，`feature/multi-audio-homepage`，HEAD `0ca0d78`，工作区干净（验证前后 `git status --short` 均为空） |
| diff 规模 | `git diff --stat 16fb30d..HEAD` = 34 files changed, +3354 / -230 |
| 运行时 | jar 启动日志显示 Java 21.0.1，Spring Boot 3.2.5，日志显示 PostgreSQL 16.4 |
| 临时数据库 | 独立容器 `qa-pg-multi-audio`（镜像 `postgis/postgis:16-3.4`，`127.0.0.1:55434 -> 5432`），内含两库：`open_music_fresh`（空库全新迁移）与 `open_music_legacy`（存量库升级） |
| dev 库隔离 | **全程未连接 5434（`woodwhales-music-postgres`）与任何现有 volume**；应用全部通过环境变量覆盖数据源（`PG_HOST/PG_PORT/PG_DATABASE/PG_USER/PG_PASSWORD`，另加 `SYSTEM_INIT_PASSWORD=admin`、`MINIO_ENDPOINT=http://127.0.0.1:19999`），**未修改任何受版本控制文件** |
| 应用启动 | PowerShell 后台 `java -jar target/woodwhales-music.jar --server.port=1808x`（未改 `application.yml`）；端口：18084→fresh、18085→legacy、18086/18087→回滚模拟 |
| 构建 | PowerShell：`mvn -o -q -DskipTests compile`（exit 0）、`mvn -o -DskipTests package`（BUILD SUCCESS，产出 `target/woodwhales-music.jar`，内含 `db/migration/V1,V2,V3`，`application.yml` 的 `profiles.active` 已替换为 `dev`） |
| 登录方式（已打通） | `GET /admin/login` 200 → `POST /admin/loginTo`（form：`username=admin&password=admin`）302 到 `/admin/`，取 `JSESSIONID`（curl cookie jar）；带 cookie 访问 `/admin/index`、`/admin/collection` 均 200。后续所有接口用例都带该 cookie |
| 浏览器级验证 | 无头 Chrome 159（`--headless=new --remote-debugging-port=19222`，临时 profile），Node 22 经 WebSocket 直连 CDP：`Runtime.evaluate` + `Input.dispatchMouseEvent`（真实用户手势，避免 `audio.play()` 被 autoplay 策略拒绝）+ `Network.*` 监听 + `Emulation.setDeviceMetricsOverride` |
| 存量库怎么造 | `doc/sql/*.sql` 是 MySQL（HeidiSQL）导出（`CREATE DATABASE` / `ENGINE=InnoDB`），**不能直接导入 PostgreSQL**；因此改用 Flyway `--spring.flyway.target=2` 先做「V3 之前」的库（`music_info` 1885 行：status 0=1865 / 2=20；link_status 0=16 / 1=1869；无 `audio_collection`、无 4 个新列），再正常启动跑 V3 |
| 断言脚本 | `doc/plan/verify_multi_audio.sh`（12 条 psql 断言；原 `scripts/`，后移至 `doc/plan/`）在容器内 `bash -s` 执行；示例数据 `doc/plan/sample-multi-audio.sql`（id 900001~900007）导入 fresh 库 |

---

## 3. §7.1 ~ §7.6 逐项结果

图例：✅ 通过　⚠️ 通过但有偏差/仅静态审查　❌ 失败　⬜ 未验证（原因见 §6）

### §7.1 A. 空库（全新安装）

执行：`open_music_fresh` 空库 → 启动应用 → Flyway V1/V2/V3 自动迁移 → 容器内跑 `doc/plan/verify_multi_audio.sh`（原 `scripts/`，后移至 `doc/plan/`）。

| 断言 | 结果 | 证据 |
|---|---|---|
| `flyway_schema_history` 含 V1、V2、V3 且 `success = t` | ✅ | verify 断言 1~3 PASS；应用启动日志 `Successfully applied 3 migrations` |
| `audio_content_type where status=0` = 3，code 依次 `music/audiobook/movie` | ✅ | verify 断言 PASS；首页内联数据 `channels` = `[{"code":"music","name":"音乐","episodeUnit":"首","collectionUnit":"张","sort":1},{"code":"audiobook","name":"有声小说","episodeUnit":"集","collectionUnit":"部","sort":2},{"code":"movie","name":"电影音频",...}]` |
| `music_info` 含 `content_type / collection_id / episode_no / duration_seconds`，`content_type NOT NULL DEFAULT 'music'` | ✅ | verify 断言 PASS；`information_schema` 查询 4 列齐全、`is_nullable=NO`、`column_default='music'::character varying` |
| `audio_collection` 存在 + 两个索引 `uk_audio_collection_type_title_alive`、`idx_audio_collection_type_sort` | ✅ | verify 断言 PASS；`pg_indexes` 另见 `idx_music_info_type_sort`、`idx_music_info_collection`、`uk_audio_content_type_code_alive` 等共 9 个 |
| `music_info where content_type is null` = 0 | ✅ | verify 断言 PASS |
| **脚本总计** | ✅ | `PASS=12 FAIL=0`（fresh 与 legacy 两库均同） |
| 新代码在未迁移库上的表现（补充） | ✅ | legacy 仅迁到 V2 时启动新代码，`GET /` = **500**（缺列），符合「必须先迁移再上新代码」的预期 |

### §7.1 B. 存量库（升级路径，最关键）

第一步：`--spring.flyway.target=2` 只迁到 V2 → `open_music_legacy`：`music_info` 1885 行，`flyway_schema_history` version 1/2 success，4 个新列 0 个，无 `audio_collection`。停旧进程后正常启动跑 V3。

| 断言 | 结果 | 证据 |
|---|---|---|
| 迁移前后 `count(*) from music_info where status <> 2` 完全一致 | ✅ | 迁移前 1865 / 迁移后 1865（总行 1885，其中 status=2 共 20 行） |
| `content_type, count(*) group by 1` 只有 `music` 一行 | ✅ | 升级后直接查：`music|1865`（NULL=0、非字典值=0） |
| `content_type <> 'music'` = 0 | ✅ | 同上 |
| 升级后 4 列 / 2 表 / 索引齐全 | ✅ | verify 断言 12/12 PASS；`music_info` 共 13 列、`audio_collection` 存在 |
| 升级后首页可用 | ✅ | `GET /` = 200，1,208,825 字节；内联数据 `channels` 3 个、`tracks` = 1864、`collections` = 0 |
| 迁移重跑幂等 | ✅ | 把 `V3__multi_audio_homepage.sql` 原文对已升级库连续 `psql -f` 跑 2 次：exit 0、无 ERROR，字典仍 3 行、`content_type IS NULL` 仍 0 |
| **回滚演练（一）：仅剩 V1/V2 迁移的镜像连同一个库** | ✅ | 用 `--spring.flyway.locations=filesystem:<只含 V1/V2 的目录>` 启动当前 jar：日志 `Successfully validated 3 migrations` → `Current version of schema "public": 3` → **WARN `Schema "public" has a version (3) that is newer than the latest available migration (2) !`** → `Schema "public" is up to date. No migration necessary.`，应用启动成功、`GET /` 200 |
| **回滚演练（二）：真正的旧版代码（`16fb30d`，master 基线）连同一个已升级库启动** | ✅ | `git archive 16fb30d` 导出源码到临时目录，`mvn -o -q -DskipTests package` 构建旧 jar，指向 `open_music_legacy`：
- Flyway 同样只 WARN（同上）；`Started Application in 14.219 seconds`
- 旧版首页 `GET /` = **200**，1,051,265 字节；内联 `playMusic([[{...}]])` 解析出 **1864 条**（与新版本在同一库上 `tracks` 的 1864 条一致）
- 旧版后台：`/admin/login` 200 → `/admin/loginTo` 302 → `/admin/index` 200
- **旧版写入**：`POST /admin/createOrUpdateMusic`（旧 payload，无 contentType/collectionId/episodeNo/durationSeconds）→ `{"code":0,"msg":"操作成功"}`；库里新行 `content_type='music'`（**DB DEFAULT 兜底**）、`collection_id/episode_no/duration_seconds` 全 NULL
- **旧版更新含新字段的行不丢数据**：先把该行改成 `content_type='audiobook', collection_id=900001, episode_no=7, duration_seconds=321`，再走旧版 `createOrUpdateMusic`（改 artist/sort）→ 库里 `QA旧版写入测试|QA作者改|998|audiobook|900001|7|321`，4 个新列**原样保留**
- **语义局限（非缺陷，记录）**：把存量可播放行 id=824 改成 `content_type='audiobook'` 后，旧版首页仍把它当普通音乐展示（旧代码不感知 `content_type`）；新版首页则识别为「合集不存在的孤儿集」并降级进 `tracks`（`contentType=audiobook, collectionId=900001, episodeNo=3, durationSeconds=180`） |

**回滚可行性结论（PostgreSQL）**

1. **DDL 可事务回滚**：实测在单事务内依次 DROP 5 个索引 + 4 列 + 2 表 → 中间态 `music_info` 剩 9 列、行数仍 1885、`audio_collection`/`audio_content_type` 消失；`ROLLBACK` 后 schema 完好（`content_type` 列在、`audio_collection` 在、NULL=0）。说明 PostgreSQL 支持 DDL 事务，紧急回滚可包在事务里。
2. **无枚举类型残留风险**：`content_type` 是 `varchar(32)` + 字典表 `audio_content_type`，**不是** PostgreSQL `ENUM` 类型；不需要 `DROP TYPE`，也没有「枚举值无法删除」的锁死问题。
3. **`NOT NULL DEFAULT 'music'` 列可安全 DROP**：PostgreSQL 支持带默认值/非空的列直接 `DROP COLUMN`（元数据操作，不重写表），实测 drop 后无异常。
4. **旧版本对已升级库零感知**：旧镜像（只认识 V1/V2）能正常启动、读、写、更新（见上表），只多一条 Flyway WARN；不会自动降级/破坏数据。
5. **真实回滚的代价与注意点**：
   - DDL 回滚会永久丢弃 `audio_collection` 全部合集与已填写的 `content_type/episode_no/duration_seconds` 数据，属破坏性操作，**回滚前必须 `pg_dump` 备份**；
   - 若只回滚表结构而不处理 `flyway_schema_history`，旧版能容忍（仅 WARN），但**新版再次启动会因「history 有 V3、对象已不存在」而 validate 失败**；因此手工回滚脚本必须附带 `DELETE FROM flyway_schema_history WHERE version = '3';`
   - 回滚后旧版首页会把 audiobook/movie 条目当普通音乐平铺展示（语义退化，不丢数据）。
6. 综合：**PG 下回滚可行性成立（中风险，需备份 + 清理 history）**；推荐优先「只回滚应用镜像、不回滚库」（实测可行），而非反向 DDL。

### §7.2 编译

| 项 | 结果 | 证据 |
|---|---|---|
| `mvn -q -DskipTests compile` | ✅ | PowerShell，EXIT=0 |
| `mvn -q -DskipTests package` | ✅ | BUILD SUCCESS，`target/woodwhales-music.jar` 产出（验证时也用它启动 3 个实例） |
| 实体注解/字段映射自查 | ✅ | `MusicInfo`：`@TableId(ASSIGN_ID)`+`ToStringSerializer`、`@TableLogic(delval="2")` 在 `status`、`@TableField("content_type"/"collection_id"/"episode_no"/"duration_seconds")` 齐全（MusicInfo.java:32-95）；`AudioCollection`：`@TableId(ASSIGN_ID)`（:40-42）、`@TableField` 齐全、`@TableLogic(delval="2")`（:77-79）；`AudioContentType` 同风格 |
| `mvn test` | ⚠️ 无法执行有意义用例 | `pom.xml:279-285` surefire 配置 `<skip>true</skip>`（**既有配置，非本分支引入**）。实测 `mvn -o test -Dtest=PasswordTest` BUILD SUCCESS 但无 `Tests run`（0 用例）。`src/test` 内 `ApplicationTests` 是 `@SpringBootTest`，默认数据源指向 dev 库 5434 —— **为保护 dev 库刻意不跑上下文加载测试** |

### §7.3 接口级（全部带登录 cookie，实测 HTTP 响应体）

| # | 设计场景 | 结果 | 实测 |
|---|---|---|---|
| 1 | `POST /admin/createOrUpdateMusic`：audiobook + 存在合集 + episodeNo=3 + durationSeconds=1320 | ✅ | 200 `{"code":0,"msg":"操作成功"}`；DB 落地 `content_type=audiobook, collection_id=<合集>, episode_no=3, duration_seconds=1320` |
| 2 | 同上但 contentType=podcast | ✅ | 400 `{"code":-1,"msg":"内容类型不合法：podcast"}`；库中无新行 |
| 3 | audiobook + movie 频道合集 | ✅ | 400 `{"code":-1,"msg":"合集与内容类型不一致"}` |
| 4 | `POST /admin/pageCollection`（无 contentType） | ✅ | 200 `{"code":0,"count":9,"data":[...]}`（按 sort asc、id desc；首行为 sort 最小的合集） |
| 5 | 同 content_type+title 连建两次 | ✅（DB 唯一索引分支仅静态审查） | 第一次 200；第二次 400 `{"code":-1,"msg":"同一频道下已存在同名合集：QA测试合集A"}`。代码层 `AudioCollectionService.createOrUpdate` 先查重（`ne(id)`）再兜底捕获 `DuplicateKeyException` 转 `BusinessException`（对应部分唯一索引 `uk_audio_collection_type_title_alive`）；**并发下真正命中索引冲突的分支未做压测** |
| 6 | `POST /admin/deleteCollection` | ✅ | 200 `data=true`；再次删除同 id → 200 `data=false`；删不存在 id → 200 `data=false`；DB：合集 `status=2`，其下 `music_info` 行未变；首页该合集消失、原集 `QA有声第3集`(id `2134908037658714113`, episodeNo=3, durationSeconds=1320) **降级进 `tracks`**（`tracks` 1851→1852） |
| 7 | `POST /admin/detailMusic` | ✅ | 200，返回 `contentType/collectionId/episodeNo/durationSeconds`（`collectionId` 为字符串雪花 id） |

补充接口用例（覆盖任务书第 1 项要求）：

| 场景 | 结果 | 实测 |
|---|---|---|
| 新增合集（audiobook / movie） | ✅ | 均 200 `code=0`，DB 复核 |
| 合集 title 为空 / 缺字段 | ✅ | 400 `{"code":-1,"msg":"合集标题不允许为空"}` |
| 合集 contentType 非法 | ✅ | 400 `{"code":-1,"msg":"内容类型不合法：podcast"}` |
| 更新合集（正常 / 改成重名 / id 不存在） | ✅ | 200 / 400 重名文案 / **404** `{"code":404,"msg":"合集不存在或已删除，id=..."}` |
| `detailCollection`（存在 / 不存在 / id=null） | ✅ | 200（id 字符串化）/ 404 `{"code":404,...}` / 400 `{"code":-1,"msg":"合集id不允许为空"}` |
| `pageCollection` 按 contentType 过滤 / 分页 | ✅ | audiobook 过滤 `count=6`；`page=2,limit=2` 正常返回 |
| music 频道 album 为空（全空格） | ✅ | 400 `{"code":-1,"msg":"专辑名称不允许为空"}` |
| music 频道带 album + durationSeconds=215 | ✅ | 200，DB 落地 `content_type=music`（缺省）/ `duration_seconds=215` |
| audiobook 频道 album 为空 | ✅ | 200（`album` 不再强制必填，符合 §6-4 决策） |
| `episodeNo=0` | ✅ | 400 `{"code":-1,"msg":"集序号不能小于1"}` |
| `durationSeconds=-5` | ✅ | 400 `{"code":-1,"msg":"时长不能小于0"}` |
| 引用不存在的合集（collectionId=999999999） | ✅ | 400 `{"code":-1,"msg":"所属合集不存在或已删除"}`（不是 500） |
| musicName / artist 为空 | ✅ | 400「音乐名称不允许为空」/「作者不允许为空」 |
| 不带 collectionId 但传 episodeNo=5（设计：应被清空） | ✅ **已修复（首轮为 ⚠️ HTTP 500 / D1，复验通过见 §8）** | 首轮：500 `{"code":-1,"msg":"服务器内部错误"}`；补传 `linkList:[]` 后 200 且 DB `episode_no=NULL`。**复验（1451f11 后）**：不传 `linkList` 直接 **200 `{"code":0,"msg":"操作成功"}`**，DB `content_type='music'`、`collection_id=NULL`、`episode_no=NULL`（清空语义生效，见 §8.1） |
| 省略 contentType（应默认 music） | ✅ **已修复（首轮为 ⚠️ HTTP 500 / 同 D1，复验通过见 §8）** | 首轮：同上 500；复验：不传 `linkList` 也 200，DB `content_type='music'`（DEFAULT 兜底） |
| `pageMusic` / `exportMusic` | ✅ | `pageMusic` 200 `count=1867`；`exportMusic` 200 `totalCount=1865`，导出 5 列（序号/音乐名称/专辑/作者/**内容类型**，值为中文频道名） |

未登录访问（`WebSecurityConfig` 未改，用于确认行为与既有页面一致）：

| 请求 | 结果 |
|---|---|
| `GET /admin/collection`、`/admin/index`、`/admin/add` | 全部 **401**（不是 302 重定向） |
| `POST /admin/pageCollection`、`/admin/pageMusic`、`/admin/createOrUpdateCollection`、`/admin/deleteCollection`、`/admin/detailCollection` | 全部 **401** |

> 备注：设计 §7.5 写「未登录访问 `/admin/collection` 被重定向登录页」，实测是 **401**（`AuthenticationException` → `ControllerExceptionHandler` 401 JSON），与既有 `/admin/index` 等页面行为完全一致 —— 属设计文档描述不精确，实现与现状一致，不记缺陷。

### §7.4 页面级（首页）

| 检查点 | 结果 | 证据（CDP 实测 DOM/Network/console） |
|---|---|---|
| 三 Tab 顺序 `音乐 / 有声小说 / 电影音频`，默认「音乐」（music）选中，无「全部」Tab | ✅ | `#tabs .tab` → `[{music,音乐,active:true,aria-selected:true},{audiobook,有声小说},{movie,电影音频}]` |
| 切 Tab 无新请求 | ✅ | `Network.requestWillBeSent` 在切 Tab 期间无新增条目 |
| 音乐频道：单曲区 + 有合集时合集区 + 中间分隔线 | ✅ | 构造 music 合集（2 集）后：`#playlist > li` 依次 `sec|单曲 · 1849 首` → `gsep main` → `sec|音乐 · 1 张` → `li.col-group`（`col-group` 位于第 1852 个节点/共 1853） |
| 合集分组：默认前 5 集 + 「展开全部（共 N 集）」，点「收起」回 5 集；点合集标题行折叠/展开 | ✅ | 7 集合集初始 5 行 + `展开全部（共 7 集）`；点击后 7 行 + `收起`；再点回 5 行；点 `.col-head` → `li.col-group`（去掉 `open`，`aria-expanded=false`），再点恢复 |
| 合集内条目顺序 | ✅ | `共 2 首` 下 `孤勇者 1:01` → `关于郑州的记忆 2:05`（episodeNo 升序）；7 集合集 1..7 顺序；后端对 `episode_no` 为空的行补 1..N（JSON 级核对各合集 `episodeNos` 为 1..N） |
| 上一首/下一首只在当前频道视野内循环、跨 Tab 不串台 | ✅ | music：`playingId 617 → next 382 → prev 617`；切到 movie 后 `playingId=null`、`#player audio` 移除、高亮清零、`pTitle` 复位；再切回 audiobook 不「复活」 |
| 正在播放行有标记 + 加粗；重复点击同一行 = 播放/暂停 | ✅ | `li.song.playing` / `li.ep.playing`（`style.css:282-285` 的 `li.playing` 音符背景 + `font-weight:bold`）；再点正在播行 → 暂停（`paused`），再点恢复 |
| 点播放触发 `POST /clickPlay?t=...` 且页脚点击数更新 | ✅ | 真实鼠标手势（`Input.dispatchMouseEvent`）后网络出现 `POST /clickPlay`；`#siteStatistics` 变为「访问人次：16834，点击人次：22359」 |
| 无 `durationSeconds` 不渲染时长；无 `coverUrl` 首字色块 | ✅ | 无时长行无 `.dur` 节点；id=8 无封面行 → 色块文本「超」，`background:hsl(296, 26%, 31%)` |
| 有封面用 `<img>` | ✅ | 音乐频道 1851 个 `li.song` 内 1851 个 `<img>` |
| **XSS：标题含 `</script>`、引号、`&`、emoji** | ✅ **安全** | 构造单曲（id=4）与合集（900005）标题 `</script><script>alert("xss")</script><img src=x onerror=alert(1)> & "双引号" '单引号' 😀 </SCRIPT>`；页面内联 JSON 中 `<` → `<\/`（即 `<\/script>`，**JSON 内无字面 `</script>`**）、`&` → `\u0026`、`"` → `\"`、emoji → `\uD83D\uDE00`；浏览器实测无 alert 弹窗、无异常（`exceptions=[]`），标题以纯文本渲染（DOM 侧再经 `haEscapeHtml`）；`<img src=x onerror>` 未被执行 |
| 空合集照常展示 | ✅ | audiobook 有 `col-head` `共 0 集`；movie 有 `共 0 段`，展开后 `.eps` 为空 |
| 孤儿集降级进 `tracks` | ✅ | 见 §7.1 回滚演练与 §7.3-#6：删除合集后原集进 `tracks`（JSON 与 DOM 双级确认） |
| `AudioPlayer.loadList` 切频道后播放列表/高亮/进度不串 | ✅ | 切频道后 `playingId` 命中判断基于 `data-track-id`（`script.js:206-212`），不在新序列则 `clearPlaying()`；实测切 movie 后 `audio` 移除、`#pTimer` 归零显示 `0:00 / 0:00` |
| `localStorage.repeat / shuffle / volume` 保留 | ✅ | 预置 `repeat=2, shuffle=true, volume=0.3` 后刷新：`#btnRepeat` class 含 `repeat all`、`#btnShuffle` 含 `shuffle enable`、`#volSlider aria-valuenow=30`、`localStorage` 值不变；默认 Tab 回到 music |
| 窗口 ≤700px：`#player/#board` 宽 85%、音量条隐藏（沿用旧断点） | ✅ | `audio-home.css:404-409`：`#player,#board{width:85%}`、`.volume{display:none}`；680px 视口实测 `board=578px（=85%）`、`player=628px`（85% 内容宽 + 50px 内边距，`content-box`）、`#volumeDiv display:none`、`documentElement.scrollWidth=680=clientWidth`（无横向溢出）；350px 以下另有 82% 兜底规则（静态审查） |
| 页脚 fixed 不遮挡最后一行（adjustPadding 仍生效） | ✅ | `templates/index.html:154-160` `adjustContentPadding()` 仍设置 `content.style.paddingBottom = footer.offsetHeight + 'px'`，并监听 `resize`（旧 `adjustPadding` 更名保留逻辑） |
| 长标题/边界不溢出 | ✅ | 176 字符单曲标题 + 162 字符合集标题：`.song .m` / `.col-title` `nowrap+ellipsis`（实测 `scrollWidth 2106 > clientWidth 337`），`#board` 500/500 无横向溢出，页面 `docScrollW=docClientW=1424` |
| 大量条目 | ✅（性能观察） | 单页 `tracks` 1864 + `li` 1853 行；首屏内联 JSON 约 1.2MB、累计请求 3696（封面图占绝大多数）；无异常、渲染可接受 → 记为性能观察点，非缺陷 |
| console / 异常 | ✅ | 仅 `播放失败：NotAllowedError/AbortError` 的 `console.warn`（已被 `play().catch` 捕获，出现于纯 DOM `.click()` 场景）；`Runtime.exceptionThrown = 0` |

### §7.5 页面级（后台）

| 检查点 | 结果 | 证据 |
|---|---|---|
| `/admin/add` 新增时内容类型默认「音乐」 | ✅ | 表单 `dataForm.contentType='music'`；`el-select` 显示「音乐」 |
| 选「有声小说」后合集下拉只剩有声小说合集 | ✅ | `collectionOptions`：全部 9 → audiobook 过滤 6（`add.html` 的 computed 按 contentType 过滤 + `onChangeContentType` 清空不属于新频道的 collectionId） |
| 切频道清空合集（联动） | ✅（首轮有 D2 小瑕疵）→ ✅ **已修复（1451f11，复验见 §8.2）** | 首轮：`onChangeContentType` 后 `collectionId=null` 但集序号输入框被钳制显示 `1`。**复验**：改为 `v-if="dataForm.collectionId"` 条件渲染 + `watch('dataForm.collectionId')`；清空合集或切回「音乐」后**集序号输入框完全不存在**（`hasNumberInput:false`、`episodeNo:null`），仅显示灰字「未选择合集，不参与合集编号」 |
| 不选合集时集序号不可填 | ✅（复验浏览器实测，原为静态审查） | 复验（1451f11）：无合集时 DOM 中无 `el-input-number`，灰字提示「未选择合集，不参与合集编号」；选了合集后输入框出现且默认值 `1`（见 §8.2） |
| 编辑回显 4 个新字段 | ✅ | `/admin/add?id=<QA有声条目>`：内容类型「有声小说」/ 所属合集「QA回显合集」/ 集序号「4」/ 时长「125」；`vm.dataForm` 一致（`collectionId` 为字符串雪花 id） |
| 「读取时长」按钮 | ⚠️ 仅降级分支实测 | 无音频链接时 `$message.warning("请先填写音频链接")`（实测）；**成功读取分支未在浏览器实测**（临时环境无跨域可访问音频）。静态审查：`new Audio(audioUrl)` + `loadedmetadata` → `Math.round(audio.duration)`，异常/超时 `$message.warning` 降级，逻辑合理（见 §6） |
| music 频道 album 必填前端动态校验 | ✅ | music 频道空专辑时 `validateField('album')` 报「请输入专辑」；audiobook 频道不拦截 |
| `/admin/index` 类型列 + 时长列 | ✅ | 表头含「类型」「时长」；类型列显示「有声小说」，时长列 `15:00 / 20:00 / 25:00`（mm:ss 补零）；无时长显示 `--` 分支由代码审查确认（`formatDuration`），浏览器未构造无时长行断言 |
| 「合集管理」入口 | ✅ | 按钮存在（`onCollection` 跳 `./collection`），合集页直接访问 200、功能全通 |
| `/admin/collection` 分页 / 按频道过滤 | ✅ | 首屏 `total=9`；切换 audiobook → `total=6`；内容类型列显示中文名 |
| 新增合集（UI） | ✅ | dialog 填 `movie / QA界面新增合集 / sort 9` → 提交后 dialog 关闭、`total=10` |
| 重名校验提示（UI） | ✅ | 再次提交同名 → dialog 保留、提示 `["请求失败: 400","同一频道下已存在同名合集：QA界面新增合集"]`（`showError` 优先展示后端 `msg`） |
| 删除合集（UI）+ 确认文案 | ✅（首轮文案缺条目数，D4）→ ✅ **已修复（1451f11，复验见 §8.3）** | 首轮：`删除后其下条目将变为未分组条目（不删除音频），是否确认删除合集「QA界面新增合集」?`（无 N）。**复验**：N>0 时文案含条目数（实测 3 集 → `删除后其下 3 个条目将变为未分组条目（不删除音频），确认删除合集「示例·有声小说甲」?`），N=0 时为 `该合集下暂无条目（0 个），确认删除合集「…」?` |
| 浏览器异常 | ✅ | `exceptions=[]` |

### §7.6 回归清单（不能坏的老功能）

| # | 项 | 结果 | 证据/说明 |
|---|---|---|---|
| 1 | 存量音乐频道列表条数/顺序与升级前一致（sort 升序 + gmtModified 降序） | ⚠️ 条数一致，逐元素顺序未比对 | 同一存量库上：旧版首页内联 `playMusic` 数据 **1864 条**，新版首页 `tracks` **1864 条**，id 集合均含 824；服务层查询 `orderByAsc(contentType, status, sort).orderByDesc(gmtModified)` 与旧实现「sort asc, gmtModified desc」在单频道下等价（代码审查）→ 逐条顺序因快照已清理未做机器比对 |
| 2 | 导出 `/admin/export` 仍可用，只多「类型」列 | ✅ | `POST /admin/exportMusic` 200 `totalCount=1865`，5 列含「内容类型」中文频道名 |
| 3 | 标签展开/新增/更新（`music_tag` 链路） | ⬜ 未运行时回归 | 本分支对该链路 0 diff（`git diff 16fb30d..HEAD --stat` 未含 `saveOrUpdateTagList/saveOrUpdateTag`）；未做运行时回归 |
| 4 | 站点配置（友链、访问计数、`robots.txt`、版本号） | ⚠️ 计数已验证，其余代码审查 | 访问/点击人次实测更新（`16834 / 22359`）；`showFriendly`、`robots.txt`、`appVersion` 代码未改（`ViewController.index` 仅把 `musicInfoList` 换成 `homeAudioData`，`SysConfigService.addMusicSite` 保留） |
| 5 | `sysConfig` 页面保存/读取 | ⬜ 未运行时回归 | 本分支 0 diff；未做运行时回归 |

---

## 4. 缺陷清单

> 级别定义：P0 阻断发布；P1 主要功能不可用；P2 局部/边界缺陷、有绕行方案；P3 文案/一致性瑕疵。

### D1（P2，**非本分支引入，pre-existing**）`POST /admin/createOrUpdateMusic` 省略 `linkList` 时 500

> **状态：✅ 已修复（1451f11）并经 QA 接口级复验通过，见 §8.1。**

- 位置：`src/main/java/org/woodwhales/music/service/music/impl/MusicLinkServiceImpl.java:77`（`for (MusicInfoLinkDetailVo detailVo : linkList)` 未判空；判空只在 :67 做了「为空且库中已有链接」分支）；调用点 `src/main/java/org/woodwhales/music/service/music/impl/MusicServiceImpl.java:473`
- 现象：请求体不带 `linkList` 字段，且该音乐在 `music_info_link` 无既有链接时 → `NullPointerException` → `ControllerExceptionHandler` 兜底 → **HTTP 500 `{"code":-1,"msg":"服务器内部错误"}`**
- 复现（实测 M6 / M10）：
  ```
  POST /admin/createOrUpdateMusic   (带 JSESSIONID)
  {"musicName":"QA孤儿序号","artist":"QA作者","album":"QA专辑","sort":105,"contentType":"music","episodeNo":5}
  → 500 {"code":-1,"msg":"服务器内部错误"}
  （补上 "linkList":[] 后 → 200 {"code":0}，且 episode_no 被清为 NULL）
  ```
- 期望：不传 `linkList` 应按「无链接」处理（`LinkStatusEnum.UN_LINKED`），返回 `code=0` 并正常保存；或返回 400 业务提示，不应 500。
- 影响面：`admin2/add.html` 前端始终序列化 `linkList` 数组，**浏览器路径不触发**；脚本/第三方直连 API 会命中。失败请求整体事务回滚，无脏数据（实测）。
- 建议修法方向：`MusicLinkServiceImpl.createOrUpdate` 的 `for` 循环用 `if (CollectionUtils.isNotEmpty(linkList))` 包裹（或循环前 `linkList = Objects.isNull(linkList) ? Collections.emptyList() : linkList`），与 :67 的判空口径对齐。
- 说明：`git diff 16fb30d..HEAD -- <该文件>` 为 0 行，非本分支回归；本次验证未修复（按约定不改产品代码）。

### D2（P2，前端 UI 一致性）切换频道后「集序号」输入框显示被钳制为 1

> **状态：✅ 已修复（1451f11）并经 QA 浏览器级复验通过，见 §8.2。**

- 位置：`src/main/resources/templates/admin2/add.html:73`（`<el-input-number v-model="dataForm.episodeNo" :min="1" :disabled="!dataForm.collectionId">`）与 `add.html:370` / `:378`（`onChangeContentType` 把 `episodeNo` 置 `null`）
- 现象：编辑一条「有声小说 + 已选合集 + 集序号 4」的条目，把内容类型改成「电影音频」→ `dataForm.collectionId` 正确变为 `null`、合集下拉清空，**但集序号输入框显示 `1`**（Element-UI 把 `null < min` 钳制回 min 并回写 v-model）
- 实际影响：提交前 `add.html` 会把「无 collectionId」的 `episodeNo` 归一为 `null`（约 `:664` / `:736`），后端 `MusicCreateOrUpdateRequestBody.trim()` 也会清空；**落库结果为 `episode_no = NULL`（实测正确）**，故只影响界面观感，不产生错误数据
- 复现：`/admin/add?id=<audiobook 集>` → 打开浏览器控制台执行 `vm.onChangeContentType('movie')`（或 UI 改下拉）→ 观察「集序号」显示 `1`、`vm.dataForm.episodeNo === 1`
- 期望：无合集时集序号显示为空（disabled 空值）
- 建议修法方向：`onChangeContentType` 中在置空后 `this.$nextTick(() => { this.dataForm.episodeNo = null; })`，或该 `el-input-number` 改用 `v-if="dataForm.collectionId"` / 绑定 `:value` 而非 `v-model`，或在 `:disabled` 时显示占位空值

### D3（P2，体验缺口，对应偏差⑥）后台音乐列表无「内容类型」筛选

> **状态：✅ 已修复（1451f11）并经 QA 浏览器级复验通过，见 §8.1。**

- 位置：`src/main/resources/templates/admin2/index.html`（列表查询区只有关键字；`pageMusic` 请求体无 `contentType` 字段）、`MusicServiceImpl.pageMusic`
- 现象：列表新增了「类型」列，但无法按频道过滤/排序，混合分页中定位某个 audiobook/movie 条目只能逐页翻
- 建议：`PageMusicQueryRequestParam` 增 `contentType`（可空）+ `pageMusic` 加条件 + 列表查询条加频道下拉

### D4（P2，体验/文案，对应偏差⑦）删除合集确认框未显示条目数

> **状态：✅ 已修复（1451f11）并经 QA 浏览器级复验通过，见 §8.3。**

- 位置：`src/main/resources/templates/admin2/collection.html` `onDelete()` 的 `$confirm` 文案
- 现象：实际文案为 `删除后其下条目将变为未分组条目（不删除音频），是否确认删除合集「XXX」?`；设计 §2.3-4 要求说明「其下 **N** 集将变为未分组条目」
- 建议：后端 `pageCollection`/`detailCollection` 已返回 `episodeCount`，`onDelete(row)` 直接拼 `row.episodeCount` 即可（`0 集` 时可省略该句）

### D5（P3，一致性，对应偏差③）后台合集分页排序与首页合集排序口径不同

- `AudioCollectionService.pageCollection`：`sort asc, id desc`（无 `content_type` 优先）；首页 `listAllEnabled`：`content_type asc, sort asc, id desc`
- 影响：后台分页里不同频道合集按 `sort` 混排，与首页展示顺序不一致；不影响功能。可接受，建议文档/注释里注明口径差异。

---

## 5. 工程师 10 条偏差审视意见

| # | 偏差 | 意见 | 理由/实测 |
|---|---|---|---|
| ① | 新增 `AudioCollectionIdRequestBody` | **接受** | `detailCollection` / `deleteCollection` 需要 id 入参校验（`id=null` → 400「合集id不允许为空」，实测）；与既有 `MusicIdRequestBody` 风格一致；雪花 id 前端按字符串传，`Long` 反序列化正常（实测 `"900003"` → 200） |
| ② | `BusinessException` 走 HTTP 400 + `code=-1` | **接受** | 与管理端 axios 拦截器既有约定一致（`error.response.data.msg` 可直接展示）；实测 400 文案全部友好落地（重名、跨频道、专辑必填、集序号/时长越界等）；唯一遗憾是前端提示前缀 `请求失败: 400`（既有拦截器行为，非本次引入） |
| ③ | 合集排序 `content_type asc, sort asc, id desc` | **接受，但记录口径差异（D5）** | 首页按频道分组展示，`content_type` 优先让「先建频道先出」稳定；后台分页 `sort asc, id desc` 未同步，属可接受差异 |
| ④ | `exportMusic` 行数口径不变（`size + 3`） | **接受** | 实测 `totalCount=1865`（与 `status<>2` 数一致）、导出 5 列含「内容类型」中文频道名，`export.html` 再加一行列说明，口径清晰 |
| ⑤ | `verify_multi_audio.sh` 被 `.gitignore` 忽略，`git add -f` 入库 | **接受（已处理：后移至 `doc/plan/verify_multi_audio.sh`）** | 脚本已入库可用（本次在临时容器内直接跑出 `PASS=12 FAIL=0`，fresh/legacy 两库均通过）；后续处理：QA 建议的 `.gitignore` 例外改为**把脚本迁到 `doc/plan/`**（`scripts/` 在 `.gitignore` 里是仓库既定约定「一次性运维脚本不入库」），文档与命令示例已同步改为 `doc/plan/verify_multi_audio.sh` |
| ⑥ | `admin2/index` 未做类型筛选 | **接受但记 D3（P2 体验缺口）** | 列已展示中文类型名；筛选缺失影响运营效率 |
| ⑦ | 删除确认文案无条目数 | **接受但记 D4（P2）** | 文案已说明「其下条目将变为未分组条目（不删除音频）」，语义完整，仅缺 N 集数字（`episodeCount` 已在分页数据里） |
| ⑧ | `detailCollection` 已实现但前端编辑用行数据 | **接受** | 行数据已含 `id/contentType/title/sort`（编辑表单无 `episodeCount` 等字段），少一次请求；`detailCollection` 实测可用（200/404/400 全通），为后续/接口调用保留合理 |
| ⑨ | `MusicInfo.status` 带 `@TableLogic(delval="2")` 导致老 `listMusic()` 查不出 `status=1` 行，沿用同口径 | **接受（需修正文档表述）** | MyBatis-Plus 逻辑删除自动附带 `status = 0`，故 `status=1` 行在旧 `listMusic()` 与新 `listPlayableRows()` 中都不展示 —— 两者口径一致。实测：向 fresh 库插入 `status=1` 行 `id=777001, title='QA停用行'` 后首页不渲染（`document.body.textContent.indexOf('QA停用行') = -1`）。但设计文档 §2.3-2 / §6-5 写「现状首页展示停用行、P0 保持现状」本身不准确，建议设计文档补注；如产品真想要「停用=隐藏」，当前实现已天然满足 |
| ⑩ | `musicInfoList` model 属性移除但 `listMusic()` 保留 | **接受** | 旧模板 `playMusic([[${musicInfoList}]])` 已整体移除（新模板改 `initHomeAudio([[${homeAudioData}]])`）；全 `src` grep 无 `playMusic(` 调用残留，`musicInfoList` 仅剩 `admin2/export.html` 的 `dataForm.musicInfoList`（导出接口字段）与后端无关变量名；`listMusic()` 仍被 `exportMusic` 使用（实测导出正常） |

---

## 6. 未验证项与风险清单

| # | 未验证项 | 为什么没验 | 建议怎么补 |
|---|---|---|---|
| 1 | 「读取时长」**成功读取**分支（浏览器） | 临时环境无「可跨域访问的真实音频链接」（minio 未起、外网音频不可控） | 起本地 minio 或指向真实 mp3：验证 `Math.round(audio.duration)` 回填、以及跨域/404 时 `$message.warning` 降级 |
| 2 | **某频道无任何内容**时的空态「该频道暂无内容」（`script.js:680`） | `audio_content_type` 由内存缓存（`@PostConstruct` 预热）读取，临时改库不会立即生效，需重启实例；未为此单独重启 | 起一实例前把字典某频道 `status=2`（或删掉该频道全部条目）→ 首页看 `.empty` 文案；纯前端 1 分钟可补 |
| 3 | `status=1` 停用行的首页排除（旧/新口径对比） | 已验证新版不展示（见偏差⑨）；未在**旧版**上重复同一构造 | 如需 100% 对齐文档，用旧 jar 连同一库再查一次首页 JSON 是否含 `QA停用行` |
| 4 | 后台 `/admin/add` 「不选合集时集序号 disabled」的**浏览器态** | 只做代码审查（`add.html:73 :disabled`） | CDP 查 `input[disabled]` 属性即可 |
| 5 | `/admin/index` 无时长行显示 `--` | 浏览器实测到的行都有时长 | 构造一条 `duration_seconds IS NULL` 的行刷新列表断言 `--` |
| 6 | `mvn test` 真正跑用例 | `pom.xml:283` surefire `<skip>true</skip>`（既有）；强行启用会拉起 `@SpringBootTest` 连 dev 库 5434，**违反环境隔离约束** | 若需要：`-Dsurefire.skip=...` 配合 `PG_PORT/PG_DATABASE` 指向临时库再跑，或把 `ApplicationTests` 加 `@ActiveProfiles("test")` + H2/临时 PG |
| 7 | 并发下合集唯一索引冲突（`DuplicateKeyException` 分支） | 单线程功能测试命中不到 DB 冲突（Service 先查重） | 两个并发请求同建同名合集，或直接 SQL 并发插入观察是否仍是 400 友好文案（而不是 500） |
| 8 | 回归 #3 标签链路、#5 sysConfig 页面（保存/读取） | 本分支这两处 0 diff；时间用于新功能深度验证 | 升级后人工点击一次即可（低风险） |
| 9 | 首页「>1000 条 / 多频道满配」的**性能**（内联 JSON 1.2MB、首屏 ~3696 请求、1853 行 DOM） | 属性能量级观察，非功能缺陷 | 若线上条目继续增长，建议 P1 做封面缩略图/懒加载/CDN；当前数据量下可用 |
| 10 | 旧版「跨 Tab 播放」相关回归（旧版无 Tab，不适用） | — | — |

**风险清单**

- R1（中）：`audio_content_type` 走内存缓存，字典若未来在后台可改，需确保调用 `evictCache()`；当前仅迁移写入，无风险。
- R2（中）：回滚若只回滚表结构不清理 `flyway_schema_history` 的 V3 行，新版再次启动 validate 会失败 → 回滚脚本必须带清理语句（见 §7.1 结论 5）。
- R3（低）：`episode_no` 无唯一约束，同一合集内可能出现重复集序号（前端 `onChangeCollection` 会自动补 1，但 API 可绕）；当前排序 `episode_no, sort, id` 稳定，不阻断。
- R4（低）：首屏一次性下发所有频道的全部条目与封面 URL，条目增长后体积线性上升（当前 ~1.2MB）。
- R5（低）：`pageCollection` 与首页合集排序口径不同（D5）。

---

## 7. 清理确认

| 资源 | 状态 |
|---|---|
| 临时 PostgreSQL 容器 `qa-pg-multi-audio`（`postgis/postgis:16-3.4`，55434 端口） | ✅ 已 `docker rm -f -v` 删除（含其匿名卷）；`docker ps -a` 无 `qa-` 前缀容器 |
| dev 容器与卷 | ✅ **未被触碰**：`woodwhales-music-postgres`（5434）、`woodwhales-music-app-1`（8084）、`woodwhales-music-minio`（9500）均 `Up 3 days`，状态与验证前一致；全程未连接 5434、未挂载/删除任何既有卷 |
| 应用实例（18084 / 18085 / 18086 / 18087） | ✅ 全部终止；端口探活全部 `listening=False` |
| 无头 Chrome（19222） | ✅ 调试端口监听已终止、对应进程已结束；仅使用临时 profile，未影响本机其他 Chrome 进程 |
| 临时文件（`/tmp` 即 `%TEMP%` 下的 `qa-*`、`qa_old_src/`、`qa_flyway_v1v2/`、`qa-chrome-profile/`、导出的旧版源码与旧 jar、日志、快照 HTML） | ✅ 全部删除（残留计数 0） |
| 仓库工作区 | ✅ 干净：`git status --short` 为空（`target/` 为 ignored 构建产物）；**唯一新增文件是本报告 `doc/plan/qa-verification-report.md`（未 commit，由主理人决定是否提交）** |
| 受版本控制的产品代码/模板/迁移脚本 | ✅ 全程未修改（`git diff` 为空） |

---

## 8. 复验（1451f11 + ad1d5d3：D1~D4 修复 + verify 脚本迁移 + 设计文档修正）

**复验结论：D1 / D2 / D3 / D4 全部 PASS（接口级 + 真实浏览器级）；未发现新问题；脚本迁移与文档修正核对通过；`mvn compile/package` 仍通过。**

> 说明：主理人要求的「§3 中 D1~D4 条目已同步更新为已修复」已同步完成（§3 接口表的两个 ⚠️ 500 行、§7.5 的 D2/D4 相关行均已改成 ✅ 并标注复验结论；§4 每条缺陷标题下也加了 `状态：✅ 已修复（1451f11）并复验通过`）。本节记录复验证据。

### 8.0 复验环境

| 项 | 内容 |
|---|---|
| 代码 | `feature/multi-audio-homepage`，HEAD `ad1d5d3`（`0ca0d78 → 19942ac(报告) → 1451f11(D1~D4) → ad1d5d3(脚本/文档)`），工作区干净 |
| 构建 | PowerShell：`mvn -o -q -DskipTests compile` → exit 0；`mvn -o -q -DskipTests package` → exit 0，产出新 `target/woodwhales-music.jar` |
| 临时数据库 | 独立容器 `qa-pg-p2fix`（`postgis/postgis:16-3.4`，`127.0.0.1:55435 -> 5432`，库 `open_music_qa2`）；应用 `java -jar target/woodwhales-music.jar --server.port=18090`（环境变量覆盖 PG_*，仍**未触碰 dev 5434 容器**）；启动日志 `Successfully applied 3 migrations to schema "public", now at version v3` |
| 登录 | `POST /admin/loginTo`（admin/admin）→ 302 `/admin/`，JSESSIONID cookie |
| 数据 | 迁移后导入 `doc/plan/sample-multi-audio.sql`：900001=3 集 / 900002=2 集 / 900003=1 集 / 900004=0 集 |
| 浏览器 | 无头 Chrome（CDP `127.0.0.1:19223`），Node WebSocket，**真实 `Input.dispatchMouseEvent` 点击**（下拉、选项、clear 图标、按钮、确认框均走坐标点击，不用 DOM `.click()`/vm 直调冒充） |

### 8.1 逐项复验结果

**D1（`linkList` 省略 500）——接口级 ✅ PASS**

| 用例 | 结果 | 证据 |
|---|---|---|
| 新增：不传 `linkList`（`episodeNo=7`、无 collectionId、music） | ✅ | `POST /admin/createOrUpdateMusic` → **200 `{"code":0,"msg":"操作成功","data":null}`**（修复前为 500）；DB：`QA2无linkList｜content_type=music｜collection_id=NULL｜episode_no=NULL｜duration_seconds=NULL｜link_status=0`，`music_info_link` 该 music_id 0 行 → **episodeNo 归一清空生效、content_type 默认 music、无脏数据** |
| 更新：同一行（库中无链接）不传 `linkList` | ✅ | 200 `code=0`；DB `artist=QA2作者改｜sort=501｜content_type=music｜episode_no=NULL｜link_status=0`（修复前此处 NPE→500） |
| 基线：带 `linkList` 创建 | ✅ | 200；`music_info_link` 2 行（AUDIO_LINK/COVER_LINK）→ 链接写入行为正常 |
| 更新：库中已有链接的行**不传 `linkList`** | ✅（沿用既有语义，见 §8.2 观察 1） | 200；既有链接被**逻辑删除**（`music_info_link.status=2`，2 行均置 2），`link_status=0` —— 即「不传 linkList = 清空链接」，与修复前 `:67-70` 分支行为一致，非本次改动引入 |
| `linkList:[{"linkSource":1}]`（`linkMap=null`，新加的判空保护） | ✅ | 200 `code=0`（修复前会 NPE）；该行链接仍 0 行 |
| 失败请求无脏数据 | ✅ | 上述各请求后 `music_info`/`music_info_link` 核对一致，无残留半成品行 |

**D3（index 内容类型筛选）——浏览器级 ✅ PASS（真实点击）**

| 用例 | 结果 | 证据 |
|---|---|---|
| `/admin/index` 查询区出现「内容类型」下拉，选项来自字典（3 个） | ✅ | 表单 label `["名称/作者","内容类型"]`；点击下拉后可见选项 `["音乐","有声小说","电影音频"]`；`sys.contentTypes = music:音乐 / audiobook:有声小说 / movie:电影音频`（`[[${contentTypes}]]` 正常渲染，模板 `th:inline="javascript"` 仅此 1 处内联表达式） |
| 选「有声小说」查询 | ✅ | 点击选项后：`queryForm.contentType="audiobook"`、`sys.total=5`、`tableData` 全部 `contentType=audiobook`、类型列显示「有声小说」；期间仅触发 **1 次** `POST /admin/pageMusic` |
| 与既有筛选叠加 | ✅ | 叠加 `searchInfo="Someone"` 点「搜索」：`total=1`、titles `["Someone Like You"]`（与接口 `{"contentType":"audiobook","searchInfo":"Someone"}` → `count=1` 一致），无报错 |
| 点「重置」 | ✅ | `searchInfo=null`、`contentType=null`、`total=1867`（恢复全量） |
| 用 clear 图标清空 | ✅ | 先选「电影音频」（`total=1`）→ hover 后点击 clear 图标 → `contentType=""`、`total=1867`、输入框清空（后端 `isNotBlank` 判定空串等价 null，不报错） |
| 非法 code 不报错 | ✅ | 接口 `{"contentType":"podcast"}` → 200 `{"code":0,"count":0,"data":[]}`（不 500） |
| 导出仍可用且为全量 | ✅ | 页面「导出」按钮存在；`/admin/export` fetch 200；`POST /admin/exportMusic {}` → `totalCount=1864`、5 列含「内容类型」（**未按 contentType 过滤**，符合要求；总数小于 pageMusic 1867 属既有口径，见 §8.2 观察 2） |
| 控制台 | ✅ | `exceptions=[]`、无非 info 级 console 输出 |

**D4（删除合集确认文案）——浏览器级 ✅ PASS（真实点击）**

| 用例 | 结果 | 证据 |
|---|---|---|
| `pageCollection` 每行回填 `episodeCount` | ✅ | 接口 `{"page":1,"limit":20}` → `count=4`，`episodeCount` 分别 `900003=1 / 900001=3 / 900004=0 / 900002=2`（与 SQL 计数一致）；带 `contentType=audiobook` 过滤与 `limit=2` 分页时同样回填 |
| N>0 文案（示例·有声小说甲，3 集） | ✅ | 弹窗文案：`删除后其下 3 个条目将变为未分组条目（不删除音频），确认删除合集「示例·有声小说甲」?` |
| 点「取消」不真删 | ✅ | 取消后 `sys.total=4`、4 行都在、提示「已取消删除」；DB 合集仍 status=0 |
| N=0 文案（示例·空合集 0 段） | ✅ | 弹窗文案：`该合集下暂无条目（0 个），确认删除合集「示例·空合集（0 段）」?` |
| 确认删除空合集 | ✅ | `total 4→3`、行消失、提示「操作成功」；DB `900004 status=2` |
| 确认删除有 2 集的合集（示例·有声小说乙） | ✅ | 文案 `删除后其下 2 个条目将变为未分组条目（不删除音频），确认删除合集「示例·有声小说乙」?`；确认后 `total 3→2`；DB：`900002 status=2`，其下 2 条 `music_info` 行**未删未改**（id 250 `Glad You Came` episodeNo 1、id 3 `红日` episodeNo 2，仍指向 900002）；首页数据包：`tracks=1860`，两条孤儿集**降级进 tracks**（`('250','Glad You Came','audiobook',1)、('3','红日','audiobook',2)`），`collections` 仅剩 `900001(3 集)、900003(1 集)` |
| 控制台 | ✅ | `exceptions=[]` |

**D2（集序号组件）——浏览器级 ✅ PASS（真实点击）**

| 用例 | 结果 | 证据 |
|---|---|---|
| 新增页初始：内容类型音乐、无合集 → 集序号输入框不存在 | ✅ | `contentType:"music", collectionId:null, episodeNo:null, hasNumberInput:false`；灰字提示 `未选择合集，不参与合集编号` |
| 选「有声小说」→ 合集下拉只剩 2 个 audiobook 合集（无合集仍无输入框） | ✅ | `collectionOptions=["示例·有声小说甲","示例·有声小说乙"]`；`hasNumberInput:false`、`episodeNo:null` |
| 选合集「示例·有声小说甲」→ 输入框出现且默认 `1` | ✅ | `collectionId:"900001", episodeNo:1, hasNumberInput:true, inputValue:"1"`；灰字提示变为「留空按排序位置自动编号」 |
| 把集序号改为 5 | ✅ | 用户输入（原生 setter+input/change/blur 事件）→ `episodeNo:5, inputValue:"5"`（显示值与提交值一致） |
| 点合集 clear 图标 → 输入框消失、不显示 1 | ✅ | hover 合并点击 clear 图标（w=25 可见）→ `collectionId:null, episodeNo:null, hasNumberInput:false, inputValue:null`，提示回到「未选择合集…」 |
| 重新选合集后再切回「音乐」→ 组件消失 | ✅ | 重选 900001（`episodeNo:1`）→ 切「音乐」→ `contentType:"music", collectionId:null, episodeNo:null, hasNumberInput:false`（**不再出现被钳制的 1**） |
| 无合集提交落库 `episode_no=NULL` | ✅ | UI 填 名称/作者/专辑 点击「提交」→ 跳回 `/admin/`；DB `QA2D2清空集序号｜music｜collection_id=NULL｜episode_no=NULL｜sort=520` |
| 编辑回显（`/admin/add?id=2`，示例·有声小说甲第 1 集） | ✅ | `contentType:"audiobook"`、下拉文本「有声小说」、`collectionId:"900001"`、下拉文本「示例·有声小说甲」、`episodeNo:2`、`inputValue:"2"`、`durationSeconds:900`、`hasNumberInput:true` |
| 有合集时集序号仍必须 ≥1 | ✅ | `el-input-number.__vue__.min === 1`；输入 `0` → 组件钳制回 `1`（`episodeNo:1, inputValue:"1"`）；接口侧 `{"collectionId":"900001","episodeNo":0}` → **400 `{"code":-1,"msg":"集序号不能小于1"}`** |
| 编辑改集序号为 2 提交 | ✅ | 提交后跳 `/admin/`；DB `id=2｜audiobook｜collection_id=900001｜episode_no=2｜duration_seconds=900`（其它字段未被破坏）；`exceptions=[]` |

**快速回归 / 脚本与文档迁移 ✅ PASS**

| 项 | 结果 | 证据 |
|---|---|---|
| `mvn -q -DskipTests compile` / `package` | ✅ | PowerShell：`compile_exit=0`、`package_exit=0`、`target/woodwhales-music.jar` 存在 |
| `bash -n doc/plan/verify_multi_audio.sh` | ✅ | 语法通过（`bash -n OK`）；`ad1d5d3` 对该脚本仅改 2 处用法注释（路径从 `scripts/` → `doc/plan/`），断言逻辑未变 |
| 原位置 `scripts/` 已删 + 全仓无残留引用 | ✅ | `git show --stat ad1d5d3` 为 rename `scripts/verify_multi_audio.sh → doc/plan/verify_multi_audio.sh`；`ls scripts` 无该文件（仅剩 3 个其它脚本）；全仓 grep `scripts/verify_multi_audio` 仅命中 `doc/plan/backend-arch-design.md:901` 的一句**历史说明**（「原 `scripts/verify_multi_audio.sh`，后称至此处」）与本报告 §2/§3 的说明文字，无任何可执行引用 |
| `git mv` 后 `--follow` 历史连续 | ✅ | 提交统计识别为重命名（similarity 97%） |
| 设计文档 §2.3-2 / §6-5 已改为 `@TableLogic` 口径 | ✅ | `git show ad1d5d3 -- doc/plan/backend-arch-design.md`：§2.3 第 2 条改为「实现口径 = 新旧一致地『不展示』（修正，原表述…与实际不符）」；§6-5 改为「已按实测结论落定…`MusicInfo.status` 带 @TableLogic…」 |

### 8.2 新发现问题 / 观察（均非阻断）

- **未发现新缺陷**（无新增 P0/P1/P2）。
- **观察 1（沿用既有语义，非缺陷；建议记入 API 使用说明）**：`MusicLinkServiceImpl.createOrUpdate` 的 `:67-70` 分支仍在——「不传 `linkList`（或传 `[]`）且库中已有链接」→ 会**逻辑删除**既有链接（实测 `music_info_link.status=2`、`music_info.link_status=0`）。即：**不传 `linkList` 的语义是「清空链接」而不是「忽略链接」**；本次修复的是「`linkList=null` 且库中无链接」的 NPE，不改变旧分支语义（旧代码同样如此）。`admin2/add.html` 始终发送全量 `linkList`，浏览器路径不受影响。若要更严谨可让 `null`（不修改链接）与 `[]`（清空链接）语义分开，P3 建议，不阻塞发布。
- **观察 2（既有口径，未变）**：`exportMusic` 走 `listMusic()`（可播放过滤：`link_status=1` 且 `audioUrl` 非空），故 `totalCount=1864` 小于 `pageMusic` 的 `count=1867`（列表全量口径）；本轮未变，导出**未**加 contentType 过滤（符合要求）。
- **观察 3**：`episodeCount` 统计口径 = 合集下未删除条目数（`@TableLogic` 排除 `status=2`），与 `pageCollection` 的 SQL 计数一致（3/2/1/0），一次 `in` 查询批量回填无 N+1；删除合集后其集在首页正确降级为 tracks（见 §8.1 D4）。
- **观察 4**：D3 的 `contentType=""`（clearable 清空后的空串）依赖后端 `StringUtils.isNotBlank` 判定，实测不报错、恢复全量；`saveListState/restoreListState` 也已带 `contentType`（代码审查 + 刷新后筛选状态保持逻辑未单独断言）。

### 8.3 复验环境清理确认

| 资源 | 状态 |
|---|---|
| 临时容器 `qa-pg-p2fix`（55435 端口） | ✅ 已 `docker rm -f -v` 删除；`docker ps -a` 仅剩 dev 的 4 个容器（`woodwhales-music-postgres/minio/minio-init/app-1`，状态仍 `Up 3 days`，**未被触碰**） |
| 应用实例（18090）与无头 Chrome（19223） | ✅ 进程已终止，端口探活 `listening=False`；临时 Chrome profile 进程残留 0 |
| 临时文件（`%TEMP%` 下 `qa2-*`、`qa2_*`） | ✅ 全部删除（残留计数 0） |
| 仓库 | ✅ 仅 `doc/plan/qa-verification-report.md` 为 modified（本次 §8 追加 + §1/§3/§4 状态同步），**未 commit**，其余无改动 |

---

### 附：本次验证的实际命令/响应关键片段（供复核）

```text
# 1) 空库 verify 断言（容器内 bash -s doc/plan/verify_multi_audio.sh；验证当时脚本路径为 scripts/，后移至 doc/plan/）
PASS=12 FAIL=0     （open_music_fresh 与 open_music_legacy 均同）

# 2) 接口（节选）
POST /admin/createOrUpdateCollection  {"contentType":"audiobook","title":"QA测试合集A","sort":5}  → 200 {"code":0,...}
POST /admin/createOrUpdateCollection  {"contentType":"audiobook","title":"QA测试合集A","sort":5}  → 400 {"code":-1,"msg":"同一频道下已存在同名合集：QA测试合集A"}
POST /admin/createOrUpdateCollection  {"contentType":"podcast","title":"QA非法","sort":1}          → 400 {"code":-1,"msg":"内容类型不合法：podcast"}
POST /admin/detailCollection          {"id":"999999999"}                                          → 404 {"code":404,"msg":"合集不存在或已删除，id=..."}
POST /admin/deleteCollection          {"id":"900003"}                                             → 200 {"code":0,"data":true}
POST /admin/deleteCollection          {"id":"900003"}                                             → 200 {"code":0,"data":false}
POST /admin/createOrUpdateMusic       {"musicName":"QA有声第3集","artist":"QA作者","album":"","contentType":"audiobook","collectionId":"900001","episodeNo":3,"durationSeconds":1320,"linkList":[...]} → 200 {"code":0,"msg":"操作成功"}
POST /admin/createOrUpdateMusic       {"musicName":"QA音乐无专辑","artist":"QA作者","album":"   ","contentType":"music"} → 400 {"code":-1,"msg":"专辑名称不允许为空"}
POST /admin/createOrUpdateMusic       {"musicName":"QA孤儿序号","artist":"QA作者","album":"QA专辑","sort":105,"contentType":"music","episodeNo":5} → 500 {"code":-1,"msg":"服务器内部错误"}   ← D1
POST /admin/createOrUpdateMusic       （同上 + "linkList":[]）→ 200 {"code":0}，DB episode_no=NULL

# 3) 未登录（无 cookie）
GET  /admin/collection  → 401
POST /admin/pageCollection → 401

# 4) 旧版（16fb30d）连已升级库启动日志
WARN o.f.core.internal.command.DbMigrate : Schema "public" has a version (3) that is newer than the latest available migration (2) !
INFO o.f.core.internal.command.DbMigrate : Schema "public" is up to date. No migration necessary.
INFO org.woodwhales.music.Application    : Started Application in 14.219 seconds
GET / → 200 (1,051,265 bytes)，playMusic 内联 1864 条
旧版写入 → DB: content_type='music'（DEFAULT 兜底）、其余新列 NULL
旧版更新含新列的行 → 新列原样保留：audiobook|900001|7|321

# 5) 首页（CDP）
tabs = [音乐(active), 有声小说, 电影音频]
music: 单曲 · 1849 首 | gsep main | 音乐 · 1 张 | col-group 示例·音乐合集戊 共 2 首 [孤勇者 1:01, 关于郑州的记忆 2:05]
disabled_row_visible(QA停用行) = false
narrow(680px): boardW=578(85%), volumeDiv display=none, docScrollW=680=docClientW
exceptions = []

# 6) 复验（1451f11 / ad1d5d3，HEAD=ad1d5d3，临时库 open_music_qa2，18090，详见 §8）
POST /admin/createOrUpdateMusic {"musicName":"QA2无linkList","artist":"QA2作者","album":"QA2专辑","sort":500,"contentType":"music","episodeNo":7}   # 不传 linkList
  → 200 {"code":0,"msg":"操作成功","data":null}；DB: music|collection_id NULL|episode_no NULL|link_status 0|link_rows 0
POST /admin/pageMusic {"contentType":"audiobook"} → count=5；{"contentType":"music"} → 1861；{"contentType":"podcast"} → count=0；无 contentType → 1867
POST /admin/pageCollection {"page":1,"limit":20} → episodeCount: 900001=3, 900002=2, 900003=1, 900004=0
UI(CDP 真实点击) index 筛选: 选项[音乐,有声小说,电影音频] → 选有声小说 total=5 全为 audiobook → +searchInfo"Someone" total=1 → 重置 total=1867 → 选电影 total=1 → 点 clear 图标 contentType="" total=1867
UI add: 有声小说→合集[2]→选甲 episodeNo=1 输入框出现→改 5→点 clear 图标 episodeNo=null 输入框消失→重选再切音乐 输入框消失→提交 DB episode_no NULL
UI add 编辑 id=2: 回显 audiobook|900001|episodeNo=2|90000ms→输入 0 被 :min=1 钳制回 1→改 2 提交 DB episode_no=2
UI collection 删除确认: 3 集 → "删除后其下 3 个条目将变为未分组条目（不删除音频），确认删除合集「示例·有声小说甲」?"（取消不删）；0 集 → "该合集下暂无条目（0 个），确认删除合集「…」?"（确认后 total 4→3）；2 集 → 确认后 total 3→2，其 2 条进首页 tracks(250,3)
### EDIT_回显(id=2): {"contentType":"audiobook","collectionId":"900001","episodeNo":2,"inputValue":"2","numberMin":1,"contentTypeText":"有声小说","collectionText":"示例·有声小说甲"}
### D2_after_clear_collection: {"collectionId":null,"episodeNo":null,"hasNumberInput":false,"hintText":"集序号未选择合集，不参与合集编号 留空按排序位置自动编号"}
exceptions = []
```
