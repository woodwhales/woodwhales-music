package org.woodwhales.music.controller.param;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 频道（内容类型）字典保存入参：新建 / 编辑共用。
 * <p>
 * code 由后端自动生成（{@code c{n}}），用户不可见、不可填；编辑时忽略 code 变更。
 *
 * @author woodwhales
 */
@Data
public class AudioContentTypeSaveRequestBody {

	/**
	 * 频道主键，为空表示新建
	 */
	private Long id;

	/**
	 * 频道显示名，≤10 字，存活频道内唯一
	 */
	@NotBlank(message = "频道名称不允许为空")
	@Size(max = 10, message = "频道名称不能超过10个字")
	private String name;

	/**
	 * 单集量词（首 / 集 / 段），≤2 字
	 */
	@NotBlank(message = "单集量词不允许为空")
	@Size(max = 2, message = "单集量词不能超过2个字")
	private String episodeUnit;

	/**
	 * 合集量词（张 / 部），≤2 字
	 */
	@NotBlank(message = "合集量词不允许为空")
	@Size(max = 2, message = "合集量词不能超过2个字")
	private String collectionUnit;

	/**
	 * 排序，升序展示；为空时新建取该频道最大 sort+1，编辑保持原值
	 */
	@Min(value = 0, message = "排序值不能小于0")
	private Integer sort;

}
