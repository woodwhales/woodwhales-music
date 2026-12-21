# 增量架构设计：多音频首页（方案 A+）后端改造

> 作者：高见远（架构）｜ 分支：`feature/multi-audio-homepage` ｜ 范围：**P0 一期**
> 输入：`doc/plan/prototype-homepage-a-v3.html`（定稿视觉稿）、主理人转达的用户拍板结论
> 说明：本文档只出设计，不含实现代码；`src/` 下未做任何改动。

---

## 0. 总体思路与技术选型

### 0.1 需求要点

| 项 | 结论 |
|---|---|
| 首页形态 | 方案 A「频道 Tab 切换式」，Tab 只有 音乐 / 有声小说 / 电影音频（**无「全部」Tab**），默认音乐 |
| 数据底座 | A+ 形态：新增 `audio_collection` 合集实体 + `content_type` 类型字段，条目仍是 `music_info` 行 |
| 频道可扩展 | 频道由**字典表**驱动，新增频道不改前端代码 |
| 存量兼容 | `content_type` 回填 = `music`，升级零感知 |

### 0.2 核心设计判断（先给结论，后文展开）

1. **不加新表宿主、不拆表**：合集内的「集」就是 `music_info` 的一行（+ `collection_id` / `episode_no`），复用现有的链接、标签、播放计数、后台表单全部链路，是最小变更路径。
2. **`content_type` 存字符串 code（`music` / `audiobook` / `movie`）而不是魔数**：与原型 `data-tab` 取值一致（前端不用做 code→id 映射）、SQL 排查可读、字典表天然主键化。
3. **频道元数据（名称/量词/排序）放字典表 `audio_content_type`**：原型里 `unit` 是「集」和「段」——量词本身就是字典属性，用 sys_config 塞 JSON 可维护性差，用 Java 枚举又不能满足「字典驱动可扩展」。
4. **首页数据 = 服务端注入（Thymeleaf 内联 JSON），不新增 AJAX 接口**：与现有 `playMusic([[${musicInfoList}]])` 完全同构；个人量级全量下发无压力；Tab 切换/合集展开是纯前端交互，零请求零延迟；还省掉 `WebSecurityConfig` 的放行改动。
5. **时长字段必须有，但值允许为空**：列表要提前显示 `mm:ss`，不可能靠播放器加载后才拿到。P0 用「后台手填 + 浏览器一键读取音频元数据」，不引入任何后端解析依赖；后端批量补全是 P1。
6. **不引入物理外键**：与既有库一致（`music_info_link.music_id`、`music_tag.music_id` 都没有 FK），引用一致性由 Service 层校验。

### 0.3 明确不做（P0 边界外）

- 合集封面上传/简介编辑（字段在 V3 预留为可空列，界面用首字色块，P1 再做）
- 合集的集批量导入、拖拽排序、合集内搜索
- 首页频道分页 / 懒加载、跨频道全局搜索
- 后端音频元数据解析（P1）
- 播放器行为改造（除「可重置播放列表」这一必要接口外）

---

## 1. 数据模型设计

### 1.1 `content_type` 字段方案

**选型：字典表 + 条目上冗余 code 字符串。**

| 方案 | 结论 | 理由 |
|---|---|---|
| Java 枚举 `ContentTypeEnum` | ❌ 仅作兜底常量保留 | 加频道要改代码重新发版，不满足「字典驱动可扩展」；量词（集/段）也无法优雅表达 |
| sys_config JSON（复用 `SysConfigDefaultFun`） | ❌ | 可复用缓存，但无排序字段的结构化表达、要靠手改 JSON、校验全靠人；字典被业务表引用时语义太隐蔽 |
| **字典表 `audio_content_type`** | ✅ 采用 | 有 `code/name/episode_unit/collection_unit/sort/status` 六个属性，天然结构化；P0 由迁移脚本预置 3 条，零配置可用；后台 CRUD 留 P1 |

条目侧字段：`music_info.content_type varchar(32) NOT NULL DEFAULT 'music'`，存字典 `code`。

- 为什么 `varchar(32)` 而不是 `smallint`：code 与原型 `data-tab` 值完全一致（`music`/`audiobook`/`movie`），前端零映射；SQL 排查直接可读；字典新增频道不需要担心 id 规划。
- 默认值 `'music'`：让「存量行 + 老代码插入的新行」都自动落在音乐频道，**天然零感知**。
- 仍保留一个极小枚举 `AudioContentTypeEnum`（只含 3 个常量 + `DEFAULT_CODE = "music"`），仅用于「没有字典数据时的默认频道」「迁移/导入脚本口径对齐」「测试断言」，**不参与 Tab 渲染**。

### 1.2 `audio_collection`（合集表）

```sql
CREATE TABLE IF NOT EXISTS audio_collection (
    id bigint PRIMARY KEY,
    content_type varchar(32) NOT NULL DEFAULT 'music',
    title varchar(200) NOT NULL,
    cover_url varchar(1024),
    intro text,
    sort integer DEFAULT 1,
    status smallint NOT NULL DEFAULT 0,
    gmt_created timestamp NOT NULL DEFAULT now(),
    gmt_modified timestamp NOT NULL DEFAULT now()
);
```

字段取舍（P0 / P1）：

| 字段 | P0 | 说明 |
|---|---|---|
| `id` | ✅ | `IdType.ASSIGN_ID`（雪花），与 `music_info` 一致；下发前端时 `ToStringSerializer` |
| `content_type` | ✅ | 合集归属频道，必须是字典里的 code |
| `title` | ✅ | 原型「《三体》广播剧」；书名号由用户写，不自动加（原型的 `firstChar()` 会剥掉《》） |
| `cover_url` | ⚠️ 预留列 | V3 建列，**P0 不写入不展示**，界面用首字色块；P1 接后台表单即可，避免再开 V4 迁移 |
| `intro` | ⚠️ 预留列 | 同上，P1 做合集详情/简介展示 |
| `sort` | ✅ | 合集区顺序；同 `sort` 时按 `id desc`（新合集靠前，符合个人站直觉） |
| `status` | ✅ | 沿用 0/1/2 + `@TableLogic(delval="2")`，存活唯一性用部分唯一索引 |

不建 `episode_count` / `episode_total` 冗余列：集数由 `music_info` 实时统计（个人量级，一次 `group by` 就够）。**集数一律以实际存活集数为准**，与原型「共 N 集」语义一致。

唯一性：`uk_audio_collection_type_title_alive (content_type, title) WHERE status <> 2` —— 同频道不允许同名存活合集；逻辑删除后可以重建同名合集。

### 1.3 `music_info` 增列

```sql
ALTER TABLE music_info ADD COLUMN IF NOT EXISTS content_type varchar(32);
ALTER TABLE music_info ADD COLUMN IF NOT EXISTS collection_id bigint;
ALTER TABLE music_info ADD COLUMN IF NOT EXISTS episode_no integer;
ALTER TABLE music_info ADD COLUMN IF NOT EXISTS duration_seconds integer;
```

| 列 | 语义 | 备注 |
|---|---|---|
| `content_type` | 条目的频道归属 | P0 是 `music_info` 的**权威归属字段**（单曲必须有）；合集内的集在保存时由合集类型同步写入 |
| `collection_id` | 所属合集；`NULL` = 独立条目（首页「单曲」区） | 不加物理 FK；索引 `(collection_id, episode_no)` |
| `episode_no` | 合集内序号，1 起 | 仅 `collection_id` 非空时有意义 |
| `duration_seconds` | 时长（秒），`NULL` = 未知 | 前端对 `NULL` 不渲染时长列（或渲染空），不猜 |

**为什么补 `episode_no` 而不复排 `sort`**：`sort` 已经是首页「单曲」区的全局排序字段（`pageMusic` 也按它排序、后台表单在维护），一个字段两种语义会让后台填表的人崩溃。合集内用独立序号，语义清晰、互不干扰；合集条目落在哪都行，反正它们不参与单曲区排序（见 §2.3 的过滤规则）。

### 1.4 时长字段的取值方案（用户问的「时长从哪来」）

