package org.woodwhales.music.service.audio;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.woodwhales.music.controller.param.AudioContentTypeSaveRequestBody;
import org.woodwhales.music.entity.AudioCollection;
import org.woodwhales.music.entity.AudioContentType;
import org.woodwhales.music.entity.MusicInfo;
import org.woodwhales.music.exception.BusinessException;
import org.woodwhales.music.mapper.AudioCollectionMapper;
import org.woodwhales.music.mapper.MusicInfoMapper;
import org.woodwhales.music.model.AudioContentTypeVo;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * {@link AudioContentTypeService} 后台频道管理逻辑单测（Mapper 全 mock，不连数据库）。
 *
 * @author woodwhales
 */
@ExtendWith(MockitoExtension.class)
class AudioContentTypeServiceTest {

	/**
	 * 纯单测没有启动 MyBatis-Plus 容器，Lambda Wrapper 解析列名需要实体元数据缓存，
	 * 这里手工为用到的实体初始化 TableInfo。
	 */
	@BeforeAll
	static void initTableInfoCache() {
		MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
		TableInfoHelper.initTableInfo(assistant, AudioContentType.class);
		TableInfoHelper.initTableInfo(assistant, AudioCollection.class);
		TableInfoHelper.initTableInfo(assistant, MusicInfo.class);
	}

	@Mock
	private AudioCollectionMapper audioCollectionMapper;

	@Mock
	private MusicInfoMapper musicInfoMapper;

	private AudioContentTypeService audioContentTypeService;

	@BeforeEach
	void setUp() {
		audioContentTypeService = Mockito.spy(new AudioContentTypeService());
		ReflectionTestUtils.setField(audioContentTypeService, "audioCollectionMapper", audioCollectionMapper);
		ReflectionTestUtils.setField(audioContentTypeService, "musicInfoMapper", musicInfoMapper);
	}

	@Test
	@DisplayName("listWithCounts：合集数 / 音频数 / 未归集数与 system 标记正确")
	void testListWithCounts() {
		doReturn(Arrays.asList(contentType(1L, "music", "音乐", 1), contentType(2L, "audiobook", "有声小说", 2)))
				.when(audioContentTypeService).listEnabled();

		AudioCollection collection = new AudioCollection();
		collection.setId(900001L);
		collection.setContentType("audiobook");
		when(audioCollectionMapper.selectList(any())).thenReturn(Collections.singletonList(collection));

		// audiobook：2 条在合集内 + 1 条未归集；music：2 条全部未归集
		List<MusicInfo> musicInfoList = Arrays.asList(
				music("audiobook", 900001L),
				music("audiobook", 900001L),
				music("audiobook", null),
				music("music", null),
				music("music", null));
		when(musicInfoMapper.selectList(any())).thenReturn(musicInfoList);

		List<AudioContentTypeVo> result = audioContentTypeService.listWithCounts();

		Assertions.assertEquals(2, result.size());
		AudioContentTypeVo musicVo = result.get(0);
		Assertions.assertEquals("music", musicVo.getCode());
		Assertions.assertEquals(Boolean.TRUE, musicVo.getSystem());
		Assertions.assertEquals(Integer.valueOf(0), musicVo.getCollectionCount());
		Assertions.assertEquals(Integer.valueOf(2), musicVo.getAudioCount());
		Assertions.assertEquals(Integer.valueOf(2), musicVo.getUncollectedCount());

		AudioContentTypeVo audiobookVo = result.get(1);
		Assertions.assertEquals(Boolean.FALSE, audiobookVo.getSystem());
		Assertions.assertEquals(Integer.valueOf(1), audiobookVo.getCollectionCount());
		Assertions.assertEquals(Integer.valueOf(3), audiobookVo.getAudioCount());
		Assertions.assertEquals(Integer.valueOf(1), audiobookVo.getUncollectedCount());
		Assertions.assertEquals("集", audiobookVo.getEpisodeUnit());
	}

