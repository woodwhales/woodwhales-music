package org.woodwhales.music.service.audio;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.woodwhales.music.controller.param.AudioCollectionSaveWithEpisodesRequestBody;
import org.woodwhales.music.entity.AudioCollection;
import org.woodwhales.music.entity.AudioContentType;
import org.woodwhales.music.entity.MusicInfo;
import org.woodwhales.music.exception.BusinessException;
import org.woodwhales.music.mapper.MusicInfoMapper;
import org.woodwhales.music.service.music.impl.MusicLinkServiceImpl;
import org.woodwhales.music.service.music.impl.MusicServiceImpl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AudioCollectionEpisodeService#saveCollectionWithEpisodes} 的核心分支单测
 * （Mapper / 依赖 Service 全部 mock，不连数据库）。
 *
 * @author woodwhales
 */
@ExtendWith(MockitoExtension.class)
class AudioCollectionEpisodeServiceTest {

	/**
	 * 纯单测没有启动 MyBatis-Plus 容器，Lambda Wrapper 解析列名需要实体元数据缓存，
	 * 这里手工为用到的实体初始化 TableInfo。
	 */
	@BeforeAll
	static void initTableInfoCache() {
		MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
		TableInfoHelper.initTableInfo(assistant, AudioCollection.class);
		TableInfoHelper.initTableInfo(assistant, AudioContentType.class);
		TableInfoHelper.initTableInfo(assistant, MusicInfo.class);
	}

	@Mock
	private AudioCollectionService audioCollectionService;

	@Mock
	private AudioContentTypeService audioContentTypeService;

	@Mock
	private MusicInfoMapper musicInfoMapper;

	@Mock
	private MusicLinkServiceImpl musicLinkService;

	@Mock
	private MusicServiceImpl musicService;

	@InjectMocks
	private AudioCollectionEpisodeService audioCollectionEpisodeService;

	@Test
	@DisplayName("新建合集 + 两行新音频：episodeNo 1..n、标题兜底、link_status 正确、sort 默认 1")
	void testCreateCollectionWithNewEpisodes() {
		AudioContentType audioContentType = new AudioContentType();
		audioContentType.setCode("audiobook");
		when(audioContentTypeService.getByCode("audiobook")).thenReturn(audioContentType);
		when(audioCollectionService.listByType(anyString())).thenReturn(Collections.emptyList());
		// 模拟落库后回填主键，便于断言子行归属
		when(audioCollectionService.saveOrUpdate(any(AudioCollection.class))).thenAnswer(invocation -> {
			AudioCollection audioCollection = invocation.getArgument(0);
			audioCollection.setId(100L);
			return true;
		});
		when(musicInfoMapper.selectList(any())).thenReturn(new ArrayList<>());

		AudioCollectionSaveWithEpisodesRequestBody body = new AudioCollectionSaveWithEpisodesRequestBody();
		body.setContentType(" audiobook ");
		body.setTitle("  三体  ");
		body.setEpisodes(Arrays.asList(
				episodeRow(null, "  第一集  ", "刘慈欣", 300, " https://cdn.example.com/ep1.mp3 "),
				episodeRow(null, null, null, null, "https://cdn.example.com/dir/%E7%AC%AC2%E9%9B%86.m4a?sign=abc")
		));

		audioCollectionEpisodeService.saveCollectionWithEpisodes(body);

		ArgumentCaptor<AudioCollection> collectionCaptor = ArgumentCaptor.forClass(AudioCollection.class);
		verify(audioCollectionService).saveOrUpdate(collectionCaptor.capture());
		AudioCollection savedCollection = collectionCaptor.getValue();
		Assertions.assertEquals("audiobook", savedCollection.getContentType());
		Assertions.assertEquals("三体", savedCollection.getTitle());
		Assertions.assertEquals(Integer.valueOf(1), savedCollection.getSort());

		ArgumentCaptor<MusicInfo> episodeCaptor = ArgumentCaptor.forClass(MusicInfo.class);
		verify(musicInfoMapper, times(2)).insert(episodeCaptor.capture());
		List<MusicInfo> inserted = episodeCaptor.getAllValues();

		MusicInfo first = inserted.get(0);
		Assertions.assertEquals("第一集", first.getTitle());
		Assertions.assertEquals("刘慈欣", first.getArtist());
		Assertions.assertEquals(Integer.valueOf(300), first.getDurationSeconds());
		Assertions.assertEquals(Integer.valueOf(1), first.getEpisodeNo());
		Assertions.assertEquals(Integer.valueOf(1), first.getSort());
		Assertions.assertEquals(100L, first.getCollectionId());
		Assertions.assertEquals("audiobook", first.getContentType());
		Assertions.assertEquals(Byte.valueOf((byte) 0), first.getStatus());
		Assertions.assertEquals(Integer.valueOf(1), first.getLinkStatus());

		MusicInfo second = inserted.get(1);
		// 标题为空 → 用音频链接兜底（去 query / 取末段 / 去扩展名）
		Assertions.assertEquals("%E7%AC%AC2%E9%9B%86", second.getTitle());
		Assertions.assertNull(second.getArtist());
		Assertions.assertNull(second.getDurationSeconds());
		Assertions.assertEquals(Integer.valueOf(2), second.getEpisodeNo());

		// 两行都写了音频链接
		verify(musicLinkService, times(2)).saveOrUpdateAudioLink(any(), anyString());
	}

