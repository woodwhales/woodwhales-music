package org.woodwhales.music.enums;

/**
 * 音频内容类型（首页频道）兜底枚举。
 * <p>
 * 频道的权威来源是字典表 {@code audio_content_type}（由 Flyway V3 预置 3 行），
 * 本枚举<b>不参与频道 Tab 的渲染</b>，仅用于：
 * 1. 字典数据缺失时的默认频道（{@link #DEFAULT_CODE}）；
 * 2. 服务层的常量判断（例如「音乐频道必须填写专辑」）；
 * 3. 迁移/导入脚本口径对齐与测试断言。
 *
 * @author woodwhales
 */
public enum AudioContentTypeEnum {

	/**
	 * 音乐（默认频道）
	 */
	MUSIC("music", "音乐", "首", "张"),
	/**
	 * 有声小说
	 */
	AUDIOBOOK("audiobook", "有声小说", "集", "部"),
	/**
	 * 电影音频
	 */
	MOVIE("movie", "电影音频", "段", "部"),
	;

	/**
	 * 默认频道编码（字典 sort 最小者，与 V3 迁移预置数据一致）
	 */
	public static final String DEFAULT_CODE = "music";

	private final String code;

	private final String name;

	private final String episodeUnit;

	private final String collectionUnit;

	AudioContentTypeEnum(String code, String name, String episodeUnit, String collectionUnit) {
		this.code = code;
		this.name = name;
		this.episodeUnit = episodeUnit;
		this.collectionUnit = collectionUnit;
	}

	public String getCode() {
		return code;
	}

	public String getName() {
		return name;
	}

	public String getEpisodeUnit() {
		return episodeUnit;
	}

	public String getCollectionUnit() {
		return collectionUnit;
	}

	/**
	 * 按 code 匹配当前枚举
	 *
	 * @param code 字典编码
	 * @return true-匹配
	 */
	public boolean match(String code) {
		return this.code.equals(code);
	}

	/**
	 * 按 code 查找枚举，未命中返回 null
	 *
	 * @param code 字典编码
	 * @return 枚举值，可能为 null
	 */
	public static AudioContentTypeEnum ofCode(String code) {
		for (AudioContentTypeEnum value : values()) {
			if (value.code.equals(code)) {
				return value;
			}
		}
		return null;
	}

	/**
	 * 是否为默认（音乐）频道
	 *
	 * @param code 字典编码
	 * @return true-音乐频道
	 */
	public static boolean isDefaultChannel(String code) {
		return MUSIC.match(code);
	}

}
