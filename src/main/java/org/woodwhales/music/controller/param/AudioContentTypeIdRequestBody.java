package org.woodwhales.music.controller.param;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 频道（内容类型）单体操作入参（删除）
 *
 * @author woodwhales
 */
@Data
public class AudioContentTypeIdRequestBody {

	/**
	 * 频道 id，必填
	 */
	@NotNull(message = "频道id不允许为空")
	private Long id;

}
