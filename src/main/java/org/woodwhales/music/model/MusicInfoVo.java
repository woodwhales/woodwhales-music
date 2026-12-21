package org.woodwhales.music.model;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.woodwhales.music.enums.MusicLinkTypeEnum;
import org.woodwhales.music.model.fun.MusicTypeAnnotation;

/**
 * 音乐对象
 * @author woodwhales
 */
@Data
@NoArgsConstructor
public class MusicInfoVo {

    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String title;

    private String artist;
    
    private String album;

    @MusicTypeAnnotation(musicLinkType = MusicLinkTypeEnum.COVER_LINK)
    private String coverUrl;
    @MusicTypeAnnotation(musicLinkType = MusicLinkTypeEnum.AUDIO_LINK)
    private String audioUrl;
    
    private String ogg;

    /**
     * 内容类型（频道 code，前端按它过滤）
     */
    private String contentType;

    /**
     * 所属合集 id，可空（null 表示独立条目）
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long collectionId;

    /**
     * 合集内序号，1 起；独立条目为 null。组装时对 null 值按排序位置兜底 1..N
     */
    private Integer episodeNo;

    /**
     * 时长（秒），可空；null 时前端不渲染时长
     */
    private Integer durationSeconds;

}
