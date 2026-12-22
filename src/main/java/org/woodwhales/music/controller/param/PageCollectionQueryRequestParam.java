package org.woodwhales.music.controller.param;

import cn.woodwhales.common.model.param.PageQueryParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 合集分页查询入参
 *
 * @author woodwhales
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class PageCollectionQueryRequestParam extends PageQueryParam {

	/**
	 * 频道过滤，可空（为空查全部存活合集）
	 */
	private String contentType;

	/**
	 * 合集名称关键字，可空；trim 后非空才生效（like 模糊匹配 title）
	 */
	private String keyword;

}
