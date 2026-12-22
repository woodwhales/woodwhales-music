package org.woodwhales.music.controller.param;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 合集详情页「一次保存合集 + 其下音频」入参。
 * <p>
 * {@link #episodes} 的数组顺序即最终集顺序：事务内把每条的 {@code episode_no} 重排为 1..n；
 * 原属于本合集但不在本次列表中的条目会被置空 {@code collection_id}（变未归集，不删音频本体）。
 *
 * @author woodwhales
 */
@Data
public class AudioCollectionSaveWithEpisodesRequestBody {

	/**
	 * 合集主键，为空表示新建
	 */
	private Long id;

	/**
	 * 频道 code；新建必填。编辑时可为空（沿用原频道），非空且与原值不同则报错
	 */
	private String contentType;

	/**
	 * 合集名称，≤60 字，同频道内存活唯一
	 */
	private String title;

	/**
	 * 排序，可空；新建为空取该频道最大 sort+1，编辑为空保持原值
	 */
	private Integer sort;

	/**
	 * 音频行（有序）：既有音频传 id，新行不传 id（按标题 / 音频链接新建）
	 */
	private List<EpisodeRow> episodes = new ArrayList<>();

	/**
	 * 单行音频入参
	 */
	@Data
	public static class EpisodeRow {

		/**
		 * 既有音频 id；为空表示新建一行
		 */
		private Long id;

		/**
		 * 标题；既有音频为空则保留原值，新行为空则用音频链接兜底
		 */
		private String title;

		/**
		 * 作者 / 演播者；既有音频为 null 保留原值，非 null 才更新
		 */
		private String artist;

		/**
		 * 时长（秒）；为 null 保留原值（新建即空），非 null 须 ≥0 才写入
		 */
		private Integer durationSeconds;

		/**
		 * 音频链接；为 null 表示不改（既有音频）或不写（新建），
		 * 非 null 时：trim 后非空→写入/更新 audio link；为空→删除 audio link 并置未关联
		 */
		private String audioUrl;

	}

}
