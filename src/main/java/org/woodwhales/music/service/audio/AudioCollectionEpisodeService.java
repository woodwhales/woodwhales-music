package org.woodwhales.music.service.audio;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.woodwhales.music.controller.param.AudioCollectionSaveWithEpisodesRequestBody;
import org.woodwhales.music.entity.AudioCollection;
import org.woodwhales.music.entity.MusicInfo;
import org.woodwhales.music.enums.LinkStatusEnum;
import org.woodwhales.music.enums.StatusEnum;
import org.woodwhales.music.exception.BusinessException;
import org.woodwhales.music.exception.DataNotFoundException;
import org.woodwhales.music.mapper.MusicInfoMapper;
import org.woodwhales.music.model.ChannelAudioPickVo;
import org.woodwhales.music.model.CollectionDetailVo;
import org.woodwhales.music.model.MusicInfoLinkContext;
import org.woodwhales.music.model.MusicSimpleInfo;
import org.woodwhales.music.service.music.impl.MusicLinkServiceImpl;
import org.woodwhales.music.service.music.impl.MusicServiceImpl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 合集条目服务：后台「合集详情页批量维护音频」「未归集音频」「归入合集」「从已有音频选择」。
 * <p>
 * 单独成 Service 以避免与 {@code MusicServiceImpl} 形成循环依赖：
 * 本类 → AudioCollectionService / AudioContentTypeService / MusicServiceImpl / MusicLinkServiceImpl，
 * 而被依赖方均不反向依赖本类。
 * <p>
 * 删除合集时释放条目的语义在 {@link AudioCollectionService#deleteById(Long)}；
 * 本类只负责条目侧的移动、重排与增删。
 *
 * @author woodwhales
 */
@Slf4j
@Service
@Transactional(rollbackFor = Exception.class)
public class AudioCollectionEpisodeService {

	/**
	 * 合集下未归集/新行标题兜底值
	 */
	private static final String DEFAULT_TITLE = "未命名音频";

	/**
	 * title / artist 列宽（music_info.title varchar(200) / artist varchar(200)）
	 */
	private static final int COLUMN_MAX_LENGTH = 200;

	@Autowired
	private AudioCollectionService audioCollectionService;

	@Autowired
	private AudioContentTypeService audioContentTypeService;

	@Autowired
	private MusicInfoMapper musicInfoMapper;

	@Autowired
	private MusicLinkServiceImpl musicLinkService;

	@Autowired
	private MusicServiceImpl musicService;

	/**
	 * 合集详情：合集基本信息（含 episodeCount）+ 其下音频列表。
	 *
	 * @param collectionId 合集 id
	 * @return 详情
	 */
	public CollectionDetailVo detailCollectionWithEpisodes(Long collectionId) {
		AudioCollection audioCollection = this.getCollectionOrThrow(collectionId);
		List<MusicSimpleInfo> episodes = musicService.listCollectionEpisodes(audioCollection.getId());
		audioCollection.setEpisodeCount(episodes.size());
		CollectionDetailVo collectionDetailVo = new CollectionDetailVo();
		collectionDetailVo.setCollection(audioCollection);
		collectionDetailVo.setEpisodes(episodes);
		return collectionDetailVo;
	}

	/**
	 * 某频道下「未归集」的存活音频（collection_id 为空），排序 sort asc, id desc。
	 *
	 * @param contentType 频道 code
	 * @return 音频列表，不返回 null
	 */
	public List<MusicSimpleInfo> listUncollected(String contentType) {
		String code = this.requireContentType(contentType);
		List<MusicInfo> musicInfoList = musicInfoMapper.selectList(Wrappers.<MusicInfo>lambdaQuery()
				.eq(MusicInfo::getContentType, code)
				.isNull(MusicInfo::getCollectionId)
				.orderByAsc(MusicInfo::getSort)
				.orderByDesc(MusicInfo::getId));
		return musicService.convertSimpleInfoList(musicInfoList);
	}

	/**
	 * 「从已有音频选择」候选：该频道全部存活音频（未归集 + 其它合集）。
	 * <p>
	 * 排序：未归集在前（按 sort asc, id desc），其后按合集 sort asc、合集标题 asc，
	 * 再合集内 episode_no asc（空值最后）、id asc。
	 *
	 * @param contentType 频道 code
	 * @param keyword     关键字，可空；非空时按标题 / 作者模糊匹配
	 * @return 候选列表，不返回 null
	 */
	public List<ChannelAudioPickVo> listPickable(String contentType, String keyword) {
		String code = this.requireContentType(contentType);
		String kw = StringUtils.trim(keyword);
		LambdaQueryWrapper<MusicInfo> wrapper = Wrappers.lambdaQuery();
		wrapper.eq(MusicInfo::getContentType, code);
		wrapper.and(StringUtils.isNotBlank(kw), condition -> condition
				.like(MusicInfo::getTitle, kw)
				.or()
				.like(MusicInfo::getArtist, kw));
		List<MusicInfo> musicInfoList = musicInfoMapper.selectList(wrapper);
		if (CollectionUtils.isEmpty(musicInfoList)) {
			return new ArrayList<>();
		}

		Map<Long, AudioCollection> collectionMapping = new HashMap<>();
		for (AudioCollection audioCollection : audioCollectionService.listByType(code)) {
			collectionMapping.put(audioCollection.getId(), audioCollection);
		}
		musicInfoList.sort((left, right) -> this.comparePickable(left, right, collectionMapping));

		MusicInfoLinkContext musicInfoLinkContext = new MusicInfoLinkContext(musicInfoList);
		List<ChannelAudioPickVo> result = new ArrayList<>();
		for (MusicInfo musicInfo : musicInfoList) {
			ChannelAudioPickVo vo = new ChannelAudioPickVo();
			vo.setId(musicInfo.getId());
			vo.setTitle(StringUtils.defaultIfBlank(musicInfo.getTitle(), DEFAULT_TITLE));
			vo.setArtist(musicInfo.getArtist());
			vo.setDurationSeconds(musicInfo.getDurationSeconds());
			vo.setAudioUrl(musicInfoLinkContext.getAudioUrl(musicInfo.getId()));
			vo.setCollectionId(musicInfo.getCollectionId());
			vo.setEpisodeNo(musicInfo.getEpisodeNo());
			vo.setSort(musicInfo.getSort());
			if (Objects.nonNull(musicInfo.getCollectionId())) {
				AudioCollection audioCollection = collectionMapping.get(musicInfo.getCollectionId());
				if (Objects.nonNull(audioCollection)) {
					vo.setCollectionTitle(audioCollection.getTitle());
				}
			}
			result.add(vo);
		}
		return result;
	}

	/**
	 * 把一条音频归入指定合集（只改 collection_id / episode_no / gmt_modified，
	 * 不动标题、作者、content_type）。
	 *
	 * @param audioId      音频 id
	 * @param collectionId 目标合集 id
	 * @return 归入后该合集的集数
	 */
	public Integer assignToCollection(Long audioId, Long collectionId) {
		MusicInfo musicInfo = Objects.isNull(audioId) ? null : musicInfoMapper.selectById(audioId);
		AudioCollection audioCollection = Objects.isNull(collectionId) ? null : audioCollectionService.getById(collectionId);
		if (Objects.isNull(musicInfo) || Objects.isNull(audioCollection)) {
			throw new BusinessException("音频或合集不存在或已删除");
		}
		if (!StringUtils.equals(musicInfo.getContentType(), audioCollection.getContentType())) {
			throw new BusinessException("不能归入其它频道的合集");
		}

		int maxEpisodeNo = 0;
		List<MusicInfo> episodeList = musicInfoMapper.selectList(Wrappers.<MusicInfo>lambdaQuery()
				.select(MusicInfo::getId, MusicInfo::getEpisodeNo)
				.eq(MusicInfo::getCollectionId, collectionId));
		for (MusicInfo episode : episodeList) {
			if (Objects.nonNull(episode.getEpisodeNo()) && episode.getEpisodeNo() > maxEpisodeNo) {
				maxEpisodeNo = episode.getEpisodeNo();
			}
		}
		int episodeNo = maxEpisodeNo + 1;
		musicInfoMapper.update(null, Wrappers.<MusicInfo>lambdaUpdate()
				.set(MusicInfo::getCollectionId, collectionId)
				.set(MusicInfo::getEpisodeNo, episodeNo)
				.set(MusicInfo::getGmtModified, new Date())
				.eq(MusicInfo::getId, audioId));

		Long count = musicInfoMapper.selectCount(Wrappers.<MusicInfo>lambdaQuery()
				.eq(MusicInfo::getCollectionId, collectionId));
		return Objects.isNull(count) ? 0 : count.intValue();
	}

	/**
	 * 一次保存「合集基本信息 + 其下有序音频列表」（单事务，部分失败整体回滚）。
	 * <p>
	 * 语义要点：
	 * 1. 新建合集：同频道同名查重、sort 为空取该频道最大 sort+1；
	 * 2. 编辑合集：不允许更换所属频道（沿用原频道），sort 为空保持原值；
	 * 3. {@code episodes} 顺序即最终集顺序，episode_no 重排 1..n；
	 *    带 id 的行按「移动」语义并入本合集（原合集集数自然减少）；
	 * 4. 原属于本合集但不在本次列表中的条目：collection_id / episode_no 置空（变未归集，不删音频本体）；
	 * 5. audioUrl 只在入参非 null 时处理：非空→写/更新 audio link 并置 link_status=LINKED，
	 *    空白→删除 audio link 并置 link_status=UN_LINKED；封面 link 永不受影响。
	 *
	 * @param body 保存入参
	 */
	public void saveCollectionWithEpisodes(AudioCollectionSaveWithEpisodesRequestBody body) {
		String title = StringUtils.trim(body.getTitle());
		if (StringUtils.isBlank(title)) {
			throw new BusinessException("合集名称不允许为空");
		}
		if (title.length() > 60) {
			throw new BusinessException("合集名称不能超过60个字");
		}
		AudioCollection audioCollection = this.saveOrUpdateCollection(body, title);
		Long collectionId = audioCollection.getId();
		String contentType = audioCollection.getContentType();
		Date now = new Date();

		List<AudioCollectionSaveWithEpisodesRequestBody.EpisodeRow> rows =
				Objects.isNull(body.getEpisodes()) ? Collections.emptyList() : body.getEpisodes();

		// 1) 行内既有音频 id 去重
		Set<Long> rowIdSet = new HashSet<>();
		List<Long> rowIdList = new ArrayList<>();
		for (AudioCollectionSaveWithEpisodesRequestBody.EpisodeRow row : rows) {
			if (Objects.isNull(row)) {
				throw new BusinessException("音频列表中存在空行");
			}
			if (Objects.nonNull(row.getId())) {
				if (!rowIdSet.add(row.getId())) {
					throw new BusinessException("音频列表中存在重复条目");
				}
				rowIdList.add(row.getId());
			}
		}

		// 2) 批量取既有音频（@TableLogic 自动排除已删除行，查不到即视为不存在）
		Map<Long, MusicInfo> existMapping = new HashMap<>();
		if (CollectionUtils.isNotEmpty(rowIdList)) {
			for (MusicInfo musicInfo : musicInfoMapper.selectBatchIds(rowIdList)) {
				existMapping.put(musicInfo.getId(), musicInfo);
			}
		}

		// 3) 本合集原存活条目 id（用于第 5 步释放被移出的条目）
		Set<Long> originIdSet = new HashSet<>();
		for (MusicInfo musicInfo : musicInfoMapper.selectList(Wrappers.<MusicInfo>lambdaQuery()
				.select(MusicInfo::getId)
				.eq(MusicInfo::getCollectionId, collectionId))) {
			originIdSet.add(musicInfo.getId());
		}

		// 4) 逐行处理：既有音频按「移动 + 重排」、新行按「新建」落库
		Set<Long> keepIdSet = new HashSet<>();
		for (int index = 0; index < rows.size(); index++) {
			AudioCollectionSaveWithEpisodesRequestBody.EpisodeRow row = rows.get(index);
			int episodeNo = index + 1;
			if (Objects.nonNull(row.getId())) {
				this.updateExistEpisode(row, episodeNo, collectionId, contentType, existMapping, keepIdSet, now);
			} else {
				this.insertNewEpisode(row, episodeNo, collectionId, contentType, now);
			}
		}

		// 5) 被移出本合集的原条目：置空 collection_id / episode_no（不删音频本体，变未归集）
		Set<Long> releaseIdSet = new HashSet<>(originIdSet);
		releaseIdSet.removeAll(keepIdSet);
		if (CollectionUtils.isNotEmpty(releaseIdSet)) {
			musicInfoMapper.update(null, Wrappers.<MusicInfo>lambdaUpdate()
					.set(MusicInfo::getCollectionId, null)
					.set(MusicInfo::getEpisodeNo, null)
					.set(MusicInfo::getGmtModified, now)
					.in(MusicInfo::getId, releaseIdSet));
		}
		log.info("合集保存完成：collectionId={}, contentType={}, 音频行数={}, 释放条目数={}",
				collectionId, contentType, rows.size(), releaseIdSet.size());
	}

	/**
	 * 处理一行「既有音频」：并入本合集并重排集序号，按需更新标题/作者/时长/音频链接。
	 */
	private void updateExistEpisode(AudioCollectionSaveWithEpisodesRequestBody.EpisodeRow row,
									int episodeNo,
									Long collectionId,
									String contentType,
									Map<Long, MusicInfo> existMapping,
									Set<Long> keepIdSet,
									Date now) {
		MusicInfo origin = existMapping.get(row.getId());
		if (Objects.isNull(origin)) {
			throw new BusinessException("音频不存在或已删除，id=" + row.getId());
		}
		if (!StringUtils.equals(origin.getContentType(), contentType)) {
			throw new BusinessException("不能选择其它频道的音频");
		}
		keepIdSet.add(origin.getId());

		MusicInfo musicInfo = new MusicInfo();
		musicInfo.setId(origin.getId());
		musicInfo.setCollectionId(collectionId);
		musicInfo.setContentType(contentType);
		musicInfo.setEpisodeNo(episodeNo);
		// 标题：trim 后非空才覆盖（为空保留原值）；artist/duration 为 null 表示不改（updateById 忽略 null 字段）
		String title = StringUtils.trim(row.getTitle());
		if (StringUtils.isNotBlank(title)) {
			musicInfo.setTitle(this.truncate(title, COLUMN_MAX_LENGTH));
		}
		if (Objects.nonNull(row.getArtist())) {
			musicInfo.setArtist(this.truncate(StringUtils.trimToNull(row.getArtist()), COLUMN_MAX_LENGTH));
		}
		if (Objects.nonNull(row.getDurationSeconds())) {
			if (row.getDurationSeconds() < 0) {
				throw new BusinessException("时长不能小于0");
			}
			musicInfo.setDurationSeconds(row.getDurationSeconds());
		}
		// audioUrl 为 null 表示不改链接（也不动 link_status）；非 null 才按空/非空处理
		String audioUrl = Objects.isNull(row.getAudioUrl()) ? null : StringUtils.trim(row.getAudioUrl());
		if (Objects.nonNull(audioUrl)) {
			musicInfo.setLinkStatus(StringUtils.isBlank(audioUrl)
					? LinkStatusEnum.UN_LINKED.getCode() : LinkStatusEnum.LINKED.getCode());
		}
		musicInfo.setGmtModified(now);
		musicInfoMapper.updateById(musicInfo);

		if (Objects.nonNull(audioUrl)) {
			if (StringUtils.isBlank(audioUrl)) {
				musicLinkService.removeAudioLink(origin.getId());
			} else {
				musicLinkService.saveOrUpdateAudioLink(origin.getId(), audioUrl);
			}
		}
	}

	/**
	 * 处理一行「新音频」：新建 music_info（标题为空时用音频链接兜底），并按需写入音频链接。
	 */
	private void insertNewEpisode(AudioCollectionSaveWithEpisodesRequestBody.EpisodeRow row,
								  int episodeNo,
								  Long collectionId,
								  String contentType,
								  Date now) {
		String title = StringUtils.trim(row.getTitle());
		String audioUrl = Objects.isNull(row.getAudioUrl()) ? StringUtils.EMPTY : StringUtils.trim(row.getAudioUrl());
		if (StringUtils.isBlank(title) && StringUtils.isBlank(audioUrl)) {
			throw new BusinessException("标题与音频至少填写一项");
		}
		if (StringUtils.isBlank(title)) {
			title = this.deriveTitleFromAudioUrl(audioUrl);
		}
		if (Objects.nonNull(row.getDurationSeconds()) && row.getDurationSeconds() < 0) {
			throw new BusinessException("时长不能小于0");
		}

		MusicInfo musicInfo = new MusicInfo();
		musicInfo.setTitle(this.truncate(title, COLUMN_MAX_LENGTH));
		musicInfo.setArtist(this.truncate(StringUtils.trimToNull(row.getArtist()), COLUMN_MAX_LENGTH));
		musicInfo.setStatus(StatusEnum.DEFAULT.code);
		musicInfo.setContentType(contentType);
		musicInfo.setCollectionId(collectionId);
		musicInfo.setEpisodeNo(episodeNo);
		musicInfo.setSort(episodeNo);
		musicInfo.setDurationSeconds(row.getDurationSeconds());
		musicInfo.setLinkStatus(StringUtils.isBlank(audioUrl)
				? LinkStatusEnum.UN_LINKED.getCode() : LinkStatusEnum.LINKED.getCode());
		musicInfo.setGmtCreated(now);
		musicInfo.setGmtModified(now);
		musicInfoMapper.insert(musicInfo);

		if (StringUtils.isNotBlank(audioUrl)) {
			musicLinkService.saveOrUpdateAudioLink(musicInfo.getId(), audioUrl);
		}
	}

	/**
	 * 保存合集主体（新建或更新），并做同频道同名查重与唯一索引兜底。
	 *
	 * @param body  保存入参
	 * @param title 已 trim 的合集名称
	 * @return 落库后的合集实体（含 id / contentType）
	 */
	private AudioCollection saveOrUpdateCollection(AudioCollectionSaveWithEpisodesRequestBody body, String title) {
		String requestContentType = StringUtils.trim(body.getContentType());
		Date now = new Date();
		AudioCollection audioCollection;
		if (Objects.isNull(body.getId())) {
			String contentType = requestContentType;
			if (StringUtils.isBlank(contentType)) {
				throw new BusinessException("内容类型不允许为空");
			}
			if (Objects.isNull(audioContentTypeService.getByCode(contentType))) {
				throw new BusinessException("内容类型不合法：" + contentType);
			}
			this.checkTitleUnique(contentType, title, null);
			audioCollection = new AudioCollection();
			audioCollection.setContentType(contentType);
			audioCollection.setTitle(title);
			audioCollection.setSort(Objects.isNull(body.getSort()) ? this.nextCollectionSort(contentType) : body.getSort());
			audioCollection.setStatus(StatusEnum.DEFAULT.code);
			audioCollection.setGmtCreated(now);
			audioCollection.setGmtModified(now);
		} else {
			audioCollection = this.getCollectionOrThrow(body.getId());
			String originContentType = audioCollection.getContentType();
			if (StringUtils.isNotBlank(requestContentType) && !StringUtils.equals(requestContentType, originContentType)) {
				throw new BusinessException("合集不支持更换所属频道");
			}
			this.checkTitleUnique(originContentType, title, audioCollection.getId());
			audioCollection.setTitle(title);
			if (Objects.nonNull(body.getSort())) {
				audioCollection.setSort(body.getSort());
			}
			audioCollection.setGmtModified(now);
		}

		try {
			audioCollectionService.saveOrUpdate(audioCollection);
		} catch (DuplicateKeyException e) {
			// 并发查重穿透：由部分唯一索引 uk_audio_collection_type_title_alive 兜底，转友好文案不抛 500
			log.warn("合集重名，contentType={}, title={}", audioCollection.getContentType(), title);
			throw new BusinessException("同一频道下已存在同名合集：" + title);
		}
		return audioCollection;
	}

	/**
	 * 同频道同名存活合集查重（排除自身）
	 *
	 * @param contentType 频道 code
	 * @param title       合集名称
	 * @param excludeId   需要排除的合集 id（编辑自身），可空
	 */
	private void checkTitleUnique(String contentType, String title, Long excludeId) {
		AudioCollection exist = audioCollectionService.getOne(Wrappers.<AudioCollection>lambdaQuery()
				.eq(AudioCollection::getContentType, contentType)
				.eq(AudioCollection::getTitle, title)
				.ne(Objects.nonNull(excludeId), AudioCollection::getId, excludeId), false);
		if (Objects.nonNull(exist)) {
			throw new BusinessException("同一频道下已存在同名合集：" + title);
		}
	}

	/**
	 * 新建合集的默认排序：该频道现有合集最大 sort + 1（无合集为 1）
	 *
	 * @param contentType 频道 code
	 * @return 排序值
	 */
	private Integer nextCollectionSort(String contentType) {
		int max = 0;
		for (AudioCollection audioCollection : audioCollectionService.listByType(contentType)) {
			if (Objects.nonNull(audioCollection.getSort()) && audioCollection.getSort() > max) {
				max = audioCollection.getSort();
			}
		}
		return max + 1;
	}

	/**
	 * 校验并取频道 code（不存在即业务异常）
	 *
	 * @param contentType 入参频道 code
	 * @return trim 后的频道 code
	 */
	private String requireContentType(String contentType) {
		String code = StringUtils.trim(contentType);
		if (StringUtils.isBlank(code)) {
			throw new BusinessException("内容类型不允许为空");
		}
		if (Objects.isNull(audioContentTypeService.getByCode(code))) {
			throw new BusinessException("内容类型不合法：" + code);
		}
		return code;
	}

	/**
	 * 取合集，不存在/已删除转业务异常
	 *
	 * @param collectionId 合集 id
	 * @return 合集实体
	 */
	private AudioCollection getCollectionOrThrow(Long collectionId) {
		try {
			return audioCollectionService.getDetail(collectionId);
		} catch (DataNotFoundException e) {
			throw new BusinessException("合集不存在或已删除");
		}
	}

	/**
	 * 「从已有音频选择」的排序比较：
	 * 未归集在前（sort asc, id desc）→ 合集 sort asc、合集标题 asc → episode_no asc（空最后）→ id asc。
	 */
	private int comparePickable(MusicInfo left, MusicInfo right, Map<Long, AudioCollection> collectionMapping) {
		boolean leftOrphan = Objects.isNull(left.getCollectionId());
		boolean rightOrphan = Objects.isNull(right.getCollectionId());
		if (leftOrphan != rightOrphan) {
			return leftOrphan ? -1 : 1;
		}
		if (leftOrphan) {
			int compareSort = compareNullableIntAsc(left.getSort(), right.getSort());
			if (compareSort != 0) {
				return compareSort;
			}
			return compareNullableLongAsc(right.getId(), left.getId());
		}
		AudioCollection leftCollection = collectionMapping.get(left.getCollectionId());
		AudioCollection rightCollection = collectionMapping.get(right.getCollectionId());
		int compareCollectionSort = compareNullableIntAsc(
				Objects.isNull(leftCollection) ? null : leftCollection.getSort(),
				Objects.isNull(rightCollection) ? null : rightCollection.getSort());
		if (compareCollectionSort != 0) {
			return compareCollectionSort;
		}
		int compareTitle = StringUtils.compare(
				Objects.isNull(leftCollection) ? null : leftCollection.getTitle(),
				Objects.isNull(rightCollection) ? null : rightCollection.getTitle());
		if (compareTitle != 0) {
			return compareTitle;
		}
		int compareEpisodeNo = compareNullableIntAsc(left.getEpisodeNo(), right.getEpisodeNo());
		if (compareEpisodeNo != 0) {
			return compareEpisodeNo;
		}
		return compareNullableLongAsc(left.getId(), right.getId());
	}

	/**
	 * Integer 升序比较，null 视作最大（nulls last）
	 */
	private static int compareNullableIntAsc(Integer left, Integer right) {
		if (Objects.equals(left, right)) {
			return 0;
		}
		if (Objects.isNull(left)) {
			return 1;
		}
		if (Objects.isNull(right)) {
			return -1;
		}
		return Integer.compare(left, right);
	}

	/**
	 * Long 升序比较，null 视作最大（nulls last）
	 */
	private static int compareNullableLongAsc(Long left, Long right) {
		if (Objects.equals(left, right)) {
			return 0;
		}
		if (Objects.isNull(left)) {
			return 1;
		}
		if (Objects.isNull(right)) {
			return -1;
		}
		return Long.compare(left, right);
	}

	/**
	 * 从音频链接推导标题：去掉 query/fragment，取最后一段路径并去扩展名；仍为空则「未命名音频」。
	 *
	 * @param audioUrl 音频链接
	 * @return 标题（非空）
	 */
	private String deriveTitleFromAudioUrl(String audioUrl) {
		if (StringUtils.isBlank(audioUrl)) {
			return DEFAULT_TITLE;
		}
		String clean = audioUrl.trim();
		int queryIndex = clean.indexOf('?');
		if (queryIndex >= 0) {
			clean = clean.substring(0, queryIndex);
		}
		int fragmentIndex = clean.indexOf('#');
		if (fragmentIndex >= 0) {
			clean = clean.substring(0, fragmentIndex);
		}
		int slashIndex = clean.lastIndexOf('/');
		String segment = slashIndex >= 0 ? clean.substring(slashIndex + 1) : clean;
		if (StringUtils.isBlank(segment)) {
			return DEFAULT_TITLE;
		}
		int dotIndex = segment.lastIndexOf('.');
		String baseName = dotIndex > 0 ? segment.substring(0, dotIndex) : segment;
		String trimmed = StringUtils.trimToNull(baseName);
		return Objects.isNull(trimmed) ? DEFAULT_TITLE : trimmed;
	}

	/**
	 * 字符串超长截断（列宽保护，避免越界导致 500）
	 *
	 * @param value     原值，可空
	 * @param maxLength 最大长度
	 * @return 截断后的值；入参为空返回 null
	 */
	private String truncate(String value, int maxLength) {
		if (Objects.isNull(value)) {
			return null;
		}
		return value.length() > maxLength ? value.substring(0, maxLength) : value;
	}

}
