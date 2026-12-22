package org.woodwhales.music.model;

import lombok.Data;
import org.woodwhales.music.entity.AudioCollection;

import java.util.ArrayList;
import java.util.List;

/**
 * 合集详情（基本信息 + 其下音频列表），后台合集详情/编辑页一次拉取使用。
 *
 * @author woodwhales
 */
@Data
public class CollectionDetailVo {

	/**
	 * 合集基本信息（含回填的 episodeCount）
	 */
	private AudioCollection collection;

	/**
	 * 合集下的音频列表：存活且 collection_id=合集id，按 episode_no asc(空值最后), sort asc, id asc
	 */
	private List<MusicSimpleInfo> episodes = new ArrayList<>();

}
