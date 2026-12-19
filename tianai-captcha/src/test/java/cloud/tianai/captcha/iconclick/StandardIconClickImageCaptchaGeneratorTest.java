package cloud.tianai.captcha.iconclick;

import cloud.tianai.captcha.common.AnyMap;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.common.constant.CommonConstant;
import cloud.tianai.captcha.common.exception.ImageCaptchaException;
import cloud.tianai.captcha.generator.ImageCaptchaGenerator;
import cloud.tianai.captcha.generator.common.model.dto.ClickImageCheckDefinition;
import cloud.tianai.captcha.generator.common.model.dto.GenerateParam;
import cloud.tianai.captcha.generator.common.model.dto.ImageCaptchaInfo;
import cloud.tianai.captcha.generator.common.model.dto.ParamKeyEnum;
import cloud.tianai.captcha.generator.impl.StandardIconClickImageCaptchaGenerator;
import cloud.tianai.captcha.iconclick.support.IconClickTestSupport;
import cloud.tianai.captcha.iconclick.support.IconClickTestSupport.TestAssets;
import cloud.tianai.captcha.resource.common.model.dto.Resource;
import cloud.tianai.captcha.resource.impl.DefaultImageCaptchaResourceManager;
import cloud.tianai.captcha.resource.impl.LocalMemoryResourceStore;
import cloud.tianai.captcha.resource.ResourceProviders;
import cloud.tianai.captcha.validator.impl.SimpleImageCaptchaValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 辅助 seam：对公共 ImageCaptchaGenerator 接口输出做几何与不变量断言。
 */
class StandardIconClickImageCaptchaGeneratorTest {

    private static final String TAG = IconClickTestSupport.DEFAULT_TAG;

    @TempDir
    Path tempDir;

    private TestAssets assets;
    private LocalMemoryResourceStore resourceStore;
    private DefaultImageCaptchaResourceManager resourceManager;
    private ImageCaptchaGenerator generator;

    @BeforeEach
    void setUp() throws Exception {
        assets = IconClickTestSupport.createAssets(tempDir, 16,
                IconClickTestSupport.BACKGROUND_WIDTH, IconClickTestSupport.BACKGROUND_HEIGHT);
        resourceStore = new LocalMemoryResourceStore();
        IconClickTestSupport.register(resourceStore, assets);
        resourceManager = new DefaultImageCaptchaResourceManager(resourceStore, new ResourceProviders());
        generator = new StandardIconClickImageCaptchaGenerator(resourceManager).init();
    }

