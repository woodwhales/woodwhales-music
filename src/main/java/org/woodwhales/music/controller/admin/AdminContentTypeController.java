package org.woodwhales.music.controller.admin;

import cn.woodwhales.common.model.vo.RespVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.woodwhales.music.controller.param.AudioContentTypeIdRequestBody;
import org.woodwhales.music.controller.param.AudioContentTypeSaveRequestBody;
import org.woodwhales.music.controller.util.JsonUtil;
import org.woodwhales.music.model.AudioContentTypeVo;
import org.woodwhales.music.service.audio.AudioContentTypeService;

import java.util.List;

/**
 * 频道（内容类型）字典后台接口：列表（含占用统计）/ 新建或编辑 / 逻辑删除。
 * <p>
 * 风格与 {@link AdminCollectionController}、{@link MusicInfoController} 一致：
 * 成功 code=0；业务校验失败抛 {@code BusinessException}（全局处理器转 400 + code=-1 + 文案）。
 *
 * @author woodwhales
 */
@Slf4j
@RequestMapping("/admin")
@RestController
public class AdminContentTypeController {

	@Autowired
	private AudioContentTypeService audioContentTypeService;

	/**
	 * 频道列表（含占用统计）：后台频道 Tab 条与频道弹窗使用，按 sort asc, id asc
	 *
	 * @return RespVO&lt;List&lt;AudioContentTypeVo&gt;&gt;
	 */
	@PostMapping("/listContentType")
	public RespVO<List<AudioContentTypeVo>> listContentType() {
		return RespVO.success(audioContentTypeService.listWithCounts());
	}

	/**
	 * 新建或编辑频道（code 由后端生成，编辑不允许改 code；系统默认频道 music 不可修改）
	 *
	 * @param requestBody 频道保存入参
	 * @return RespVO&lt;Void&gt;
	 */
	@PostMapping("/createOrUpdateContentType")
	public RespVO<Void> createOrUpdateContentType(@Validated @RequestBody AudioContentTypeSaveRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		audioContentTypeService.createOrUpdate(requestBody);
		return RespVO.success();
	}

	/**
	 * 删除频道（逻辑删）：仅当该频道下没有合集且没有音频（含未归集）时才允许
	 *
	 * @param requestBody 频道 id
	 * @return RespVO&lt;Boolean&gt; true-删除成功
	 */
	@PostMapping("/deleteContentType")
	public RespVO<Boolean> deleteContentType(@Validated @RequestBody AudioContentTypeIdRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		return RespVO.success(audioContentTypeService.deleteById(requestBody.getId()));
	}

}
