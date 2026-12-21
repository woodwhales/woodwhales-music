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