    @Test
    void generatesBackgroundTipAndIsolatedAnswerData() throws Exception {
        ImageCaptchaInfo info = generator.generateCaptchaImage(param(3, 3, null));

        assertEquals(CaptchaTypeConstant.ICON_CLICK, info.getType());
        assertNull(info.getRandomX());
        assertEquals(StandardIconClickImageCaptchaGenerator.DEFAULT_TOLERANT, info.getTolerant(), 0.0000001f);
        assertEquals(600, info.getBackgroundImageWidth());
        assertEquals(360, info.getBackgroundImageHeight());

        assertNotNull(info.getBackgroundImage());
        assertTrue(info.getBackgroundImage().startsWith("data:image/jpeg;base64,"));
        BufferedImage background = decodeDataUrl(info.getBackgroundImage(), "data:image/jpeg;base64,");
        assertEquals(600, background.getWidth());
        assertEquals(360, background.getHeight());

        assertNotNull(info.getTemplateImage());
        assertTrue(info.getTemplateImage().startsWith("data:image/png;base64,"));
        BufferedImage tip = decodeDataUrl(info.getTemplateImage(), "data:image/png;base64,");
        assertTrue(tip.getColorModel().hasAlpha());
        assertEquals(240, info.getTemplateImageWidth());
        assertEquals(80, info.getTemplateImageHeight());
        assertEquals(240, tip.getWidth());
        assertEquals(80, tip.getHeight());
        assertEquals(0, alpha(tip, 0, 0));
        assertEquals(0, alpha(tip, tip.getWidth() - 1, tip.getHeight() - 1));
        // 提示图单元之间留有空隙
        assertEquals(0, alpha(tip, StandardIconClickImageCaptchaGenerator.TIP_PADDING
                + StandardIconClickImageCaptchaGenerator.ICON_SIZE + StandardIconClickImageCaptchaGenerator.TIP_GAP / 2,
                StandardIconClickImageCaptchaGenerator.TIP_PADDING + 32));

        AnyMap viewData = info.getData().getViewData();
        assertNotNull(viewData);
        assertEquals(Collections.singleton("clickCount"), viewData.keySet());
        assertEquals(3, ((Number) viewData.get(StandardIconClickImageCaptchaGenerator.VIEW_CLICK_COUNT)).intValue());
        assertFalse(viewData.containsKey("x"));
        assertFalse(viewData.containsKey("y"));
        assertFalse(viewData.containsKey("expand"));
        assertFalse(viewData.containsKey("answers"));

        AnyMap dataMap = info.getData().getData();
        assertNotNull(dataMap);
        assertEquals(Boolean.TRUE, dataMap.get(SimpleImageCaptchaValidator.CLICK_IMAGE_CHECK_ORDER_KEY));

        List<ClickImageCheckDefinition> answers = answers(info);
        assertEquals(3, answers.size());
        Set<String> answerResources = new HashSet<>();
        for (int i = 0; i < answers.size(); i++) {
            ClickImageCheckDefinition answer = answers.get(i);
            assertNotNull(answer.getTip());
            String resourcePath = answer.getTip().getData();
            assertNotNull(resourcePath);
            assertTrue(answerResources.add(resourcePath));

            assertNotNull(answer.getTipImage());
            BufferedImage iconImage = answer.getTipImage().getImage();
            assertEquals(64, iconImage.getWidth());
            assertEquals(64, iconImage.getHeight());
            assertEquals(BufferedImage.TYPE_INT_ARGB, iconImage.getType());
            assertNotNull(answer.getImageColor());
            assertEquals(255, answer.getImageColor().getAlpha());
            assertEquals(64, answer.getWidth());
            assertEquals(64, answer.getHeight());
            assertTrue(answer.getX() >= answer.getWidth() / 2);
            assertTrue(answer.getX() <= 600 - answer.getWidth() / 2);
            assertTrue(answer.getY() >= answer.getHeight() / 2);
            assertTrue(answer.getY() <= 360 - answer.getHeight() / 2);

            // 提示图每一格按点击顺序对应目标图标（中心不透明色与源图标中心一致）
            BufferedImage sourceIcon = ImageIO.read(new java.io.File(resourcePath));
            int expectedRgb = sourceIcon.getRGB(32, 32);
            int cellX = StandardIconClickImageCaptchaGenerator.TIP_PADDING
                    + i * (StandardIconClickImageCaptchaGenerator.ICON_SIZE + StandardIconClickImageCaptchaGenerator.TIP_GAP);
            int actualRgb = tip.getRGB(cellX + 32, StandardIconClickImageCaptchaGenerator.TIP_PADDING + 32);
            assertEquals(expectedRgb, actualRgb, "提示图第 " + i + " 格应为目标图标");
        }
        assertEquals(3, answerResources.size());
        assertNonOverlapping(answers);
    }

    @Test
    void supportsRequestCountsAndCustomGeneratorDefaults() {
        ImageCaptchaInfo two = generator.generateCaptchaImage(param(2, 1, null));
        assertEquals(2, answers(two).size());
        assertEquals(160, two.getTemplateImageWidth());
        assertEquals(2, ((Number) two.getData().getViewData()
                .get(StandardIconClickImageCaptchaGenerator.VIEW_CLICK_COUNT)).intValue());

        StandardIconClickImageCaptchaGenerator custom =
                new StandardIconClickImageCaptchaGenerator(resourceManager);
        custom.setCheckClickCount(4);
        custom.setInterferenceCount(2);
        custom.setTolerant(0.03f);
        custom.init();

        ImageCaptchaInfo defaults = custom.generateCaptchaImage(paramWithoutCounts());
        assertEquals(4, answers(defaults).size());
        assertEquals(320, defaults.getTemplateImageWidth());
        assertEquals(0.03f, defaults.getTolerant(), 0.0000001f);

        ImageCaptchaInfo overridden = custom.generateCaptchaImage(param(1, 2, 0.05f));
        assertEquals(1, answers(overridden).size());
        assertEquals(0.05f, overridden.getTolerant(), 0.0000001f);
        assertEquals(80, overridden.getTemplateImageWidth());
    }

