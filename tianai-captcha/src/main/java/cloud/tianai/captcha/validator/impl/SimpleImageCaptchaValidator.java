package cloud.tianai.captcha.validator.impl;

import cloud.tianai.captcha.common.AnyMap;
import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.common.response.ApiResponse;
import cloud.tianai.captcha.common.response.ApiResponseStatusConstant;
import cloud.tianai.captcha.common.util.CaptchaTypeClassifier;
import cloud.tianai.captcha.common.util.CollectionUtils;
import cloud.tianai.captcha.common.util.ObjectUtils;
import cloud.tianai.captcha.generator.common.model.dto.ClickImageCheckDefinition;
import cloud.tianai.captcha.generator.common.model.dto.ImageCaptchaInfo;
import cloud.tianai.captcha.generator.common.model.dto.ParamKeyEnum;
import cloud.tianai.captcha.validator.ImageCaptchaValidator;
import cloud.tianai.captcha.validator.SliderCaptchaPercentageValidator;
import cloud.tianai.captcha.validator.common.constant.TrackTypeConstant;
import cloud.tianai.captcha.validator.common.model.dto.ImageCaptchaTrack;
import cloud.tianai.captcha.validator.common.util.CapPowVerifier;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

/**
 * @Author: 天爱有情
 * @date 2022/2/17 11:01
 * @Description 基本的滑块验证校验 ， 值进行基本校验， 目前只校验用户是否滑动到缺口处，不校验行为轨迹
 */
@Slf4j
public class SimpleImageCaptchaValidator implements ImageCaptchaValidator, SliderCaptchaPercentageValidator {

    /** 默认的容错值. */
    public static float DEFAULT_TOLERANT = 0.02f;
    /** 浮点换算补偿，避免容差边界点击因浮点误差误判. */
    private static final float TOLERANCE_EPSILON = 1e-6f;
    /** 验证数据 key. */
    public static final String PERCENTAGE_KEY = "percentage";
    /** 容错值key. */
    public static final String TOLERANT_KEY = "tolerant";
    /** 类型 key， 标识是哪张类型的验证码. */
    public static final String TYPE_KEY = "type";
    /** 点选类验证码验证时判断是否需要校验顺序. */
    public static final String CLICK_IMAGE_CHECK_ORDER_KEY = "click_image_check_order";
    /** 计算当前验证码用户滑动的百分比率 - 生成时的百分比率, 多个的话取均值. */
    public static final String USER_CURRENT_PERCENTAGE_STD = "user_current_percentage_std";
    public static final String USER_CURRENT_PERCENTAGE = "user_current_percentage";

    public static final String POW_PARAM = "POW";
    /** 容错值. */
    @Getter
    @Setter
    public float defaultTolerant = DEFAULT_TOLERANT;

    public SimpleImageCaptchaValidator() {
        CaptchaTypeClassifier.addSliderCaptchaType(CaptchaTypeConstant.CONCAT);
        CaptchaTypeClassifier.addSliderCaptchaType(CaptchaTypeConstant.ROTATE);
        CaptchaTypeClassifier.addSliderCaptchaType(CaptchaTypeConstant.SLIDER);
        CaptchaTypeClassifier.addClickCaptchaType(CaptchaTypeConstant.WORD_IMAGE_CLICK);
        CaptchaTypeClassifier.addClickCaptchaType(CaptchaTypeConstant.ICON_CLICK);
        CaptchaTypeClassifier.addPowCaptchaType(CaptchaTypeConstant.POW);
    }

    public SimpleImageCaptchaValidator(float defaultTolerant) {
        this();
        this.defaultTolerant = defaultTolerant;
    }

    @Override
    public float calcPercentage(Number pos, Number maxPos) {
        return pos.floatValue() / maxPos.floatValue();
    }

    @Override
    public boolean checkPercentage(Float newPercentage, Float oriPercentage) {
        return checkPercentage(newPercentage, oriPercentage, defaultTolerant);
    }

    @Override
    public boolean checkPercentage(Float newPercentage, Float oriPercentage, float tolerant) {
        if (newPercentage == null || Float.isNaN(newPercentage) || Float.isInfinite(newPercentage)
                || oriPercentage == null || Float.isNaN(oriPercentage) || Float.isInfinite(oriPercentage)) {
            return false;
        }
        // 容错值
        float maxTolerant = oriPercentage + tolerant + TOLERANCE_EPSILON;
        float minTolerant = oriPercentage - tolerant - TOLERANCE_EPSILON;
        return newPercentage >= minTolerant && newPercentage <= maxTolerant;
    }

