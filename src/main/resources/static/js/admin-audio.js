/**
 * 后台多音频管理页（admin2/index.html、admin2/collection-detail.html）公共脚本：
 * 内联单色 SVG 图标集合 + 通用工具函数，口径与 UI 基准
 * doc/plan/prototype-admin-multi-audio-v1.html（v1.1）保持一致：
 *  - 首字色块：去掉书名号/引号等前缀后取首字符；色相 = djb2 哈希 % 360；hsl(hue, 26%, 31%)
 *  - 时长展示：秒 → mm:ss，空值 → `--`；解析支持 `mm:ss` 与纯数字（秒）
 */
(function (window) {
    'use strict';

    /**
     * 图标集合（全部为 currentColor 单色内联 SVG，无外链资源）
     */
    var IC = {
        plus: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><path d="M8 3v10M3 8h10"/></svg>',
        edit: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M11.2 2.4l2.4 2.4-7.5 7.5-3 .6.6-3z"/><path d="M9.5 4.1l2.4 2.4"/></svg>',
        trash: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2.5 4.5h11M6 4.5V3h4v1.5M4 4.5l.6 8.5h6.8l.6-8.5M6.5 7v4M9.5 7v4"/></svg>',
        download: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M8 2.5v7.5M5 7.5l3 3 3-3M3 13h10"/></svg>',
        search: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" aria-hidden="true"><circle cx="7" cy="7" r="4.2"/><path d="M10.2 10.2l3.3 3.3"/></svg>',
        refresh: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M13 8a5 5 0 1 1-1.6-3.6"/><path d="M13 2.6v2.9h-2.9"/></svg>',
        headset: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 9V8a5 5 0 0 1 10 0v1"/><rect x="2.2" y="8.6" width="2.6" height="4.4" rx="1"/><rect x="11.2" y="8.6" width="2.6" height="4.4" rx="1"/></svg>',
        lock: '<svg viewBox="0 0 16 16" width="11" height="11" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3.2" y="7" width="9.6" height="6.5" rx="1.2"/><path d="M5.3 7V5.2a2.7 2.7 0 0 1 5.4 0V7"/></svg>',
        more: '<svg viewBox="0 0 16 16" width="12" height="12" fill="currentColor" aria-hidden="true"><circle cx="3.5" cy="8" r="1.3"/><circle cx="8" cy="8" r="1.3"/><circle cx="12.5" cy="8" r="1.3"/></svg>',
        up: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M8 12.6V3.6M4 7.4l4-4 4 4"/></svg>',
        down: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M8 3.4v9M4 8.6l4 4 4-4"/></svg>',
        caret: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3.5 6l4.5 4.5L12.5 6"/></svg>',
        close: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" aria-hidden="true"><path d="M3.6 3.6l8.8 8.8M12.4 3.6l-8.8 8.8"/></svg>',
        back: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9.6 3L4.6 8l5 5"/></svg>',
        folder: '<svg viewBox="0 0 16 16" width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 4.2a1 1 0 0 1 1-1h3l1.4 1.6H13a1 1 0 0 1 1 1v6a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1z"/></svg>',
        warn: '<svg viewBox="0 0 16 16" width="15" height="15" fill="currentColor" aria-hidden="true"><path d="M8.9 2.2a1 1 0 0 0-1.8 0L1.2 13a1 1 0 0 0 .9 1.5h11.8a1 1 0 0 0 .9-1.5L8.9 2.2zM7.2 6.2h1.6v4.4H7.2V6.2zm.8 5.5a.9.9 0 1 1 0 1.8.9.9 0 0 1 0-1.8z"/></svg>',
        warnSm: '<svg viewBox="0 0 16 16" width="13" height="13" fill="currentColor" aria-hidden="true"><path d="M8.9 2.2a1 1 0 0 0-1.8 0L1.2 13a1 1 0 0 0 .9 1.5h11.8a1 1 0 0 0 .9-1.5L8.9 2.2zM7.2 6.2h1.6v4.4H7.2V6.2zm.8 5.5a.9.9 0 1 1 0 1.8.9.9 0 0 1 0-1.8z"/></svg>',
        empty: '<svg viewBox="0 0 64 48" width="64" height="48" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 30l5-17h30l5 17"/><path d="M8 30h14l3 6h14l3-6h14v10a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2z"/><path d="M24 20h16M28 25h8"/></svg>'
    };

    /**
     * 色相：djb2 哈希取模 360（与前台首页首字色块同口径）
     *
     * @param {string} title 标题
     * @returns {number} 0~359 的色相
     */
    function titleHue(title) {
        var h = 5381;
        var s = String(title == null ? '' : title);
        for (var i = 0; i < s.length; i++) {
            h = (((h << 5) + h) + s.charCodeAt(i)) >>> 0;
        }
        return h % 360;
    }

    /**
     * 首字：去掉书名号/引号/空白/连接符后取第一个字符
     *
     * @param {string} title 标题
     * @returns {string} 首字（空标题回退「音」）
     */
    function firstChar(title) {
        var s = String(title == null ? '' : title).replace(/^[\s《》「」『』【】"'“”‘’·\-—_]+/, '').trim();
        return s ? s.charAt(0) : '音';
    }

    /**
     * 首字色块的内联样式
     *
     * @param {string} title 标题
     * @returns {string} style 字符串
     */
    function swStyle(title) {
        return 'background:hsl(' + titleHue(title) + ',26%,31%)';
    }

    function pad2(n) {
        return n < 10 ? '0' + n : '' + n;
    }

    /**
     * 秒 → mm:ss；空值 / 非法值 → `--`
     *
     * @param {*} sec 秒数
     * @returns {string} mm:ss 或 `--`
     */
    function fmtDur(sec) {
        if (sec === null || sec === undefined || sec === '' || isNaN(sec)) {
            return '--';
        }
        var total = Math.max(0, Math.round(Number(sec)));
        return pad2(Math.floor(total / 60)) + ':' + pad2(total % 60);
    }

    /**
     * 解析时长：空 → null；支持 `mm:ss`（如 03:20）与纯数字（秒，最多 5 位）
     *
     * @param {*} raw 原始文本
     * @returns {{ok: boolean, val: (number|null)}} 解析结果
     */
    function parseDur(raw) {
        var s = String(raw == null ? '' : raw).trim();
        if (s === '') {
            return { ok: true, val: null };
        }
        var matched = /^(\d{1,3}):([0-5]?\d)$/.exec(s);
        if (matched) {
            return { ok: true, val: Number(matched[1]) * 60 + Number(matched[2]) };
        }
        if (/^\d{1,5}$/.test(s)) {
            return { ok: true, val: Number(s) };
        }
        return { ok: false, val: null };
    }

    /**
     * 从链接/文件名取文件名（含扩展名，去路径）
     *
     * @param {string} url 音频链接
     * @returns {string} 文件名，空链接返回空串
     */
    function fileName(url) {
        var s = String(url == null ? '' : url).trim();
        if (!s) {
            return '';
        }
        return s.split(/[\\/]/).pop();
    }

    window.AdminAudio = {
        IC: IC,
        titleHue: titleHue,
        firstChar: firstChar,
        swStyle: swStyle,
        fmtDur: fmtDur,
        parseDur: parseDur,
        fileName: fileName
    };
})(window);
