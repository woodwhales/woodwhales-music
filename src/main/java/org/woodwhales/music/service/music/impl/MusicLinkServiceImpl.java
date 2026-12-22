package org.woodwhales.music.service.music.impl;

import cn.woodwhales.common.business.DataTool;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.woodwhales.music.config.AppConfig;
import org.woodwhales.music.entity.MusicInfo;
import org.woodwhales.music.entity.MusicInfoLink;
import org.woodwhales.music.enums.MusicLinkSourceEnum;
import org.woodwhales.music.enums.MusicLinkTypeEnum;
import org.woodwhales.music.enums.StatusEnum;
import org.woodwhales.music.mapper.MusicInfoLinkMapper;
import org.woodwhales.music.model.MusicInfoLinkDetailVo;

import java.util.*;

/**
 * @author woodwhales on 2023-03-28 11:50
 */
@Slf4j
@Primary
@Service
@Transactional(rollbackFor = Exception.class)
public class MusicLinkServiceImpl extends ServiceImpl<MusicInfoLinkMapper, MusicInfoLink> {

    @Autowired
    private AppConfig appConfig;

    public List<MusicInfoLink> getLinkInfoListByMusicId(Long musicId) {
        return this.list(Wrappers.<MusicInfoLink>lambdaQuery()
                .eq(MusicInfoLink::getMusicId, musicId));
    }

    public List<MusicInfoLink> getLinkInfoListByMusicIds(List<Long> musicIdList) {
        if(CollectionUtils.isEmpty(musicIdList)) {
            return Collections.emptyList();
        }
        return this.list(Wrappers.<MusicInfoLink>lambdaQuery()
                .eq(MusicInfoLink::getLinkSource, appConfig.getMusicLinkSourceEnum().getCode())
                .in(MusicInfoLink::getMusicId, musicIdList));
    }

    public List<MusicInfoLinkDetailVo> getLinkDetailVoListByMusicId(Long musicId) {
        List<MusicInfoLink> list = this.list(Wrappers.<MusicInfoLink>lambdaQuery()
                .eq(MusicInfoLink::getMusicId, musicId));
        List<MusicInfoLinkDetailVo> result = new ArrayList<>();
        Map<Integer, List<MusicInfoLink>> mapping = DataTool.groupingBy(list, MusicInfoLink::getLinkSource);
        for (MusicLinkSourceEnum musicLinkSourceEnum : MusicLinkSourceEnum.values()) {
            List<MusicInfoLink> musicInfoLinkList = mapping.get(musicLinkSourceEnum.getCode());
            MusicInfoLinkDetailVo detailVo = new MusicInfoLinkDetailVo();
            detailVo.setLinkSource(musicLinkSourceEnum.getCode());
            detailVo.setLinkSourceName(musicLinkSourceEnum.getDesc());
            detailVo.setLinkMap(MusicLinkTypeEnum.buildLinkMap(musicInfoLinkList));
            result.add(detailVo);
        }
        return result;
    }

    /**
     * 只写入/更新「音频链接」（link_type=AUDIO_LINK、link_source=当前配置来源），
     * 供后台合集详情页逐行维护音频链接使用，绝不会影响封面 link。
     * <p>
     * 注意：不走 {@link #createOrUpdate(MusicInfo, List)}，因为该方法在入参为空列表时
     * 会删除该 musicId 下全部链接（含封面），不适合这里「只改音频链接」的场景。
     *
     * @param musicId  音频 id
     * @param audioUrl 音频链接（trim 后非空才写入）
     */
    public void saveOrUpdateAudioLink(Long musicId, String audioUrl) {
        if (Objects.isNull(musicId) || StringUtils.isBlank(audioUrl)) {
            return;
        }
        Integer linkSource = appConfig.getMusicLinkSourceEnum().getCode();
        MusicInfoLink audioLink = this.getOne(Wrappers.<MusicInfoLink>lambdaQuery()
                .eq(MusicInfoLink::getMusicId, musicId)
                .eq(MusicInfoLink::getLinkSource, linkSource)
                .eq(MusicInfoLink::getLinkType, MusicLinkTypeEnum.AUDIO_LINK.getCode()), false);
        Date now = new Date();
        if (Objects.isNull(audioLink)) {
            audioLink = new MusicInfoLink();
            audioLink.setMusicId(musicId);
            audioLink.setLinkSource(linkSource);
            audioLink.setLinkType(MusicLinkTypeEnum.AUDIO_LINK.getCode());
            audioLink.setStatus(StatusEnum.DEFAULT.code);
            audioLink.setGmtCreated(now);
        }
        audioLink.setLinkUrl(StringUtils.trim(audioUrl));
        audioLink.setGmtModified(now);
        this.saveOrUpdate(audioLink);
    }