    @Test
    void clickCanvasKeepsTransparentEdgesWithoutClippingSourceIcon() throws Exception {
        StandardIconClickImageCaptchaGenerator iconGenerator =
                new StandardIconClickImageCaptchaGenerator(resourceManager);
        iconGenerator.init();
        Resource icon = assets.getIcons().get(0);
        BufferedImage sourceBefore = ImageIO.read(new java.io.File(icon.getData()));
        int sourceCenter = sourceBefore.getRGB(32, 32);

        for (int i = 0; i < 20; i++) {
            ClickImageCheckDefinition.ImgWrapper wrapper =
                    iconGenerator.getClickImg(param(1, 0, null), icon, null, null);
            BufferedImage image = wrapper.getImage();
            assertEquals(64, image.getWidth());
            assertEquals(64, image.getHeight());
            assertEquals(BufferedImage.TYPE_INT_ARGB, image.getType());
            assertNotNull(wrapper.getImageColor());
            assertEquals(255, wrapper.getImageColor().getAlpha());

            int opaqueCount = 0;
            boolean hasExpectedColor = false;
            for (int x = 0; x < image.getWidth(); x++) {
                assertEquals(0, alpha(image, x, 0), "画布顶边不应裁切图标");
                assertEquals(0, alpha(image, x, image.getHeight() - 1), "画布底边不应裁切图标");
            }
            for (int y = 0; y < image.getHeight(); y++) {
                assertEquals(0, alpha(image, 0, y), "画布左边不应裁切图标");
                assertEquals(0, alpha(image, image.getWidth() - 1, y), "画布右边不应裁切图标");
            }
            for (int y = 1; y < image.getHeight() - 1; y++) {
                for (int x = 1; x < image.getWidth() - 1; x++) {
                    int argb = image.getRGB(x, y);
                    if (alpha(image, x, y) > 16) {
                        opaqueCount++;
                        if ((argb & 0x00FFFFFF) == (sourceCenter & 0x00FFFFFF)) {
                            hasExpectedColor = true;
                        }
                    }
                }
            }
            assertTrue(opaqueCount > 0, "图标画布不应为空");
            assertTrue(hasExpectedColor, "画布应绘制源图标内容");
        }

        BufferedImage sourceAfter = ImageIO.read(new java.io.File(icon.getData()));
        assertEquals(sourceBefore.getRGB(32, 32), sourceAfter.getRGB(32, 32));
    }

    @Test
    void answerOrderAndPlacementVaryAcrossGenerations() {
        Set<List<String>> observedOrders = new HashSet<>();
        Set<String> firstPositions = new HashSet<>();
        for (int i = 0; i < 12; i++) {
            ImageCaptchaInfo info = generator.generateCaptchaImage(param(3, 3, null));
            List<ClickImageCheckDefinition> answers = answers(info);
            assertEquals(3, answers.size());
            List<String> order = new ArrayList<>();
            for (ClickImageCheckDefinition answer : answers) {
                order.add(answer.getTip().getData());
            }
            assertEquals(3, new HashSet<>(order).size());
            observedOrders.add(order);
            firstPositions.add(answers.get(0).getX() + "," + answers.get(0).getY());
        }
        assertTrue(observedOrders.size() > 1, "答案顺序应随机打乱");
        assertTrue(firstPositions.size() > 1, "图标落位应具有随机性");
    }