    @Override
    public AnyMap generateImageCaptchaValidData(ImageCaptchaInfo imageCaptchaInfo) {
        AnyMap map = AnyMap.of(new HashMap<>(8));
        if (beforeGenerateImageCaptchaValidData(imageCaptchaInfo, map)) {
            doGenerateImageCaptchaValidData(map, imageCaptchaInfo);
        }
        afterGenerateImageCaptchaValidData(imageCaptchaInfo, map);
        return map;
    }

    public boolean beforeGenerateImageCaptchaValidData(ImageCaptchaInfo imageCaptchaInfo, AnyMap map) {
        // 容错值
        Float tolerant = imageCaptchaInfo.getTolerant();
        if (tolerant != null && tolerant > 0) {
            map.put(TOLERANT_KEY, tolerant);
        }
        // 类型
        String type = imageCaptchaInfo.getType();
        if (ObjectUtils.isEmpty(type)) {
            type = CaptchaTypeConstant.SLIDER;
        }
        map.put(TYPE_KEY, type);
        return true;
    }

    public void afterGenerateImageCaptchaValidData(ImageCaptchaInfo imageCaptchaInfo, AnyMap map) {

    }

    public void doGenerateImageCaptchaValidData(AnyMap map,
                                                ImageCaptchaInfo imageCaptchaInfo) {
        // type
        String type = (String) map.getOrDefault(TYPE_KEY, CaptchaTypeConstant.SLIDER);
        Object expand = imageCaptchaInfo.getData() == null ? null : imageCaptchaInfo.getData().getExpand();
        if (CaptchaTypeClassifier.isSliderCaptcha(type)) {
            // 滑动验证码
            addPercentage(imageCaptchaInfo, map);
        } else if (CaptchaTypeClassifier.isClickCaptcha(type)) {
            // 图片点选验证码
            if (expand == null) {
                throw new IllegalArgumentException("点选验证码扩展数据转换为 List<ClickImageCheckDefinition> 失败， info=" + imageCaptchaInfo);
            }
            List<ClickImageCheckDefinition> clickImageCheckDefinitionList;
            try {
                clickImageCheckDefinitionList = (List<ClickImageCheckDefinition>) expand;
            } catch (Exception e) {
                throw new IllegalArgumentException("点选验证码扩展数据转换为 List<ClickImageCheckDefinition> 失败， info=" + imageCaptchaInfo);
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < clickImageCheckDefinitionList.size(); i++) {
                ClickImageCheckDefinition definition = clickImageCheckDefinitionList.get(i);
                Integer x = definition.getX();
                Integer y = definition.getY();
                Integer width = imageCaptchaInfo.getBackgroundImageWidth();
                Integer height = imageCaptchaInfo.getBackgroundImageHeight();
                float vx = calcPercentage(x, width);
                float vy = calcPercentage(y, height);
                sb.append(vx).append(",").append(vy).append(";");
                if (i == 0 && !map.containsKey(TOLERANT_KEY)) {
                    // 重新计算容错值
                    float minLeft = calcPercentage(x - definition.getWidth() / 2f, width);
                    float tolerant = vx - minLeft;
                    map.put(TOLERANT_KEY, tolerant);
                }
            }
            // 新增是否判断顺序
            if (imageCaptchaInfo.getData() != null && imageCaptchaInfo.getData().getData() != null) {
                map.put(CLICK_IMAGE_CHECK_ORDER_KEY, imageCaptchaInfo.getData().getData().getOrDefault(CLICK_IMAGE_CHECK_ORDER_KEY, true));
            } else {
                map.put(CLICK_IMAGE_CHECK_ORDER_KEY, true);
            }
            // 添加点选验证数据
            map.put(PERCENTAGE_KEY, sb.toString());
        } else if (CaptchaTypeClassifier.isJigsawCaptcha(type)) {
            // 拼图验证码
            map.put(PERCENTAGE_KEY, expand);
        }else if (CaptchaTypeClassifier.isPowCaptcha(type)) {
            // 工作量证明
            map.put(POW_PARAM, imageCaptchaInfo.getData().getData().get(POW_PARAM));
        }
    }

