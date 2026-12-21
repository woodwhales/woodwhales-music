package org.woodwhales.music.controller.param;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 合集单体操作（详情 / 删除）入参
 *
 * @author woodwhales
 */
@Data
public class AudioCollectionIdRequestBody {

	/**
	 * 合集 id，必填
	 */
	@NotNull(message = "合集id不允许为空")
	private Long id;

}