    /**
     * 只删除「音频链接」（link_type=AUDIO_LINK、link_source=当前配置来源），封面 link 保留。
     *
     * @param musicId 音频 id
     */
    public void removeAudioLink(Long musicId) {
        if (Objects.isNull(musicId)) {
            return;
        }
        this.remove(Wrappers.<MusicInfoLink>lambdaQuery()
                .eq(MusicInfoLink::getMusicId, musicId)
                .eq(MusicInfoLink::getLinkSource, appConfig.getMusicLinkSourceEnum().getCode())
                .eq(MusicInfoLink::getLinkType, MusicLinkTypeEnum.AUDIO_LINK.getCode()));
    }

    public void createOrUpdate(MusicInfo music, List<MusicInfoLinkDetailVo> linkList) {
        List<MusicInfoLink> musicInfoLinkList = this.list(Wrappers.<MusicInfoLink>lambdaQuery()
                .eq(MusicInfoLink::getMusicId, music.getId()));
        if(CollectionUtils.isEmpty(linkList) && CollectionUtils.isNotEmpty(musicInfoLinkList)) {
            this.removeByIds(DataTool.toList(musicInfoLinkList, MusicInfoLink::getId));
            return;
        }

        Date now = new Date();
        Map<String, MusicInfoLink> mapping = DataTool.toMap(musicInfoLinkList, musicLink ->
                musicLink.getLinkSource() + "_" + MusicLinkTypeEnum.ofCode(musicLink.getLinkType()).name());
        List<MusicInfoLink> willSaveOrUpdateList = new ArrayList<>();

        // 判空保护：请求体未传 linkList（且库中也没有既有链接，上面不会提前 return）时 linkList 为 null，
        // 直接遍历会 NPE -> 500；这里与上面的 CollectionUtils.isEmpty 判空保持同一风格
        if(CollectionUtils.isNotEmpty(linkList)) {
            for (MusicInfoLinkDetailVo detailVo : linkList) {
                Integer linkSource = detailVo.getLinkSource();
                Map<String, String> linkMap = detailVo.getLinkMap();
                if(Objects.isNull(linkMap)) {
                    continue;
                }
                linkMap.entrySet().stream().forEach(entry -> {
                    String linkTypeEnumName = entry.getKey();
                    String linkUrl = entry.getValue();
                    String key = linkSource + "_" + linkTypeEnumName;
                    MusicInfoLink musicInfoLink = mapping.get(key);
                    if(Objects.isNull(musicInfoLink)) {
                        musicInfoLink = new MusicInfoLink();
                        musicInfoLink.setMusicId(music.getId());
                        musicInfoLink.setLinkType(MusicLinkTypeEnum.getMusicLinkTypeEnum(linkTypeEnumName).getCode());
                        musicInfoLink.setLinkSource(linkSource);
                        musicInfoLink.setGmtCreated(now);
                    }
                    musicInfoLink.setGmtModified(now);
                    musicInfoLink.setLinkUrl(linkUrl);
                    willSaveOrUpdateList.add(musicInfoLink);
                });
            }
        }

        // 空集合不调用 saveOrUpdateBatch（批量执行无意义）
        if(CollectionUtils.isNotEmpty(willSaveOrUpdateList)) {
            this.saveOrUpdateBatch(willSaveOrUpdateList);
        }
    }
}
