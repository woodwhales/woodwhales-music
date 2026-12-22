package org.woodwhales.music.model;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

/**
 * 「从已有音频选择」弹窗的候选项：同频道的任意存活音频（未归集 / 其它合集）。
 *
 * @author woodwhales
 */
@Data
public class ChannelAudioPickVo {

	/**
	 * 音频 id（以字符串下发）
	 */
	@JsonSerialize(using = ToStringSerializer.class)
	private Long id;

	/**
	 * 标题
	 */
	private String title;

	/**
	 * 作者 / 演播者
	 */
	private String artist;

	/**
	 * 时长（秒），可空
	 */
	private Integer durationSeconds;

	/**
	 * 音频链接，可空
	 */
	private String audioUrl;

	/**
	 * 当前所属合集 id（未归集为空）
	 */
	@JsonSerialize(using = ToStringSerializer.class)
	private Long collectionId;

	/**
	 * 当前所属合集标题（未归集为空）
	 */
	private String collectionTitle;

	/**
	 * 当前所属合集内序号，可空
	 */
	private Integer episodeNo;

	/**
	 * 排序值（未归集条目内部排序用）
	 */
	private Integer sort;

}