| 方案 | 成本 | 准确度 | 结论 |
|---|---|---|---|
| (a) 后台手填秒数 | 极低 | 看人 | ✅ 兜底，必须有 |
| (b) **后台表单「读取时长」按钮**：用 `new Audio(audioUrl)` → `loadedmetadata` 取 `duration` 自动填回输入框 | 极低（~15 行前端代码，**零新依赖**） | 准确（浏览器解码时长） | ✅ **P0 主用** |
| (c) 后端下载音频用 Tika / jaudiotagger 解析 | 中高（要下载远端文件、新增依赖、易超时） | 准确 | ⛔ P1：做存量批量补全任务 |
| (d) 前端播放时把真实时长回写数据库 | 低-中（要新增回写接口） | 准确 | ⛔ P1 |

**P0 结论**：字段必须有，值可空；录入路径 = 后台手填 + 浏览器一键读取（方案 b，在 `admin2/add.html` 里加一个 `el-button`，实现见 §3.1）。(c)(d) 明确推迟——`x-file-storage` 已传递 Tika，P1 补批量任务时不缺工具。

> 依此方案，**存量音乐第一版时长为空**，首页列表不显示时长，不影响播放。请在「待明确事项」确认这一点（问题 1）。

### 1.5 索引设计

| 索引 | 表 | 用途 |
|---|---|---|
| `uk_audio_content_type_code_alive (code) WHERE status <> 2` | `audio_content_type` | 字典 code 唯一 |
| `uk_audio_collection_type_title_alive (content_type, title) WHERE status <> 2` | `audio_collection` | 同频道合集重名 |
| `idx_audio_collection_type_sort (content_type, status, sort)` | `audio_collection` | 首页按频道取合集 |
| `idx_music_info_type_sort (content_type, status, sort)` | `music_info` | 按频道取单曲；P0 首页是全量查询其实用不到，为 P1 的频道分页接口预留（P0 建了也不亏） |
| `idx_music_info_collection (collection_id, episode_no)` | `music_info` | 合集取集、集内排序 |

沿用既有 `idx_music_info_status_sort`，不删除（旧版本回滚时仍可用）。

### 1.6 ER 图

```mermaid
erDiagram
    AUDIO_CONTENT_TYPE {
        bigint id PK "雪花 id"
        varchar code "music / audiobook / movie"
        varchar name "频道显示名"
        varchar episode_unit "集/段/首"
        varchar collection_unit "部/张"
        integer sort
        smallint status "0启用 1停用 2删除"
        timestamp gmt_created
        timestamp gmt_modified
    }
    AUDIO_COLLECTION {
        bigint id PK
        varchar content_type "字典 code"
        varchar title
        varchar cover_url "P1"
        text intro "P1"
        integer sort
        smallint status
        timestamp gmt_created
        timestamp gmt_modified
    }
    MUSIC_INFO {
        bigint id PK
        varchar title
        varchar artist
        varchar album
        integer sort "单曲区排序"
        smallint status
        integer link_status
        varchar content_type "新增 字典 code"
        bigint collection_id "新增 可空"
        integer episode_no "新增 合集内序号"
        integer duration_seconds "新增 可空"
        timestamp gmt_created
        timestamp gmt_modified
    }
    MUSIC_INFO_LINK {
        bigint id PK
        bigint music_id
        varchar link_url
        integer link_type "0音频 1封面"
        integer link_source "0github 1alist"
        smallint status
    }
    MUSIC_TAG {
        bigint id PK
        bigint music_id
        bigint tag_id
        smallint status
    }
    TAG_INFO {
        bigint id PK
        varchar name
        smallint status
    }

    AUDIO_CONTENT_TYPE ||--o{ AUDIO_COLLECTION : "code = content_type"
    AUDIO_CONTENT_TYPE ||--o{ MUSIC_INFO : "code = content_type"
    AUDIO_COLLECTION ||--o{ MUSIC_INFO : "id = collection_id (NULL=单曲)"
    MUSIC_INFO ||--o{ MUSIC_INFO_LINK : "id = music_id"
    MUSIC_INFO ||--o{ MUSIC_TAG : "id = music_id"
    TAG_INFO ||--o{ MUSIC_TAG : "id = tag_id"
```

> 关系为**逻辑关系**（应用层维护），库里不建物理外键。

### 1.7 Flyway 迁移脚本 `V3__multi_audio_homepage.sql`

> 命名按序：V1 建表、V2 初始数据、V3 本次。PG 版本为 16（`docker-compose.yml` 用 `postgis/postgis:16-3.4`），`ADD COLUMN` 支持元数据级（不重写表）快速加列；脚本仍按「加列 → 回填 → 加约束」显式写，兼容任何 PG 版本。

```sql
-- --------------------------------------------------------
-- V3: 多音频（音乐 / 有声小说 / 电影音频）首页改造
--   1) 频道字典表 audio_content_type + 预置三个频道
--   2) 合集实体表 audio_collection
--   3) music_info 增列 content_type / collection_id / episode_no / duration_seconds
--   4) 存量数据回填 content_type = 'music'（零感知）
-- 状态约定沿用 status：0-启用 1-停用 2-逻辑删除；存活行唯一性用部分唯一索引
-- --------------------------------------------------------

-- 1. 频道字典表
CREATE TABLE IF NOT EXISTS audio_content_type (
    id bigint PRIMARY KEY,
    code varchar(32) NOT NULL,
    name varchar(50) NOT NULL,
    episode_unit varchar(10) NOT NULL DEFAULT '集',
    collection_unit varchar(10) NOT NULL DEFAULT '部',
    sort integer DEFAULT 1,
    status smallint NOT NULL DEFAULT 0,
    gmt_created timestamp NOT NULL DEFAULT now(),
    gmt_modified timestamp NOT NULL DEFAULT now()
);
COMMENT ON TABLE  audio_content_type IS '音频内容类型（首页频道）字典表';
COMMENT ON COLUMN audio_content_type.code IS '类型编码：music/audiobook/movie，对应 music_info.content_type 与 audio_collection.content_type';
COMMENT ON COLUMN audio_content_type.episode_unit IS '合集内条目的量词（首/集/段），用于「第 01 集」「展开全部（共 N 集）」';
COMMENT ON COLUMN audio_content_type.collection_unit IS '合集本身的量词（张/部），用于「共 N 部」';
CREATE UNIQUE INDEX IF NOT EXISTS uk_audio_content_type_code_alive
    ON audio_content_type (code) WHERE status <> 2;

-- 预置三个频道（固定 id，保证多环境一致；重复执行无副作用）
INSERT INTO audio_content_type (id, code, name, episode_unit, collection_unit, sort, status, gmt_created, gmt_modified) VALUES
    (1, 'music',     '音乐',     '首', '张', 1, 0, now(), now()),
    (2, 'audiobook', '有声小说', '集', '部', 2, 0, now(), now()),
    (3, 'movie',     '电影音频', '段', '部', 3, 0, now(), now())
ON CONFLICT (id) DO NOTHING;

-- 2. 合集表
CREATE TABLE IF NOT EXISTS audio_collection (
    id bigint PRIMARY KEY,
    content_type varchar(32) NOT NULL DEFAULT 'music',
    title varchar(200) NOT NULL,
    cover_url varchar(1024),
    intro text,
    sort integer DEFAULT 1,
    status smallint NOT NULL DEFAULT 0,
    gmt_created timestamp NOT NULL DEFAULT now(),
    gmt_modified timestamp NOT NULL DEFAULT now()
);
COMMENT ON TABLE  audio_collection IS '音频合集表（有声小说 / 电影音频等成组作品的容器）';
COMMENT ON COLUMN audio_collection.content_type IS '所属频道，对应 audio_content_type.code';
COMMENT ON COLUMN audio_collection.cover_url IS '合集封面链接（P1 使用；P0 前端用首字色块占位）';
COMMENT ON COLUMN audio_collection.intro IS '合集简介（P1）';
CREATE UNIQUE INDEX IF NOT EXISTS uk_audio_collection_type_title_alive
    ON audio_collection (content_type, title) WHERE status <> 2;
CREATE INDEX IF NOT EXISTS idx_audio_collection_type_sort
    ON audio_collection (content_type, status, sort);

-- 3. music_info 增列
ALTER TABLE music_info ADD COLUMN IF NOT EXISTS content_type varchar(32);
ALTER TABLE music_info ADD COLUMN IF NOT EXISTS collection_id bigint;
ALTER TABLE music_info ADD COLUMN IF NOT EXISTS episode_no integer;
ALTER TABLE music_info ADD COLUMN IF NOT EXISTS duration_seconds integer;

COMMENT ON COLUMN music_info.content_type IS '内容类型，对应 audio_content_type.code；存量数据统一回填为 music';
COMMENT ON COLUMN music_info.collection_id IS '所属合集 id（audio_collection.id）；NULL 表示独立条目（首页「单曲」区）';
COMMENT ON COLUMN music_info.episode_no IS '合集内序号，1 起；仅 collection_id 非空时有意义';
COMMENT ON COLUMN music_info.duration_seconds IS '时长（秒）；NULL 表示未知，前端不展示时长';

-- 4. 存量回填：content_type = 音乐（零感知）
UPDATE music_info SET content_type = 'music' WHERE content_type IS NULL;
ALTER TABLE music_info ALTER COLUMN content_type SET DEFAULT 'music';
ALTER TABLE music_info ALTER COLUMN content_type SET NOT NULL;

-- 5. 索引
CREATE INDEX IF NOT EXISTS idx_music_info_type_sort ON music_info (content_type, status, sort);
CREATE INDEX IF NOT EXISTS idx_music_info_collection ON music_info (collection_id, episode_no);
```

