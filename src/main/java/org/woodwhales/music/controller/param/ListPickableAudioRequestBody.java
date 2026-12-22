package org.woodwhales.music.controller.param;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 「从已有音频选择」候选列表入参：同频道全部存活音频（未归集 + 其它合集）
 *
 * @author woodwhales
 */
@Data
public class ListPickableAudioRequestBody {

	/**
	 * 频道 code，必填
	 */
	@NotBlank(message = "内容类型不允许为空")
	private String contentType;

	/**
	 * 关键字，可空；非空时按标题 / 作者模糊匹配
	 */
	private String keyword;

}
