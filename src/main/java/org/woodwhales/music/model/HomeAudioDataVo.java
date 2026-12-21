package org.woodwhales.music.model;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 首页一次性数据包（Thymeleaf 内联 JSON 下发，不发 AJAX）。
 * <p>
 * 三段式结构：channels（频道 Tab）/ tracks（独立条目）/ collections（合集分组）。
 * tracks 只放 collection_id 为空（或孤儿）的条目，collections[*].episodes 只放合集内的条目，不重复下发。
 *
 * @author woodwhales
 */
@Data
@NoArgsConstructor
public class HomeAudioDataVo implements Serializable {

	private static final long serialVersionUID = 1L;

	/**
	 * 频道（Tab）列表，顺序 = sort asc，始终全量下发（即使该频道暂无内容）
	 */
	private List<AudioChannelVo> channels = new ArrayList<>();

	/**
	 * 独立条目（collection_id IS NULL），按 sort asc, gmtModified desc
	 */
	private List<MusicInfoVo> tracks = new ArrayList<>();

	/**
	 * 全部存活合集，按 content_type asc, sort asc, id desc
	 */
	private List<AudioCollectionVo> collections = new ArrayList<>();

}
