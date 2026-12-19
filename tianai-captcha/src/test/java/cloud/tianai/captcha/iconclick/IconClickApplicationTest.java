package cloud.tianai.captcha.iconclick;

import cloud.tianai.captcha.application.ImageCaptchaApplication;
import cloud.tianai.captcha.application.TACBuilder;
import cloud.tianai.captcha.application.vo.ImageCaptchaVO;
import cloud.tianai.captcha.cache.CacheStore;
import cloud.tianai.captcha.cache.impl.LocalCacheStore;
import cloud.tianai.captcha.common.AnyMap;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.common.exception.ImageCaptchaException;
import cloud.tianai.captcha.common.response.ApiResponse;
import cloud.tianai.captcha.common.response.ApiResponseStatusConstant;
import cloud.tianai.captcha.common.util.CaptchaTypeClassifier;
import cloud.tianai.captcha.generator.common.model.dto.GenerateParam;
import cloud.tianai.captcha.generator.common.model.dto.ParamKeyEnum;
import cloud.tianai.captcha.iconclick.support.IconClickTestSupport;
import cloud.tianai.captcha.iconclick.support.IconClickTestSupport.TestAssets;
import cloud.tianai.captcha.resource.common.model.dto.Resource;
import cloud.tianai.captcha.resource.impl.LocalMemoryResourceStore;
import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;
import cloud.tianai.captcha.validator.impl.SimpleImageCaptchaValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 主 seam：通过公共 ImageCaptchaApplication 完成生成 -> 校验闭环。
 */
class IconClickApplicationTest {

    private static final String PREFIX = "ICON_CLICK_APP_TEST";

    @TempDir
    Path tempDir;

    private CapturingCacheStore cacheStore;
    private ImageCaptchaApplication application;

    @BeforeEach
    void setUp() throws Exception {
        TestAssets assets = IconClickTestSupport.createAssets(tempDir, 8,
                IconClickTestSupport.BACKGROUND_WIDTH, IconClickTestSupport.BACKGROUND_HEIGHT);
        LocalMemoryResourceStore resourceStore = new LocalMemoryResourceStore();
        IconClickTestSupport.register(resourceStore, assets);
        cacheStore = new CapturingCacheStore();
        application = TACBuilder.builder()
                .setResourceStore(resourceStore)
                .setCacheStore(cacheStore)
                .prefix(PREFIX)
                .expire("default", 60000L)
                .expire(CaptchaTypeConstant.ICON_CLICK, 60000L)
                .build();
    }

    @AfterEach
    void tearDown() throws Exception {
        if (application != null) {
            application.close();
        }
    }

    @Test
    void generatesAndValidatesIconClickThroughPublicApplication() {
        ApiResponse<ImageCaptchaVO> response = application.generateCaptcha(iconClickParam(null, null, null));
        assertTrue(response.isSuccess());
        ImageCaptchaVO vo = response.getData();
        assertNotNull(vo);
        assertEquals(CaptchaTypeConstant.ICON_CLICK, vo.getType());
        assertNotNull(vo.getId());
        assertTrue(vo.getBackgroundImage().startsWith("data:image/jpeg;base64,"));
        assertTrue(vo.getTemplateImage().startsWith("data:image/png;base64,"));
        assertEquals(600, vo.getBackgroundImageWidth());
        assertEquals(360, vo.getBackgroundImageHeight());
        assertEquals(240, vo.getTemplateImageWidth());
        assertEquals(80, vo.getTemplateImageHeight());

        assertTrue(vo.getData() instanceof Map);
        Map<?, ?> viewData = (Map<?, ?>) vo.getData();
        assertEquals(Collections.singleton("clickCount"), viewData.keySet());
        assertEquals(3, ((Number) viewData.get("clickCount")).intValue());

        AnyMap validData = cacheStore.dataForKey(PREFIX + ":" + vo.getId());
        assertNotNull(validData);
        assertEquals(CaptchaTypeConstant.ICON_CLICK, validData.getString(SimpleImageCaptchaValidator.TYPE_KEY));
        assertEquals(0.025f, validData.getFloat(SimpleImageCaptchaValidator.TOLERANT_KEY), 0.0000001f);
        assertEquals(Boolean.TRUE, validData.getBoolean(SimpleImageCaptchaValidator.CLICK_IMAGE_CHECK_ORDER_KEY));
        assertFalse(validData.containsKey("x"));
        assertFalse(validData.containsKey("y"));

        List<ImageCaptchaTrack.Track> clicks = clicksFromValidData(validData,
                vo.getBackgroundImageWidth(), vo.getBackgroundImageHeight());
        assertEquals(3, clicks.size());
        ApiResponse<?> match = application.matching(vo.getId(), trackFor(vo, clicks));
        assertTrue(match.isSuccess());

        ApiResponse<?> secondMatch = application.matching(vo.getId(), trackFor(vo, clicks));
        assertEquals(ApiResponseStatusConstant.EXPIRED.getCode(), secondMatch.getCode());
    }

