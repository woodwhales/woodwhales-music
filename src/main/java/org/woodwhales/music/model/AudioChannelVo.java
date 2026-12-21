package org.woodwhales.music.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.woodwhales.music.entity.AudioContentType;

import java.io.Serializable;

/**
 * 首页频道（Tab）VO —— 字典表 audio_content_type 的投影。
 * <p>
 * 频道由字典驱动：新增频道只需向字典表加一行，前端 Tab 自动出现，无需改代码。
 *
 * @author woodwhales
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AudioChannelVo implements Serializable {

	private static final long serialVersionUID = 1L;

	/**
	 * 频道编码：music / audiobook / movie（与前端 data-tab 取值一致）
	 */
	private String code;

	/**
	 * 频道显示名：音乐 / 有声小说 / 电影音频
	 */
	private String name;

	/**
	 * 合集内条目的量词：首 / 集 / 段
	 */
	private String episodeUnit;

	/**
	 * 合集本身的量词：张 / 部
	 */
	private String collectionUnit;

	/**
	 * 排序（Tab 顺序 = sort asc）
	 */
	private Integer sort;

	/**
	 * 由字典实体投影出频道 VO
	 *
	 * @param audioContentType 频道字典实体
	 * @return 频道 VO
	 */
	public static AudioChannelVo of(AudioContentType audioContentType) {
		if (audioContentType == null) {
			return null;
		}
		return new AudioChannelVo(audioContentType.getCode(),
				audioContentType.getName(),
				audioContentType.getEpisodeUnit(),
				audioContentType.getCollectionUnit(),
				audioContentType.getSort());
	}

}