	@Test
	@DisplayName("新建频道：code 取 c+数字 最大值+1，sort 取最大 sort+1，并生成成功")
	void testCreateContentTypeGeneratesCodeAndSort() {
		doReturn(null).when(audioContentTypeService).getOne(any(), eq(false));
		AudioContentType custom = contentType(9L, "c7", "播客", 9);
		AudioContentType musicType = contentType(1L, "music", "音乐", 1);
		doReturn(Arrays.asList(musicType, custom)).when(audioContentTypeService).list(ArgumentMatchers.<Wrapper<AudioContentType>>any());
		ArgumentCaptor<AudioContentType> captor = ArgumentCaptor.forClass(AudioContentType.class);
		doReturn(true).when(audioContentTypeService).save(captor.capture());

		AudioContentTypeSaveRequestBody body = new AudioContentTypeSaveRequestBody();
		body.setName("  评书  ");
		body.setEpisodeUnit(" 回 ");
		body.setCollectionUnit("部");
		audioContentTypeService.createOrUpdate(body);

		AudioContentType saved = captor.getValue();
		Assertions.assertEquals("c8", saved.getCode());
		Assertions.assertEquals("评书", saved.getName());
		Assertions.assertEquals("回", saved.getEpisodeUnit());
		Assertions.assertEquals(Integer.valueOf(10), saved.getSort());
		Assertions.assertEquals(Byte.valueOf((byte) 0), saved.getStatus());
	}

	@Test
	@DisplayName("编辑频道：系统默认频道音乐不可修改")
	void testUpdateMusicChannelRejected() {
		doReturn(null).when(audioContentTypeService).getOne(any(), eq(false));
		doReturn(contentType(1L, "music", "音乐", 1)).when(audioContentTypeService).getById(1L);

		AudioContentTypeSaveRequestBody body = new AudioContentTypeSaveRequestBody();
		body.setId(1L);
		body.setName("音乐2");
		body.setEpisodeUnit("首");
		body.setCollectionUnit("张");

		BusinessException exception = Assertions.assertThrows(BusinessException.class,
				() -> audioContentTypeService.createOrUpdate(body));
		Assertions.assertEquals("系统默认频道不可修改", exception.getMessage());
	}

	@Test
	@DisplayName("频道重名：抛业务异常并给出重名文案")
	void testDuplicateNameRejected() {
		doReturn(contentType(2L, "audiobook", "有声小说", 2)).when(audioContentTypeService).getOne(any(), eq(false));

		AudioContentTypeSaveRequestBody body = new AudioContentTypeSaveRequestBody();
		body.setName(" 有声小说 ");
		body.setEpisodeUnit("集");
		body.setCollectionUnit("部");

		BusinessException exception = Assertions.assertThrows(BusinessException.class,
				() -> audioContentTypeService.createOrUpdate(body));
		Assertions.assertEquals("已存在同名频道「有声小说」", exception.getMessage());
	}

	@Test
	@DisplayName("删除频道：仍有合集或音频时被拦截，文案含 N / M")
	void testDeleteNonEmptyChannelRejected() {
		doReturn(contentType(2L, "audiobook", "有声小说", 2)).when(audioContentTypeService).getById(2L);
		when(audioCollectionMapper.selectCount(any())).thenReturn(2L);
		when(musicInfoMapper.selectCount(any())).thenReturn(5L);

		BusinessException exception = Assertions.assertThrows(BusinessException.class,
				() -> audioContentTypeService.deleteById(2L));
		Assertions.assertEquals("该频道下还有 2 个合集 / 5 条音频，需先清空或迁移后才能删除", exception.getMessage());
	}

	@Test
	@DisplayName("删除频道：系统默认频道不可删除")
	void testDeleteMusicChannelRejected() {
		doReturn(contentType(1L, "music", "音乐", 1)).when(audioContentTypeService).getById(1L);

		BusinessException exception = Assertions.assertThrows(BusinessException.class,
				() -> audioContentTypeService.deleteById(1L));
		Assertions.assertEquals("系统默认频道不可删除", exception.getMessage());
	}

	@Test
	@DisplayName("删除空频道：逻辑删并返回 true")
	void testDeleteEmptyChannel() {
		doReturn(contentType(3L, "c1", "播客", 3)).when(audioContentTypeService).getById(3L);
		when(audioCollectionMapper.selectCount(any())).thenReturn(0L);
		when(musicInfoMapper.selectCount(any())).thenReturn(0L);
		doReturn(true).when(audioContentTypeService).removeById(3L);

		Assertions.assertTrue(audioContentTypeService.deleteById(3L));
	}

	private AudioContentType contentType(Long id, String code, String name, int sort) {
		AudioContentType audioContentType = new AudioContentType();
		audioContentType.setId(id);
		audioContentType.setCode(code);
		audioContentType.setName(name);
		audioContentType.setEpisodeUnit("集");
		audioContentType.setCollectionUnit("部");
		audioContentType.setSort(sort);
		audioContentType.setStatus((byte) 0);
		return audioContentType;
	}

	private MusicInfo music(String contentType, Long collectionId) {
		MusicInfo musicInfo = new MusicInfo();
		musicInfo.setContentType(contentType);
		musicInfo.setCollectionId(collectionId);
		return musicInfo;
	}

}
