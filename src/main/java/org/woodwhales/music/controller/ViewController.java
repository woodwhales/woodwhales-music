package org.woodwhales.music.controller;

import cn.woodwhales.common.model.vo.RespVO;
import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.MapUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.woodwhales.music.config.AppConfig;
import org.woodwhales.music.controller.index.ClickPlayParam;
import org.woodwhales.music.model.HomeAudioDataVo;
import org.woodwhales.music.service.SysConfigCacheService;
import org.woodwhales.music.service.music.impl.MusicServiceImpl;
import org.woodwhales.music.service.sysConfig.SysConfigService;
import org.woodwhales.music.service.sysConfig.fun.RebotsSysConfigDefault;

import java.util.Map;
import java.util.Objects;

/**
 * 视图控制器
 * @author woodwhales
 */
@Slf4j
@RequestMapping("/")
@Controller
public class ViewController {

	@Autowired
	private MusicServiceImpl musicService;

	@Autowired
	private SysConfigService sysConfigService;

	@Autowired
	private SysConfigCacheService sysConfigCacheService;

	@Autowired
	private AppConfig appConfig;

	@GetMapping({"", "index"})
	public String index(Model model) {
		// 首页一次性数据包（频道 + 独立条目 + 合集分组），由 Thymeleaf 内联 JSON 下发，不发 AJAX
		HomeAudioDataVo homeAudioData = musicService.listHomeAudioData();
		model.addAttribute("homeAudioData", homeAudioData);
		model.addAttribute("appVersion", appConfig.version);
		SysConfigService.addMusicSite(true, model);
		return "index";
	}

	@ResponseBody
	@PostMapping({"clickPlay"})
	public RespVO<Map<String, Object>> play(@RequestParam(value = "t") Long time,
											@Validated @RequestBody ClickPlayParam param) {
		if(!Objects.equals(time, param.getTime())) {
			// TODO go to black list
			return RespVO.errorWithErrorMsg("非法请求");
		}
		Map<String, Object> result = sysConfigService.recordPlay();
		return RespVO.success(result);
	}

	@ResponseBody
	@GetMapping(value = {"robots.txt"}, produces = "text/plain;charset=UTF-8")
	public String robots() {
		JSONObject jsonObject = sysConfigCacheService.get(RebotsSysConfigDefault.KEY);
		return MapUtils.getString(jsonObject, "robots");
	}
}
