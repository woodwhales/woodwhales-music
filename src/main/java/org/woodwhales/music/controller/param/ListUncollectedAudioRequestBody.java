package org.woodwhales.music.controller.param;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 「未归集的音频」列表入参：按频道查 collection_id 为空的存活条目
 *
 * @author woodwhales
 */
@Data
public class ListUncollectedAudioRequestBody {

	/**
	 * 频道 code，必填
	 */
	@NotBlank(message = "内容类型不允许为空")
	private String contentType;

}
