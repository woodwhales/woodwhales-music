package org.woodwhales.music.controller.admin;

import cn.woodwhales.common.model.vo.LayuiPageVO;
import cn.woodwhales.common.model.vo.RespVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.woodwhales.music.controller.param.AudioCollectionCreateOrUpdateRequestBody;
import org.woodwhales.music.controller.param.AudioCollectionIdRequestBody;
import org.woodwhales.music.controller.param.PageCollectionQueryRequestParam;
import org.woodwhales.music.controller.util.JsonUtil;
import org.woodwhales.music.entity.AudioCollection;
import org.woodwhales.music.service.audio.AudioCollectionService;

/**
 * 合集管理后台接口（最小 CRUD：分页 / 详情 / 新增或更新 / 逻辑删除）
 * <p>
 * 风格与 {@link MusicInfoController} 保持一致：入参出参都是可扩展的 DTO，
 * 业务校验失败抛 {@code BusinessException}（全局处理器转 400 + code=-1 + 文案）。
 *
 * @author woodwhales
 */
@Slf4j
@RequestMapping("/admin")
@RestController
public class AdminCollectionController {

	@Autowired
	private AudioCollectionService audioCollectionService;

	/**
	 * 分页查询合集（contentType 可空；为空查全部存活合集）
	 *
	 * @param param 分页 + 频道过滤
	 * @return LayuiPageVO&lt;AudioCollection&gt;
	 */
	@PostMapping("/pageCollection")
	public LayuiPageVO<AudioCollection> pageCollection(@RequestBody PageCollectionQueryRequestParam param) {
		return audioCollectionService.pageCollection(param);
	}

	/**
	 * 查询合集详情
	 *
	 * @param requestBody 合集 id
	 * @return RespVO&lt;AudioCollection&gt;
	 */
	@PostMapping("/detailCollection")
	public RespVO<AudioCollection> detailCollection(@Validated @RequestBody AudioCollectionIdRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		return RespVO.success(audioCollectionService.getDetail(requestBody.getId()));
	}

	/**
	 * 保存或更新合集（同频道同名查重）
	 *
	 * @param requestBody 合集保存入参
	 * @return RespVO&lt;Void&gt;
	 */
	@PostMapping("/createOrUpdateCollection")
	public RespVO<Void> createOrUpdateCollection(@Validated @RequestBody AudioCollectionCreateOrUpdateRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		audioCollectionService.createOrUpdate(requestBody);
		return RespVO.success();
	}

	/**
	 * 逻辑删除合集：只把 audio_collection.status 置 2，不动其下 music_info 行；
	 * 这些条目在首页自动降级为未分组条目。
	 *
	 * @param requestBody 合集 id
	 * @return RespVO&lt;Boolean&gt; true-删除成功
	 */
	@PostMapping("/deleteCollection")
	public RespVO<Boolean> deleteCollection(@Validated @RequestBody AudioCollectionIdRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		return RespVO.success(audioCollectionService.deleteById(requestBody.getId()));
	}

}
