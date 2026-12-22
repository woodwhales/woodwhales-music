package org.woodwhales.music.model;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;
import org.woodwhales.music.entity.AudioContentType;
import org.woodwhales.music.enums.AudioContentTypeEnum;

import java.util.Objects;

/**
 * 频道（内容类型）字典 + 占用统计，后台频道 Tab 条与频道弹窗使用。
 * <p>
 * {@code system} 为 true 的频道是系统默认频道（code=music），不可编辑/删除；
 * 其余三个计数字段用于 Tab 计数与「删除频道」占用拦截。
 *
 * @author woodwhales
 */
@Data
public class AudioContentTypeVo {

	/**
	 * 主键（雪花 id 一律以字符串下发，避免前端精度丢失）
	 */
	@JsonSerialize(using = ToStringSerializer.class)
	private Long id;

	/**
	 * 频道编码（music / audiobook / movie / c1 ...）
	 */
	private String code;

	/**
	 * 频道显示名
	 */
	private String name;

	/**
	 * 单集量词（首 / 集 / 段）
	 */
	private String episodeUnit;

	/**
	 * 合集量词（张 / 部）
	 */
	private String collectionUnit;

	/**
	 * 排序
	 */
	private Integer sort;

	/**
	 * 是否系统默认频道（code=music）
	 */
	private Boolean system;

	/**
	 * 该频道下存活合集数
	 */
	private Integer collectionCount;

	/**
	 * 该频道下存活音频总数（含未归集）
	 */
	private Integer audioCount;

	/**
	 * 该频道下未归集音频数（collection_id 为空）
	 */
	private Integer uncollectedCount;

	/**
	 * 由字典实体构造 VO（计数字段由调用方回填）
	 *
	 * @param audioContentType 字典实体
	 * @return VO；入参为空返回 null
	 */
	public static AudioContentTypeVo of(AudioContentType audioContentType) {
		if (Objects.isNull(audioContentType)) {
			return null;
		}
		AudioContentTypeVo vo = new AudioContentTypeVo();
		vo.setId(audioContentType.getId());
		vo.setCode(audioContentType.getCode());
		vo.setName(audioContentType.getName());
		vo.setEpisodeUnit(audioContentType.getEpisodeUnit());
		vo.setCollectionUnit(audioContentType.getCollectionUnit());
		vo.setSort(audioContentType.getSort());
		vo.setSystem(Boolean.valueOf(AudioContentTypeEnum.isDefaultChannel(audioContentType.getCode())));
		vo.setCollectionCount(0);
		vo.setAudioCount(0);
		vo.setUncollectedCount(0);
		return vo;
	}

}
