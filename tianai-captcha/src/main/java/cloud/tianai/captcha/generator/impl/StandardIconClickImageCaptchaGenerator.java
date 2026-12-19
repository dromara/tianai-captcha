package cloud.tianai.captcha.generator.impl;

import cloud.tianai.captcha.common.AnyMap;
import cloud.tianai.captcha.common.ParamKey;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.common.constant.CommonConstant;
import cloud.tianai.captcha.common.exception.ImageCaptchaException;
import cloud.tianai.captcha.generator.ImageTransform;
import cloud.tianai.captcha.generator.common.model.dto.CaptchaExchange;
import cloud.tianai.captcha.generator.common.model.dto.ClickImageCheckDefinition;
import cloud.tianai.captcha.generator.common.model.dto.CustomData;
import cloud.tianai.captcha.generator.common.model.dto.GenerateParam;
import cloud.tianai.captcha.generator.common.model.dto.ImageCaptchaInfo;
import cloud.tianai.captcha.generator.common.model.dto.ImageTransformData;
import cloud.tianai.captcha.generator.common.model.dto.ParamKeyEnum;
import cloud.tianai.captcha.interceptor.CaptchaInterceptor;
import cloud.tianai.captcha.resource.ImageCaptchaResourceManager;
import cloud.tianai.captcha.resource.common.model.dto.Resource;
import cloud.tianai.captcha.resource.common.model.dto.ResourceMap;
import cloud.tianai.captcha.validator.impl.SimpleImageCaptchaValidator;
import lombok.Getter;
import lombok.Setter;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 图标点选验证码生成器。
 *
 * <p>背景图从资源类型 {@code ICON_CLICK} 读取；图标从资源类型 {@code ICON_CLICK_ICON} 无放回抽取，
 * 每个图标绘制到独立 64x64 ARGB 画布并随机旋转/缩放（不裁切）。提示图按点击顺序横向展示目标图标，
 * 答案仅写入服务端 {@link CustomData#getExpand()}，响应 viewData 只暴露点击数量。</p>
 */
public class StandardIconClickImageCaptchaGenerator extends AbstractClickImageCaptchaGenerator {

    /** 图标资源存储类型. */
    public static final String ICON_CLICK_ICON = "ICON_CLICK_ICON";
    /** 图标画布与提示图单元大小. */
    public static final int ICON_SIZE = 64;
    /** 提示图内边距. */
    public static final int TIP_PADDING = 8;
    /** 提示图单元间距. */
    public static final int TIP_GAP = 16;
    /** 响应 viewData 暴露的点击数量 key. */
    public static final String VIEW_CLICK_COUNT = "clickCount";
    /** 默认容错值. */
    public static final float DEFAULT_TOLERANT = 0.025f;

    private static final double MIN_ANGLE_DEGREE = -30D;
    private static final double MAX_ANGLE_DEGREE = 30D;
    private static final double MIN_SCALE = 0.8D;
    private static final double MAX_SCALE = 1.0D;
    private static final double FIT_MARGIN = 1.0D;

    /** 参与校验的目标图标数量. */
    @Getter
    @Setter
    protected int checkClickCount = 3;
    /** 干扰图标数量. */
    @Getter
    @Setter
    protected int interferenceCount = 3;
    /** 默认容错值. */
    @Getter
    @Setter
    protected float tolerant = DEFAULT_TOLERANT;

    public StandardIconClickImageCaptchaGenerator(ImageCaptchaResourceManager imageCaptchaResourceManager) {
        super(imageCaptchaResourceManager);
    }

    public StandardIconClickImageCaptchaGenerator(ImageCaptchaResourceManager imageCaptchaResourceManager,
                                                  ImageTransform imageTransform,
                                                  CaptchaInterceptor interceptor) {
        super(imageCaptchaResourceManager);
        setImageTransform(imageTransform);
        setInterceptor(interceptor);
    }

    @Override
    protected void doInit() {
    }

    @Override
    protected List<ResourceMap> randomGetClickImgTips(GenerateParam param) {
        if (param == null) {
            throw new IllegalArgumentException("生成参数不能为空");
        }
        int targetCount = resolveCount(param, ParamKeyEnum.CLICK_CHECK_CLICK_COUNT, getCheckClickCount());
        int interference = resolveCount(param, ParamKeyEnum.CLICK_INTERFERENCE_COUNT, getInterferenceCount());
        if (targetCount <= 0) {
            throw new IllegalArgumentException("图标点选目标数量必须为正整数: "
                    + ParamKeyEnum.CLICK_CHECK_CLICK_COUNT.getKey());
        }
        if (interference < 0) {
            throw new IllegalArgumentException("图标点选干扰数量必须为非负整数: "
                    + ParamKeyEnum.CLICK_INTERFERENCE_COUNT.getKey());
        }
        long totalLong = (long) targetCount + interference;
        if (totalLong > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("图标点选图标总数过大: " + totalLong);
        }
        int total = (int) totalLong;
        String tag = resolveTag(param);

        List<Resource> resources;
        try {
            resources = imageCaptchaResourceManager.randomGetResource(ICON_CLICK_ICON, tag, total);
        } catch (RuntimeException e) {
            throw new ImageCaptchaException("随机获取图标点选图标资源失败: type=" + ICON_CLICK_ICON
                    + ", tag=" + tag + ", requested=" + total, e);
        }
        if (resources == null || resources.size() != total) {
            throw new ImageCaptchaException("随机获取图标资源数量不符: type=" + ICON_CLICK_ICON
                    + ", tag=" + tag + ", expected=" + total
                    + ", actual=" + (resources == null ? 0 : resources.size()));
        }

        Set<String> seen = new HashSet<>(total * 2);
        List<ResourceMap> result = new ArrayList<>(total);
        for (Resource resource : resources) {
            if (resource == null) {
                throw new ImageCaptchaException("随机获取到空的图标资源");
            }
            String data = resource.getData();
            if (data == null || data.trim().isEmpty()) {
                throw new ImageCaptchaException("图标资源缺少素材标识");
            }
            if (!seen.add(data)) {
                throw new ImageCaptchaException("图标点选出现重复图标: " + data);
            }
            Resource iconResource = new Resource(resource.getId(), resource.getType(), data, tag, resource.getTip());
            iconResource.setExtra(resource.getExtra());
            ResourceMap resourceMap = new ResourceMap(tag);
            resourceMap.put(CommonConstant.IMAGE_CLICK_ICON, iconResource);
            resourceMap.put(CommonConstant.IMAGE_TIP_ICON, iconResource);
            result.add(resourceMap);
        }
        return result;
    }

    @Override
    public ClickImageCheckDefinition.ImgWrapper getClickImg(GenerateParam param,
                                                            Resource tip,
                                                            Color randomColor,
                                                            BufferedImage bgImage) {
        if (tip == null) {
            throw new IllegalArgumentException("图标资源不能为空");
        }
        BufferedImage icon = getResourceImage(tip);
        if (icon == null || icon.getWidth() <= 0 || icon.getHeight() <= 0) {
            throw new ImageCaptchaException("图标点选图标资源解码失败: " + tip.getData());
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double angle = MIN_ANGLE_DEGREE + random.nextDouble() * (MAX_ANGLE_DEGREE - MIN_ANGLE_DEGREE);
        double requestedScale = MIN_SCALE + random.nextDouble() * (MAX_SCALE - MIN_SCALE);
        double radians = Math.toRadians(angle);
        double cos = Math.abs(Math.cos(radians));
        double sin = Math.abs(Math.sin(radians));
        double rotatedWidth = icon.getWidth() * cos + icon.getHeight() * sin;
        double rotatedHeight = icon.getWidth() * sin + icon.getHeight() * cos;
        double maxBound = Math.max(rotatedWidth, rotatedHeight);
        double maxFitScale = maxBound <= 0 ? 0 : (ICON_SIZE - 2D * FIT_MARGIN) / maxBound;
        double scale = Math.min(requestedScale, maxFitScale);

        BufferedImage canvas = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = canvas.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setComposite(AlphaComposite.SrcOver);
            graphics.translate(ICON_SIZE / 2D, ICON_SIZE / 2D);
            graphics.rotate(radians);
            graphics.scale(scale, scale);
            graphics.drawImage(icon, -icon.getWidth() / 2, -icon.getHeight() / 2, null);
        } finally {
            graphics.dispose();
        }

        Color color = randomColor != null ? randomColor : randomOpaqueColor(random);
        return new ClickImageCheckDefinition.ImgWrapper(canvas, tip, color);
    }

    @Override
    protected List<ClickImageCheckDefinition> filterAndSortClickImageCheckDefinition(
            CaptchaExchange captchaExchange, List<ClickImageCheckDefinition> allCheckDefinitionList) {
        if (allCheckDefinitionList == null || allCheckDefinitionList.isEmpty()) {
            throw new IllegalStateException("点选图标列表不能为空");
        }
        GenerateParam param = captchaExchange == null ? null : captchaExchange.getParam();
        if (param == null) {
            throw new IllegalStateException("生成参数不能为空");
        }
        int targetCount = resolveCount(param, ParamKeyEnum.CLICK_CHECK_CLICK_COUNT, getCheckClickCount());
        if (targetCount <= 0) {
            throw new IllegalStateException("图标点选目标数量必须为正整数");
        }
        if (allCheckDefinitionList.size() < targetCount) {
            throw new IllegalStateException("可用点选图标数量不足: target=" + targetCount
                    + ", actual=" + allCheckDefinitionList.size());
        }
        List<ClickImageCheckDefinition> shuffled = new ArrayList<>(allCheckDefinitionList);
        Collections.shuffle(shuffled, ThreadLocalRandom.current());
        return new ArrayList<>(shuffled.subList(0, targetCount));
    }

    @Override
    protected ImageCaptchaInfo doWrapImageCaptchaInfo(CaptchaExchange captchaExchange) {
        List<ClickImageCheckDefinition> targetChecks = readTargetChecks(captchaExchange);
        GenerateParam param = captchaExchange.getParam();
        BufferedImage bgImage = captchaExchange.getBackgroundImage();
        Resource resourceImage = captchaExchange.getResourceImage();
        CustomData data = captchaExchange.getCustomData();
        if (param == null || bgImage == null || data == null) {
            throw new IllegalStateException("图标点选生成上下文不完整");
        }

        data.setExpand(new ArrayList<>(targetChecks));
        data.putData(SimpleImageCaptchaValidator.CLICK_IMAGE_CHECK_ORDER_KEY, Boolean.TRUE);
        AnyMap viewData = new AnyMap();
        viewData.put(VIEW_CLICK_COUNT, targetChecks.size());
        data.setViewData(viewData);

        BufferedImage tipImage = createTipImage(targetChecks);
        ImageTransformData transform = getImageTransform().transform(
                param, bgImage, tipImage, resourceImage, targetChecks, data);
        if (transform == null) {
            throw new ImageCaptchaException("图片转换失败");
        }

        ImageCaptchaInfo info = new ImageCaptchaInfo();
        info.setBackgroundImage(transform.getBackgroundImageUrl());
        info.setTemplateImage(transform.getTemplateImageUrl());
        info.setBackgroundImageTag(resourceImage == null ? null : resourceImage.getTag());
        info.setTemplateImageTag(resolveTag(param));
        info.setBackgroundImageWidth(bgImage.getWidth());
        info.setBackgroundImageHeight(bgImage.getHeight());
        info.setTemplateImageWidth(tipImage.getWidth());
        info.setTemplateImageHeight(tipImage.getHeight());
        info.setRandomX(null);
        info.setTolerant(getTolerant());
        info.setType(CaptchaTypeConstant.ICON_CLICK);
        return info;
    }

    /**
     * 按点击顺序横向绘制透明提示图，不包含干扰图标、坐标、序号或素材名称。
     */
    private BufferedImage createTipImage(List<ClickImageCheckDefinition> targetChecks) {
        int count = targetChecks.size();
        int width = TIP_PADDING * 2 + count * ICON_SIZE + Math.max(0, count - 1) * TIP_GAP;
        int height = ICON_SIZE + TIP_PADDING * 2;
        BufferedImage tipImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = tipImage.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.SrcOver);
            for (int i = 0; i < count; i++) {
                ClickImageCheckDefinition definition = targetChecks.get(i);
                if (definition == null || definition.getTip() == null) {
                    throw new IllegalStateException("目标图标提示资源缺失");
                }
                BufferedImage icon = getResourceImage(definition.getTip());
                if (icon == null || icon.getWidth() <= 0 || icon.getHeight() <= 0) {
                    throw new ImageCaptchaException("图标点选提示图标解码失败: " + definition.getTip().getData());
                }
                BufferedImage cell = normalizeTipCell(icon);
                int x = TIP_PADDING + i * (ICON_SIZE + TIP_GAP);
                graphics.drawImage(cell, x, TIP_PADDING, null);
            }
        } finally {
            graphics.dispose();
        }
        return tipImage;
    }

    private static BufferedImage normalizeTipCell(BufferedImage icon) {
        BufferedImage cell = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = cell.createGraphics();
        try {
            graphics.setComposite(AlphaComposite.SrcOver);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            if (icon.getWidth() == ICON_SIZE && icon.getHeight() == ICON_SIZE) {
                graphics.drawImage(icon, 0, 0, null);
            } else {
                double scale = Math.min((double) ICON_SIZE / icon.getWidth(),
                        (double) ICON_SIZE / icon.getHeight());
                int width = Math.max(1, (int) Math.round(icon.getWidth() * scale));
                int height = Math.max(1, (int) Math.round(icon.getHeight() * scale));
                int x = (ICON_SIZE - width) / 2;
                int y = (ICON_SIZE - height) / 2;
                graphics.drawImage(icon, x, y, width, height, null);
            }
        } finally {
            graphics.dispose();
        }
        return cell;
    }

    @SuppressWarnings("unchecked")
    private static List<ClickImageCheckDefinition> readTargetChecks(CaptchaExchange captchaExchange) {
        if (captchaExchange == null) {
            throw new IllegalStateException("生成上下文不能为空");
        }
        Object transferData = captchaExchange.getTransferData();
        if (!(transferData instanceof List)) {
            throw new IllegalStateException("点选答案列表类型错误");
        }
        List<ClickImageCheckDefinition> checks = (List<ClickImageCheckDefinition>) transferData;
        if (checks.isEmpty()) {
            throw new IllegalStateException("点选答案列表不能为空");
        }
        return checks;
    }

    private static int resolveCount(GenerateParam param, ParamKey<Integer> key, int defaultValue) {
        Integer value = param.getParam(key);
        return value == null ? defaultValue : value;
    }

    private static String resolveTag(GenerateParam param) {
        String tag = param == null ? null : param.getTemplateImageTag();
        if (tag == null || tag.trim().isEmpty()) {
            return CommonConstant.DEFAULT_TAG;
        }
        return tag.trim();
    }

    private static Color randomOpaqueColor(ThreadLocalRandom random) {
        return new Color(0xFF000000 | random.nextInt(0x1000000), true);
    }
}
