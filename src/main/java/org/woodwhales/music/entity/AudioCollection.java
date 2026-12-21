package org.woodwhales.music.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.Date;

/**
 * 音频合集表实体（有声小说 / 电影音频等成组作品的容器）。
 * <p>
 * 合集内的“集”仍然是 {@code music_info} 的一行（通过 collection_id / episode_no 关联），
 * 集数由 {@code music_info} 实时统计，本表不冗余 episode_count。
 *
 * @author woodwhales
 */
@TableName(value = "audio_collection")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
public class AudioCollection implements Serializable {

	private static final long serialVersionUID = 1L;

	/**
	 * 主键
	 */
	@TableId(value = "id", type = IdType.ASSIGN_ID)
	@JsonSerialize(using = ToStringSerializer.class)
	private Long id;

	/**
	 * 所属频道，对应 audio_content_type.code
	 */
	@TableField(value = "content_type")
	private String contentType;

	/**
	 * 合集标题（书名号由用户自行书写，不自动补）
	 */
	@TableField(value = "title")
	private String title;

	/**
	 * 合集封面链接（P1 使用；P0 前端用首字色块占位）
	 */
	@TableField(value = "cover_url")
	private String coverUrl;

	/**
	 * 合集简介（P1）
	 */
	@TableField(value = "intro")
	private String intro;

	/**
	 * 排序
	 */
	@TableField(value = "sort")
	private Integer sort;

	/**
	 * 是否删除，0-已启用，1-已停用，2-已删除
	 */
	@TableLogic(delval = "2")
	@TableField(value = "status")
	private Byte status;

	/**
	 * 集数（非表字段）：仅后台分页查询时按 music_info 批量统计后回填，用于删除确认文案等展示
	 */
	@TableField(exist = false)
	private Integer episodeCount;

	/**
	 * 创建时间
	 */
	@TableField(value = "gmt_created")
	private Date gmtCreated;

	/**
	 * 更新时间
	 */
	@TableField(value = "gmt_modified")
	private Date gmtModified;

}