    @Test
    void rejectsWrongClickOrderAndWrongClickCount() {
        assertEquals(3, generate(3, 3, null).clicks.size());

        Generated wrongOrder = generate(3, 3, null);
        List<ImageCaptchaTrack.Track> reversed = new ArrayList<>(wrongOrder.clicks);
        Collections.reverse(reversed);
        assertBasicFail(match(wrongOrder, reversed));

        Generated tooFew = generate(3, 3, null);
        List<ImageCaptchaTrack.Track> tooFewClicks = new ArrayList<>(tooFew.clicks);
        tooFewClicks.remove(tooFewClicks.size() - 1);
        assertBasicFail(match(tooFew, tooFewClicks));

        Generated tooMany = generate(3, 3, null);
        List<ImageCaptchaTrack.Track> tooManyClicks = new ArrayList<>(tooMany.clicks);
        tooManyClicks.add(new ImageCaptchaTrack.Track(
                tooMany.clicks.get(0).getX(), tooMany.clicks.get(0).getY(), 0F, "click"));
        assertBasicFail(match(tooMany, tooManyClicks));
    }

    @Test
    void rejectsOutOfBoundsAndMalformedTracksWithBasicCheckFail() {
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setX(-1F);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setY(-1F);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setX(600F);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setX(601F);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setY(360F);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setY(361F);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setX(null);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setY(null);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setX(Float.NaN);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setY(Float.POSITIVE_INFINITY);
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setX(Float.NEGATIVE_INFINITY);
        });
        assertTrackRejected(track -> {
            track.getTrackList().add(null);
        });
        assertTrackRejected(track -> {
            track.setTrackList(null);
        });
        assertTrackRejected(track -> {
            track.setTrackList(new ArrayList<>());
        });
        assertTrackRejected(track -> {
            track.setBgImageWidth(null);
        });
        assertTrackRejected(track -> {
            track.setBgImageWidth(0);
        });
        assertTrackRejected(track -> {
            track.setBgImageHeight(null);
        });
        assertTrackRejected(track -> {
            track.setBgImageHeight(0);
        });
        assertTrackRejected(track -> {
            for (ImageCaptchaTrack.Track each : track.getTrackList()) {
                each.setType("move");
            }
        });
        assertTrackRejected(track -> {
            track.getTrackList().get(0).setType("move");
        });
        assertTrackRejected(track -> {
            List<Object> raw = new ArrayList<>(track.getTrackList());
            raw.add("not-a-track");
            setRawTrackList(track, raw);
        });
    }

    @Test
    void ignoresNonClickTracksAndStillMatchesClicks() {
        Generated generated = generate(3, 3, null);
        List<ImageCaptchaTrack.Track> tracks = new ArrayList<>(generated.clicks);
        tracks.add(0, new ImageCaptchaTrack.Track(-10F, -10F, 0F, "move"));
        assertTrue(match(generated, tracks).isSuccess());
    }

    @Test
    void appliesDefaultToleranceAndSupportsRequestOverride() {
        Generated defaultGenerated = generate(3, 3, null);
        assertEquals(0.025f, defaultGenerated.validData.getFloat(SimpleImageCaptchaValidator.TOLERANT_KEY),
                0.0000001f);
        assertTrue(matchWithFirstOffset(3, 3, null, 15F, 0F).isSuccess());
        assertTrue(matchWithFirstOffset(3, 3, null, -15F, 0F).isSuccess());
        assertTrue(matchWithFirstOffset(3, 3, null, 0F, 9F).isSuccess());
        assertTrue(matchWithFirstOffset(3, 3, null, 0F, -9F).isSuccess());
        assertBasicFail(matchWithFirstOffset(3, 3, null, 16F, 0F));
        assertBasicFail(matchWithFirstOffset(3, 3, null, -16F, 0F));
        assertBasicFail(matchWithFirstOffset(3, 3, null, 0F, 10F));
        assertBasicFail(matchWithFirstOffset(3, 3, null, 0F, -10F));

        Generated customGenerated = generate(3, 3, 0.05f);
        assertEquals(0.05f, customGenerated.validData.getFloat(SimpleImageCaptchaValidator.TOLERANT_KEY),
                0.0000001f);
        assertTrue(matchWithFirstOffset(3, 3, 0.05f, 30F, 0F).isSuccess());
        assertTrue(matchWithFirstOffset(3, 3, 0.05f, 0F, 18F).isSuccess());
        assertBasicFail(matchWithFirstOffset(3, 3, 0.05f, 31F, 0F));
        assertBasicFail(matchWithFirstOffset(3, 3, 0.05f, 0F, 19F));
    }

    @Test
    void supportsCustomCountsAndRejectsInvalidParameters() {
        Generated two = generate(2, 1, null);
        assertEquals(2, two.clicks.size());
        Object twoClickCount = ((Map<?, ?>) two.vo.getData()).get("clickCount");
        assertEquals(2, ((Number) twoClickCount).intValue());
        assertEquals(160, two.vo.getTemplateImageWidth());
        assertTrue(match(two, two.clicks).isSuccess());

        Generated four = generate(4, 2, null);
        assertEquals(4, four.clicks.size());
        assertEquals(320, four.vo.getTemplateImageWidth());
        assertEquals(80, four.vo.getTemplateImageHeight());
        assertTrue(match(four, four.clicks).isSuccess());

        assertGenerationFails(0, 1);
        assertGenerationFails(-1, 1);
        assertGenerationFails(2, -1);
        assertGenerationFails(5, 4);

        // 背景 200x100 仅能按 64x64 图标网格放置 2 个图标块，请求 3 个应明确失败。
        TestAssets smallAssets = null;
        try {
            smallAssets = IconClickTestSupport.createAssets(tempDir, 8, 200, 100);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        LocalMemoryResourceStore smallStore = new LocalMemoryResourceStore();
        IconClickTestSupport.register(smallStore, smallAssets);
        CapturingCacheStore smallCache = new CapturingCacheStore();
        ImageCaptchaApplication smallApplication = TACBuilder.builder()
                .setResourceStore(smallStore)
                .setCacheStore(smallCache)
                .prefix(PREFIX + "_SMALL")
                .expire("default", 60000L)
                .build();
        try {
            RuntimeException error = assertThrows(RuntimeException.class,
                    () -> smallApplication.generateCaptcha(iconClickParam(2, 1, null)));
            assertTrue(error instanceof IllegalArgumentException || error instanceof ImageCaptchaException);
            assertTrue(error.getMessage() != null && error.getMessage().contains("可放置"),
                    "应给出可放置区域不足的错误信息: " + error.getMessage());
        } finally {
            try {
                smallApplication.close();
            } catch (Exception ignored) {
            }
        }
    }

    @Test
    void registersIconClickAsClickType() {
        new SimpleImageCaptchaValidator();
        assertTrue(CaptchaTypeClassifier.isClickCaptcha(CaptchaTypeConstant.ICON_CLICK));
        assertTrue(CaptchaTypeClassifier.isClickCaptcha("icon_click"));
    }

    @Test
    void returnsBasicFailureForMalformedValidDataInsteadOfThrowing() {
        Generated generated = generate(3, 3, null);
        SimpleImageCaptchaValidator validator = new SimpleImageCaptchaValidator();
        AnyMap malformed = AnyMap.of(new java.util.HashMap<>(generated.validData));
        malformed.put(SimpleImageCaptchaValidator.PERCENTAGE_KEY, "abc,def;");
        assertBasicFail(validator.valid(trackFor(generated.vo, new ArrayList<>(generated.clicks)), malformed));

        AnyMap missingRule = AnyMap.of(new java.util.HashMap<>(generated.validData));
        missingRule.remove(SimpleImageCaptchaValidator.PERCENTAGE_KEY);
        assertBasicFail(validator.valid(trackFor(generated.vo, new ArrayList<>(generated.clicks)), missingRule));
    }

    @Test
    void existingBuiltInTypesStillGenerate() throws Exception {
        ImageCaptchaApplication builtInApplication = TACBuilder.builder()
                .addDefaultTemplate()
                .addResource(CaptchaTypeConstant.SLIDER,
                        new Resource("classpath", "META-INF/cut-image/resource/1.jpg"))
                .addResource(CaptchaTypeConstant.WORD_IMAGE_CLICK,
                        new Resource("classpath", "META-INF/cut-image/resource/1.jpg"))
                .build();
        try {
            ApiResponse<ImageCaptchaVO> slider = builtInApplication.generateCaptcha(CaptchaTypeConstant.SLIDER);
            assertTrue(slider.isSuccess());
            assertEquals(CaptchaTypeConstant.SLIDER, slider.getData().getType());

            ApiResponse<ImageCaptchaVO> wordClick = builtInApplication.generateCaptcha(
                    CaptchaTypeConstant.WORD_IMAGE_CLICK);
            assertTrue(wordClick.isSuccess());
            assertEquals(CaptchaTypeConstant.WORD_IMAGE_CLICK, wordClick.getData().getType());
        } finally {
            builtInApplication.close();
        }
    }

    private Generated generate(Integer targetCount, Integer interferenceCount, Number tolerant) {
        ApiResponse<ImageCaptchaVO> response = application.generateCaptcha(
                iconClickParam(targetCount, interferenceCount, tolerant));
        assertTrue(response.isSuccess(), "生成 ICON_CLICK 失败: " + response.getMsg());
        ImageCaptchaVO vo = response.getData();
        AnyMap validData = cacheStore.dataForKey(PREFIX + ":" + vo.getId());
        assertNotNull(validData);
        List<ImageCaptchaTrack.Track> clicks = clicksFromValidData(validData,
                vo.getBackgroundImageWidth(), vo.getBackgroundImageHeight());
        return new Generated(vo, validData, clicks);
    }

    private ApiResponse<?> match(Generated generated, List<ImageCaptchaTrack.Track> tracks) {
        return application.matching(generated.vo.getId(), trackFor(generated.vo, tracks));
    }

    private ApiResponse<?> matchWithFirstOffset(Integer targetCount, Integer interferenceCount, Number tolerant,
                                                float dx, float dy) {
        Generated generated = generate(targetCount, interferenceCount, tolerant);
        List<ImageCaptchaTrack.Track> tracks = new ArrayList<>(generated.clicks);
        ImageCaptchaTrack.Track first = tracks.get(0);
        tracks.set(0, new ImageCaptchaTrack.Track(first.getX() + dx, first.getY() + dy, 0F, "click"));
        return match(generated, tracks);
    }

    private void assertTrackRejected(java.util.function.Consumer<ImageCaptchaTrack> mutator) {
        Generated generated = generate(3, 3, null);
        ImageCaptchaTrack track = trackFor(generated.vo, new ArrayList<>(generated.clicks));
        mutator.accept(track);
        assertBasicFail(application.matching(generated.vo.getId(), track));
    }

    private void assertGenerationFails(Integer targetCount, Integer interferenceCount) {
        RuntimeException error = assertThrows(RuntimeException.class,
                () -> application.generateCaptcha(iconClickParam(targetCount, interferenceCount, null)));
        assertTrue(error instanceof IllegalArgumentException || error instanceof ImageCaptchaException);
    }

    private static void assertBasicFail(ApiResponse<?> response) {
        assertNotNull(response);
        assertFalse(response.isSuccess());
        assertEquals(ApiResponseStatusConstant.BASIC_CHECK_FAIL.getCode(), response.getCode());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void setRawTrackList(ImageCaptchaTrack track, List<Object> raw) {
        track.setTrackList((List) raw);
    }

    private static GenerateParam iconClickParam(Integer targetCount, Integer interferenceCount, Number tolerant) {
        GenerateParam param = GenerateParam.builder()
                .type(CaptchaTypeConstant.ICON_CLICK)
                .backgroundImageTag(IconClickTestSupport.DEFAULT_TAG)
                .templateImageTag(IconClickTestSupport.DEFAULT_TAG)
                .backgroundFormatName("jpeg")
                .templateFormatName("png")
                .build();
        if (targetCount != null) {
            param.addParam(ParamKeyEnum.CLICK_CHECK_CLICK_COUNT, targetCount);
        }
        if (interferenceCount != null) {
            param.addParam(ParamKeyEnum.CLICK_INTERFERENCE_COUNT, interferenceCount);
        }
        if (tolerant != null) {
            param.addParam(ParamKeyEnum.TOLERANT, tolerant);
        }
        return param;
    }

    private static final class Generated {
        private final ImageCaptchaVO vo;
        private final AnyMap validData;
        private final List<ImageCaptchaTrack.Track> clicks;

        private Generated(ImageCaptchaVO vo, AnyMap validData, List<ImageCaptchaTrack.Track> clicks) {
            this.vo = vo;
            this.validData = validData;
            this.clicks = clicks;
        }
    }

    private static List<ImageCaptchaTrack.Track> clicksFromValidData(AnyMap validData, int width, int height) {
        String percentage = validData.getString(SimpleImageCaptchaValidator.PERCENTAGE_KEY);
        assertNotNull(percentage);
        List<ImageCaptchaTrack.Track> tracks = new ArrayList<>();
        for (String point : percentage.split(";")) {
            String[] parts = point.split(",");
            float vx = Float.parseFloat(parts[0]);
            float vy = Float.parseFloat(parts[1]);
            tracks.add(new ImageCaptchaTrack.Track((float) Math.round(vx * width),
                    (float) Math.round(vy * height), 0F, "click"));
        }
        return tracks;
    }

    private static ImageCaptchaTrack trackFor(ImageCaptchaVO vo, List<ImageCaptchaTrack.Track> tracks) {
        ImageCaptchaTrack track = new ImageCaptchaTrack();
        track.setBgImageWidth(vo.getBackgroundImageWidth());
        track.setBgImageHeight(vo.getBackgroundImageHeight());
        track.setTrackList(tracks);
        return track;
    }

    static final class CapturingCacheStore implements CacheStore {
        private final CacheStore delegate = new LocalCacheStore();
        private final Map<String, AnyMap> captured = new ConcurrentHashMap<>();

        @Override
        public AnyMap getCache(String key) {
            return delegate.getCache(key);
        }

        @Override
        public AnyMap getAndRemoveCache(String key) {
            return delegate.getAndRemoveCache(key);
        }

        @Override
        public boolean setCache(String key, AnyMap data, Long expire, TimeUnit timeUnit) {
            captured.put(key, data);
            return delegate.setCache(key, data, expire, timeUnit);
        }

        @Override
        public Long incr(String key, long delta, Long expire, TimeUnit timeUnit) {
            return delegate.incr(key, delta, expire, timeUnit);
        }

        @Override
        public Long getLong(String key) {
            return delegate.getLong(key);
        }

        @Override
        public void close() throws Exception {
            delegate.close();
        }

        AnyMap dataForKey(String key) {
            return captured.get(key);
        }
    }
}