**迁移安全性说明**

- 全脚本 `IF NOT EXISTS` 幂等，重复执行安全（Flyway 本身只跑一次，但手工重放不炸）。
- `UPDATE ... WHERE content_type IS NULL` 与 `SET NOT NULL` 之间没有并发新写入风险（应用升级时短暂停机/新实例未起，且新代码插入必填 `content_type`）。
- 不删除、不改名、不改任何既有列与既有索引 → 旧版本镜像回滚到上一版镜像时仍能正常工作（旧代码不感知新列）。
- 不在迁移里写任何示例业务数据（V2 已是存量数据），示例数据放 `doc/plan/sample-multi-audio.sql` 手工导入（见 §5 T05）。

### 1.8 类图（实体 / VO / 服务 / 控制器）

```mermaid
classDiagram
    direction LR

    class AudioContentType {
        +Long id
        +String code
        +String name
        +String episodeUnit
        +String collectionUnit
        +Integer sort
        +Byte status
        +Date gmtCreated
        +Date gmtModified
    }

    class AudioCollection {
        +Long id
        +String contentType
        +String title
        +String coverUrl
        +String intro
        +Integer sort
        +Byte status
        +Date gmtCreated
        +Date gmtModified
    }

    class MusicInfo {
        +Long id
        +String title
        +String artist
        +String album
        +Integer sort
        +Byte status
        +Integer linkStatus
        +String contentType
        +Long collectionId
        +Integer episodeNo
        +Integer durationSeconds
        +Date gmtCreated
        +Date gmtModified
    }

    class MusicInfoVo {
        +Long id
        +String title
        +String artist
        +String album
        +String coverUrl
        +String audioUrl
        +String ogg
        +String contentType
        +Long collectionId
        +Integer episodeNo
        +Integer durationSeconds
    }

    class AudioChannelVo {
        +String code
        +String name
        +String episodeUnit
        +String collectionUnit
        +Integer sort
    }

    class AudioCollectionVo {
        +Long id
        +String contentType
        +String title
        +String coverUrl
        +Integer episodeCount
        +List~MusicInfoVo~ episodes
    }

    class HomeAudioDataVo {
        +List~AudioChannelVo~ channels
        +List~MusicInfoVo~ tracks
        +List~AudioCollectionVo~ collections
    }

    class AudioContentTypeService {
        +List~AudioContentType~ listEnabled()
        +AudioContentType getByCode(String code)
        +Map~String,String~ codeToNameMap()
        +void evictCache()
    }

    class AudioCollectionService {
        +List~AudioCollection~ listAllEnabled()
        +List~AudioCollection~ listByType(String contentType)
        +AudioCollection getDetail(Long id)
        +LayuiPageVO~AudioCollection~ pageCollection(param)
        +void createOrUpdate(AudioCollectionCreateOrUpdateRequestBody body)
        +boolean deleteById(Long id)
    }

    class MusicServiceImpl {
        +List~MusicInfoVo~ listMusic()
        +HomeAudioDataVo listHomeAudioData()
        +void createOrUpdate(MusicCreateOrUpdateRequestBody body)
        +LayuiPageVO~MusicSimpleInfo~ pageMusic(PageMusicQueryRequestParam param)
        -List~MusicInfo~ listPlayableRows()
        -MusicInfoVo convert(MusicInfo row, MusicInfoLinkContext ctx)
        -MusicSimpleInfo convertSimpleInfo(MusicInfo row, MusicInfoLinkContext ctx)
    }

    class ViewController {
        +String index(Model model)
    }

    class AdminCollectionController {
        +LayuiPageVO~AudioCollection~ pageCollection(body)
        +RespVO~AudioCollection~ detailCollection(body)
        +RespVO~Void~ createOrUpdateCollection(body)
        +RespVO~Boolean~ deleteCollection(body)
    }

    class AdminViewController {
        +String collection(Model model)
        +String add(Long id, Model model)
    }

    AudioContentType "1" --> "0..*" AudioCollection : code = content_type
    AudioContentType "1" --> "0..*" MusicInfo : code = content_type
    AudioCollection "1" --> "0..*" MusicInfo : id = collection_id
    MusicInfo "1" --> "0..*" MusicInfoVo : convert
    HomeAudioDataVo "1" *-- "0..*" AudioChannelVo : channels
    HomeAudioDataVo "1" *-- "0..*" MusicInfoVo : tracks
    HomeAudioDataVo "1" *-- "0..*" AudioCollectionVo : collections
    AudioCollectionVo "1" *-- "0..*" MusicInfoVo : episodes
    AudioCollectionVo "1" --> "1" AudioCollection : 投影
    AudioChannelVo "1" --> "1" AudioContentType : 投影
    AudioContentTypeService ..> AudioContentType : 读取字典
    AudioCollectionService ..> AudioCollection : 读写合集
    MusicServiceImpl ..> AudioContentTypeService : 取频道
    MusicServiceImpl ..> AudioCollectionService : 取合集
    MusicServiceImpl ..> HomeAudioDataVo : 组装
    ViewController ..> MusicServiceImpl : listHomeAudioData()
    AdminCollectionController ..> AudioCollectionService : CRUD
    AdminViewController ..> AudioCollectionService : 注入下拉数据
```

> 说明：`AudioContentTypeService` / `AudioCollectionService` 用 `ServiceImpl<Mapper, Entity>` 继承方式实现（与 `MusicServiceImpl`、`SysConfigService` 一致），**不抽接口**（现有 `MusicTagService` / `TagInfoService` 也是直接类，保持同风格）。

---

## 2. 首页数据供给方案

### 2.1 选型：服务端注入（Thymeleaf 内联 JSON），不加 AJAX 接口

| 维度 | 服务端注入（✅ 采用） | AJAX 接口（❌ P0 不做） |
|---|---|---|
| 与现状一致性 | 与 `playMusic([[${musicInfoList}]])` 同构，改的是数据形状而不是工作方式 | 要新增接口 + 放行安全配置 + 前端 loading/竞态处理 |
| 数据量 | 个人库：3 频道 + 几十~几百条（含集），JSON 几十 KB 级，gzip 后更小 | 无必要收益 |
| 切 Tab / 展开合集 | 纯前端过滤，**零请求、零延迟、无 loading 态** | 每次切 Tab 一次请求，体验反而更差 |
| 安全配置 | 无需改 `WebSecurityConfig`（`anyRequest().authenticated()` 的现状不动） | 需为 `/api/**` 开 `permitAll()` |
| 兼容降级 | 数据拼装出错影响整页；但整页本来就依赖 JS 渲染列表 | 可局部降级 |
| 后续扩展 | 大合集场景再补 `GET /channel/{code}`，返回同一 VO 的子集 | — |

**保留的后门**：`HomeAudioDataVo` 按 `channels / tracks / collections` 三层拆分，P1 若某频道数据量真的膨胀，可直接新增
`@GetMapping("/channel/{contentType}") → RespVO<HomeAudioDataVo>`（只填该频道的数据）让前端增量替换，**VO 不变**。

### 2.2 VO 设计

