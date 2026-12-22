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
import org.woodwhales.music.controller.param.AssignAudioToCollectionRequestBody;
import org.woodwhales.music.controller.param.AudioCollectionCreateOrUpdateRequestBody;
import org.woodwhales.music.controller.param.AudioCollectionIdRequestBody;
import org.woodwhales.music.controller.param.AudioCollectionSaveWithEpisodesRequestBody;
import org.woodwhales.music.controller.param.ListPickableAudioRequestBody;
import org.woodwhales.music.controller.param.ListUncollectedAudioRequestBody;
import org.woodwhales.music.controller.param.PageCollectionQueryRequestParam;
import org.woodwhales.music.controller.util.JsonUtil;
import org.woodwhales.music.entity.AudioCollection;
import org.woodwhales.music.model.ChannelAudioPickVo;
import org.woodwhales.music.model.CollectionDetailVo;
import org.woodwhales.music.model.MusicSimpleInfo;
import org.woodwhales.music.service.audio.AudioCollectionEpisodeService;
import org.woodwhales.music.service.audio.AudioCollectionService;

import java.util.List;

/**
 * 合集与合集条目后台接口：分页 / 详情 / 新增或更新 / 逻辑删除，
 * 以及合集详情页的批量保存音频、未归集音频、归入合集、从已有音频选择。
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

	@Autowired
	private AudioCollectionEpisodeService audioCollectionEpisodeService;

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
	 * 逻辑删除合集：同一事务里先释放其下条目（collection_id / episode_no 置空，音频本体不删除），
	 * 再逻辑删合集（status=2）；被释放的条目随即出现在后台「未归集的音频」区块。
	 *
	 * @param requestBody 合集 id
	 * @return RespVO&lt;Boolean&gt; true-删除成功
	 */
	@PostMapping("/deleteCollection")
	public RespVO<Boolean> deleteCollection(@Validated @RequestBody AudioCollectionIdRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		return RespVO.success(audioCollectionService.deleteById(requestBody.getId()));
	}

	/**
	 * 合集详情（基本信息 + 其下音频列表），后台合集详情/编辑页回显使用
	 *
	 * @param requestBody 合集 id
	 * @return RespVO&lt;CollectionDetailVo&gt;
	 */
	@PostMapping("/detailCollectionWithEpisodes")
	public RespVO<CollectionDetailVo> detailCollectionWithEpisodes(@Validated @RequestBody AudioCollectionIdRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		return RespVO.success(audioCollectionEpisodeService.detailCollectionWithEpisodes(requestBody.getId()));
	}

	/**
	 * 某频道下「未归集」的音频列表（collection_id 为空，前台不展示）
	 *
	 * @param requestBody 频道 code
	 * @return RespVO&lt;List&lt;MusicSimpleInfo&gt;&gt;
	 */
	@PostMapping("/listUncollectedAudio")
	public RespVO<List<MusicSimpleInfo>> listUncollectedAudio(@Validated @RequestBody ListUncollectedAudioRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		return RespVO.success(audioCollectionEpisodeService.listUncollected(requestBody.getContentType()));
	}

	/**
	 * 「从已有音频选择」候选列表：同频道全部存活音频（未归集 + 其它合集），支持关键字搜索
	 *
	 * @param requestBody 频道 code + 关键字
	 * @return RespVO&lt;List&lt;ChannelAudioPickVo&gt;&gt;
	 */
	@PostMapping("/listPickableAudio")
	public RespVO<List<ChannelAudioPickVo>> listPickableAudio(@Validated @RequestBody ListPickableAudioRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		return RespVO.success(audioCollectionEpisodeService.listPickable(
				requestBody.getContentType(), requestBody.getKeyword()));
	}

	/**
	 * 一次保存合集 + 其下有序音频列表（单事务，部分失败整体回滚）
	 *
	 * @param requestBody 合集与音频行入参
	 * @return RespVO&lt;Void&gt;
	 */
	@PostMapping("/saveCollectionWithEpisodes")
	public RespVO<Void> saveCollectionWithEpisodes(@RequestBody AudioCollectionSaveWithEpisodesRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		audioCollectionEpisodeService.saveCollectionWithEpisodes(requestBody);
		return RespVO.success();
	}

	/**
	 * 把一条未归集音频归入指定合集（追加到合集末尾）
	 *
	 * @param requestBody 音频 id + 合集 id
	 * @return RespVO&lt;Integer&gt; 该合集归入后的集数
	 */
	@PostMapping("/assignAudioToCollection")
	public RespVO<Integer> assignAudioToCollection(@Validated @RequestBody AssignAudioToCollectionRequestBody requestBody) {
		log.info("requestBody = {}", JsonUtil.toString(requestBody));
		return RespVO.success(audioCollectionEpisodeService.assignToCollection(
				requestBody.getAudioId(), requestBody.getCollectionId()));
	}

}
