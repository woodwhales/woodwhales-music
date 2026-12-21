package org.woodwhales.music.controller.param;

import cn.woodwhales.common.business.DataTool;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.StringUtils;
import org.woodwhales.music.enums.AudioContentTypeEnum;
import org.woodwhales.music.enums.LinkStatusEnum;
import org.woodwhales.music.model.MusicInfoLinkDetailVo;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * @author woodwhales on 2023-03-25 15:15
 */
@Data
public class MusicCreateOrUpdateRequestBody {

    private Long id;

    @NotBlank(message = "音乐名称不允许为空")
    private String musicName;

    @NotBlank(message = "作者不允许为空")
    private String artist;

    /**
     * 专辑名称：音乐频道必填（由 Service 层校验），其它频道（如有声小说的「集」）允许为空
     */
    private String album;

    private List<MusicInfoLinkDetailVo> linkList;

    private List<String> tagNameList;

    @Max(value = Integer.MAX_VALUE, message = "排序值不能过大")
    @Min(value = 0, message = "排序值不能小于0")
    private Integer sort = Integer.MAX_VALUE;

    /**
     * 内容类型（频道 code），空时归一为默认频道 music
     */
    private String contentType = AudioContentTypeEnum.DEFAULT_CODE;

    /**
     * 所属合集 id，可空（空 = 独立条目）
     */
    private Long collectionId;

    /**
     * 合集内序号，1 起；仅当 collectionId 非空时有意义
     */
    @Min(value = 1, message = "集序号不能小于1")
    private Integer episodeNo;

    /**
     * 时长（秒），可空
     */
    @Min(value = 0, message = "时长不能小于0")
    private Integer durationSeconds;

    public MusicCreateOrUpdateRequestBody trim() {
        this.musicName = StringUtils.trim(musicName);
        this.artist = StringUtils.trim(artist);
        this.album = StringUtils.trim(album);
        this.contentType = StringUtils.defaultIfBlank(StringUtils.trim(this.contentType),
                AudioContentTypeEnum.DEFAULT_CODE);
        // 独立条目（未归属合集）不保留集序号，避免脏数据影响首页组装
        if (Objects.isNull(this.collectionId)) {
            this.episodeNo = null;
        }
        if(CollectionUtils.isNotEmpty(this.tagNameList)) {
            this.tagNameList = DataTool.toList(this.tagNameList, StringUtils::trim);
        } else {
            this.tagNameList = Collections.emptyList();
        }
        return this;
    }

    public LinkStatusEnum checkLinkStatus() {
        if(CollectionUtils.isEmpty(this.linkList)) {
            return LinkStatusEnum.UN_LINKED;
        }

        LinkStatusEnum linkStatusEnum = LinkStatusEnum.UN_LINKED;
        for (MusicInfoLinkDetailVo detailVo : this.linkList) {
            Map<String, String> linkMap = detailVo.getLinkMap();
            if(MapUtils.isNotEmpty(linkMap)) {
                boolean allNotBlank = true;
                for (String linkUrl : linkMap.values()) {
                    if (StringUtils.isBlank(linkUrl)) {
                        allNotBlank = false;
                        break;
                    }
                }
                if(allNotBlank) {
                    linkStatusEnum = LinkStatusEnum.LINKED;
                    return linkStatusEnum;
                }
            }
        }
        return linkStatusEnum;
    }
}