    @Test
    void rejectsInvalidCountsMissingResourcesAndDuplicates() throws Exception {
        StandardIconClickImageCaptchaGenerator iconGenerator =
                new StandardIconClickImageCaptchaGenerator(resourceManager);
        iconGenerator.init();
        assertThrows(IllegalArgumentException.class,
                () -> iconGenerator.generateCaptchaImage(param(0, 1, null)));
        assertThrows(IllegalArgumentException.class,
                () -> iconGenerator.generateCaptchaImage(param(-1, 1, null)));
        assertThrows(IllegalArgumentException.class,
                () -> iconGenerator.generateCaptchaImage(param(2, -1, null)));
        assertThrows(ImageCaptchaException.class,
                () -> iconGenerator.generateCaptchaImage(param(10, 7, null)));

        // 可用图标不足
        LocalMemoryResourceStore tooFewStore = new LocalMemoryResourceStore();
        tooFewStore.addResource(CaptchaTypeConstant.ICON_CLICK, new Resource("file",
                assets.getBackgrounds().get(0).getData(), TAG));
        for (int i = 0; i < 5; i++) {
            tooFewStore.addResource(StandardIconClickImageCaptchaGenerator.ICON_CLICK_ICON,
                    new Resource("file", assets.getIcons().get(i).getData(), TAG));
        }
        DefaultImageCaptchaResourceManager tooFewManager =
                new DefaultImageCaptchaResourceManager(tooFewStore, new ResourceProviders());
        StandardIconClickImageCaptchaGenerator tooFewGenerator =
                new StandardIconClickImageCaptchaGenerator(tooFewManager);
        tooFewGenerator.init();
        ImageCaptchaException tooFew = assertThrows(ImageCaptchaException.class,
                () -> tooFewGenerator.generateCaptchaImage(param(3, 3, null)));
        assertTrue(tooFew.getMessage().contains("图标"), tooFew.getMessage());

        // 选中图标素材重复
        LocalMemoryResourceStore duplicateStore = new LocalMemoryResourceStore();
        duplicateStore.addResource(CaptchaTypeConstant.ICON_CLICK, new Resource("file",
                assets.getBackgrounds().get(0).getData(), TAG));
        for (int i = 0; i < 5; i++) {
            duplicateStore.addResource(StandardIconClickImageCaptchaGenerator.ICON_CLICK_ICON,
                    new Resource("file", assets.getIcons().get(i).getData(), TAG));
        }
        duplicateStore.addResource(StandardIconClickImageCaptchaGenerator.ICON_CLICK_ICON,
                new Resource("file", assets.getIcons().get(0).getData(), TAG));
        DefaultImageCaptchaResourceManager duplicateManager =
                new DefaultImageCaptchaResourceManager(duplicateStore, new ResourceProviders());
        StandardIconClickImageCaptchaGenerator duplicateGenerator =
                new StandardIconClickImageCaptchaGenerator(duplicateManager);
        duplicateGenerator.init();
        ImageCaptchaException duplicate = assertThrows(ImageCaptchaException.class,
                () -> duplicateGenerator.generateCaptchaImage(param(3, 3, null)));
        assertTrue(duplicate.getMessage().contains("重复"), duplicate.getMessage());

        // 可放置网格不足
        TestAssets smallAssets = IconClickTestSupport.createAssets(tempDir, 8, 200, 100);
        LocalMemoryResourceStore smallStore = new LocalMemoryResourceStore();
        IconClickTestSupport.register(smallStore, smallAssets);
        DefaultImageCaptchaResourceManager smallManager =
                new DefaultImageCaptchaResourceManager(smallStore, new ResourceProviders());
        StandardIconClickImageCaptchaGenerator smallGenerator =
                new StandardIconClickImageCaptchaGenerator(smallManager);
        smallGenerator.init();
        ImageCaptchaException small = assertThrows(ImageCaptchaException.class,
                () -> smallGenerator.generateCaptchaImage(param(2, 1, null)));
        assertTrue(small.getMessage().contains("可放置"), small.getMessage());

        // 缺失背景资源
        LocalMemoryResourceStore noBackgroundStore = new LocalMemoryResourceStore();
        for (Resource icon : assets.getIcons()) {
            noBackgroundStore.addResource(StandardIconClickImageCaptchaGenerator.ICON_CLICK_ICON,
                    new Resource("file", icon.getData(), TAG));
        }
        DefaultImageCaptchaResourceManager noBackgroundManager =
                new DefaultImageCaptchaResourceManager(noBackgroundStore, new ResourceProviders());
        StandardIconClickImageCaptchaGenerator noBackgroundGenerator =
                new StandardIconClickImageCaptchaGenerator(noBackgroundManager);
        noBackgroundGenerator.init();
        RuntimeException noBackgroundError = assertThrows(RuntimeException.class,
                () -> noBackgroundGenerator.generateCaptchaImage(param(1, 0, null)));
        assertTrue(noBackgroundError.getMessage() != null && noBackgroundError.getMessage().contains("资源"),
                noBackgroundError.getMessage());
    }

