package org.woodwhales.music.controller.param;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 「未归集的音频」归入合集入参
 *
 * @author woodwhales
 */
@Data
public class AssignAudioToCollectionRequestBody {

	/**
	 * 音频 id，必填
	 */
	@NotNull(message = "音频id不允许为空")
	private Long audioId;

	/**
	 * 目标合集 id，必填
	 */
	@NotNull(message = "合集id不允许为空")
	private Long collectionId;

}