	@Test
	@DisplayName("音频行 id 重复：抛业务异常")
	void testDuplicateEpisodeId() {
		AudioContentType audioContentType = new AudioContentType();
		audioContentType.setCode("audiobook");
		when(audioContentTypeService.getByCode("audiobook")).thenReturn(audioContentType);
		when(audioCollectionService.saveOrUpdate(any(AudioCollection.class))).thenReturn(true);

		AudioCollectionSaveWithEpisodesRequestBody body = new AudioCollectionSaveWithEpisodesRequestBody();
		body.setContentType("audiobook");
		body.setTitle("三体");
		body.setEpisodes(Arrays.asList(episodeRow(11L, "第一集", null, null, null),
				episodeRow(11L, "第一集重复", null, null, null)));

		BusinessException exception = Assertions.assertThrows(BusinessException.class,
				() -> audioCollectionEpisodeService.saveCollectionWithEpisodes(body));
		Assertions.assertEquals("音频列表中存在重复条目", exception.getMessage());
	}

	@Test
	@DisplayName("新行标题与音频都为空：抛业务异常")
	void testNewEpisodeRequiresTitleOrAudio() {
		AudioContentType audioContentType = new AudioContentType();
		audioContentType.setCode("audiobook");
		when(audioContentTypeService.getByCode("audiobook")).thenReturn(audioContentType);
		when(audioCollectionService.saveOrUpdate(any(AudioCollection.class))).thenReturn(true);
		when(musicInfoMapper.selectList(any())).thenReturn(new ArrayList<>());

		AudioCollectionSaveWithEpisodesRequestBody body = new AudioCollectionSaveWithEpisodesRequestBody();
		body.setContentType("audiobook");
		body.setTitle("三体");
		body.setEpisodes(Collections.singletonList(episodeRow(null, "   ", null, null, "  ")));

		BusinessException exception = Assertions.assertThrows(BusinessException.class,
				() -> audioCollectionEpisodeService.saveCollectionWithEpisodes(body));
		Assertions.assertEquals("标题与音频至少填写一项", exception.getMessage());
	}

	@Test
	@DisplayName("保存合集时收紧旧接口：编辑合集不允许更换所属频道")
	void testUpdateCollectionRejectsContentTypeChange() {
		AudioCollection origin = new AudioCollection();
		origin.setId(88L);
		origin.setContentType("audiobook");
		origin.setTitle("三体");
		origin.setSort(2);
		when(audioCollectionService.getDetail(88L)).thenReturn(origin);

		AudioCollectionSaveWithEpisodesRequestBody body = new AudioCollectionSaveWithEpisodesRequestBody();
		body.setId(88L);
		body.setContentType("movie");
		body.setTitle("三体");

		BusinessException exception = Assertions.assertThrows(BusinessException.class,
				() -> audioCollectionEpisodeService.saveCollectionWithEpisodes(body));
		Assertions.assertEquals("合集不支持更换所属频道", exception.getMessage());
	}

	@Test
	@DisplayName("既有音频移出本合集：批量置空 collection_id 与 episode_no（不删音频）")
	void testReleasedEpisodes() {
		// 编辑合集不校验频道 code（沿用原频道），此处无需 stub getByCode
		AudioCollection origin = new AudioCollection();
		origin.setId(88L);
		origin.setContentType("audiobook");
		origin.setTitle("三体");
		origin.setSort(2);
		when(audioCollectionService.getDetail(88L)).thenReturn(origin);
		when(audioCollectionService.saveOrUpdate(any(AudioCollection.class))).thenReturn(true);

		// 本合集原条目：11、12（12 本次被移出）；同频道校验要求两行 content_type 与合集一致
		MusicInfo originRow11 = new MusicInfo();
		originRow11.setId(11L);
		originRow11.setContentType("audiobook");
		MusicInfo originRow12 = new MusicInfo();
		originRow12.setId(12L);
		originRow12.setContentType("audiobook");
		when(musicInfoMapper.selectList(any())).thenReturn(new ArrayList<>(Arrays.asList(originRow11, originRow12)));
		when(musicInfoMapper.selectBatchIds(any())).thenReturn(Collections.singletonList(originRow11));

		AudioCollectionSaveWithEpisodesRequestBody body = new AudioCollectionSaveWithEpisodesRequestBody();
		body.setId(88L);
		body.setContentType("audiobook");
		body.setTitle("三体");
		body.setEpisodes(Collections.singletonList(episodeRow(11L, null, null, null, null)));

		audioCollectionEpisodeService.saveCollectionWithEpisodes(body);

		// 既有行按 id 更新（episode_no 重排为 1），且 audioUrl 为 null 时不动链接
		ArgumentCaptor<MusicInfo> updateCaptor = ArgumentCaptor.forClass(MusicInfo.class);
		verify(musicInfoMapper).updateById(updateCaptor.capture());
		Assertions.assertEquals(Integer.valueOf(1), updateCaptor.getValue().getEpisodeNo());
		Assertions.assertNull(updateCaptor.getValue().getLinkStatus());
		Mockito.verify(musicLinkService, times(0)).saveOrUpdateAudioLink(any(), anyString());
		Mockito.verify(musicLinkService, times(0)).removeAudioLink(any());

		// 被移出的 12 走一次批量置空（lambdaUpdate 的 set(..., null)）
		verify(musicInfoMapper, times(1)).update(isNull(), any());
	}

	private AudioCollectionSaveWithEpisodesRequestBody.EpisodeRow episodeRow(Long id,
																			String title,
																			String artist,
																			Integer durationSeconds,
																			String audioUrl) {
		AudioCollectionSaveWithEpisodesRequestBody.EpisodeRow row =
				new AudioCollectionSaveWithEpisodesRequestBody.EpisodeRow();
		row.setId(id);
		row.setTitle(title);
		row.setArtist(artist);
		row.setDurationSeconds(durationSeconds);
		row.setAudioUrl(audioUrl);
		return row;
	}

}
