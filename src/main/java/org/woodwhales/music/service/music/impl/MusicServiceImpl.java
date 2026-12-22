package org.woodwhales.music.service.music.impl;

import cn.woodwhales.common.business.DataTool;
import cn.woodwhales.common.business.collection.CollectionMathResult;
import cn.woodwhales.common.model.result.OpResult;
import cn.woodwhales.common.model.util.PageUtil;
import cn.woodwhales.common.model.vo.LayuiPageVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.woodwhales.music.controller.param.*;
import org.woodwhales.music.entity.AudioCollection;
import org.woodwhales.music.entity.AudioContentType;
import org.woodwhales.music.entity.MusicInfo;
import org.woodwhales.music.entity.MusicInfoLink;
import org.woodwhales.music.entity.MusicTag;
import org.woodwhales.music.entity.TagInfo;
import org.woodwhales.music.exception.BusinessException;
import org.woodwhales.music.exception.DataNotFoundException;
import org.woodwhales.music.enums.AudioContentTypeEnum;
import org.woodwhales.music.enums.LinkStatusEnum;
import org.woodwhales.music.enums.MusicLinkSourceEnum;
import org.woodwhales.music.enums.MusicLinkTypeEnum;
import org.woodwhales.music.enums.StatusEnum;
import org.woodwhales.music.mapper.MusicInfoMapper;
import org.woodwhales.music.model.*;
import org.woodwhales.music.service.audio.AudioCollectionService;
import org.woodwhales.music.service.audio.AudioContentTypeService;
import org.woodwhales.music.service.tagInfo.MusicTagService;
import org.woodwhales.music.service.tagInfo.TagInfoService;

import java.time.Instant;
import java.util.*;

import static org.apache.commons.collections4.CollectionUtils.size;
import static org.apache.commons.lang3.StringUtils.defaultIfBlank;

/**
 * 音乐接口实现类
 * @author woodwhales
 */
@Slf4j
@Primary
@Service
@Transactional(rollbackFor = Exception.class)
public class MusicServiceImpl extends ServiceImpl<MusicInfoMapper, MusicInfo> {

	@Autowired
	private MusicTagService musicTagService;

	@Autowired
	private TagInfoService tagInfoService;

	@Autowired
	private MusicInfoMapper musicInfoMapper;

	@Autowired
	private MusicLinkServiceImpl musicLinkService;

	@Autowired
	private AudioContentTypeService audioContentTypeService;

	@Autowired
	private AudioCollectionService audioCollectionService;

	public OpResult<List<TagInfo>> saveOrUpdateTagList(MusicTagListAddRequestBody param) {
		return saveOrUpdateTagList(param.getMusicId(), param.getTagNameList());
	}

	public OpResult<List<TagInfo>> saveOrUpdateTagList(Long musicId, List<String> tagNameList) {
		List<TagInfo> tagInfoList;
		if(CollectionUtils.isEmpty(tagNameList)) {
			tagInfoList = Collections.emptyList();
		} else {
			tagInfoList = this.tagInfoService.list(Wrappers.<TagInfo>lambdaQuery()
					.in(TagInfo::getName, tagNameList));
			Set<String> tagNameSet = DataTool.toSet(tagInfoList, TagInfo::getName);
			List<TagInfo> willInsertList = new ArrayList<>();
			for (String tagName : tagNameList) {
				if (!tagNameSet.contains(tagName)) {
					TagInfo tagInfo = new TagInfo();
					tagInfo.setName(tagName);
					willInsertList.add(tagInfo);
				}
			}
			if (CollectionUtils.isNotEmpty(willInsertList)) {
				this.tagInfoService.saveBatch(willInsertList);
				tagInfoList.addAll(willInsertList);
			}
		}
		this.saveOrUpdateTagListProcess(musicId, tagInfoList);
		return OpResult.success(musicTagService.getListByMusicId(musicId));
	}

