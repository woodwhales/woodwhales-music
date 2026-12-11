# pgsty/minio 极简基底不含 tzdata，仅注入 TZ 环境变量无法生效（日志退回 UTC）
# 故从 postgis 镜像提取 Asia/Shanghai 时区文件（573 字节 TZif，见 zoneinfo/）固化进镜像层
FROM pgsty/minio:RELEASE.2026-04-17T00-00-00Z

COPY zoneinfo/Asia/Shanghai /usr/share/zoneinfo/Asia/Shanghai

# 镜像默认时区；compose 中仍以 TZ 环境变量显式注入，可覆盖
ENV TZ=Asia/Shanghai