```java
/** 频道（Tab）—— 字典表投影 */
public class AudioChannelVo {
    private String  code;            // music / audiobook / movie
    private String  name;            // 音乐 / 有声小说 / 电影音频
    private String  episodeUnit;     // 首 / 集 / 段
    private String  collectionUnit;  // 张 / 部
    private Integer sort;
}

/** 合集（含集列表） */
public class AudioCollectionVo {
    @JsonSerialize(using = ToStringSerializer.class)
    private Long    id;
    private String  contentType;
    private String  title;
    private String  coverUrl;        // P0 取合集自身 cover_url，为空则前端用首字色块
    private Integer episodeCount;    // 实际存活集数（= episodes.size()）
    private List<MusicInfoVo> episodes;   // 按 episodeNo 升序
}

/** 首页一次性数据包 */
public class HomeAudioDataVo {
    private List<AudioChannelVo>     channels;      // Tab 顺序 = sort asc
    private List<MusicInfoVo>        tracks;        // 独立条目（collection_id IS NULL），按 sort asc, gmtModified desc
    private List<AudioCollectionVo>  collections;   // 全部存活合集，按 content_type, sort asc, id desc
}
```

`MusicInfoVo` **扩展 4 个字段**（不新建 VO，避免两个几乎一样的 DTO）：

```java
public class MusicInfoVo {
    // ... 既有 id/title/artist/album/coverUrl/audioUrl/ogg 全部不变
    private String  contentType;      // 新增：频道 code（前端按它过滤）
    @JsonSerialize(using = ToStringSerializer.class)
    private Long    collectionId;     // 新增：合集 id，可空
    private Integer episodeNo;        // 新增：合集内序号，1 起；独立条目为 null
    private Integer durationSeconds;  // 新增：时长（秒），可空
}
```

- **不复用原型里的 `uid = "c0-e3"` 合成 id**：落地后每个条目都有真实 `music_info.id`，前端播放序列的 `uid` 直接用 `id`（字符串）。这比原型更简单，也是「数据底座建合集实体」的直接收益。
- **不下发 `coverChar` / `coverHue`**：首字与色相由前端按 title 计算（原型 JS 里已有 `firstChar()` 与 `hue` 取色逻辑），后端 SaaS 少两个派生字段；规则写进 Shared Knowledge（§8）保证前后端一致。
- **不下发 `durationText`**：`mm:ss` 格式化留在前端（与播放器 `fmt()` 同一处实现）。

### 2.3 组装规则（必须与实现逐条对齐）

1. **可播放过滤沿用现状**：`status` 由 `@TableLogic` 自动排除 2；仍需 `link_status = 1` 且 (当前 `music.link.source` 来源的) `audioUrl` 非空——与 `MusicServiceImpl.listMusic()` 完全一致（`LinkStatusEnum.LINKED.match(...) && isNotBlank(audioUrl)`）。**不为新频道放宽这条**，否则会出「点了没声音」的行。
2. **停用行（`status = 1`）**：**实现口径 = 新旧一致地「不展示」**（修订，原表述「按 status 升序展示，不排除停用」与实际不符）。原因：`MusicInfo.status` 带 `@TableLogic(delval = "2")`，MyBatis-Plus 的 select 会自动追加 `status = 0`，因此**旧代码的 `listMusic()` 也查不出 `status = 1` 的行**。P0 不给停用行开特例（即首页对停用行的可见性只能是「不可见」）；实现仍保留 `orderByAsc(status)` 以保持与旧查询逐字一致。实测结论：V2 存量 1885 行（全部 status=0）在首页全部进入 tracks（可播放者），库中若置 `status = 1` 的条目**不会**出现在首页。
3. `tracks` = `collection_id IS NULL`；`collections[*].episodes` = `collection_id = 该合集 id`。
4. **孤儿集降级**：`collection_id` 非空但对应合集已删除/停用时，该条目**降级进 `tracks`**（按独立条目展示），不丢数据。后台删除合集时的提示语要说明「其下 N 集将变为未分组条目」。
5. **`episodeNo` 兜底**：组装时若 `episode_no` 为 `null`，按排序后位置补 `1..N` 写进 VO（只影响下发值，不改库），前端永远拿到非空序号。
6. **集排序**：`episode_no ASC NULLS LAST, sort ASC, id ASC`；**合集排序**：`sort ASC, id DESC`；**单曲排序**：`sort ASC, gmtModified DESC`（与现状一致）。
7. **`channels` 始终下发全部启用的字典项**（频道为空也要有 Tab，页面显示「该频道暂无内容」，对应原型 `.empty`）。
8. 空合集（0 集）照常下发 → 前端显示「共 0 集」，展开后为空。

### 2.4 后端接口签名

```java
// service/audio/AudioContentTypeService.java（新增，@Service，extends ServiceImpl<AudioContentTypeMapper, AudioContentType>）
public List<AudioContentType> listEnabled();           // status=0，sort asc, id asc
public AudioContentType getByCode(String code);        // status=0，未命中返回 null
public Map<String, String> codeToNameMap();            // 后台列表/导出显示频道名用
public void evictCache();                              // 字典变更后清缓存（P0 只有迁移写，接口预留）

// service/audio/AudioCollectionService.java（新增，@Service，extends ServiceImpl<AudioCollectionMapper, AudioCollection>）
public List<AudioCollection> listAllEnabled();                       // 首页：全部存活合集
public List<AudioCollection> listByType(String contentType);         // 后台/后续接口
public LayuiPageVO<AudioCollection> pageCollection(PageCollectionQueryRequestParam param);  // 后台分页（contentType 可空）
public AudioCollection getDetail(Long id);                           // 不存在/已删 → 抛 DataNotFoundException
public void createOrUpdate(AudioCollectionCreateOrUpdateRequestBody body);   // 同频道同名查重
public boolean deleteById(Long id);                                  // 逻辑删除（removeById）

// service/music/impl/MusicServiceImpl.java（既有类，扩展）
private List<MusicInfo> listPlayableRows();                  // 查询 + 可播放过滤（供下面两个方法复用）
public List<MusicInfoVo> listMusic();                        // 既有：导出/兼容用，签名不变
public HomeAudioDataVo listHomeAudioData();                  // 新增：首页数据包
private MusicInfoVo convert(MusicInfo, MusicInfoLinkContext);        // 扩展：补 4 个新字段
private MusicSimpleInfo convertSimpleInfo(MusicInfo, MusicInfoLinkContext);  // 扩展：补新字段 + contentTypeName

// controller/ViewController.java（既有类，改）
@GetMapping({"", "index"})
public String index(Model model) {
    model.addAttribute("homeAudioData", musicService.listHomeAudioData());  // 替换原 musicInfoList
    model.addAttribute("appVersion", appConfig.version);
    SysConfigService.addMusicSite(true, model);   // 访问计数 + 站点/友链配置：保持不变
    return "index";
}
```

> `musicInfoList` model 属性**移除**（前端不再使用），但 `MusicServiceImpl.listMusic()` 方法**保留**（`exportMusic()` 在用）。

### 2.5 插件与缓存

- `AudioContentTypeService.listEnabled()` 走一个 `volatile List<AudioContentType>` 内存缓存，`@PostConstruct` 加载 + `evictCache()` 失效（对齐现有 `SysConfigCacheService` 的用法风格，避免首页每请求多打一次 SQL）。字典只有 3 行，也可以选择**不缓存直接查**——两种都合规，实现时二选一，文档按「缓存」写以便后续后台字典 CRUD 时复用 evict 钩子。
- 不引入 Redis、不改 `SysConfigCacheService`。

### 2.6 程序调用流程

#### 2.6.1 首页渲染（本期的核心链路）

