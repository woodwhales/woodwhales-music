#!/usr/bin/env bash
# --------------------------------------------------------
# 多音频首页（方案 A+）V3 迁移结果断言脚本 —— T05 集成验证
#
# 断言内容（对应设计文档 §7.1 / §5 T05）：
#   1. flyway_schema_history 里 V1 / V2 / V3 三条迁移 success = t
#   2. 频道字典 audio_content_type 有 3 条启用记录，code 依次 music / audiobook / movie
#   3. music_info 新增 4 列（content_type / collection_id / episode_no / duration_seconds）
#      且 content_type 为 NOT NULL DEFAULT 'music'
#   4. audio_collection 表存在，两个索引齐全
#   5. music_info.content_type 无 NULL、且取值全部来自启用中的字典 code
#   6. 孤儿集为 0（collection_id 非空但合集不存在 / 已逻辑删除的行）
#
# 用法：
#   bash doc/plan/verify_multi_audio.sh
# 可用环境变量覆盖连接参数（默认值与 application.yml 一致）：
#   PG_HOST=127.0.0.1 PG_PORT=5434 PG_USER=postgres PG_PASSWORD=postgres PG_DATABASE=open_music
# 说明：本脚本只读断言，不修改任何数据；仓库内示例数据见 doc/plan/sample-multi-audio.sql（可选导入）。
# --------------------------------------------------------

set -u

PG_HOST="${PG_HOST:-127.0.0.1}"
PG_PORT="${PG_PORT:-5434}"
PG_USER="${PG_USER:-postgres}"
PG_PASSWORD="${PG_PASSWORD:-postgres}"
PG_DATABASE="${PG_DATABASE:-open_music}"

export PGPASSWORD="$PG_PASSWORD"

if ! command -v psql >/dev/null 2>&1; then
    echo "[SKIP] 未找到 psql 命令：请安装 PostgreSQL 客户端，或在容器内执行本脚本"
    echo "       例：docker compose exec -T postgres bash < doc/plan/verify_multi_audio.sh"
    exit 2
fi

PSQL=(psql -h "$PG_HOST" -p "$PG_PORT" -U "$PG_USER" -d "$PG_DATABASE" -tAX -v ON_ERROR_STOP=1)

# 只取单行单值
query() {
    "${PSQL[@]}" -c "$1" 2>/dev/null | tr -d '\r' | head -n 1
}

PASS=0
FAIL=0

check_equal() {
    local name="$1"
    local expected="$2"
    local actual="$3"

    if [ "$expected" = "$actual" ]; then
        echo "  [PASS] ${name} = ${actual}"
        PASS=$((PASS + 1))
    else
        echo "  [FAIL] ${name} : 期望 [${expected}]，实际 [${actual}]"
        FAIL=$((FAIL + 1))
    fi
}

echo "== 目标库: ${PG_USER}@${PG_HOST}:${PG_PORT}/${PG_DATABASE} =="

if ! query "SELECT 1" >/dev/null 2>&1; then
    echo "[ERROR] 无法连接数据库，请确认 postgres 已启动、库已初始化（docker compose up -d postgres）"
    exit 2
fi

echo ""
echo "-- 1. Flyway 迁移记录 --"
check_equal "V1/V2/V3 成功迁移条数" "3" \
    "$(query "SELECT count(*) FROM flyway_schema_history WHERE success = true AND version IN ('1', '2', '3')")"

echo ""
echo "-- 2. 频道字典 audio_content_type --"
check_equal "启用中的频道条数" "3" \
    "$(query "SELECT count(*) FROM audio_content_type WHERE status = 0")"
check_equal "频道 code 顺序（sort asc）" "music,audiobook,movie" \
    "$(query "SELECT string_agg(code, ',' ORDER BY sort, id) FROM audio_content_type WHERE status = 0")"

echo ""
echo "-- 3. music_info 新增列与约束 --"
check_equal "新增列个数（content_type/collection_id/episode_no/duration_seconds）" "4" \
    "$(query "SELECT count(*) FROM information_schema.columns
               WHERE table_name = 'music_info'
                 AND column_name IN ('content_type', 'collection_id', 'episode_no', 'duration_seconds')")"
check_equal "content_type 是否 NOT NULL" "NO" \
    "$(query "SELECT is_nullable FROM information_schema.columns
               WHERE table_name = 'music_info' AND column_name = 'content_type'")"
check_equal "content_type 默认值" "'music'::character varying" \
    "$(query "SELECT column_default FROM information_schema.columns
               WHERE table_name = 'music_info' AND column_name = 'content_type'")"

echo ""
echo "-- 4. audio_collection 表与索引 --"
check_equal "audio_collection 表存在" "t" \
    "$(query "SELECT (to_regclass('public.audio_collection') IS NOT NULL)")"
check_equal "合集相关索引个数（uk_audio_collection_type_title_alive / idx_audio_collection_type_sort）" "2" \
    "$(query "SELECT count(*) FROM pg_indexes
               WHERE schemaname = 'public'
                 AND indexname IN ('uk_audio_collection_type_title_alive', 'idx_audio_collection_type_sort')")"
check_equal "content_type 字典唯一索引存在（uk_audio_content_type_code_alive）" "t" \
    "$(query "SELECT (to_regclass('public.uk_audio_content_type_code_alive') IS NOT NULL)")"

echo ""
echo "-- 5. 存量回填 --"
check_equal "content_type 为 NULL 的行数" "0" \
    "$(query "SELECT count(*) FROM music_info WHERE content_type IS NULL")"
check_equal "content_type 不在启用字典中的行数" "0" \
    "$(query "SELECT count(*) FROM music_info m
               WHERE m.content_type IS NOT NULL
                 AND NOT EXISTS (SELECT 1 FROM audio_content_type t WHERE t.code = m.content_type AND t.status = 0)")"

echo ""
echo "-- 6. 引用一致性（孤儿集） --"
check_equal "孤儿集行数（collection_id 非空但合集不存在/已删）" "0" \
    "$(query "SELECT count(*) FROM music_info m
               WHERE m.collection_id IS NOT NULL
                 AND NOT EXISTS (SELECT 1 FROM audio_collection c WHERE c.id = m.collection_id AND c.status <> 2)")"

echo ""
echo "== 结果：PASS=${PASS} FAIL=${FAIL} =="
if [ "$FAIL" -gt 0 ]; then
    exit 1
fi
exit 0