    private boolean doValidPowCaptcha(ImageCaptchaTrack imageCaptchaTrack, AnyMap imageCaptchaValidData, Float tolerant, String type) {
        Object data = imageCaptchaTrack.getData();
        if (!(data instanceof String)) {
            throw new IllegalArgumentException("data is not String");
        }
        String noncesStr = data.toString();
        // 兼容一下加密解密后字符串引号的问题
        noncesStr = noncesStr.replaceAll("\"", "").replace("'", "");
        String[] nonces = noncesStr.split("-");
        // 请求参数
        List<Number> param = (List<Number>) imageCaptchaValidData.getParam(POW_PARAM);

        int difficulty = param.get(0).intValue();
        int saltLen = param.get(1).intValue();
        int num = param.get(2).intValue();

        if (nonces.length != num) {
            return false;
        }
        String id = imageCaptchaValidData.getParam(ParamKeyEnum.ID);

        for (int i = 0; i < nonces.length; i++) {
            if (!CapPowVerifier.verify(id, i, Long.parseLong(nonces[i]), saltLen, difficulty)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ApiResponse<?> valid(ImageCaptchaTrack imageCaptchaTrack, AnyMap imageCaptchaValidData) {
        if (imageCaptchaValidData == null) {
            return ApiResponse.ofMessage(ApiResponseStatusConstant.BASIC_CHECK_FAIL);
        }
        // 读验证码类型
        String type = imageCaptchaValidData.getString(TYPE_KEY, CaptchaTypeConstant.SLIDER);
        if (CaptchaTypeClassifier.isClickCaptcha(type) && !isClickTrackValid(imageCaptchaTrack)) {
            return ApiResponse.ofMessage(ApiResponseStatusConstant.BASIC_CHECK_FAIL);
        }
        // 读容错值
        Float tolerant = recalculateTolerant(imageCaptchaValidData.getFloat(TOLERANT_KEY, defaultTolerant), imageCaptchaTrack, imageCaptchaValidData);
        // 验证前
        // 在验证前必须读取 容错值 和验证码类型
        ApiResponse<?> beforeValid = beforeValid(imageCaptchaTrack, imageCaptchaValidData, tolerant, type);
        if (!beforeValid.isSuccess()) {
            return beforeValid;
        }
        Integer bgImageWidth = imageCaptchaTrack.getBgImageWidth();
        if (bgImageWidth == null || bgImageWidth < 1) {
            // 没有背景图片宽度
            return ApiResponse.ofCheckError("验证码背景图片宽度参数错误");
        }
        List<ImageCaptchaTrack.Track> trackList = imageCaptchaTrack.getTrackList();
        if (CollectionUtils.isEmpty(trackList)) {
            // 没有滑动轨迹
            return ApiResponse.ofCheckError("没有解析到滑动轨迹");
        }
        // 验证
        boolean valid;
        try {
            valid = doValid(imageCaptchaTrack, imageCaptchaValidData, tolerant, type);
        } catch (RuntimeException e) {
            if (CaptchaTypeClassifier.isClickCaptcha(type)) {
                log.warn("点选验证码校验异常，按基础校验失败处理, type={}", type, e);
                return ApiResponse.ofMessage(ApiResponseStatusConstant.BASIC_CHECK_FAIL);
            }
            throw e;
        }
        return afterValid(valid, imageCaptchaTrack, imageCaptchaValidData, tolerant, type);
    }

    /**
     * 点选类轨迹统一防御：空轨迹、缺失/非法背景尺寸、非法轨迹项、越界或非有限点击坐标均视为无效。
     */
    protected boolean isClickTrackValid(ImageCaptchaTrack imageCaptchaTrack) {
        if (imageCaptchaTrack == null) {
            return false;
        }
        Integer width = imageCaptchaTrack.getBgImageWidth();
        Integer height = imageCaptchaTrack.getBgImageHeight();
        if (width == null || width < 1 || height == null || height < 1) {
            return false;
        }
        List<ImageCaptchaTrack.Track> trackList = imageCaptchaTrack.getTrackList();
        if (CollectionUtils.isEmpty(trackList)) {
            return false;
        }
        for (Object itemObject : trackList) {
            if (!(itemObject instanceof ImageCaptchaTrack.Track)) {
                return false;
            }
            ImageCaptchaTrack.Track item = (ImageCaptchaTrack.Track) itemObject;
            if (!TrackTypeConstant.CLICK.equalsIgnoreCase(item.getType())) {
                continue;
            }
            Float x = item.getX();
            Float y = item.getY();
            if (x == null || y == null || !Float.isFinite(x) || !Float.isFinite(y)) {
                return false;
            }
            if (x < 0F || y < 0F || x >= width || y >= height) {
                return false;
            }
        }
        return true;
    }

    /**
     * 一个模板方法， 用于自定义处理容错值
     *
     * @param tolerant              容错值
     * @param imageCaptchaTrack     imageCaptchaTrack
     * @param imageCaptchaValidData captchaValidData
     * @return
     */
    public Float recalculateTolerant(Float tolerant, ImageCaptchaTrack imageCaptchaTrack, AnyMap imageCaptchaValidData) {
        return tolerant;
    }

    /**
     * 验证前
     *
     * @param imageCaptchaTrack imageCaptchaTrack
     * @param captchaValidData  captchaValidData
     * @param tolerant          tolerant
     * @param type              type
     * @return boolean
     */
    public ApiResponse<?> beforeValid(ImageCaptchaTrack imageCaptchaTrack, AnyMap captchaValidData, Float tolerant, String type) {
        return ApiResponse.ofSuccess();
    }

    /**
     * 验证后
     *
     * @param imageCaptchaTrack imageCaptchaTrack
     * @param captchaValidData  captchaValidData
     * @param tolerant          tolerant
     * @param type              type
     * @return boolean
     */
    public ApiResponse<?> afterValid(Boolean basicValid, ImageCaptchaTrack imageCaptchaTrack, AnyMap captchaValidData, Float tolerant, String type) {
        if (!basicValid) {
            return ApiResponse.ofMessage(ApiResponseStatusConstant.BASIC_CHECK_FAIL);
        }
        return ApiResponse.ofSuccess();
    }

    public boolean doValid(ImageCaptchaTrack imageCaptchaTrack,
                           AnyMap imageCaptchaValidData,
                           Float tolerant,
                           String type) {
        if (CaptchaTypeClassifier.isPowCaptcha(type)) {
            // 工作量证明类型验证码
            return doValidPowCaptcha(imageCaptchaTrack, imageCaptchaValidData, tolerant, type);
        }else if (CaptchaTypeClassifier.isSliderCaptcha(type)) {
            // 滑动类型验证码
            return doValidSliderCaptcha(imageCaptchaTrack, imageCaptchaValidData, tolerant, type);
        } else if (CaptchaTypeClassifier.isClickCaptcha(type)) {
            // 点选类型验证码
            return doValidClickCaptcha(imageCaptchaTrack, imageCaptchaValidData, tolerant, type);
        } else if (CaptchaTypeClassifier.isJigsawCaptcha(type)) {
            // 拼图类型验证码
            return doValidJigsawCaptcha(imageCaptchaTrack, imageCaptchaValidData, tolerant, type);
        }
        // 不支持的类型
        log.warn("校验验证码警告， 不支持的验证码类型:{}, 请手动扩展 cloud.tianai.captcha.validator.impl.SimpleImageCaptchaValidator.doValid 进行校验扩展", type);
        return false;
    }

    public boolean doValidJigsawCaptcha(ImageCaptchaTrack imageCaptchaTrack, AnyMap imageCaptchaValidData, Float tolerant, String type) {
        if (imageCaptchaTrack.getData() == null || !(imageCaptchaTrack.getData() instanceof String)) {
            throw new IllegalArgumentException("拼图验证码必须传data数据，且必须是字符串类型逗号分隔数据");
        }
        String posArr = (String) imageCaptchaTrack.getData();
        String successPosStr = imageCaptchaValidData.getString(PERCENTAGE_KEY, null);
        return successPosStr.equals(posArr);
    }

    /**
     * 校验点选验证码
     *
     * @param imageCaptchaTrack     imageCaptchaTrack
     * @param imageCaptchaValidData imageCaptchaValidData
     * @param tolerant              tolerant
     * @param type                  type
     * @return boolean
     */
    public boolean doValidClickCaptcha(ImageCaptchaTrack imageCaptchaTrack,
                                       AnyMap imageCaptchaValidData,
                                       Float tolerant,
                                       String type) {
        if (imageCaptchaTrack == null || imageCaptchaValidData == null || tolerant == null) {
            return false;
        }
        if (!isClickTrackValid(imageCaptchaTrack)) {
            return false;
        }
        try {
            String validStr = imageCaptchaValidData.getString(PERCENTAGE_KEY, null);
            Object checkOrder = imageCaptchaValidData.getOrDefault(CLICK_IMAGE_CHECK_ORDER_KEY, true);
            if (ObjectUtils.isEmpty(validStr)) {
                return false;
            }
            String[] splitArr = validStr.split(";");
            List<ImageCaptchaTrack.Track> trackList = imageCaptchaTrack.getTrackList();
            if (trackList.size() < splitArr.length) {
                return false;
            }
            // 取出点击事件的轨迹数据
            List<ImageCaptchaTrack.Track> clickTrackList = trackList
                    .stream()
                    .filter(t -> TrackTypeConstant.CLICK.equalsIgnoreCase(t.getType()))
                    .collect(Collectors.toList());
            if (clickTrackList.size() != splitArr.length) {
                return false;
            }
            StringBuilder sb = new StringBuilder();
            List<Double> percentages = new ArrayList<>();
            for (int i = 0; i < splitArr.length; i++) {
                String posStr = splitArr[i];
                String[] posArr = posStr.split(",");
                if (posArr.length != 2) {
                    return false;
                }
                float xPercentage = Float.parseFloat(posArr[0]);
                float yPercentage = Float.parseFloat(posArr[1]);
                if (!Float.isFinite(xPercentage) || !Float.isFinite(yPercentage)) {
                    return false;
                }
                float calcXPercentage = 0f;
                float calcYPercentage = 0f;
                if (Boolean.TRUE.equals(checkOrder)) {
                    ImageCaptchaTrack.Track track = clickTrackList.get(0);
                    calcXPercentage = calcPercentage(track.getX(), imageCaptchaTrack.getBgImageWidth());
                    calcYPercentage = calcPercentage(track.getY(), imageCaptchaTrack.getBgImageHeight());
                    if (!checkPercentage(calcXPercentage, xPercentage, tolerant)
                            || !checkPercentage(calcYPercentage, yPercentage, tolerant)) {
                        return false;
                    }
                    clickTrackList.remove(0);
                } else {
                    boolean flag = false;
                    for (int a = 0; a < clickTrackList.size(); a++) {
                        ImageCaptchaTrack.Track track = clickTrackList.get(a);
                        calcXPercentage = calcPercentage(track.getX(), imageCaptchaTrack.getBgImageWidth());
                        calcYPercentage = calcPercentage(track.getY(), imageCaptchaTrack.getBgImageHeight());
                        if (checkPercentage(calcXPercentage, xPercentage, tolerant)
                                && checkPercentage(calcYPercentage, yPercentage, tolerant)) {
                            // 验证命中
                            clickTrackList.remove(a);
                            flag = true;
                            break;
                        }
                    }
                    if (!flag) {
                        return false;
                    }
                }
                if (i > 0) {
                    sb.append("|");
                }
                sb.append(calcXPercentage).append(",").append(calcYPercentage);
                percentages.add((double) ((calcXPercentage - xPercentage) + (calcYPercentage - yPercentage)));
            }
            // 存储一下当前计算出来的值
            return true;
        } catch (RuntimeException e) {
            log.warn("点选验证码轨迹解析失败，按基础校验失败处理, type={}", type, e);
            return false;
        }
    }

    /**
     * 校验滑动验证码
     *
     * @param imageCaptchaTrack     imageCaptchaTrack
     * @param imageCaptchaValidData imageCaptchaValidData
     * @param tolerant              tolerant
     * @param type                  type
     * @return boolean
     */
    public boolean doValidSliderCaptcha(ImageCaptchaTrack imageCaptchaTrack,
                                        AnyMap imageCaptchaValidData,
                                        Float tolerant,
                                        String type) {
        Float oriPercentage = imageCaptchaValidData.getFloat(PERCENTAGE_KEY);
        if (oriPercentage == null) {
            // 没读取到百分比
            return false;
        }
        List<ImageCaptchaTrack.Track> trackList = imageCaptchaTrack.getTrackList();
        ImageCaptchaTrack.Track firstTrack = trackList.get(0);
        // 取最后一个滑动轨迹
        ImageCaptchaTrack.Track lastTrack = trackList.get(trackList.size() - 1);
        // 计算百分比
        float calcPercentage = calcPercentage(lastTrack.getX() - firstTrack.getX(), imageCaptchaTrack.getBgImageWidth());
        // 校验百分比
        boolean percentage = checkPercentage(calcPercentage, oriPercentage, tolerant);
        if (percentage) {
            // 校验成功
            // 存储一下当前计算出来的值
            imageCaptchaValidData.put(USER_CURRENT_PERCENTAGE, String.valueOf(calcPercentage));
            imageCaptchaValidData.put(USER_CURRENT_PERCENTAGE_STD, String.valueOf(calcPercentage - oriPercentage));
        }
        return percentage;
    }

    protected void addPercentage(ImageCaptchaInfo imageCaptchaInfo, AnyMap imageCaptchaValidData) {
        float percentage = calcPercentage(imageCaptchaInfo.getRandomX(), imageCaptchaInfo.getBackgroundImageWidth());
        imageCaptchaValidData.put(PERCENTAGE_KEY, percentage);
    }
}
