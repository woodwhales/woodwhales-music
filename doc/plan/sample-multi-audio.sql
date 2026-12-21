-- --------------------------------------------------------
-- 示例数据：多音频（有声小说 / 电影音频）合集与集
--
-- ⚠️ 本文件**不是** Flyway 迁移脚本（放在 doc/plan/ 下，不会随应用启动自动执行），
--    仅供 T05 集成验证 / 本地演示使用。手工执行：
--      psql -U postgres -p 5434 -d open_music -f doc/plan/sample-multi-audio.sql
--
-- 数据构造方式（为什么用 UPDATE 而不是 INSERT 新行）：
--   首页「可播放」过滤口径（设计 §2.3 规则 1）要求 link_status = 1 且音频链接非空，
--   而链接存在 music_info_link（link_type = 0 为音频）。为了让示例条目在首页「点了有声音」，
--   本脚本不新造 music_info / music_info_link 行，而是复用库里**存量已关联的可播放音乐**
--   搬进示例合集（存量条目不足时相应少搬几条，不报错）。
--
-- 幂等性：每条搬运语句都带「目标合集当前为空（无存活集）」的前置条件，因此重复执行是
--   空跑（UPDATE 0），不会每次多搬一批；合集用固定 id + ON CONFLICT DO NOTHING。
--
-- 搬运后的预期结果（存量可播放条目足够时）：
--   900001 有声小说甲 → 3 集，且写入了 duration_seconds（验证「有时长显示 mm:ss」）
--   900002 有声小说乙 → 2 集，时长为空（验证「无时长不渲染时长列」）
--   900003 电影音频丙 → 1 段
--   900004 空合集     → 0 集（验证设计 §2.3 规则 8：空合集照常下发，前端显示「共 0 集」）
--
-- 清理（回滚）：见文件末尾注释块。
-- --------------------------------------------------------

BEGIN;

-- 1. 三个示例合集：2 部有声小说 + 1 部电影音频（固定 id 900001~900003，避开雪花 id 段）
INSERT INTO audio_collection (id, content_type, title, cover_url, sort, status, gmt_created, gmt_modified) VALUES
    (900001, 'audiobook', '示例·有声小说甲', NULL, 1, 0, now(), now()),
    (900002, 'audiobook', '示例·有声小说乙', NULL, 2, 0, now(), now()),
    (900003, 'movie',     '示例·电影音频丙', NULL, 1, 0, now(), now())
ON CONFLICT (id) DO NOTHING;

-- 2. 有声小说甲：搬 3 集，并写入时长（验证「有时长显示 mm:ss」）
WITH target_empty AS (
    SELECT NOT EXISTS (
        SELECT 1 FROM music_info x WHERE x.collection_id = 900001 AND x.status <> 2
    ) AS ok
), playable AS (
    SELECT m.id,
           row_number() OVER (ORDER BY m.sort NULLS LAST, m.gmt_modified DESC, m.id) AS rn
    FROM music_info m
    WHERE m.status = 0
      AND m.link_status = 1
      AND m.collection_id IS NULL
      AND m.content_type = 'music'
      AND EXISTS (
          SELECT 1 FROM music_info_link l
          WHERE l.music_id = m.id
            AND l.status = 0
            AND l.link_type = 0
            AND l.link_url IS NOT NULL
            AND l.link_url <> ''
      )
)
UPDATE music_info m
SET content_type     = 'audiobook',
    collection_id    = 900001,
    episode_no       = p.rn,
    duration_seconds = 600 + p.rn * 300,
    gmt_modified     = now()
FROM playable p, target_empty t
WHERE m.id = p.id
  AND p.rn <= 3
  AND t.ok;

-- 3. 有声小说乙：再搬 2 集，**不写时长**（验证「无时长不渲染时长列」）
WITH target_empty AS (
    SELECT NOT EXISTS (
        SELECT 1 FROM music_info x WHERE x.collection_id = 900002 AND x.status <> 2
    ) AS ok
), playable AS (
    SELECT m.id,
           row_number() OVER (ORDER BY m.sort NULLS LAST, m.gmt_modified DESC, m.id) AS rn
    FROM music_info m
    WHERE m.status = 0
      AND m.link_status = 1
      AND m.collection_id IS NULL
      AND m.content_type = 'music'
      AND EXISTS (
          SELECT 1 FROM music_info_link l
          WHERE l.music_id = m.id
            AND l.status = 0
            AND l.link_type = 0
            AND l.link_url IS NOT NULL
            AND l.link_url <> ''
      )
)
UPDATE music_info m
SET content_type  = 'audiobook',
    collection_id = 900002,
    episode_no    = p.rn,
    gmt_modified  = now()
FROM playable p, target_empty t
WHERE m.id = p.id
  AND p.rn <= 2
  AND t.ok;

-- 4. 电影音频丙：再搬 1 段（不写时长）
WITH target_empty AS (
    SELECT NOT EXISTS (
        SELECT 1 FROM music_info x WHERE x.collection_id = 900003 AND x.status <> 2
    ) AS ok
), playable AS (
    SELECT m.id,
           row_number() OVER (ORDER BY m.sort NULLS LAST, m.gmt_modified DESC, m.id) AS rn
    FROM music_info m
    WHERE m.status = 0
      AND m.link_status = 1
      AND m.collection_id IS NULL
      AND m.content_type = 'music'
      AND EXISTS (
          SELECT 1 FROM music_info_link l
          WHERE l.music_id = m.id
            AND l.status = 0
            AND l.link_type = 0
            AND l.link_url IS NOT NULL
            AND l.link_url <> ''
      )
)
UPDATE music_info m
SET content_type  = 'movie',
    collection_id = 900003,
    episode_no    = p.rn,
    gmt_modified  = now()
FROM playable p, target_empty t
WHERE m.id = p.id
  AND p.rn <= 1
  AND t.ok;

-- 5. 另建 1 个**空合集**（0 集），用于验证设计 §2.3 规则 8：空合集照常下发，前端显示「共 0 集」
INSERT INTO audio_collection (id, content_type, title, cover_url, sort, status, gmt_created, gmt_modified) VALUES
    (900004, 'movie', '示例·空合集（0 段）', NULL, 2, 0, now(), now())
ON CONFLICT (id) DO NOTHING;

COMMIT;

-- --------------------------------------------------------
-- 执行后自查（可选，手工执行）：
--   SELECT content_type, count(*) FROM music_info WHERE status <> 2 GROUP BY 1 ORDER BY 1;
--   SELECT c.id, c.content_type, c.title, count(m.id) AS episode_count
--     FROM audio_collection c LEFT JOIN music_info m ON m.collection_id = c.id AND m.status <> 2
--    WHERE c.status <> 2 GROUP BY c.id, c.content_type, c.title ORDER BY c.id;
--
-- 清理示例数据（回滚）：
--   UPDATE music_info SET content_type = 'music', collection_id = NULL, episode_no = NULL,
--          duration_seconds = NULL, gmt_modified = now()
--    WHERE collection_id IN (900001, 900002, 900003, 900004);
--   DELETE FROM audio_collection WHERE id IN (900001, 900002, 900003, 900004);
-- --------------------------------------------------------
