package org.woodwhales.music.service.audio;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.woodwhales.music.entity.AudioContentType;
import org.woodwhales.music.mapper.AudioContentTypeMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 音频内容类型（首页频道）字典服务。
 * <p>
 * 字典只有个位数行，使用 volatile 内存缓存避免首页每次请求多打一次 SQL；
 * 字典变更（P1 后台字典管理页）后调用 {@link #evictCache()} 失效即可。
 *
 * @author woodwhales
 */
@Slf4j
@Service
public class AudioContentTypeService extends ServiceImpl<AudioContentTypeMapper, AudioContentType> {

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

}
