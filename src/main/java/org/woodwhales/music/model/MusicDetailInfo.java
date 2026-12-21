package org.woodwhales.music.model;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;
import org.woodwhales.music.entity.TagInfo;

import java.util.List;

/**
 * @projectName: woodwhales-music
 * @author: woodwhales
 * @date: 20.8.9 21:40
 * @description:
 */
@Data
public class MusicDetailInfo {

    /**
     * 音乐表主键
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    /**
     * 音乐名称标题（音乐名称）
     */
    private String title;

    /**
     * 音乐链接集合
     */
    private List<MusicInfoLinkDetailVo> linkList;

    /**
     * 作者
     */
    private String artist;

    /**
     * 专辑
     */
    private String album;

    /**
     * 排序
     */
    private Integer sort;

    /**
     * 内容类型（频道 code）
     */
    private String contentType;

    /**
     * 所属合集 id，可空
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long collectionId;

    /**
     * 合集内序号，可空
     */
    private Integer episodeNo;

    /**
     * 时长（秒），可空
     */
    private Integer durationSeconds;

    /**
     * 标签集合
     */
    private List<TagInfo> tagList;

}