```mermaid
sequenceDiagram
    autonumber
    participant B as 浏览器
    participant VC as ViewController
    participant SC as SysConfigService
    participant MS as MusicServiceImpl
    participant TS as AudioContentTypeService
    participant CS as AudioCollectionService
    participant DB as MusicInfoMapper
    participant LK as MusicInfoLinkContext

    B->>VC: GET / (或 /index)
    VC->>SC: addMusicSite(true, model)
    SC-->>VC: visits/clicks 计数 + home/admin 配置入 Model
    VC->>MS: listHomeAudioData()
    MS->>TS: listEnabled()
    TS-->>MS: [music, audiobook, movie] (AudioContentType)
    MS->>MS: listPlayableRows()
    MS->>DB: selectList(orderByAsc(content_type, sort), orderByDesc(gmt_modified))
    DB-->>MS: List<MusicInfo> (逻辑删除行已自动排除)
    MS->>LK: new MusicInfoLinkContext(rows)
    LK-->>MS: audioUrlMapping / coverUrlMapping / tagMapping（批量，无 N+1）
    MS->>MS: 过滤 link_status=1 且 audioUrl 非空
    MS->>CS: listAllEnabled()
    CS-->>MS: List<AudioCollection>
    MS->>MS: 按 collection_id 把行分组成 tracks / episodes
    MS->>MS: episodes 按 episode_no 排序 + 空序号兜底 + 孤儿集降级进 tracks
    MS->>MS: 组装 HomeAudioDataVo(channels, tracks, collections)
    MS-->>VC: HomeAudioDataVo
    VC-->>B: index.html（Themeleaf 内联 JSON: homeAudioData）
    B->>B: initHomeAudio(homeAudioData)
    B->>B: 渲染频道 Tab（默认第一个频道=音乐）+ 单曲区 + 合集分组区
    B->>B: 点 Tab → 仅前端过滤重渲染（不发请求）
```

#### 2.6.2 后台保存音乐（含新字段）

```mermaid
sequenceDiagram
    autonumber
    participant U as 管理员
    participant P as admin2/add.html (Vue)
    participant MC as MusicInfoController
    participant MS as MusicServiceImpl
    participant TS as AudioContentTypeService
    participant CS as AudioCollectionService
    participant DB as MusicInfoMapper

    U->>P: 填 内容类型 / 所属合集 / 集序号 / 时长（可点「读取时长」自动填）
    P->>P: 点「读取时长」→ new Audio(audioUrl) → loadedmetadata.duration
    U->>P: 提交
    P->>MC: POST /admin/createOrUpdateMusic (含 contentType/collectionId/episodeNo/durationSeconds)
    MC->>MS: createOrUpdate(body)
    MS->>TS: getByCode(contentType)
    alt 字典未命中
        TS-->>MS: null
        MS-->>MC: 抛业务异常「内容类型不合法」
    else 命中
        TS-->>MS: AudioContentType
        opt collectionId 非空
            MS->>CS: getDetail(collectionId)
            CS-->>MS: AudioCollection
            MS->>MS: 校验 合集存在 且 collection.contentType == body.contentType
        end
        MS->>DB: saveOrUpdate(MusicInfo + 4 新字段)
        MS->>MS: musicLinkService.createOrUpdate(...) / saveOrUpdateTagList(...)
        MS-->>MC: void
        MC-->>P: RespVO.success()
        P->>U: 提示成功，返回列表页
    end
```

#### 2.6.3 后台合集 CRUD

```mermaid
sequenceDiagram
    autonumber
    participant U as 管理员
    participant P as admin2/collection.html (Vue)
    participant C as AdminCollectionController
    participant S as AudioCollectionService
    participant DB as AudioCollectionMapper

    U->>P: 打开「合集管理」
    P->>C: POST /admin/pageCollection {page, limit, contentType}
    C->>S: pageCollection(param)
    S->>DB: selectPage(content_type 可选过滤, orderByAsc(sort), orderByDesc(id))
    DB-->>S: IPage<AudioCollection>
    S-->>C: LayuiPageVO<AudioCollection>
    C-->>P: 列表
    U->>P: 新增 / 编辑合集
    P->>C: POST /admin/createOrUpdateCollection {id?, contentType, title, sort}
    C->>S: createOrUpdate(body)
    S->>DB: 同(content_type,title)存活行查重 → 重名则报错
    S->>DB: saveOrUpdate
    S-->>C: ok
    U->>P: 删除合集
    P->>C: POST /admin/deleteCollection {id}
    C->>S: deleteById(id)
    S->>DB: removeById → status = 2（逻辑删除）
    S-->>C: ok（其下 music_info 行不动；首页自动降级为未分组条目）
```

---

## 3. 后台管理改动

### 3.1 admin2 音乐表单（`templates/admin2/add.html`）

在「专辑」之后、「封面」之前插入 4 个表单项（Element-UI，与既有 `el-form-item` 风格一致，`label-width="80px"` 不变）：

| 控件 | 绑定 | 说明 |
|---|---|---|
| 内容类型 | `el-select` → `dataForm.contentType` | 选项来自 `model.contentTypes`（后端注入全量启用字典），默认 `music`（新增时） |
| 所属合集 | `el-select` + `clearable` → `dataForm.collectionId` | 选项来自 `model.collections`，按频道过滤（`@change` 时联动）；留空 = 独立条目 |
| 集序号 | `el-input-number`（min=1）→ `dataForm.episodeNo` | 仅当选择了合集时可编辑（`collectionId` 为空时禁用/隐藏） |
| 时长（秒） | `el-input-number`（min=0）+ 「读取时长」按钮 → `dataForm.durationSeconds` | 按钮逻辑：`const a = new Audio(audioUrl); a.onloadedmetadata = () => this.dataForm.durationSeconds = Math.round(a.duration)`；`audioUrl` 取当前 `linkList[linkSourceIndex].linkMap.AUDIO_LINK`；失败弹 `$message.warning('读取失败，请手工填写')` |

- 编辑回显：依赖 `MusicDetailInfo` 新增 4 字段（`BeanUtils.copyProperties` 自动带上）。
- **校验放宽**：`MusicCreateOrUpdateRequestBody.album` 目前是 `@NotBlank`，有声小说的「集」通常没有专辑名。P0 处理：当 `contentType != music` 时允许 `album` 为空（`trim()` 里补空串，或改校验分组）。**最小改法**：保留 `@NotBlank` 不动的方案会导致有声小说必填专辑，体验很差 → 建议把 `album` 的 `@NotBlank` 去掉，改为「`music` 频道必填」由 Service 层判断（问题 4 待确认，改动只涉及 1 个注解 + 1 行判断）。

### 3.2 后台音乐列表（`templates/admin2/index.html`）

- 表格新增 2 列：**类型**（`contentTypeName`，宽度 90）、**时长**（`durationSeconds` 前端格式化为 `mm:ss` 或 `--`）。
- 顶部按钮区新增：`el-button` 「合集管理」→ `location.href='./collection'`。
- 搜索区可选新增「类型」下拉筛选项（走 `pageMusic` 的 `contentType` 参数）。**P0 可省略**（列表页本来有 10 条/页 + 搜索框）；若加，`PageMusicQueryRequestParam` 加 1 个字段、`pageMusic` 加 1 个 `eq` 条件，成本很低，建议顺手做。

### 3.3 合集最小 CRUD —— **P0 做**

**理由**：合集是本次新增的核心实体。如果 P0 只做首页展示、不做合集入口，那么用户想新增一部有声小说就只能手写 SQL 建合集——等于「多音频」这个功能交付不完整。而合集没有封面/简介/拖拽等复杂交互，最小 CRUD 的成本远低于「让用户去写 SQL」。

**P0 范围**：列表（分页 + 按频道过滤）+ 新增/编辑（`contentType` / `title` / `sort`）+ 逻辑删除。**不做**：封面上传、简介富文本、批量导入集、拖拽排序、合集详情页。**入口**：`/admin/collection`，页面 `admin2/collection.html`（单页 Vue + el-table + el-dialog，参照 `admin2/index.html` 的结构与 axios 拦截器用法）。

**删除语义**（重要）：删除合集只把 `audio_collection.status` 置 2，**不动其下 `music_info` 行**；这些行在首页降级为未分组条目（§2.3 规则 4）。前端删除确认框文案：「删除后其下 N 个条目将变为未分组条目（不删除音频）」。

### 3.4 Controller / Service 改动清单

