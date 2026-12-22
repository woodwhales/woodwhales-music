package org.woodwhales.music.service.audio;

import cn.woodwhales.common.model.enums.RespCodeEnum;
import cn.woodwhales.common.model.util.PageUtil;
import cn.woodwhales.common.model.vo.LayuiPageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.woodwhales.music.controller.param.AudioCollectionCreateOrUpdateRequestBody;
import org.woodwhales.music.controller.param.PageCollectionQueryRequestParam;
import org.woodwhales.music.entity.AudioCollection;
import org.woodwhales.music.entity.AudioContentType;
import org.woodwhales.music.entity.MusicInfo;
import org.woodwhales.music.enums.StatusEnum;
import org.woodwhales.music.exception.BusinessException;
import org.woodwhales.music.exception.DataNotFoundException;
import org.woodwhales.music.mapper.AudioCollectionMapper;
import org.woodwhales.music.mapper.MusicInfoMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 音频合集服务：首页合集查询 + 后台最小 CRUD。
 * <p>
 * 删除合集只做逻辑删除（status=2），不动其下的 music_info 行；
 * 这些条目在首页会被降级为未分组条目（见 MusicServiceImpl.listHomeAudioData）。
 *
 * @author woodwhales
 */
@Slf4j
@Service
@Transactional(rollbackFor = Exception.class)
public class AudioCollectionService extends ServiceImpl<AudioCollectionMapper, AudioCollection> {

	@Autowired
	private AudioContentTypeService audioContentTypeService;

	@Autowired
	private MusicInfoMapper musicInfoMapper;

	/**
	 * 首页使用：全部存活合集，按 content_type asc, sort asc, id desc
	 * <p>
	 * 频道内顺序即「sort asc, id desc」（§2.3 规则 6）；先按 content_type 排是为了让
	 * 同一频道的合集天然连续，前端按频道过滤后无需再排一次。
	 *
	 * @return 合集列表，不返回 null
	 */
	public List<AudioCollection> listAllEnabled() {
		return this.list(Wrappers.<AudioCollection>lambdaQuery()
				.orderByAsc(AudioCollection::getContentType)
				.orderByAsc(AudioCollection::getSort)
				.orderByDesc(AudioCollection::getId));
	}

	/**
	 * 按频道查询存活合集，按 sort asc, id desc
	 *
	 * @param contentType 频道 code
	 * @return 合集列表，不返回 null
	 */
	public List<AudioCollection> listByType(String contentType) {
		if (StringUtils.isBlank(contentType)) {
			return Collections.emptyList();
		}
		return this.list(Wrappers.<AudioCollection>lambdaQuery()
				.eq(AudioCollection::getContentType, contentType)
				.orderByAsc(AudioCollection::getSort)
				.orderByDesc(AudioCollection::getId));
	}

	/**
	 * 后台分页查询（contentType 可空）；每行回填 episodeCount（合集下未删除条目数）
	 *
	 * @param param 分页 + 频道过滤
	 * @return LayuiPageVO
	 */
	public LayuiPageVO<AudioCollection> pageCollection(PageCollectionQueryRequestParam param) {
		IPage<AudioCollection> page = PageUtil.buildPage(param);
		LambdaQueryWrapper<AudioCollection> wrapper = Wrappers.lambdaQuery();
		wrapper.eq(StringUtils.isNotBlank(param.getContentType()),
				AudioCollection::getContentType, StringUtils.trim(param.getContentType()));
		// 合集名称关键字（可空）：trim 后非空才生效，like 模糊匹配 title
		wrapper.like(StringUtils.isNotBlank(param.getKeyword()),
				AudioCollection::getTitle, StringUtils.trim(param.getKeyword()));
		wrapper.orderByAsc(AudioCollection::getSort)
				.orderByDesc(AudioCollection::getId);
		IPage<AudioCollection> pageResult = this.page(page, wrapper);
		fillEpisodeCount(pageResult.getRecords());
		return LayuiPageVO.build(RespCodeEnum.SUCCESS, pageResult.getTotal(), pageResult.getRecords());
	}

	/**
	 * 批量回填每部合集的存活集数（一次 in 查询后在内存里计数，避免 N+1）
	 * <p>
	 * 只查 id / collection_id 两列；music_info 的逻辑删除（status=2）由 @TableLogic 自动排除，
	 * 统计口径 = 合集下未删除的条目数。
	 *
	 * @param audioCollectionList 当页合集，可为空
	 */
	private void fillEpisodeCount(List<AudioCollection> audioCollectionList) {
		if (CollectionUtils.isEmpty(audioCollectionList)) {
			return;
		}
		List<Long> collectionIdList = new ArrayList<>();
		for (AudioCollection audioCollection : audioCollectionList) {
			collectionIdList.add(audioCollection.getId());
		}
		List<MusicInfo> musicInfoList = musicInfoMapper.selectList(Wrappers.<MusicInfo>lambdaQuery()
				.select(MusicInfo::getId, MusicInfo::getCollectionId)
				.in(MusicInfo::getCollectionId, collectionIdList));
		Map<Long, Integer> countMapping = new HashMap<>();
		for (MusicInfo musicInfo : musicInfoList) {
			countMapping.merge(musicInfo.getCollectionId(), 1, Integer::sum);
		}
		for (AudioCollection audioCollection : audioCollectionList) {
			audioCollection.setEpisodeCount(countMapping.getOrDefault(audioCollection.getId(), 0));
		}
	}

