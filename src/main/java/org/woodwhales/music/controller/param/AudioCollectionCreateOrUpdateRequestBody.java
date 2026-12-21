package org.woodwhales.music.controller.param;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 合集（audio_collection）保存/更新入参
 *
 * @author woodwhales
 */
@Data
public class AudioCollectionCreateOrUpdateRequestBody {

	/**
	 * 合集主键，为空表示新增
	 */
	private Long id;

	/**
	 * 所属频道，必须命中 audio_content_type.code（status=0）
	 */
	@NotBlank(message = "内容类型不允许为空")
	private String contentType;

	/**
	 * 合集标题（同频道下不允许重名）
	 */
	@NotBlank(message = "合集标题不允许为空")
	private String title;

	/**
	 * 排序，升序展示；同 sort 时按 id 倒序
	 */
	@Min(value = 0, message = "排序值不能小于0")
	private Integer sort = 1;

}