| 文件 | 改动 |
|---|---|
| `controller/admin/AdminViewController.java` | ① 新增 `@GetMapping("collection")` → `admin2/collection`，注入 `contentTypes`；② `add()` 方法追加注入 `contentTypes`、`collections`（供表单下拉）；③ `handleNotFound()` 也要补这两个属性（否则回退到表单时下拉为空 → NPE 风险） |
| `controller/admin/AdminCollectionController.java` | **新增**，`@RestController @RequestMapping("/admin")`：`POST /pageCollection`（返回 `LayuiPageVO<AudioCollection>`，与 `pageMusic` 风格一致）、`POST /detailCollection`、`POST /createOrUpdateCollection`、`POST /deleteCollection`。全部返回 `RespVO`，风格照抄 `MusicInfoController` |
| `controller/admin/MusicInfoController.java` | **不改**（`createOrUpdateMusic` / `pageMusic` / `detailMusic` 的入参出参都是可扩展的 DTO，字段加了就通了） |
| `service/audio/AudioCollectionService.java` | **新增**（见 §2.4 签名 + `pageCollection(PageCollectionQueryRequestParam)`） |
| `service/audio/AudioContentTypeService.java` | **新增**（见 §2.4） |
| `service/music/impl/MusicServiceImpl.java` | ① `createOrUpdate` 赋值 4 个新字段 + 字典/合集校验；② `convert` / `convertSimpleInfo` 补新字段；③ 新增 `listPlayableRows()` / `listHomeAudioData()`；④ `pageMusic` 支持 `contentType` 过滤（可选）；⑤ `exportMusic` 的 markdown 表加「类型」列（可选，T05） |
| `controller/param/MusicCreateOrUpdateRequestBody.java` | 加 `contentType`（默认 `music`）、`collectionId`、`episodeNo`、`durationSeconds`；`trim()` 里做空值归一（`contentType` 空 → `music`；`episodeNo`/`durationSeconds` 负数 → 报错） |
| `controller/param/AudioCollectionCreateOrUpdateRequestBody.java` | **新增**：`id`、`contentType`（@NotBlank）、`title`（@NotBlank）、`sort` |
| `controller/param/PageCollectionQueryRequestParam.java` | **新增**：`page/limit/contentType`（或复用 `PageMusicQueryRequestParam` 的基类，若存在则继承） |
| `model/MusicSimpleInfo.java` | 加 `contentType`、`contentTypeName`、`collectionId`、`episodeNo`、`durationSeconds` |
| `model/MusicDetailInfo.java` | 加 `contentType`、`collectionId`、`episodeNo`、`durationSeconds` |

> `PageMusicQueryRequestParam` 的 `emptyOrderBy()` / `orderBy` 结构照原样用，**不要改动**它的排序契约。

---

## 4. 文件清单

### 4.1 新增（15 个源码/资源 + 2 个验证用文档/脚本）

```
src/main/resources/db/migration/V3__multi_audio_homepage.sql          迁移脚本（§1.7 全文）
src/main/java/org/woodwhales/music/enums/AudioContentTypeEnum.java    仅 3 常量 + DEFAULT_CODE="music" 兜底
src/main/java/org/woodwhales/music/entity/AudioContentType.java       频道字典实体
src/main/java/org/woodwhales/music/entity/AudioCollection.java        合集实体（id 用 ASSIGN_ID + ToStringSerializer）
src/main/java/org/woodwhales/music/mapper/AudioContentTypeMapper.java 空接口 extends BaseMapper
src/main/java/org/woodwhales/music/mapper/AudioCollectionMapper.java  空接口 extends BaseMapper
src/main/java/org/woodwhales/music/service/audio/AudioContentTypeService.java   字典查询 + 缓存
src/main/java/org/woodwhales/music/service/audio/AudioCollectionService.java    合集查询 + CRUD
src/main/java/org/woodwhales/music/model/AudioChannelVo.java          频道 VO
src/main/java/org/woodwhales/music/model/AudioCollectionVo.java       合集 VO（含 episodes）
src/main/java/org/woodwhales/music/model/HomeAudioDataVo.java         首页数据包 VO
src/main/java/org/woodwhales/music/controller/admin/AdminCollectionController.java   合集后台接口
src/main/java/org/woodwhales/music/controller/param/AudioCollectionCreateOrUpdateRequestBody.java
src/main/java/org/woodwhales/music/controller/param/PageCollectionQueryRequestParam.java
src/main/resources/templates/admin2/collection.html                   合集管理页（Vue2 + Element-UI）
src/main/resources/static/css/audio-home.css                          首页新增样式（Tab / 合集分组 / quiet 封面 / 时长）

doc/plan/sample-multi-audio.sql                                       P0 验证用示例合集+集数据（非 Flyway 迁移）
doc/plan/verify_multi_audio.sh                                        迁移结果断言脚本（psql；原 scripts/，后移至 doc/plan/，因 .gitignore 忽略 scripts/）
```

### 4.2 修改（12 个 + 1 个可选）

```
src/main/java/org/woodwhales/music/entity/MusicInfo.java              + content_type / collection_id / episode_no / duration_seconds
src/main/java/org/woodwhales/music/model/MusicInfoVo.java             + contentType / collectionId / episodeNo / durationSeconds
src/main/java/org/woodwhales/music/model/MusicSimpleInfo.java         + 类型/合集/集序号/时长（+ contentTypeName）
src/main/java/org/woodwhales/music/model/MusicDetailInfo.java         + 类型/合集/集序号/时长（编辑回显）
src/main/java/org/woodwhales/music/controller/param/MusicCreateOrUpdateRequestBody.java   + 4 字段（album 校验放宽）
src/main/java/org/woodwhales/music/service/music/impl/MusicServiceImpl.java               listPlayableRows / listHomeAudioData / convert 扩展 / createOrUpdate 赋值
src/main/java/org/woodwhales/music/controller/ViewController.java     index() 注入 homeAudioData（替换 musicInfoList）
src/main/java/org/woodwhales/music/controller/admin/AdminViewController.java  + collection 视图；add/edit/handleNotFound 注入下拉字典
src/main/resources/templates/index.html                               Tab 容器 + playlist 容器 + 内联数据 + 引 audio-home.css
src/main/resources/static/js/script.js                                播放器模块化（可重置播放列表）+ 频道/合集渲染
src/main/resources/templates/admin2/add.html                          + 4 个表单项 + 「读取时长」按钮 + 合集联动
src/main/resources/templates/admin2/index.html                        + 类型列 / 时长列 / 「合集管理」按钮（+ 类型筛选）
src/main/resources/templates/admin2/export.html（可选）                导出页说明补「内容类型」列
```

> 文件名超出 9 个（实际 13 新增 / 12 修改）——文件清单按完整粒度给，**任务按功能分组**（见 §5）。
> `src/main/resources/static/css/stylesheets/style.css`、`static/css/my-css.css` **零改动**：新样式全部落在 `audio-home.css`，在 `index.html` 里后加载即可覆盖旧规则（隔离回归风险）。

### 4.3 明确不改

`WebSecurityConfig`（不加新放行路径）、`SysConfigService` / `SysConfigCacheService`、`MybatisPlusConfig`、`MusicInfoLinkContext`、`MusicInfoMapper`、`MusicLinkServiceImpl`、`MusicTagService`、`pom.xml`（**零新增依赖**）、`application.yml`、`doc/sql/*`。

---

## 5. 任务分解（P0，按依赖排序，共 5 个任务）

```mermaid
graph LR
    T01["T01 数据底座<br/>迁移 + 实体 + Mapper"] --> T02["T02 后端业务层<br/>首页数据供给 + 保存字段扩展"]
    T01 --> T03["T03 首页模板与脚本<br/>index.html + script.js + css"]
    T02 --> T03
    T02 --> T04["T04 后台接入<br/>音乐表单 + 合集 CRUD"]
    T02 --> T05["T05 集成验证<br/>示例数据 + 断言脚本 + 全链路联调"]
    T03 --> T05
    T04 --> T05
```

---

### T01 数据底座：迁移脚本 + 实体 + Mapper

**一句话**：落 V3 迁移（字典表 + 合集表 + `music_info` 四列 + 存量回填）并补齐对应的 Entity / Mapper / 兜底枚举，让后面的 Service 有东西可用。

**涉及文件**
- 新增 `src/main/resources/db/migration/V3__multi_audio_homepage.sql`（§1.7 全文照抄）
- 新增 `entity/AudioContentType.java`、`entity/AudioCollection.java`
- 修改 `entity/MusicInfo.java`（+4 字段，带 `@TableField`）
- 新增 `mapper/AudioContentTypeMapper.java`、`mapper/AudioCollectionMapper.java`
- 新增 `enums/AudioContentTypeEnum.java`

**依赖**：无 ｜ **优先级**：P0

**验收**：`mvn -DskipTests compile` 通过；空库/存量库各启动一次，Flyway 执行 V3 成功，`music_info` 全量 `content_type='music'`，字典表 3 行。

---

### T02 后端业务层：首页数据供给 + 音乐保存字段扩展

**一句话**：新增字典/合集两个 Service，产出 `HomeAudioDataVo`（频道 + 单曲 + 合集分组），并让 `createOrUpdate`/`convert`/`convertSimpleInfo` 认识 4 个新字段。

