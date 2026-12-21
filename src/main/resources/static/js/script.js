/* ==========================================================================
   woodwhales-music 首页脚本：多音频（频道 Tab / 合集分组）+ 可重置播放列表的播放器
   --------------------------------------------------------------------------
   数据契约（后端 HomeAudioDataVo，Thymeleaf 内联 JSON 下发，不发 AJAX）：
     {
       channels:    [{code, name, episodeUnit, collectionUnit, sort}],
       tracks:      [MusicInfoVo]                      // 独立条目（collection_id 为空或孤儿集）
       collections: [{id, contentType, title, coverUrl, episodeCount, episodes: [MusicInfoVo]}]
     }
     MusicInfoVo: {id, title, artist, album, coverUrl, audioUrl, ogg,
                   contentType, collectionId, episodeNo, durationSeconds}
   ========================================================================== */

var showFriendly = function(friendlyInfos) {
	if(friendlyInfos && friendlyInfos.length > 0) {
		let friendly = document.getElementById("friendly");
		let str = ''
		friendlyInfos.forEach(data => {
			str += '<a class="friendlyLink" href="' + data.url + '" target="_blank">' + data.name + '</a>';
		})
		friendly.innerHTML = str
	}
}

var clickPlayer = (id) => {
	fetch('./clickPlay?t=' + new Date().getTime(), {
		method: 'POST',
		headers: {
			'Content-Type': 'application/json'
		},
		body: JSON.stringify({
			time: new Date().getTime(),
			id: id
		})
	})
	.then(response => response.json())
	.then(data => {
		if (data.code === 0) {
			data.data.visits.count;
			data.data.clicks.count;
			let siteStatistics = document.getElementById("siteStatistics");
			let str = `访问人次：${data.data.visits.count}，点击人次：${data.data.clicks.count}`
			siteStatistics.innerHTML = str
		}
	})
	.catch(error => console.error('Error:', error));
}

/* ==========================================================================
   1. 通用小工具（播放器与首页渲染共用，避免两处各写一份）
   ========================================================================== */

/* 两位补零：1 -> "01" */
var haPad2 = function(num) {
	var n = parseInt(num, 10);
	if (isNaN(n) || n < 0) { n = 0; }
	return n < 10 ? '0' + n : '' + n;
};

/* 秒 -> mm:ss（时长统一在前端格式化；null/非法值由调用方决定是否渲染） */
var haFmtTime = function(seconds) {
	var sec = Math.floor(Number(seconds));
	if (!isFinite(sec) || sec < 0) { return '0:00'; }
	return Math.floor(sec / 60) + ':' + haPad2(sec % 60);
};

/* 首字色块取字：去掉书名号后的首字符 */
var haFirstChar = function(title) {
	var text = String(title === null || title === undefined ? '' : title).replace(/[《》]/g, '');
	return text.charAt(0) || '♪';
};

/* 首字色块取色：hue = 简单哈希(title) % 360 */
var haHue = function(title) {
	var text = String(title === null || title === undefined ? '' : title);
	var hash = 0;
	for (var i = 0; i < text.length; i++) {
		hash = (hash * 31 + text.charCodeAt(i)) % 360;
	}
	return (hash + 360) % 360;
};

/* 封面占位：低调纯色块（低饱和、低明度），不是强调色 */
var haCoverColor = function(title) {
	return 'hsl(' + haHue(title) + ', 26%, 31%)';
};