	/**
	 * 查询合集详情
	 *
	 * @param id 合集 id
	 * @return 合集实体
	 * @throws DataNotFoundException 合集不存在或已删除
	 */
	public AudioCollection getDetail(Long id) {
		Objects.requireNonNull(id, "不允许请求合集id为空");
		AudioCollection audioCollection = this.getById(id);
		if (Objects.isNull(audioCollection)) {
			throw new DataNotFoundException("合集不存在或已删除，id=" + id);
		}
		return audioCollection;
	}

	/**
	 * 新增或更新合集：校验频道字典 + 同频道同名查重
	 *
	 * @param body 保存入参
	 */
	public void createOrUpdate(AudioCollectionCreateOrUpdateRequestBody body) {
		String contentType = StringUtils.trim(body.getContentType());
		String title = StringUtils.trim(body.getTitle());
		if (StringUtils.isBlank(title)) {
			throw new BusinessException("合集标题不允许为空");
		}

		// 引用一致性校验：频道必须在启用字典中（库中不建物理外键）
		AudioContentType audioContentType = audioContentTypeService.getByCode(contentType);
		if (Objects.isNull(audioContentType)) {
			throw new BusinessException("内容类型不合法：" + contentType);
		}

		// 更新时不允许更换所属频道（其下音频的 content_type 与合集绑定，改频道会破坏引用一致性）
		if (Objects.nonNull(body.getId())) {
			AudioCollection origin = this.getDetail(body.getId());
			if (!StringUtils.equals(origin.getContentType(), contentType)) {
				throw new BusinessException("合集不支持更换所属频道");
			}
		}

		// 同频道同名存活合集查重（部分唯一索引 uk_audio_collection_type_title_alive 兜底）
		AudioCollection exist = this.getOne(Wrappers.<AudioCollection>lambdaQuery()
				.eq(AudioCollection::getContentType, contentType)
				.eq(AudioCollection::getTitle, title)
				.ne(Objects.nonNull(body.getId()), AudioCollection::getId, body.getId()), false);
		if (Objects.nonNull(exist)) {
			throw new BusinessException("同一频道下已存在同名合集：" + title);
		}

		Date now = Date.from(Instant.now());
		AudioCollection audioCollection;
		if (Objects.isNull(body.getId())) {
			audioCollection = new AudioCollection();
			audioCollection.setContentType(contentType);
			audioCollection.setTitle(title);
			audioCollection.setSort(Objects.isNull(body.getSort()) ? 1 : body.getSort());
			audioCollection.setStatus(StatusEnum.DEFAULT.code);
			audioCollection.setGmtCreated(now);
			audioCollection.setGmtModified(now);
		} else {
			audioCollection = this.getDetail(body.getId());
			audioCollection.setContentType(contentType);
			audioCollection.setTitle(title);
			audioCollection.setSort(Objects.isNull(body.getSort()) ? 1 : body.getSort());
			audioCollection.setGmtModified(now);
		}

		try {
			this.saveOrUpdate(audioCollection);
		} catch (DuplicateKeyException e) {
			// 并发下查重穿透，由部分唯一索引兜底；转成友好提示，不抛 500
			log.warn("合集重名，contentType={}, title={}", contentType, title);
			throw new BusinessException("同一频道下已存在同名合集：" + title);
		}
	}

	/**
	 * 逻辑删除合集（status=2），并在同一事务里释放其下条目：
	 * {@code collection_id} 置空、{@code episode_no} 置空（音频本体不删除），
	 * 这些条目随即出现在后台「未归集的音频」区块，前台不再展示该合集。
	 * <p>
	 * 注意：必须用 lambdaUpdate().set(..., null) 显式置空，
	 * 用实体 + updateById 会因 MyBatis-Plus 默认忽略 null 字段而置空失败。
	 *
	 * @param id 合集 id
	 * @return true-删除成功；合集不存在返回 false
	 */
	public boolean deleteById(Long id) {
		if (Objects.isNull(id)) {
			return false;
		}
		AudioCollection audioCollection = this.getById(id);
		if (Objects.isNull(audioCollection)) {
			return false;
		}
		this.releaseEpisodes(id);
		return this.removeById(id);
	}

	/**
	 * 释放合集下的存活条目：collection_id / episode_no 置空，gmt_modified 更新为当前时间。
	 *
	 * @param collectionId 合集 id
	 * @return 被释放的条目数
	 */
	public int releaseEpisodes(Long collectionId) {
		if (Objects.isNull(collectionId)) {
			return 0;
		}
		return musicInfoMapper.update(null, Wrappers.<MusicInfo>lambdaUpdate()
				.set(MusicInfo::getCollectionId, null)
				.set(MusicInfo::getEpisodeNo, null)
				.set(MusicInfo::getGmtModified, Date.from(Instant.now()))
				.eq(MusicInfo::getCollectionId, collectionId));
	}

}