**涉及文件**
- 新增 `service/audio/AudioContentTypeService.java`、`service/audio/AudioCollectionService.java`
- 新增 `model/AudioChannelVo.java`、`model/AudioCollectionVo.java`、`model/HomeAudioDataVo.java`
- 修改 `model/MusicInfoVo.java`、`model/MusicSimpleInfo.java`、`model/MusicDetailInfo.java`
- 修改 `controller/param/MusicCreateOrUpdateRequestBody.java`
- 新增 `controller/param/AudioCollectionCreateOrUpdateRequestBody.java`、`controller/param/PageCollectionQueryRequestParam.java`
- 修改 `service/music/impl/MusicServiceImpl.java`
- 修改 `controller/ViewController.java`

**依赖**：T01 ｜ **优先级**：P0

**验收**：`GET /` 返回 200；页面源码里的内联 JSON 能看到 `channels/tracks/collections` 三段结构；`listMusic()`（导出）行为不变。

---

### T03 首页模板与脚本：Tab + 合集分组折叠 + 播放列表可重置

**一句话**：把 v3 原型的 DOM/CSS/交互 1:1 落到 Thymeleaf 页面，把 `playMusic()`（一次性闭包）改造成「可重置播放列表」的播放器模块，并接上后端下发的数据。

**涉及文件**
- 修改 `templates/index.html`（`#board` + `#tabs` + `#playlist` 结构、`initHomeAudio([[${homeAudioData}]])`、引 `audio-home.css`）
- 修改 `static/js/script.js`（播放器模块化 + `loadAudioList(list)` 重置接口 + 频道/合集渲染）
- 新增 `static/css/audio-home.css`

**依赖**：T01、T02（**数据契约 §2.2 已冻结，可与 T02 并行开发**，联调在 T05） ｜ **优先级**：P0

**实现要点（对 Engineer 的硬约束）**
1. 播放器必须暴露「重置列表」：`AudioPlayer.loadList(tracks, {autoplay:false})` —— 切 Tab 时把当前频道视野内的播放序列整体换掉、当前播放项保留（若仍在序列内）否则清空正在播放状态；`playlist` 从闭包局部变量提升为模块内可变状态。
2. 保留既有行为：`localStorage.repeat / shuffle / volume`、`clickPlayer(audio.id)` 播放计数上报（挂在 `audio` 的 `play` 事件上）、`jQuery UI slider` 进度/音量、`ended` 里的顺序/单曲/列表循环、`shuffle`。
3. 正在播放标记改用 `data-track-id` 定位，**不再用 `.eq(i)` 下标**（切列表后下标会错位）。
4. 列表行显示规则：`coverUrl` 有值渲染 `<img>`；无值渲染首字色块（`hue = hash(title) % 360`，`hsl(h,26%,31%)`）；`durationSeconds` 为空不渲染时长；集标题取 `title`，为空回退 `第 NN {episodeUnit}`。
5. 合集默认折叠展示前 5 集 + 「展开全部（共 N 集）」/「收起」，展开状态存页面内存（刷新即重置），与原型一致。
6. 清空 `#playlist` 前先解绑事件（用事件委托挂在 `#playlist` 上最稳，与原型一致）。

**验收**：切 Tab 无网络请求；上一首/下一首只在当前频道序列内循环；无封面条目走色块；点播放后计数接口被调用。

---

### T04 后台接入：音乐表单扩展 + 合集最小 CRUD

**一句话**：让用户在后台能选内容类型/归属合集/填时长（含一键读取），并能在 UI 上建/改/删合集。

**涉及文件**
- 修改 `templates/admin2/add.html`（4 个表单项 + 「读取时长」按钮 + 频道↔合集联动）
- 修改 `templates/admin2/index.html`（类型列、时长列、「合集管理」按钮）
- 新增 `templates/admin2/collection.html`
- 新增 `controller/admin/AdminCollectionController.java`
- 修改 `controller/admin/AdminViewController.java`（`collection` 视图；`add`/`edit`/`handleNotFound` 注入 `contentTypes` + `collections`）
- 修改 `service/audio/AudioCollectionService.java`（补 `pageCollection`，若 T02 未含则由本任务补）

**依赖**：T02 ｜ **优先级**：P0

**验收**：`/admin/add` 三个下拉正常、编辑已有音乐能回显 4 个新字段、合集页可增改删；删除合集后其下条目在首页仍可见（未分组）。

---

### T05 集成验证：示例数据 + 断言脚本 + 全链路联调

**一句话**：准备一份可选的示例合集/集数据、一段迁移结果断言脚本，并按 §7 清单把空库/存量库/页面/接口四条线走通。

**涉及文件**
- 新增 `doc/plan/sample-multi-audio.sql`（2 部有声小说合集 + 各自若干集 + 1 段电影音频合集，全部指向现有可播放的 `music_info_link` 或手工填 URL；**放在 `doc/plan/`，不进 Flyway**）
- 新增 `doc/plan/verify_multi_audio.sh`（psql 断言：字典 3 行、`content_type` 无 NULL、索引存在、孤儿集为 0；**原 `scripts/`，后移至 `doc/plan/`**）
- 修改 `service/music/impl/MusicServiceImpl.java`（**仅** `exportMusic()` 加「内容类型」列，必须在 T02 之后合入）
- 修改 `templates/admin2/export.html`（可选：导出说明文字）

**依赖**：T02、T03、T04 ｜ **优先级**：P0

**验收**：§7 全部条目通过。

---

## 6. 待明确事项（需用户拍板，尽量少而精准）

1. **存量音乐的时长允许为空？** 我的方案是「字段必建、值可空」：存量 100+ 条音乐升级后列表不显示时长，只有新建/编辑过的才有。是否有必要在 P1 加一个「批量补全长」的后端任务？
2. **合集最小 CRUD 是否放 P0？** 我建议放 P0（否则新建有声小说只能写 SQL）。若用户接受「P0 只支持 SQL 建合集」，可砍掉 `admin2/collection.html` + `AdminCollectionController`（T04 缩水一半，T04 仍保留音乐表单部分）。
3. **频道用字典表还是 Java 枚举？** 我选字典表（量词/排序是可配置属性）。若用户想「少一张表」，可退化成枚举 + 前端量词写死，代价是加频道要发版。
4. **`album`（专辑）是否仍强制必填？** 有声小说的「集」通常没有专辑。我的建议：取消 `@NotBlank`，改成「音乐频道必填、其它频道可空」。这会轻微放宽原有校验，需确认。
5. **首页是否隐藏 `status=1`（停用）的条目？**（已按实测结论落定）原判断「现状 `listMusic()` 是展示停用条目的」**有误**：`MusicInfo.status` 带 `@TableLogic(delval = "2")`，MyBatis-Plus 的 select 会自动追加 `status = 0`，旧口径其实也**不展示** `status = 1` 的行。因此 P0 无需任何行为变更：新旧口径都是「停用行不展示」，实现未新增任何过滤条件（仅保留 `orderByAsc(status)` 让查询与旧代码逐字一致）。实测：同一套迁移后的 1885 行存量数据下，`listMusic()` 与首页 `tracks` 对 `status = 1` 的行均无返回。
6. **列表封面：有真实封面就用图片、无封面才用首字色块？** v3 原型全是色块（演示数据无图），但旧站真实数据都有 `coverUrl`。我的方案是「有图用图，无图色块」——避免视觉倒退。若用户希望统一成色块风格，改动只在前端渲染函数里。

> 6 个问题都不阻塞 T01（数据底座是所有方案的公共前置）。

---

## 7. 验证策略

### 7.1 迁移验证

**A. 空库（全新安装）**
```bash
docker compose down -v            # 清空 postgres-data volume
docker compose up -d postgres
# 待 pg_isready 通过后启动应用（或直接 up 全部）
```
断言（`doc/plan/verify_multi_audio.sh` 自动跑；原 `scripts/verify_multi_audio.sh`，后移至此）：
- `flyway_schema_history` 有 V1、V2、V3 三条 `success = t`；
- `select count(*) from audio_content_type where status = 0` = **3**，code 依次 `music/audiobook/movie`；
- `\d music_info` 含 `content_type / collection_id / episode_no / duration_seconds`，且 `content_type` 为 `NOT NULL DEFAULT 'music'`；
- `\d audio_collection` 存在，两个索引齐全（`uk_audio_collection_type_title_alive`、`idx_audio_collection_type_sort`）；
- `select count(*) from music_info where content_type is null` = **0**。