	public OpResult<Void> saveOrUpdateTagListProcess(Long musicId, List<TagInfo> tagInfoList) {
		List<MusicTag> oldMusicTagList = this.musicTagService.list(Wrappers.<MusicTag>lambdaQuery()
				.eq(MusicTag::getMusicId, musicId));
		CollectionMathResult<Long, MusicTag, TagInfo> compute = CollectionMathResult.compute(oldMusicTagList, MusicTag::getTagId,
				tagInfoList, TagInfo::getId);
		List<MusicTag> willDelList = compute.getPositiveDifferenceList();
		this.musicTagService.removeByIds(willDelList);

		List<MusicTag> willInsertList = DataTool.toList(compute.getNegativeDifferenceList(), tagInfo -> {
			MusicTag musicTag = new MusicTag();
			musicTag.setMusicId(musicId);
			musicTag.setTagId(tagInfo.getId());
			return musicTag;
		});
		this.musicTagService.saveBatch(willInsertList);
		return OpResult.success();
	}

    public List<MusicInfoVo> listMusic() {
		List<MusicInfo> musicList = musicInfoMapper.selectList(Wrappers.<MusicInfo>lambdaQuery()
																.orderByAsc(MusicInfo::getStatus)
																.orderByAsc(MusicInfo::getSort)
																.orderByDesc(MusicInfo::getGmtModified));
		MusicInfoLinkContext musicInfoLinkContext = new MusicInfoLinkContext(musicList);
		return DataTool.filter(DataTool.toList(musicList,
								music -> LinkStatusEnum.LINKED.match(music.getLinkStatus()),
								music -> this.convert(music, musicInfoLinkContext)), music -> StringUtils.isNotBlank(music.getAudioUrl()));
    }

	/**
	 * 查询「可播放」的条目行（列表查询 + 可播放过滤），供 listMusic / listHomeAudioData 复用。
	 * <p>
	 * 可播放过滤口径（唯一，不为新频道放宽，否则会出现「点了没声音」的行）：
	 * 1. status=2 由 {@code @TableLogic(delval="2")} 自动排除；
	 * 2. link_status = 1（{@link LinkStatusEnum#LINKED}）；
	 * 3. 当前 music.link.source 来源的 audioUrl 非空。
	 *
	 * @return 可播放的条目行，按 contentType asc, status asc, sort asc, gmtModified desc 排序
	 */
	private List<MusicInfo> listPlayableRows() {
		List<MusicInfo> musicList = musicInfoMapper.selectList(Wrappers.<MusicInfo>lambdaQuery()
				.orderByAsc(MusicInfo::getContentType)
				.orderByAsc(MusicInfo::getStatus)
				.orderByAsc(MusicInfo::getSort)
				.orderByDesc(MusicInfo::getGmtModified));
		if (CollectionUtils.isEmpty(musicList)) {
			return new ArrayList<>();
		}
		// 批量取链接（无 N+1），与 listMusic() 使用同一份 MusicInfoLinkContext
		MusicInfoLinkContext musicInfoLinkContext = new MusicInfoLinkContext(musicList);
		List<MusicInfo> playableRows = new ArrayList<>();
		for (MusicInfo music : musicList) {
			if (!LinkStatusEnum.LINKED.match(music.getLinkStatus())) {
				continue;
			}
			if (StringUtils.isBlank(musicInfoLinkContext.getAudioUrl(music.getId()))) {
				continue;
			}
			playableRows.add(music);
		}
		return playableRows;
	}

