package org.woodwhales.music.controller.param;

import cn.woodwhales.common.model.param.PageQueryParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.Objects;

/**
 * @projectName: woodwhales-music
 * @author: woodwhales
 * @date: 20.8.9 18:06
 * @description:
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class PageMusicQueryRequestParam extends PageQueryParam {

    private String searchInfo;

    /**
     * 内容类型（频道 code）过滤，可空；为空查全部频道，取值不在启用字典中时查空结果（不报错）
     */
    private String contentType;

    private OrderBy orderBy;

    @Data
    public static class OrderBy {
        private String order;
        private String prop;
    }

    public boolean emptyOrderBy() {
        return Objects.isNull(this.orderBy) || (Objects.isNull(this.orderBy.order) &&
                Objects.isNull(this.orderBy.prop));
    }

}
