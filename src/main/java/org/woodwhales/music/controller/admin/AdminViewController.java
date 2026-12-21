package org.woodwhales.music.controller.admin;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.woodwhales.music.enums.MusicPlatformTypeEnum;
import org.woodwhales.music.exception.DataNotFoundException;
import org.woodwhales.music.model.MusicDetailInfo;
import org.woodwhales.music.service.audio.AudioCollectionService;
import org.woodwhales.music.service.audio.AudioContentTypeService;
import org.woodwhales.music.service.music.MusicStoreService;
import org.woodwhales.music.service.music.impl.MusicServiceImpl;
import org.woodwhales.music.service.sysConfig.SysConfigService;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * @projectName: woodwhales-music
 * @author: woodwhales
 * @date: 20.8.3 22:15
 * @description:
 */
@Slf4j
@CrossOrigin
@RequestMapping("/admin")
@Controller
public class AdminViewController {

    @Autowired
    private MusicServiceImpl musicService;

    @Autowired
    private MusicStoreService musicStoreService;

    @Autowired
    private AudioContentTypeService audioContentTypeService;

    @Autowired
    private AudioCollectionService audioCollectionService;

    @GetMapping("")
    public String index(Model model) {
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "redirect:admin/";
    }

    @GetMapping({"/"})
    public String home(Model model) {
        addContentTypes(model);
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/index";
    }

    @GetMapping({"/index"})
    public String home2(Model model) {
        addContentTypes(model);
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/index";
    }

    @GetMapping("/login")
    public String login(Model model) {
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/login";
    }

    @GetMapping("/404")
    public String notFound(Model model) {
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/404";
    }

    @GetMapping("/two-factor")
    public String twoFactor(Model model) throws IOException {
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/two-factor";
    }

    @GetMapping({"sysConfig"})
    public String sysConfig(Model model) {
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/sysConfig";
    }

    @GetMapping({"add"})
    public String add(@RequestParam(required = false) Long id, Model model) {
        List<MusicPlatformTypeEnum> musicPlatformTypes = Arrays.asList(MusicPlatformTypeEnum.values());
        model.addAttribute("musicPlatformTypes", musicPlatformTypes);
        model.addAttribute("musicStore", musicStoreService.getMusicStore());
        addAudioDicts(model);

        MusicDetailInfo musicDetailInfo = null;
        if(Objects.nonNull(id)) {
            musicDetailInfo = musicService.getMusicDetailInfoById(id);
        }
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        model.addAttribute("music", musicDetailInfo);
        return "admin2/add";
    }

    @GetMapping({"edit"})
    public String edit(@RequestParam Long id, Model model) {
        if(Objects.isNull(id)) {
            return "redirect:admin/";
        }
        model.addAttribute("musicStore", musicStoreService.getMusicStore());
        List<MusicPlatformTypeEnum> musicPlatformTypes = Arrays.asList(MusicPlatformTypeEnum.values());
        model.addAttribute("musicPlatformTypes", musicPlatformTypes);
        addAudioDicts(model);
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "add";
    }

    /**
     * 合集管理页：/admin/collection
     *
     * @param model 视图模型
     * @return admin2/collection 视图
     */
    @GetMapping({"collection"})
    public String collection(Model model) {
        addContentTypes(model);
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/collection";
    }

    @GetMapping({"export"})
    public String export(Model model) {
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/export";
    }

    /**
     * GET 视图路径下数据不存在（如浏览器直接访问 /admin/add?id=已删除的id）：
     * 回退到空的新增表单页，而不是把整页输出成 JSON。
     * 仅对本 controller 生效，优先于全局 ControllerExceptionHandler。
     */
    @ExceptionHandler(DataNotFoundException.class)
    public String handleNotFound(DataNotFoundException ex, Model model) {
        log.warn("GET 路径数据不存在，回退到空表单: {}", ex.getMessage());
        model.addAttribute("music", null);
        model.addAttribute("musicDeleted", true);
        model.addAttribute("musicPlatformTypes", Arrays.asList(MusicPlatformTypeEnum.values()));
        model.addAttribute("musicStore", musicStoreService.getMusicStore());
        addAudioDicts(model);
        SysConfigService.addMusicSiteWithoutRecordVisits(model);
        return "admin2/add";
    }

    /**
     * 音乐表单（新增 / 编辑 / 数据不存在回退）所需的音频下拉字典：
     * contentTypes —— 启用中的频道字典；collections —— 全部存活合集（前端按频道联动过滤）。
     * 三个入口都必须注入，否则回退到表单时下拉为空，模板取值会出问题。
     *
     * @param model 视图模型
     */
    private void addAudioDicts(Model model) {
        addContentTypes(model);
        model.addAttribute("collections", audioCollectionService.listAllEnabled());
    }

    /**
     * 频道字典（下拉选项）：让后台列表页的「内容类型」筛选、合集管理页、音乐表单共用同一份启用字典。
     *
     * @param model 视图模型
     */
    private void addContentTypes(Model model) {
        model.addAttribute("contentTypes", audioContentTypeService.listEnabled());
    }

}