    @Test
    void usesRequestedIconTagAndIsolatesOtherTags() throws Exception {
        TestAssets customAssets = IconClickTestSupport.createAssets(tempDir, 8, 600, 360, "custom");
        LocalMemoryResourceStore customStore = new LocalMemoryResourceStore();
        IconClickTestSupport.register(customStore, customAssets);
        DefaultImageCaptchaResourceManager customManager =
                new DefaultImageCaptchaResourceManager(customStore, new ResourceProviders());
        StandardIconClickImageCaptchaGenerator customGenerator =
                new StandardIconClickImageCaptchaGenerator(customManager);
        customGenerator.init();

        GenerateParam customParam = GenerateParam.builder()
                .type(CaptchaTypeConstant.ICON_CLICK)
                .backgroundImageTag("custom")
                .templateImageTag("custom")
                .build();
        ImageCaptchaInfo info = customGenerator.generateCaptchaImage(customParam);
        assertEquals("custom", info.getBackgroundImageTag());
        assertEquals("custom", info.getTemplateImageTag());
        assertEquals(3, answers(info).size());
        for (ClickImageCheckDefinition answer : answers(info)) {
            assertEquals("custom", answer.getTip().getTag());
        }

        GenerateParam missingTagParam = GenerateParam.builder()
                .type(CaptchaTypeConstant.ICON_CLICK)
                .backgroundImageTag("custom")
                .templateImageTag("missing")
                .build();
        assertThrows(ImageCaptchaException.class,
                () -> customGenerator.generateCaptchaImage(missingTagParam));
    }

    private static GenerateParam param(Integer targetCount, Integer interferenceCount, Number tolerant) {
        GenerateParam param = GenerateParam.builder()
                .type(CaptchaTypeConstant.ICON_CLICK)
                .backgroundImageTag(TAG)
                .templateImageTag(TAG)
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

    private static GenerateParam paramWithoutCounts() {
        return GenerateParam.builder()
                .type(CaptchaTypeConstant.ICON_CLICK)
                .backgroundImageTag(TAG)
                .templateImageTag(TAG)
                .backgroundFormatName("jpeg")
                .templateFormatName("png")
                .build();
    }

    @SuppressWarnings("unchecked")
    private static List<ClickImageCheckDefinition> answers(ImageCaptchaInfo info) {
        Object expand = info.getData().getExpand();
        assertTrue(expand instanceof List);
        return (List<ClickImageCheckDefinition>) expand;
    }

    private static void assertNonOverlapping(List<ClickImageCheckDefinition> answers) {
        for (int i = 0; i < answers.size(); i++) {
            for (int j = i + 1; j < answers.size(); j++) {
                ClickImageCheckDefinition a = answers.get(i);
                ClickImageCheckDefinition b = answers.get(j);
                boolean overlapX = Math.abs(a.getX() - b.getX()) < (a.getWidth() + b.getWidth()) / 2.0;
                boolean overlapY = Math.abs(a.getY() - b.getY()) < (a.getHeight() + b.getHeight()) / 2.0;
                assertFalse(overlapX && overlapY, "图标点击区域不应重叠");
            }
        }
    }

    private static BufferedImage decodeDataUrl(String dataUrl, String prefix) throws Exception {
        byte[] bytes = Base64.getDecoder().decode(dataUrl.substring(prefix.length()));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        assertNotNull(image);
        return image;
    }

    private static int alpha(BufferedImage image, int x, int y) {
        return (image.getRGB(x, y) >>> 24) & 0xFF;
    }
}
