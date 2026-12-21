package org.woodwhales.music.entity;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.baomidou.mybatisplus.annotation.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.io.Serializable;

/**
 * 音乐表
 *
 * @author woodwhales
 */
@TableName(value= "music_info")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
public class MusicInfo implements Serializable {
    
    private static final long serialVersionUID = 1L;

    /**
     * 音乐表主键
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    /**
     * 音乐名称标题（音乐名称）
     */
    @TableField(value = "title")
    private String title;

    /**
     * 作者
     */
    @TableField(value = "artist")
    private String artist;

    /**
     * 专辑
     */
    @TableField(value = "album")
    private String album;

    /**
     * 排序
     */
    @TableField(value = "sort")
    private Integer sort;

    /**
     * 是否删除，0-已启用，1-已停用，2-已删除
     */
    @TableLogic(delval = "2")
    @TableField(value = "status")
    private Byte status;

    /**
     * 链接填充状态：0-未填充链接，1-已填充链接
     */
    @TableField(value = "link_status")
    private Integer linkStatus;

    /**
     * 内容类型，对应 audio_content_type.code；存量数据统一回填为 music
     */
    @TableField(value = "content_type")
    private String contentType;

    /**
     * 所属合集 id（audio_collection.id）；null 表示独立条目（首页「单曲」区）
     */
    @TableField(value = "collection_id")
    private Long collectionId;

    /**
     * 合集内序号，1 起；仅 collectionId 非空时有意义
     */
    @TableField(value = "episode_no")
    private Integer episodeNo;

    /**
     * 时长（秒）；null 表示未知，前端不展示时长
     */
    @TableField(value = "duration_seconds")
    private Integer durationSeconds;

    /**
     * 创建时间
     */
    @TableField(value = "gmt_created")
    private java.util.Date gmtCreated;

    /**
     * 更新时间
     */
    @TableField(value = "gmt_modified")
    private java.util.Date gmtModified;

}