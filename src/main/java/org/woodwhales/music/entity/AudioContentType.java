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
 * 音频内容类型（首页频道）字典表实体。
 * <p>
 * 新增频道只需向 {@code audio_content_type} 追加一行（P1 后台字典管理页），前端 Tab 由本表驱动，无需改代码。
 *
 * @author woodwhales
 */
@TableName(value = "audio_content_type")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
public class AudioContentType implements Serializable {

	private static final long serialVersionUID = 1L;

	/**
	 * 主键
	 */
	@TableId(value = "id", type = IdType.ASSIGN_ID)
	@JsonSerialize(using = ToStringSerializer.class)
	private Long id;

	/**
	 * 类型编码：music / audiobook / movie
	 */
	@TableField(value = "code")
	private String code;

	/**
	 * 频道显示名
	 */
	@TableField(value = "name")
	private String name;

	/**
	 * 合集内条目的量词（首/集/段）
	 */
	@TableField(value = "episode_unit")
	private String episodeUnit;

	/**
	 * 合集本身的量词（张/部）
	 */
	@TableField(value = "collection_unit")
	private String collectionUnit;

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