**B. 存量库（升级路径，最关键）**
```bash
pg_dump -U postgres -p 5434 open_music > backup_before_v3.sql     # 先备份
# 切到 feature/multi-audio-homepage 分支镜像后启动
```
断言：
- 迁移前后 `select count(*) from music_info where status <> 2` **完全一致**；
- `select content_type, count(*) from music_info group by 1` → 只有 `music` 一行；
- **回滚演练**：用旧镜像（`master`）连同一个库启动，首页仍能正常播放（旧代码不感知新列）→ 证明「零感知」成立；
- `select count(*) from music_info where content_type <> 'music'` = 0（等价断言）。

### 7.2 编译

```bash
mvn -q -DskipTests clean compile      # 或 ./mvnw
```
重点自查：新增字段的 `@TableField(value = "snake_case")` 拼写（`collection_id`/`episode_no`/`duration_seconds`）、`AudioCollection.id` 的 `@TableId(type = IdType.ASSIGN_ID)` 与 `@TableLogic(delval="2")` 不能漏。

### 7.3 接口级

| # | 步骤 | 断言 |
|---|---|---|
| 1 | `POST /admin/createOrUpdateMusic`，body 带 `contentType=audiobook`、`collectionId=<存在合集>`、`episodeNo=3`、`durationSeconds=1320` | 返回 `code=0`；库里 4 列落地正确 |
| 2 | 同上但 `contentType=podcast`（字典无） | 返回业务错误，库里无新行 |
| 3 | 同上但 `collectionId` 指向 `movie` 频道合集、`contentType=audiobook` | 返回业务错误「合集与内容类型不一致」 |
| 4 | `POST /admin/pageCollection`（无 `contentType`） | 返回全部存活合集，`count` 正确 |
| 5 | `POST /admin/createOrUpdateCollection` 两次同 `contentType + title` | 第二次返回重名错误（部分唯一索引兜底：唯一索引冲突要转成友好提示，不要抛 500） |
| 6 | `POST /admin/deleteCollection` | 合集 `status=2`；其下 `music_info` 行不变；首页该合集消失、其集出现在「未分组」位置 |
| 7 | `POST /admin/detailMusic` | 返回含 4 个新字段（编辑回显依赖） |

### 7.4 页面级（首页）

- 三个 Tab 渲染顺序 `音乐 / 有声小说 / 电影音频`，默认选中**音乐**，**没有「全部」Tab**；
- 切 Tab 时 Network 面板**无新请求**；
- 音乐频道：单曲区（`单曲 · N 首`）+ 有合集时的合集区，中间分隔线符合原型；
- 合集分组：默认只显示前 5 集 + 「展开全部（共 N 集）」，点「收起」回到 5 集；点击合集标题行可折叠/展开；
- 上一首 / 下一首只在**当前频道视野内**循环，跨 Tab 不串台；
- 正在播放行有音符标记 + 加粗；重复点击同一行 = 播放/暂停；
- 点播放应触发 `POST /clickPlay?t=...` 且页脚点击数更新（回归 `clickPlayer`）；
- 无 `durationSeconds` 的行不显示时长；无 `coverUrl` 的行显示首字色块；
- 窗口缩到 700px 以下：`#player`/`#board` 宽 85%、音量条隐藏（沿用旧断点）；
- 页脚 fixed 不遮挡最后一行（`adjustPadding` 仍生效）。

### 7.5 页面级（后台）

- `/admin/add`：新增时内容类型默认「音乐」；选了「有声小说」后合集下拉只剩有声小说合集；不选合集时集序号不可填；
- 「读取时长」按钮能把手填值刷成真实秒数（找一个能跨域访问的音频链接验证；跨域被拦时给 warning 降级）；
- `/admin/add?id=<id>`：编辑一个有声小说集，4 个新字段正确回显；
- `/admin/index`：类型列显示中文频道名、时长列 `mm:ss`；「合集管理」按钮跳转正常；
- `/admin/collection`：分页、按频道过滤、新增、编辑、删除、重名校验提示；
- 未登录访问 `/admin/collection` 被重定向登录页（安全配置未改，应天然生效）。

### 7.6 回归清单（不能坏的老功能）

1. 存量音乐频道的列表条数/顺序与升级前一致（`sort` 升序 + `gmtModified` 降序）；
2. 导出（`/admin/export`）内容仍可用，只多了「类型」列；
3. 标签的展开/新增/更新（`music_tag` 链路）不受影响；
4. 站点配置（友链、访问计数、`robots.txt`、版本号）不受影响；
5. `sysConfig` 页面保存/读取正常。

---

## 8. Shared Knowledge（跨模块共识，Engineer 必须遵守）

```
1. 状态字段：status smallint，0-启用 1-停用 2-逻辑删除；实体侧 @TableLogic(delval = "2")；
   存活行唯一性一律用「部分唯一索引 WHERE status <> 2」，不要用普通唯一索引。
2. 主键：bigint + @TableId(type = IdType.ASSIGN_ID)（雪花），下发前端必须 @JsonSerialize(ToStringSerializer)；
   前端拿到的 id 一律按字符串处理，不要 parseInt。
3. 不使用物理外键；引用一致性由 Service 层校验（字典 code 是否存在、合集是否存在/同频道）。
4. 频道 code 常量：music / audiobook / movie（与原型 data-tab 值一致）；
   默认频道 = 字典 sort 最小者 = music；条目的 content_type 允许值只能来自 audio_content_type.code（status=0）。
5. 接口响应统一 {code, data, msg}（RespVO），分页响应 LayuiPageVO {code, count, data}；业务错误走 RespVO.error，
   不要抛 500；数据不存在抛 DataNotFoundException（AdminViewController 已做 GET 路径兜底）。
6. 时间字段 gmt_created / gmt_modified（timestamp，默认 now()），服务层写 Date.from(Instant.now())，与既有风格一致。
7. 首页数据形状：HomeAudioDataVo { channels[], tracks[], collections[{ ..., episodes[] }] } 三段式；
   tracks 只放 collection_id IS NULL 的条目，episodes 只放合集内的条目，不要重复下发。
8. 可播放过滤口径（唯一）：@TableLogic 排除 status=2；link_status = 1；当前 music.link.source 来源的 audioUrl 非空。
9. 首页不发 AJAX；所有列表渲染在 script.js 用事件委托；切 Tab 只在前端过滤。
10. 首字色块规则（前端实现）：coverChar = title 去掉《》后的首字符；hue = 简单哈希(title) % 360；
    color = hsl(hue, 26%, 31%)。有 coverUrl 时优先用 <img>。
11. 时长：库内秒（duration_seconds，可空），前端格式化 mm:ss；null 不渲染。
12. 播放计数上报：audio 元素 'play' 事件里调 clickPlayer(track.id)，track.id 即 music_info.id。
13. 后台页面统一 Vue2 + Element-UI + axios，POST ./, 拦截器已装（header::headerScript），
    Thymeleaf 内联传值用 [[${...}]]；不要用 v-show 渲染可能为 null 的表达式（用 v-if）。
14. 迁移文件命名 V{n}__{描述}.sql；脚本幂等（IF NOT EXISTS / ON CONFLICT DO NOTHING）。
```

---

## 9. P1 / P2 展望（本期不做，仅供排期参考）

**P1**
- 后端批量补全时长（Tika 已在 classpath，或加 `jaudiotagger`）+ 后台「一键补长」按钮
- 合集封面/简介：启用已预留的 `cover_url` / `intro`，后台表单 + 首页合集头部展示
- 合集内集的批量导入（粘贴 URL 列表批量建条目）、`episode_no` 批量重排
- 后台「频道字典」管理页（新增/改名/改量词/停用频道）+ `AudioContentTypeService.evictCache()`
- 前端把播放器的真实 `duration` 回写（当前只有后台手填/浏览器读取一次）

**P2**
- 频道级分页接口 `GET /channel/{contentType}?page=`（大合集场景，`HomeAudioDataVo` 契约已兼容）
- 合集详情页 / 频道深链（`/audiobook/123`）、SEO 服务端渲染列表
- 播放进度记忆、合集级播放队列（跨集连播 + 书签）