	/**
	 * 首页数据包：频道（字典）+ 独立条目 + 合集分组，一次性下发（Thymeleaf 内联 JSON，不发 AJAX）。
	 * <p>
	 * 组装规则与架构设计 §2.3 逐条对齐：
	 * 1. 可播放过滤口径见 {@link #listPlayableRows()}；
	 * 2. 停用行（status=1）保持 `listMusic()` 现状语义，不额外加过滤条件；
	 * 3. tracks = collection_id 为空；collections[*].episodes = collection_id 指向该合集；
	 * 4. 孤儿集（合集已删除/停用）降级进 tracks，不丢数据；
	 * 5. episodeNo 为空时按排序后位置兜底 1..N（只影响下发值，不改库）；
	 * 6. episodes 排序 episodeNo asc（空值最后）, sort asc, id asc；合集排序 sort asc, id desc；
	 * 7. channels 始终全量下发启用频道；
	 * 8. 空合集（0 集）照常下发。
	 *
	 * @return 首页数据包
	 */
	public HomeAudioDataVo listHomeAudioData() {
		HomeAudioDataVo homeAudioData = new HomeAudioDataVo();

		// 1. 频道（Tab）：字典驱动，始终全量下发
		List<AudioChannelVo> channels = new ArrayList<>();
		for (AudioContentType audioContentType : audioContentTypeService.listEnabled()) {
			AudioChannelVo audioChannelVo = AudioChannelVo.of(audioContentType);
			if (Objects.nonNull(audioChannelVo)) {
				channels.add(audioChannelVo);
			}
		}
		homeAudioData.setChannels(channels);

		// 2. 合集：全部存活合集（含 0 集的空合集）
		List<AudioCollection> collectionList = audioCollectionService.listAllEnabled();
		Map<Long, AudioCollection> collectionMapping = new LinkedHashMap<>();
		for (AudioCollection audioCollection : collectionList) {
			collectionMapping.put(audioCollection.getId(), audioCollection);
		}

		// 3. 可播放条目行
		List<MusicInfo> playableRows = this.listPlayableRows();
		MusicInfoLinkContext musicInfoLinkContext = new MusicInfoLinkContext(playableRows);

		List<MusicInfo> trackRows = new ArrayList<>();
		Map<Long, List<MusicInfo>> episodeMapping = new LinkedHashMap<>();
		for (MusicInfo music : playableRows) {
			Long collectionId = music.getCollectionId();
			// 4. 孤儿集降级：collection_id 非空但合集已删除/停用时，按独立条目展示
			if (Objects.nonNull(collectionId) && collectionMapping.containsKey(collectionId)) {
				episodeMapping.computeIfAbsent(collectionId, key -> new ArrayList<>()).add(music);
			} else {
				trackRows.add(music);
			}
		}

		// 5. 独立条目（已按 sort asc, gmtModified desc 排序）
		List<MusicInfoVo> tracks = new ArrayList<>();
		for (MusicInfo music : trackRows) {
			tracks.add(this.convert(music, musicInfoLinkContext));
		}
		homeAudioData.setTracks(tracks);

		// 6. 合集分组（含集列表）
		List<AudioCollectionVo> collections = new ArrayList<>();
		for (AudioCollection audioCollection : collectionList) {
			List<MusicInfo> episodeRows = episodeMapping.getOrDefault(audioCollection.getId(), Collections.emptyList());
			// 集排序：episodeNo asc（空值最后）, sort asc, id asc
			episodeRows.sort(Comparator
					.comparing(MusicInfo::getEpisodeNo, Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(MusicInfo::getSort, Comparator.nullsLast(Comparator.naturalOrder()))
					.thenComparing(MusicInfo::getId, Comparator.nullsLast(Comparator.naturalOrder())));

			List<MusicInfoVo> episodes = new ArrayList<>();
			for (int index = 0; index < episodeRows.size(); index++) {
				MusicInfoVo episode = this.convert(episodeRows.get(index), musicInfoLinkContext);
				Integer episodeNo = episode.getEpisodeNo();
				// 5. episodeNo 兜底：按排序后位置补 1..N（只影响下发值，不改库）
				if (Objects.isNull(episodeNo) || episodeNo < 1) {
					episode.setEpisodeNo(index + 1);
				}
				episodes.add(episode);
			}

			AudioCollectionVo audioCollectionVo = new AudioCollectionVo();
			audioCollectionVo.setId(audioCollection.getId());
			audioCollectionVo.setContentType(audioCollection.getContentType());
			audioCollectionVo.setTitle(audioCollection.getTitle());
			audioCollectionVo.setCoverUrl(audioCollection.getCoverUrl());
			audioCollectionVo.setEpisodeCount(episodes.size());
			audioCollectionVo.setEpisodes(episodes);
			collections.add(audioCollectionVo);
		}
		homeAudioData.setCollections(collections);

		log.debug("首页数据组装完成：channels={}, tracks={}, collections={}",
				channels.size(), tracks.size(), collections.size());
		return homeAudioData;
	}

	public LayuiPageVO<MusicSimpleInfo> pageMusic(PageMusicQueryRequestParam param) {
		IPage<MusicInfo> page = PageUtil.buildPage(param);
		LambdaQueryWrapper<MusicInfo> wrapper = Wrappers.lambdaQuery();
		wrapper.and(StringUtils.isNotBlank(param.getSearchInfo()),
						i -> i.like(MusicInfo::getTitle, param.getSearchInfo())
								.or()
								.like(MusicInfo::getArtist, param.getSearchInfo())
								.or()
								.like(MusicInfo::getAlbum, param.getSearchInfo()));
		wrapper.eq(MusicInfo::getStatus, StatusEnum.DEFAULT.code);
		// 后台列表的「内容类型」筛选（可选）：非空时等值过滤，其它查询/排序/计数口径不变；
		// 非法 code 不特殊处理（自然查空结果，不报 500）
		wrapper.eq(StringUtils.isNotBlank(param.getContentType()),
				MusicInfo::getContentType, StringUtils.trim(param.getContentType()));
		if(param.emptyOrderBy()) {
			wrapper.orderByAsc(MusicInfo::getSort)
					.orderByDesc(MusicInfo::getId);
		} else {
			PageMusicQueryRequestParam.OrderBy orderBy = param.getOrderBy();
			boolean asc = StringUtils.equals("ascending", orderBy.getOrder());
			if(StringUtils.equalsAnyIgnoreCase("gmtModified", orderBy.getProp())) {
				wrapper.orderBy(true, asc, MusicInfo::getGmtModified);
			} else if(StringUtils.equalsAnyIgnoreCase("gmtCreated", orderBy.getProp())) {
				wrapper.orderBy(true, asc, MusicInfo::getGmtCreated);
			} else if(StringUtils.equalsAnyIgnoreCase("sort", orderBy.getProp())) {
				wrapper.orderBy(true, asc, MusicInfo::getSort);
			}
		}

		IPage<MusicInfo> pageResult = musicInfoMapper.selectPage(page, wrapper);
		MusicInfoLinkContext musicInfoLinkContext = new MusicInfoLinkContext(pageResult.getRecords());
		return LayuiPageVO.build(pageResult, musicInfo -> this.convertSimpleInfo(musicInfo, musicInfoLinkContext), MusicSimpleInfo::compare);
	}

	/**
	 * 批量把条目行转成后台列表用的 {@link MusicSimpleInfo}（回填 audioUrl/coverUrl/linked/标签/频道名）。
	 * <p>
	 * 供「合集详情音频列表」「未归集的音频」等后台接口复用同一份转换口径，避免各处重复拼装。
	 *
	 * @param musicInfoList 条目行，可为空
	 * @return 转换结果，不返回 null
	 */
	public List<MusicSimpleInfo> convertSimpleInfoList(List<MusicInfo> musicInfoList) {
		List<MusicSimpleInfo> result = new ArrayList<>();
		if (CollectionUtils.isEmpty(musicInfoList)) {
			return result;
		}
		MusicInfoLinkContext musicInfoLinkContext = new MusicInfoLinkContext(musicInfoList);
		for (MusicInfo musicInfo : musicInfoList) {
			result.add(this.convertSimpleInfo(musicInfo, musicInfoLinkContext));
		}
		return result;
	}

	/**
	 * 查询某个合集下的存活音频列表（后台合集详情/编辑页回显使用）。
	 * <p>
	 * 排序：episode_no asc（PostgreSQL 中 asc 默认 nulls last）、sort asc、id asc；
	 * 每条都回填 audioUrl / coverUrl / linked / durationSeconds / episodeNo / collectionId。
	 *
	 * @param collectionId 合集 id，为空返回空列表
	 * @return 音频列表，不返回 null
	 */
	public List<MusicSimpleInfo> listCollectionEpisodes(Long collectionId) {
		if (Objects.isNull(collectionId)) {
			return new ArrayList<>();
		}
		List<MusicInfo> musicInfoList = musicInfoMapper.selectList(Wrappers.<MusicInfo>lambdaQuery()
				.eq(MusicInfo::getCollectionId, collectionId)
				.orderByAsc(MusicInfo::getEpisodeNo)
				.orderByAsc(MusicInfo::getSort)
				.orderByAsc(MusicInfo::getId));
		return this.convertSimpleInfoList(musicInfoList);
	}

	public MusicDetailInfo getMusicDetailInfoById(Long id) {
		MusicInfo musicInfo = getMusicById(id);
		if(Objects.isNull(musicInfo)) {
			throw new DataNotFoundException("音乐不存在或已删除，id=" + id);
		}
		MusicDetailInfo musicDetailInfo = new MusicDetailInfo();
		BeanUtils.copyProperties(musicInfo, musicDetailInfo);
		List<MusicInfoLinkDetailVo> linkList = musicLinkService.getLinkDetailVoListByMusicId(musicInfo.getId());
		List<TagInfo> tagList = musicTagService.getListByMusicId(musicInfo.getId());
		musicDetailInfo.setLinkList(linkList);
		musicDetailInfo.setTagList(tagList);
		return musicDetailInfo;
	}

	public List<MusicInfoLinkDetailVo> getLinkList() {
		return musicLinkService.getLinkDetailVoListByMusicId(null);
	}

	private MusicInfo getMusicById(Long id) {
		Objects.requireNonNull(id, "不允许请求id为空");
		return musicInfoMapper.selectById(id);
	}

	public boolean deleteMusic(MusicDeleteRequestBody requestBody) {
		Long id = requestBody.getId();
		MusicInfo musicInfo = this.getMusicById(id);
		if(Objects.isNull(musicInfo)) {
			throw new RuntimeException("要删除的数据不存在");
		}
		this.removeById(musicInfo.getId());
		musicLinkService.remove(Wrappers.<MusicInfoLink>lambdaQuery()
				.eq(MusicInfoLink::getMusicId, musicInfo.getId()));
		return true;
	}

    public MusicListInfo exportMusic() {
		List<MusicInfoVo> musicInfoVoList = listMusic();
		if(CollectionUtils.isEmpty(musicInfoVoList)) {
			return new MusicListInfo(size(musicInfoVoList), StringUtils.EMPTY, 50);
		}
		// 新增「内容类型」列（频道显示名）；行数仍为 size + 3（两行表头 + N 行 + 尾部换行的既有口径），
		// listMusic() 的取数口径与排序不变
		Map<String, String> codeToNameMap = audioContentTypeService.codeToNameMap();
		StringBuilder stringBuilder = new StringBuilder("| 序号 | 音乐名称 | 专辑 | 作者 | 内容类型 |\n");
		stringBuilder.append("| --- | ------ | ------ | --- | --- |\n");
		Integer sequenceNo = 1;
		for (MusicInfoVo musicInfoVo : musicInfoVoList) {
			String contentType = StringUtils.defaultIfBlank(musicInfoVo.getContentType(), AudioContentTypeEnum.DEFAULT_CODE);
			stringBuilder.append(String.format("| %d | %s | %s | %s | %s |\n",
									sequenceNo++,
									StringUtils.isBlank(musicInfoVo.getTitle()) ? StringUtils.EMPTY : musicInfoVo.getTitle(),
								  	StringUtils.isBlank(musicInfoVo.getAlbum()) ? StringUtils.EMPTY : musicInfoVo.getAlbum(),
								  	StringUtils.isBlank(musicInfoVo.getArtist()) ? StringUtils.EMPTY : musicInfoVo.getArtist(),
								  	codeToNameMap.getOrDefault(contentType, contentType)));
		}
		return new MusicListInfo(size(musicInfoVoList), stringBuilder.toString(), musicInfoVoList.size() + 3);
    }

	private MusicSimpleInfo convertSimpleInfo(MusicInfo musicInfo, MusicInfoLinkContext musicInfoLinkContext) {
		MusicSimpleInfo musicSimpleInfo = new MusicSimpleInfo();
		BeanUtils.copyProperties(musicInfo, musicSimpleInfo);
		musicSimpleInfo.setAudioUrl(musicInfoLinkContext.getAudioUrl(musicInfo.getId()));
		musicSimpleInfo.setCoverUrl(musicInfoLinkContext.getCoverUrl(musicInfo.getId()));
		musicSimpleInfo.setLinked(LinkStatusEnum.LINKED.match(musicInfo.getLinkStatus()));
		musicSimpleInfo.setTagList(musicInfoLinkContext.getMusicTagMapping().getOrDefault(musicInfo.getId(), Collections.emptyList()));
		// 新增字段：内容类型（含频道显示名）、所属合集、集序号、时长
		String contentType = StringUtils.defaultIfBlank(musicSimpleInfo.getContentType(), AudioContentTypeEnum.DEFAULT_CODE);
		musicSimpleInfo.setContentType(contentType);
		Map<String, String> codeToNameMap = audioContentTypeService.codeToNameMap();
		musicSimpleInfo.setContentTypeName(codeToNameMap.getOrDefault(contentType, contentType));
		if(StringUtils.isBlank(musicSimpleInfo.getAudioUrl())) {
			musicSimpleInfo.setLinked(false);
		}
		return musicSimpleInfo;
	}

	private MusicInfoVo convert(MusicInfo music, MusicInfoLinkContext musicInfoLinkContext) {
		MusicInfoVo musicInfoVo = new MusicInfoVo();
		musicInfoVo.setId(music.getId());
    	musicInfoVo.setAlbum(music.getAlbum());
    	musicInfoVo.setArtist(music.getArtist());
    	musicInfoVo.setCoverUrl(musicInfoLinkContext.getCoverUrl(music.getId()));
    	musicInfoVo.setAudioUrl(musicInfoLinkContext.getAudioUrl(music.getId()));
    	musicInfoVo.setTitle(music.getTitle());
		// 新增字段：内容类型（前端按它过滤频道）、所属合集、集序号、时长
		musicInfoVo.setContentType(StringUtils.defaultIfBlank(music.getContentType(), AudioContentTypeEnum.DEFAULT_CODE));
		musicInfoVo.setCollectionId(music.getCollectionId());
		musicInfoVo.setEpisodeNo(music.getEpisodeNo());
		musicInfoVo.setDurationSeconds(music.getDurationSeconds());
    	return musicInfoVo;
    }

	/**
	 * 洗旧music数据至 music_info 和 music_info_link
	 */
	public void washMusicToMusicInfo() {
		List<MusicInfo> musicList = this.list();
		List<MusicInfoLink> linkList = new ArrayList<>();
		for (MusicInfo music : musicList) {
			MusicInfoLink audioLink = musicLinkService.getOne(Wrappers.<MusicInfoLink>lambdaQuery()
					.eq(MusicInfoLink::getMusicId, music.getId())
					.eq(MusicInfoLink::getLinkType, MusicLinkTypeEnum.AUDIO_LINK.getCode())
					.eq(MusicInfoLink::getLinkSource, MusicLinkSourceEnum.GITHUB.getCode()));
			if(Objects.isNull(audioLink)) {
				audioLink = new MusicInfoLink();
			}
			audioLink.setMusicId(music.getId());
			audioLink.setLinkType(MusicLinkTypeEnum.AUDIO_LINK.getCode());
			audioLink.setLinkSource(MusicLinkSourceEnum.GITHUB.getCode());
			linkList.add(audioLink);

			MusicInfoLink coverLink = musicLinkService.getOne(Wrappers.<MusicInfoLink>lambdaQuery()
					.eq(MusicInfoLink::getMusicId, music.getId())
					.eq(MusicInfoLink::getLinkType, MusicLinkTypeEnum.COVER_LINK.getCode())
					.eq(MusicInfoLink::getLinkSource, MusicLinkSourceEnum.GITHUB.getCode()));
			if(Objects.isNull(coverLink)) {
				coverLink = new MusicInfoLink();
			}
			coverLink.setMusicId(music.getId());
			coverLink.setLinkType(MusicLinkTypeEnum.COVER_LINK.getCode());
			coverLink.setLinkSource(MusicLinkSourceEnum.GITHUB.getCode());
			linkList.add(coverLink);
		}
		musicLinkService.saveOrUpdateBatch(linkList);
	}

	public void createOrUpdate(MusicCreateOrUpdateRequestBody requestBody) {
		requestBody.trim();
		LinkStatusEnum linkStatusEnum = requestBody.checkLinkStatus();

		// 内容类型校验：只允许启用字典（audio_content_type，status=0）中的 code
		String contentType = requestBody.getContentType();
		AudioContentType audioContentType = audioContentTypeService.getByCode(contentType);
		if (Objects.isNull(audioContentType)) {
			throw new BusinessException("内容类型不合法：" + contentType);
		}
		// 合集校验：存在 + 与条目内容类型一致（库中不建物理外键，由 Service 保证引用一致性）
		Long collectionId = requestBody.getCollectionId();
		if (Objects.nonNull(collectionId)) {
			AudioCollection audioCollection;
			try {
				audioCollection = audioCollectionService.getDetail(collectionId);
			} catch (DataNotFoundException e) {
				throw new BusinessException("所属合集不存在或已删除");
			}
			if (!StringUtils.equals(audioCollection.getContentType(), contentType)) {
				throw new BusinessException("合集与内容类型不一致");
			}
		}
		// 专辑校验放宽：音乐频道必填，其它频道（如有声小说的「集」）允许为空
		if (AudioContentTypeEnum.isDefaultChannel(contentType) && StringUtils.isBlank(requestBody.getAlbum())) {
			throw new BusinessException("专辑名称不允许为空");
		}

		MusicInfo music;
		Instant now = Instant.now();
		if(Objects.isNull(requestBody.getId())) {
			music = new MusicInfo();
			music.setAlbum(requestBody.getAlbum());
			music.setArtist(requestBody.getArtist());
			music.setTitle(requestBody.getMusicName());
			music.setStatus(StatusEnum.DEFAULT.code);
			music.setGmtCreated(Date.from(now));
		} else {
			music = this.getMusicById(requestBody.getId());
			if(Objects.isNull(music)) {
				throw new RuntimeException("要更新的数据不存在");
			}
			music.setAlbum(defaultIfBlank(requestBody.getAlbum(), music.getAlbum()));
			music.setArtist(defaultIfBlank(requestBody.getArtist(), music.getArtist()));
			music.setTitle(defaultIfBlank(requestBody.getMusicName(), music.getTitle()));
		}
		music.setSort(requestBody.getSort());
		music.setGmtModified(Date.from(now));
		music.setLinkStatus(linkStatusEnum.getCode());
		// 新增字段：内容类型 / 所属合集 / 集序号 / 时长（秒，可空）
		music.setContentType(contentType);
		music.setCollectionId(collectionId);
		music.setEpisodeNo(Objects.isNull(collectionId) ? null : requestBody.getEpisodeNo());
		music.setDurationSeconds(requestBody.getDurationSeconds());
		this.saveOrUpdate(music);
		musicLinkService.createOrUpdate(music, requestBody.getLinkList());
		this.saveOrUpdateTagList(music.getId(), requestBody.getTagNameList());
	}

	public OpResult<List<String>> tagNameDictList() {
		List<String> tagNameDictList = DataTool.toList(this.tagInfoService.list(), TagInfo::getName);
		tagNameDictList.sort(Comparator.comparing(String::toString));
		return OpResult.success(tagNameDictList);
	}

	public OpResult<Void> saveOrUpdateTag(AddTagInfoRequestBody requestBody) {
		requestBody.setTagName(StringUtils.trim(requestBody.getTagName()));
		TagInfo tagInfo = this.tagInfoService.getOne(Wrappers.<TagInfo>lambdaQuery()
				.eq(TagInfo::getName, requestBody.getTagName()));
		if(Objects.isNull(tagInfo)) {
			tagInfo = new TagInfo();
			tagInfo.setName(requestBody.getTagName());
			this.tagInfoService.save(tagInfo);
		}
		return OpResult.success();
	}
}
