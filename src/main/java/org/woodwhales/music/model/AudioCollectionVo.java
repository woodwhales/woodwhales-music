package org.woodwhales.music.model;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 首页合集 VO（含集列表）。
 * <p>
 * episodeCount 以实际存活集数为准（= episodes.size()），与前端「共 N 集」语义一致。
 *
 * @author woodwhales
 */
@Data
@NoArgsConstructor
public class AudioCollectionVo implements Serializable {

	private static final long serialVersionUID = 1L;

	/**
	 * 合集主键（雪花 id，下发前端统一按字符串处理）
	 */
	@JsonSerialize(using = ToStringSerializer.class)
	private Long id;

	/**
	 * 所属频道
	 */
	private String contentType;

	/**
	 * 合集标题
	 */
	private String title;

	/**
	 * 合集封面（P0 取合集自身 cover_url，为空则前端用首字色块）
	 */
	private String coverUrl;

	/**
	 * 实际存活集数（= episodes.size()）
	 */
	private Integer episodeCount;

	/**
	 * 合集内的集，按 episodeNo 升序
	 */
	private List<MusicInfoVo> episodes = new ArrayList<>();

}