/* HTML 转义：标题/链接来自数据库，渲染前统一转义 */
var haEscapeHtml = function(value) {
	return String(value === null || value === undefined ? '' : value)
		.replace(/&/g, '&amp;')
		.replace(/</g, '&lt;')
		.replace(/>/g, '&gt;')
		.replace(/"/g, '&quot;')
		.replace(/'/g, '&#39;');
};

/* 列表行 / 合集头的小封面：有 coverUrl 用 <img>，无值才用首字色块 */
var haCoverBlockHtml = function(title, coverUrl) {
	if (coverUrl) {
		return '<span class="qcover"><img src="' + haEscapeHtml(coverUrl) + '" alt=""></span>';
	}
	return '<span class="qcover" style="background:' + haCoverColor(title) + '">' + haEscapeHtml(haFirstChar(title)) + '</span>';
};

/* ==========================================================================
   2. AudioPlayer：可重置播放列表的播放器模块
      - 播放列表从「一次性闭包局部变量」提升为模块内可变状态，可整体替换
      - 保留既有行为：localStorage.repeat/shuffle/volume、clickPlayer 播放计数上报
        （挂在 audio 的 play 事件上）、jQuery UI slider 进度/音量、ended 循环、shuffle
   ========================================================================== */
var AudioPlayer = (function ($) {
	'use strict';

	var NOTE_SVG = '<svg viewBox="0 0 16 16" fill="currentColor" aria-hidden="true"><ellipse cx="4.4" cy="12.2" rx="3.1" ry="2.4" transform="rotate(-20 4.4 12.2)"/><path d="M6.4 12.1V2.2c2.4.6 4.4 2 5 4.4-1-1-2.4-1.5-3.7-1.4v6.9z"/></svg>';

	var DEFAULT_TITLE = 'woodwhales-music';
	var DEFAULT_ARTIST = '点击列表中的条目开始播放';
	var DEFAULT_ALBUM = '音乐 · 有声小说 · 电影音频';
	var REPEAT_NAMES = ['顺序播放', '单曲循环', '列表循环'];

	/* ---------- 模块状态 ---------- */
	var playlist = [];        // 当前播放序列（轨道对象数组）
	var currentTrack = 0;     // 当前下标
	var audio = null;         // 当前 audio 元素
	var timeout = null;       // 进度轮询定时器
	var isPlaying = false;
	var playingId = null;     // 正在播放的条目 id（字符串，即 music_info.id）
	var repeat = 0;           // 0 顺序 / 1 单曲 / 2 列表
	var shuffle = false;
	var volume = 0.5;
	var muted = false;
	var inited = false;

	function el(id) { return document.getElementById(id); }

	/* ---------- 进度 / 音量 UI ---------- */
	function audioDuration() {
		if (audio && isFinite(audio.duration) && audio.duration > 0) { return audio.duration; }
		return 0;
	}

	function setProgress(value) {
		var duration = audioDuration();
		var ratio = duration > 0 ? (value / duration) * 100 : 0;
		ratio = Math.max(0, Math.min(100, ratio));
		$('#pTimer').text(haFmtTime(value) + ' / ' + (duration > 0 ? haFmtTime(duration) : '0:00'));
		$('#progPace').css('width', ratio + '%');
		$('#progThumb').css('left', ratio + '%');
		$('#progSlider').attr('aria-valuenow', Math.round(ratio));
	}

	function updateProgress() {
		if (audio) { setProgress(audio.currentTime); }
	}

	/* 已缓冲进度（旧站 .loaded 行为保留） */
	function updateLoaded() {
		var endVal = this.seekable && this.seekable.length ? this.seekable.end(0) : 0;
		$('.progress .loaded').css('width', (100 / (this.duration || 1)) * endVal + '%');
	}

	function setVolumeUi() {
		var value = muted ? 0 : volume;
		$('#volPace').css('width', value * 100 + '%');
		$('#volThumb').css('left', value * 100 + '%');
		$('#volSlider').attr('aria-valuenow', Math.round(value * 100));
		$('.mute').toggleClass('enable', !!(muted || volume === 0));
	}

	function applyVolume() {
		if (audio) { audio.volume = muted ? 0 : volume; }
	}

	function setVolume(value) {
		volume = Math.max(0, Math.min(1, Number(value)));
		if (isNaN(volume)) { volume = 0.5; }
		localStorage.volume = volume;
		applyVolume();
		setVolumeUi();
	}

	/* ---------- 封面 / 曲目信息 ---------- */
	function renderCover(item) {
		var $cover = $('#pCover');
		if (item && item.coverUrl) {
			$cover.css('background', 'rgba(0, 0, 0, 0.5)')
				.html('<img src="' + haEscapeHtml(item.coverUrl) + '" alt="">');
		} else if (item) {
			$cover.css('background', haCoverColor(item.title))
				.html('<span class="ph">' + haEscapeHtml(haFirstChar(item.title)) + '</span>');
		} else {
			$cover.css('background', 'rgba(0, 0, 0, 0.5)')
				.html('<span class="ph">' + NOTE_SVG + '</span>');
		}
	}

	function resetUi() {
		renderCover(null);
		$('#pTitle').text(DEFAULT_TITLE);
		$('#pArtist').text(DEFAULT_ARTIST);
		$('#pAlbum').text(DEFAULT_ALBUM);
		setProgress(0);
	}

	/* 正在播放标记：用 data-track-id 定位，不用 .eq(i) 下标（切列表后下标会错位） */
	function markPlaying() {
		$('#playlist li.playing').removeClass('playing');
		if (playingId === null) { return; }
		$('#playlist [data-track-id]').each(function () {
			if (this.getAttribute('data-track-id') === playingId) {
				$(this).addClass('playing');
			}
		});
	}

	/* ---------- 播放控制 ---------- */
	function play() {
		if (!audio) { return; }
		var promise = audio.play();
		if (promise && typeof promise.catch === 'function') {
			promise.catch(function (error) { console.warn('播放失败：', error); });
		}
		$('.playback').addClass('playing');
		clearInterval(timeout);
		timeout = setInterval(updateProgress, 500);
		isPlaying = true;
	}

	function pause() {
		if (audio) { audio.pause(); }
		$('.playback').removeClass('playing');
		clearTimeout(timeout);
		clearInterval(timeout);
		timeout = null;
		isPlaying = false;
	}

	function loadTrack(index) {
		var item = playlist[index];
		if (!item) { return; }
		currentTrack = index;
		playingId = String(item.id);

		$('audio').remove();
		var sources = '<source src="' + haEscapeHtml(item.audioUrl) + '">';
		if (item.ogg) {
			sources += '<source src="' + haEscapeHtml(item.ogg) + '">';
		}
		var newAudio = $('<audio>').html(sources).appendTo('#player');
		audio = newAudio[0];
		audio.volume = muted ? 0 : volume;
		audio.addEventListener('progress', updateLoaded, false);
		audio.addEventListener('durationchange', updateLoaded, false);
		audio.addEventListener('ended', ended, false);
		// 播放计数上报：track.id 即 music_info.id（Shared Knowledge #12）
		audio.addEventListener('play', function () { clickPlayer(item.id); });

		renderCover(item);
		$('#pTitle').text(item.title || DEFAULT_TITLE);
		$('#pArtist').text(item.artist || '');
		$('#pAlbum').text(item.album || '');
		setProgress(0);
		markPlaying();
	}

	function switchTrack(index, forcePlay) {
		if (!playlist.length) { return; }
		var next;
		if (index < 0) {
			next = playlist.length - 1;
		} else if (index >= playlist.length) {
			next = 0;
		} else {
			next = index;
		}
		loadTrack(next);
		if (isPlaying || forcePlay === true) { play(); }
	}

	function shufflePlay() {
		if (!playlist.length) { return; }
		var last = currentTrack;
		var next = Math.floor(Math.random() * playlist.length);
		if (playlist.length > 1 && next === last) {
			next = (next + 1) % playlist.length;
		}
		switchTrack(next, playingId === null);
	}

	/* 上一首 / 下一首：只在当前播放序列内循环 */
	function stepTrack(dir) {
		if (!playlist.length) { return; }
		if (shuffle) { shufflePlay(); return; }
		if (playingId === null) {
			switchTrack(dir > 0 ? 0 : playlist.length - 1, true);
			return;
		}
		switchTrack(currentTrack + dir);
	}

	/* 一首播完：沿用旧实现的连续播放语义（repeat=1 单曲，shuffle 随机，其余顺延到下一首） */
	function ended() {
		pause();
		if (audio) { audio.currentTime = 0; }
		if (repeat === 1) {
			play();
			return;
		}
		isPlaying = true;
		if (shuffle) { shufflePlay(); return; }
		if (repeat === 2) { switchTrack(currentTrack + 1); return; }
		if (currentTrack < playlist.length) { switchTrack(currentTrack + 1); }
	}

	function togglePlay() {
		// 尚未选择条目：播放当前序列第一条
		if (playingId === null || !audio) {
			if (playlist.length) { switchTrack(0, true); }
			return;
		}
		if (isPlaying) { pause(); } else { play(); }
	}

	/* 点击列表行：再点正在播放的条目 = 播放 / 暂停 */
	function toggleById(id) {
		var sid = String(id);
		var index = -1;
		for (var i = 0; i < playlist.length; i++) {
			if (String(playlist[i].id) === sid) { index = i; break; }
		}
		if (index < 0) { return false; }
		if (playingId === sid) {
			if (isPlaying) { pause(); } else { play(); }
			return true;
		}
		loadTrack(index);
		play();
		return true;
	}

	/* 清空正在播放状态（新序列里没有当前播放项时调用） */
	function clearPlaying() {
		pause();
		$('audio').remove();
		audio = null;
		playingId = null;
		currentTrack = 0;
		resetUi();
		markPlaying();
	}

	/**
	 * 重置播放序列（切 Tab 时调用）。
	 * 当前播放项若仍在新的序列内则保留播放状态（只更新下标），否则清空正在播放状态。
	 *
	 * @param tracks  轨道对象数组，需含 id / audioUrl
	 * @param options {autoplay: boolean}，默认不自动播放
	 */
	function loadList(tracks, options) {
		var opts = options || {};
		var autoplay = opts.autoplay === true;
		playlist = (tracks || []).slice();

		var index = -1;
		if (playingId !== null) {
			for (var i = 0; i < playlist.length; i++) {
				if (String(playlist[i].id) === playingId) { index = i; break; }
			}
		}
		if (index >= 0) {
			currentTrack = index;
			if (autoplay) { play(); }
		} else {
			clearPlaying();
			if (autoplay && playlist.length) { switchTrack(0, true); }
		}
		markPlaying();
	}

	/* ---------- 循环 / 随机 ---------- */
	function syncRepeatButton() {
		var $btn = $('#btnRepeat');
		$btn.toggleClass('once', repeat === 1).toggleClass('all', repeat === 2);
		$btn.attr('title', '循环模式：' + REPEAT_NAMES[repeat]);
		$btn.attr('aria-label', '循环模式：' + REPEAT_NAMES[repeat]);
	}

	function cycleRepeat() {
		repeat = (repeat + 1) % 3;
		localStorage.repeat = repeat;
		syncRepeatButton();
	}

	function syncShuffleButton() {
		var $btn = $('#btnShuffle');
		$btn.toggleClass('enable', shuffle);
		$btn.attr('title', '随机播放：' + (shuffle ? '开' : '关'));
		$btn.attr('aria-label', '随机播放：' + (shuffle ? '开' : '关'));
	}

	function toggleShuffle() {
		shuffle = !shuffle;
		localStorage.shuffle = shuffle ? 'true' : 'false';
		syncShuffleButton();
	}

	function initState() {
		var storedRepeat = parseInt(localStorage.repeat, 10);
		repeat = (storedRepeat === 1 || storedRepeat === 2) ? storedRepeat : 0;
		shuffle = localStorage.shuffle === 'true';
		var storedVolume = parseFloat(localStorage.volume);
		volume = isNaN(storedVolume) ? 0.5 : Math.max(0, Math.min(1, storedVolume));
	}

	/* ---------- 初始化（幂等，只执行一次） ---------- */
	function init() {
		if (inited) { return; }
		inited = true;
		initState();

		// 进度条：拖动时预览时间，松手后跳转（旧站行为保留）
		$('#progSlider').slider({
			step: 0.1,
			slide: function (event, ui) {
				$(this).addClass('enable');
				setProgress((audioDuration() * ui.value) / 100);
				clearInterval(timeout);
				timeout = null;
			},
			stop: function (event, ui) {
				if (audio && audioDuration() > 0) {
					audio.currentTime = (audioDuration() * ui.value) / 100;
				}
				$(this).removeClass('enable');
				clearInterval(timeout);
				timeout = setInterval(updateProgress, 500);
			}
		});

		// 音量条
		$('#volSlider').slider({
			max: 1,
			min: 0,
			step: 0.01,
			value: volume,
			slide: function (event, ui) {
				$(this).addClass('enable');
				muted = false;
				setVolume(ui.value);
			},
			stop: function () {
				$(this).removeClass('enable');
			}
		});
		$('#volPace').css('width', volume * 100 + '%');
		$('#volThumb').css('left', volume * 100 + '%');

		$('#btnPlay').on('click', togglePlay);
		$('#btnPrev').on('click', function () { stepTrack(-1); });
		$('#btnNext').on('click', function () { stepTrack(1); });
		$('#btnMute').on('click', function () {
			if (muted) {
				muted = false;
				if (volume === 0) { volume = 0.5; }
				localStorage.volume = volume;
			} else {
				muted = true;
			}
			applyVolume();
			setVolumeUi();
		});
		$('#btnRepeat').on('click', cycleRepeat);
		$('#btnShuffle').on('click', toggleShuffle);

		syncRepeatButton();
		syncShuffleButton();
		setVolumeUi();
		resetUi();
	}

	return {
		init: init,
		loadList: loadList,
		toggleById: toggleById,
		markPlaying: markPlaying,
		getPlayingId: function () { return playingId; },
		isPlaying: function () { return isPlaying; }
	};
})(jQuery);

/* ==========================================================================
   3. HomeAudio：频道 Tab + 单曲区 + 合集分组（折叠）渲染
      - 切 Tab 只在前端过滤，零请求零延迟
      - 列表交互全部走 #playlist 上的事件委托
   ========================================================================== */
var HomeAudio = (function ($) {
	'use strict';

	var ARROW_SVG = '<svg width="9" height="9" viewBox="0 0 9 9" fill="currentColor" aria-hidden="true"><path d="M2.2 1.1l4.4 3.4-4.4 3.4z"/></svg>';
	var DEFAULT_EPISODE_UNIT = '集';
	var DEFAULT_COLLECTION_UNIT = '部';
	var EPISODE_PREVIEW_LIMIT = 5;   // 合集默认只展示前 5 集

	var state = {
		data: null,        // {channels, tracks, collections}
		tab: null,         // 当前频道 code
		expanded: {}       // 合集展开状态：合集 id -> 'open'（前 5 集）| 'all'（全部）| 'closed'
	};

	function el(id) { return document.getElementById(id); }

	function channels() { return (state.data && state.data.channels) || []; }
	function tracks() { return (state.data && state.data.tracks) || []; }
	function collections() { return (state.data && state.data.collections) || []; }

	/* 后端下发的 id 一律按字符串处理（雪花 id 前端不 parseInt） */
	function normalize(data) {
		var source = data || {};
		var normalizeTracks = function (list) {
			return (list || []).map(function (item) {
				return $.extend({}, item, {
					id: String(item.id),
					collectionId: (item.collectionId === null || item.collectionId === undefined) ? null : String(item.collectionId)
				});
			});
		};
		var normalizedCollections = (source.collections || []).map(function (collection) {
			return $.extend({}, collection, {
				id: String(collection.id),
				episodes: normalizeTracks(collection.episodes)
			});
		});
		return {
			channels: source.channels || [],
			tracks: normalizeTracks(source.tracks),
			collections: normalizedCollections
		};
	}

	function currentChannel() {
		var list = channels();
		for (var i = 0; i < list.length; i++) {
			if (list[i].code === state.tab) { return list[i]; }
		}
		return list.length ? list[0] : null;
	}

	function channelOf(code) {
		var list = channels();
		for (var i = 0; i < list.length; i++) {
			if (list[i].code === code) { return list[i]; }
		}
		return null;
	}

	function episodeUnitOf(channel) {
		return (channel && channel.episodeUnit) || DEFAULT_EPISODE_UNIT;
	}

	function collectionUnitOf(channel) {
		return (channel && channel.collectionUnit) || DEFAULT_COLLECTION_UNIT;
	}

	/* 集标题为空时回退「第 NN {episodeUnit}」 */
	function episodeName(episode, channel) {
		var title = episode && episode.title ? String(episode.title).trim() : '';
		if (title) { return title; }
		return '第 ' + haPad2(episode ? episode.episodeNo : 0) + ' ' + episodeUnitOf(channel);
	}

	function tracksOf(code) {
		return tracks().filter(function (track) { return track.contentType === code; });
	}

	function collectionsOf(code) {
		return collections().filter(function (collection) { return collection.contentType === code; });
	}

	function isPlayingId(id) {
		return AudioPlayer.getPlayingId() === String(id);
	}

	function durationHtml(seconds) {
		// durationSeconds 为空时不渲染时长列
		if (seconds === null || seconds === undefined || seconds === '') { return ''; }
		return '<span class="dur">' + haFmtTime(seconds) + '</span>';
	}

	/* ---------- 渲染：频道 Tab ---------- */
	function renderTabs() {
		var html = channels().map(function (channel) {
			var active = channel.code === state.tab;
			return '<button class="tab' + (active ? ' active' : '') + '" type="button" role="tab"'
				+ ' aria-selected="' + active + '" data-tab="' + haEscapeHtml(channel.code) + '">'
				+ haEscapeHtml(channel.name) + '</button>';
		}).join('');
		el('tabs').innerHTML = html;
	}

	/* ---------- 渲染：列表行 ---------- */
	function trackRowHtml(track) {
		var sub = '';
		if (track.artist) { sub += ' — ' + haEscapeHtml(track.artist); }
		if (track.album) { sub += ' · ' + haEscapeHtml(track.album); }
		return '<li class="song' + (isPlayingId(track.id) ? ' playing' : '') + '"'
			+ ' data-track-id="' + haEscapeHtml(String(track.id)) + '" role="button" tabindex="0"'
			+ ' aria-label="播放 ' + haEscapeHtml(track.title) + '">'
			+ haCoverBlockHtml(track.title, track.coverUrl)
			+ '<span class="m"><span class="t">' + haEscapeHtml(track.title) + '</span>'
			+ '<span class="s">' + sub + '</span></span>'
			+ durationHtml(track.durationSeconds)
			+ '</li>';
	}

	function episodeRowHtml(episode, channel) {
		var name = episodeName(episode, channel);
		return '<li class="ep' + (isPlayingId(episode.id) ? ' playing' : '') + '"'
			+ ' data-track-id="' + haEscapeHtml(String(episode.id)) + '" role="button" tabindex="0"'
			+ ' aria-label="播放 ' + haEscapeHtml(name) + '">'
			+ '<span class="ep-name">' + haEscapeHtml(name) + '</span>'
			+ durationHtml(episode.durationSeconds)
			+ '</li>';
	}

	function collectionHtml(collection, channel) {
		var episodes = collection.episodes || [];
		var total = episodes.length;
		var unit = haEscapeHtml(episodeUnitOf(channel));
		var collectionId = haEscapeHtml(String(collection.id));
		var expanded = state.expanded[collection.id] || 'open';
		var open = expanded !== 'closed';
		var showAll = expanded === 'all';
		var showCount = showAll ? total : Math.min(EPISODE_PREVIEW_LIMIT, total);

		var rows = '';
		for (var i = 0; i < showCount; i++) {
			rows += episodeRowHtml(episodes[i], channel);
		}
		if (total > EPISODE_PREVIEW_LIMIT) {
			rows += showAll
				? '<li class="ep-more" data-collapse="' + collectionId + '" role="button" tabindex="0">收起</li>'
				: '<li class="ep-more" data-expand="' + collectionId + '" role="button" tabindex="0">展开全部（共 ' + total + ' ' + unit + '）</li>';
		}

		return '<li class="col-group' + (open ? ' open' : '') + '">'
			+ '<div class="col-head" role="button" tabindex="0" data-coll="' + collectionId + '" aria-expanded="' + open + '">'
			+ '<span class="arrow" aria-hidden="true">' + ARROW_SVG + '</span>'
			+ haCoverBlockHtml(collection.title, collection.coverUrl)
			+ '<span class="col-title">' + haEscapeHtml(collection.title) + '</span>'
			+ '<span class="col-count">共 ' + total + ' ' + unit + '</span>'
			+ '</div>'
			+ '<ul class="eps">' + rows + '</ul>'
			+ '</li>';
	}

	/* ---------- 渲染：列表 ---------- */
	function renderList() {
		var channel = currentChannel();
		var html = '';

		if (channel) {
			var channelTracks = tracksOf(channel.code);
			var channelCollections = collectionsOf(channel.code);

			if (channelTracks.length) {
				html += '<li class="sec">单曲 <span class="cnt">· ' + channelTracks.length + ' '
					+ haEscapeHtml(episodeUnitOf(channel)) + '</span></li>';
				html += channelTracks.map(trackRowHtml).join('');
			}
			if (channelCollections.length) {
				if (html) { html += '<li class="gsep main"></li>'; }
				html += '<li class="sec">' + haEscapeHtml(channel.name) + ' <span class="cnt">· '
					+ channelCollections.length + ' ' + haEscapeHtml(collectionUnitOf(channel)) + '</span></li>';
				html += channelCollections.map(function (collection, index) {
					return (index > 0 ? '<li class="gsep"></li>' : '') + collectionHtml(collection, channel);
				}).join('');
			}
		}
		if (!html) { html = '<li class="empty">该频道暂无内容</li>'; }

		el('playlist').innerHTML = html;
		AudioPlayer.markPlaying();
	}

	/* ---------- 播放序列：当前位置可见的全部条目（单曲 + 合集内所有集） ---------- */
	function buildTrack(track, channel) {
		return {
			id: String(track.id),
			title: track.title || '',
			artist: track.artist || '',
			album: track.album || '',
			coverUrl: track.coverUrl || '',
			audioUrl: track.audioUrl,
			ogg: track.ogg || '',
			durationSeconds: track.durationSeconds,
			contentType: track.contentType || (channel ? channel.code : ''),
			collectionId: track.collectionId || null,
			episodeNo: track.episodeNo || null
		};
	}

	function buildEpisode(episode, collection, channel) {
		return {
			id: String(episode.id),
			title: episodeName(episode, channel),
			artist: collection.title || '',
			album: (channel && channel.name) || '',
			coverUrl: episode.coverUrl || collection.coverUrl || '',
			audioUrl: episode.audioUrl,
			ogg: episode.ogg || '',
			durationSeconds: episode.durationSeconds,
			contentType: (channel && channel.code) || '',
			collectionId: String(collection.id),
			episodeNo: episode.episodeNo || null
		};
	}

	function buildSequence() {
		var channel = currentChannel();
		var sequence = [];
		if (!channel) { return sequence; }

		var channelTracks = tracksOf(channel.code);
		for (var i = 0; i < channelTracks.length; i++) {
			sequence.push(buildTrack(channelTracks[i], channel));
		}
		var channelCollections = collectionsOf(channel.code);
		for (var j = 0; j < channelCollections.length; j++) {
			var collection = channelCollections[j];
			var episodes = collection.episodes || [];
			for (var k = 0; k < episodes.length; k++) {
				sequence.push(buildEpisode(episodes[k], collection, channel));
			}
		}
		return sequence;
	}

	/* ---------- 频道切换（纯前端过滤，不发请求） ---------- */
	function selectChannel(code) {
		state.tab = code;
		renderTabs();
		renderList();
		// 播放序列整体替换为当前频道视野内的条目；当前播放项仍在序列内则保留
		AudioPlayer.loadList(buildSequence(), { autoplay: false });
	}

	/* ---------- 事件（全部委托，列表重建不需要重新绑定） ---------- */
	function closest(target, selector) {
		if (!target || typeof target.closest !== 'function') { return null; }
		return target.closest(selector);
	}

	function onPlaylistClick(event) {
		var expand = closest(event.target, '[data-expand]');
		if (expand) {
			state.expanded[expand.getAttribute('data-expand')] = 'all';
			renderList();
			return;
		}
		var collapse = closest(event.target, '[data-collapse]');
		if (collapse) {
			state.expanded[collapse.getAttribute('data-collapse')] = 'open';
			renderList();
			return;
		}
		var head = closest(event.target, '[data-coll]');
		if (head) {
			var collectionId = head.getAttribute('data-coll');
			state.expanded[collectionId] = (state.expanded[collectionId] || 'open') === 'closed' ? 'open' : 'closed';
			renderList();
			return;
		}
		var row = closest(event.target, '[data-track-id]');
		if (!row) { return; }
		AudioPlayer.toggleById(row.getAttribute('data-track-id'));
		AudioPlayer.markPlaying();
	}

	function bindEvents() {
		var tabsEl = el('tabs');
		if (tabsEl) {
			tabsEl.addEventListener('click', function (event) {
				var tab = closest(event.target, '.tab');
				if (!tab) { return; }
				var code = tab.getAttribute('data-tab');
				if (!code || code === state.tab) { return; }
				selectChannel(code);
			});
		}

		var playlistEl = el('playlist');
		if (playlistEl) {
			playlistEl.addEventListener('click', onPlaylistClick);
			// 键盘可访问：Enter / 空格触发行内可交互元素
			playlistEl.addEventListener('keydown', function (event) {
				if (event.key !== 'Enter' && event.key !== ' ') { return; }
				var target = closest(event.target, '[data-track-id], [data-coll], [data-expand], [data-collapse]');
				if (!target) { return; }
				event.preventDefault();
				target.click();
			});
		}
	}

	/* ---------- 初始化 ---------- */
	function init(homeAudioData) {
		state.data = normalize(homeAudioData);
		state.expanded = {};
		var list = channels();
		// 默认频道 = 字典 sort 最小者（后端 channels 已按 sort asc 下发，第一个即音乐）
		state.tab = list.length ? list[0].code : null;

		AudioPlayer.init();
		bindEvents();
		renderTabs();
		renderList();
		AudioPlayer.loadList(buildSequence(), { autoplay: false });
	}

	return {
		init: init,
		selectChannel: selectChannel,
		renderList: renderList
	};
})(jQuery);

/* 首页入口：Thymeleaf 内联下发的一次性数据包 */
var initHomeAudio = function (homeAudioData) {
	HomeAudio.init(homeAudioData);
};
