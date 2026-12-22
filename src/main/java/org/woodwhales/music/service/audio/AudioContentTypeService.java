package org.woodwhales.music.service.audio;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.woodwhales.music.controller.param.AudioContentTypeSaveRequestBody;
import org.woodwhales.music.entity.AudioCollection;
import org.woodwhales.music.entity.AudioContentType;
import org.woodwhales.music.entity.MusicInfo;
import org.woodwhales.music.enums.AudioContentTypeEnum;
import org.woodwhales.music.enums.StatusEnum;
import org.woodwhales.music.exception.BusinessException;
import org.woodwhales.music.mapper.AudioCollectionMapper;
import org.woodwhales.music.mapper.AudioContentTypeMapper;
import org.woodwhales.music.mapper.MusicInfoMapper;
import org.woodwhales.music.model.AudioContentTypeVo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 音频内容类型（首页频道）字典服务。
 * <p>
 * 字典只有个位数行，使用 volatile 内存缓存避免首页每次请求多打一次 SQL；
 * 后台频道新增/编辑/删除后必须调用 {@link #evictCache()} 失效（否则频道 Tab 与下拉读旧值），
 * 有事务时通过 {@code afterCommit} 失效，避免事务回滚后缓存已被清掉。
 *
 * @author woodwhales
 */
@Slf4j
@Service
public class AudioContentTypeService extends ServiceImpl<AudioContentTypeMapper, AudioContentType> {

	/**
	 * 统计合集数用的合集表 Mapper（只用 Mapper 不注入 Service，避免与 AudioCollectionService 循环依赖）
	 */
	@Autowired
	private AudioCollectionMapper audioCollectionMapper;

	/**
	 * 统计音频数用的条目表 Mapper
	 */
	@Autowired
	private MusicInfoMapper musicInfoMapper;

	/**
	 * 启用频道缓存：null 表示尚未加载/已失效
	 */
	private volatile List<AudioContentType> enabledCache;

	/**
	 * 启动时预热缓存；DB 尚未就绪（如 Flyway 未完成）时降级为首次访问懒加载，不影响应用启动。
	 */
	@PostConstruct
	public void init() {
		try {
			this.listEnabled();
		} catch (Exception e) {
			log.warn("预热频道字典缓存失败，将在首次访问时懒加载: {}", e.getMessage());
			this.enabledCache = null;
		}
	}

	/**
	 * 全部启用频道（status=0），按 sort asc, id asc 排序
	 *
	 * @return 频道列表，不返回 null
	 */
	public List<AudioContentType> listEnabled() {
		List<AudioContentType> cache = this.enabledCache;
		if (Objects.nonNull(cache)) {
			return cache;
		}
		synchronized (this) {
			if (Objects.nonNull(this.enabledCache)) {
				return this.enabledCache;
			}
			// @TableLogic(delval="2") 已自动带上 status = 0 的过滤条件
			List<AudioContentType> list = this.list(Wrappers.<AudioContentType>lambdaQuery()
					.orderByAsc(AudioContentType::getSort)
					.orderByAsc(AudioContentType::getId));
			this.enabledCache = Collections.unmodifiableList(new ArrayList<>(list));
			return this.enabledCache;
		}
	}

	/**
	 * 按 code 查询启用频道
	 *
	 * @param code 频道编码
	 * @return 未命中返回 null
	 */
	public AudioContentType getByCode(String code) {
		if (StringUtils.isBlank(code)) {
			return null;
		}
		for (AudioContentType audioContentType : this.listEnabled()) {
			if (StringUtils.equals(audioContentType.getCode(), code)) {
				return audioContentType;
			}
		}
		return null;
	}

	/**
	 * code -> name 映射，供后台列表/导出显示频道名
	 *
	 * @return 有序映射，不返回 null
	 */
	public Map<String, String> codeToNameMap() {
		Map<String, String> codeToNameMap = new LinkedHashMap<>();
		for (AudioContentType audioContentType : this.listEnabled()) {
			codeToNameMap.put(audioContentType.getCode(), audioContentType.getName());
		}
		return codeToNameMap;
	}

	/**
	 * 失效频道缓存（字典变更后调用）
	 */
	public void evictCache() {
		this.enabledCache = null;
	}

	/**
	 * 频道字典 + 占用统计（后台频道 Tab 条与频道弹窗使用），按 sort asc, id asc。
	 * <p>
	 * 计数字段：合集数 = 该频道存活合集数；音频数 = 该频道存活音频总数（含未归集）；
	 * 未归集数 = 其中 collection_id 为空的条目数。
	 *
	 * @return 频道 VO 列表，不返回 null
	 */
	public List<AudioContentTypeVo> listWithCounts() {
		List<AudioContentType> enabledList = this.listEnabled();
		List<AudioContentTypeVo> result = new ArrayList<>();
		if (enabledList.isEmpty()) {
			return result;
		}

		// 只取两列后在内存分组计数（单表行数量级为千），避免为一次统计写多条聚合 SQL
		List<AudioCollection> collectionList = audioCollectionMapper.selectList(Wrappers.<AudioCollection>lambdaQuery()
				.select(AudioCollection::getId, AudioCollection::getContentType));
		Map<String, Integer> collectionCountMapping = new HashMap<>();
		for (AudioCollection audioCollection : collectionList) {
			collectionCountMapping.merge(StringUtils.defaultString(audioCollection.getContentType()), 1, Integer::sum);
		}

		List<MusicInfo> musicInfoList = musicInfoMapper.selectList(Wrappers.<MusicInfo>lambdaQuery()
				.select(MusicInfo::getContentType, MusicInfo::getCollectionId));
		Map<String, Integer> audioCountMapping = new HashMap<>();
		Map<String, Integer> uncollectedCountMapping = new HashMap<>();
		for (MusicInfo musicInfo : musicInfoList) {
			String contentType = StringUtils.defaultString(musicInfo.getContentType());
			audioCountMapping.merge(contentType, 1, Integer::sum);
			if (Objects.isNull(musicInfo.getCollectionId())) {
				uncollectedCountMapping.merge(contentType, 1, Integer::sum);
			}
		}

		for (AudioContentType audioContentType : enabledList) {
			AudioContentTypeVo vo = AudioContentTypeVo.of(audioContentType);
			if (Objects.isNull(vo)) {
				continue;
			}
			String code = StringUtils.defaultString(audioContentType.getCode());
			vo.setCollectionCount(collectionCountMapping.getOrDefault(code, 0));
			vo.setAudioCount(audioCountMapping.getOrDefault(code, 0));
			vo.setUncollectedCount(uncollectedCountMapping.getOrDefault(code, 0));
			result.add(vo);
		}
		return result;
	}

	/**
	 * 新增或编辑频道。
	 * <p>
	 * 规则：
	 * 1. 名称在存活频道内唯一（排除自身），重名报「已存在同名频道「X」」；
	 * 2. 新建时 code 由后端生成（{@code c{n}}，取存活频道里 c+数字 的最大值 +1 并循环到不冲突），
	 *    排序为空取该频道最大 sort+1（空表为 1）；
	 * 3. 编辑时系统默认频道（code=music）拒绝修改，其它频道只改 name/episodeUnit/collectionUnit/sort，
	 *    code 不可变；
	 * 4. 写库成功后失效频道缓存（有事务时在提交后失效）。
	 *
	 * @param body 保存入参
	 */
	@Transactional(rollbackFor = Exception.class)
	public void createOrUpdate(AudioContentTypeSaveRequestBody body) {
		String name = StringUtils.trim(body.getName());
		String episodeUnit = StringUtils.trim(body.getEpisodeUnit());
		String collectionUnit = StringUtils.trim(body.getCollectionUnit());
		if (StringUtils.isBlank(name)) {
			throw new BusinessException("频道名称不允许为空");
		}
		if (StringUtils.isBlank(episodeUnit)) {
			throw new BusinessException("单集量词不允许为空");
		}
		if (StringUtils.isBlank(collectionUnit)) {
			throw new BusinessException("合集量词不允许为空");
		}

		// 名称唯一（存活频道内，排除自身）
		AudioContentType existName = this.getOne(Wrappers.<AudioContentType>lambdaQuery()
				.eq(AudioContentType::getName, name)
				.ne(Objects.nonNull(body.getId()), AudioContentType::getId, body.getId()), false);
		if (Objects.nonNull(existName)) {
			throw new BusinessException("已存在同名频道「" + name + "」");
		}

		Date now = new Date();
		if (Objects.isNull(body.getId())) {
			AudioContentType audioContentType = new AudioContentType();
			audioContentType.setName(name);
			audioContentType.setEpisodeUnit(episodeUnit);
			audioContentType.setCollectionUnit(collectionUnit);
			audioContentType.setSort(Objects.isNull(body.getSort()) ? this.nextSort() : body.getSort());
			audioContentType.setStatus(StatusEnum.DEFAULT.code);
			audioContentType.setGmtCreated(now);
			audioContentType.setGmtModified(now);
			// 单机并发下 synchronized 保证「取最大编号 + 插入」原子；极端并发由唯一索引兜底转友好文案
			synchronized (this) {
				audioContentType.setCode(this.nextCode());
				try {
					this.save(audioContentType);
				} catch (DuplicateKeyException e) {
					log.warn("频道编码冲突，code={}, name={}", audioContentType.getCode(), name);
					throw new BusinessException("频道编码生成冲突，请重试");
				}
			}
		} else {
			AudioContentType origin = this.getById(body.getId());
			if (Objects.isNull(origin)) {
				throw new BusinessException("频道不存在或已删除");
			}
			if (AudioContentTypeEnum.isDefaultChannel(origin.getCode())) {
				throw new BusinessException("系统默认频道不可修改");
			}
			origin.setName(name);
			origin.setEpisodeUnit(episodeUnit);
			origin.setCollectionUnit(collectionUnit);
			if (Objects.nonNull(body.getSort())) {
				origin.setSort(body.getSort());
			}
			origin.setGmtModified(now);
			// 只更新可编辑字段，code/status/gmtCreated 不变
			this.updateById(origin);
		}
		this.evictCacheAfterCommit();
	}

	/**
	 * 删除频道（逻辑删）：仅当该频道下没有合集且没有音频（含未归集）时才允许删除。
	 *
	 * @param id 频道 id
	 * @return true-删除成功
	 */
	@Transactional(rollbackFor = Exception.class)
	public boolean deleteById(Long id) {
		if (Objects.isNull(id)) {
			throw new BusinessException("频道不存在或已删除");
		}
		AudioContentType origin = this.getById(id);
		if (Objects.isNull(origin)) {
			throw new BusinessException("频道不存在或已删除");
		}
		if (AudioContentTypeEnum.isDefaultChannel(origin.getCode())) {
			throw new BusinessException("系统默认频道不可删除");
		}
		String code = origin.getCode();
		Long collectionCount = audioCollectionMapper.selectCount(Wrappers.<AudioCollection>lambdaQuery()
				.eq(AudioCollection::getContentType, code));
		Long audioCount = musicInfoMapper.selectCount(Wrappers.<MusicInfo>lambdaQuery()
				.eq(MusicInfo::getContentType, code));
		long collections = Objects.isNull(collectionCount) ? 0L : collectionCount;
		long audios = Objects.isNull(audioCount) ? 0L : audioCount;
		if (collections > 0 || audios > 0) {
			throw new BusinessException("该频道下还有 " + collections + " 个合集 / " + audios + " 条音频，需先清空或迁移后才能删除");
		}
		boolean removed = this.removeById(id);
		this.evictCacheAfterCommit();
		return removed;
	}

	/**
	 * 新建频道的默认排序：现有频道最大 sort + 1（空表为 1）。直接查库，不吃缓存。
	 *
	 * @return 排序值
	 */
	private Integer nextSort() {
		int max = 0;
		for (AudioContentType audioContentType : this.list(Wrappers.<AudioContentType>lambdaQuery()
				.select(AudioContentType::getId, AudioContentType::getSort))) {
			if (Objects.nonNull(audioContentType.getSort()) && audioContentType.getSort() > max) {
				max = audioContentType.getSort();
			}
		}
		return max + 1;
	}

	/**
	 * 生成新频道 code：{@code c{n}}，n 取存活频道里「c + 纯数字」后缀的最大值 + 1（从 1 起），
	 * 并循环直到与现有 code 不冲突。直接查库，不吃缓存。
	 *
	 * @return 未被占用的 code
	 */
	private String nextCode() {
		Set<String> codeSet = new HashSet<>();
		int max = 0;
		for (AudioContentType audioContentType : this.list(Wrappers.<AudioContentType>lambdaQuery()
				.select(AudioContentType::getId, AudioContentType::getCode))) {
			String code = audioContentType.getCode();
			if (StringUtils.isBlank(code)) {
				continue;
			}
			codeSet.add(code);
			if (code.length() > 1 && code.charAt(0) == 'c') {
				String numberPart = code.substring(1);
				if (StringUtils.isNumeric(numberPart) && numberPart.length() <= 9) {
					int number = Integer.parseInt(numberPart);
					if (number > max) {
						max = number;
					}
				}
			}
		}
		int next = max + 1;
		String candidate = "c" + next;
		while (codeSet.contains(candidate)) {
			next++;
			candidate = "c" + next;
		}
		return candidate;
	}

	/**
	 * 失效缓存：处于事务中时延后到提交成功后失效（避免回滚后缓存已被清掉）；
	 * 无事务时立即失效。
	 */
	private void evictCacheAfterCommit() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					evictCache();
				}
			});
		} else {
			evictCache();
		}
	}

}
