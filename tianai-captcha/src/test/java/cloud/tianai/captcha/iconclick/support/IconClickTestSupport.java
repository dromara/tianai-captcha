package cloud.tianai.captcha.iconclick.support;

import cloud.tianai.captcha.common.constant.CaptchaTypeConstant;
import cloud.tianai.captcha.generator.impl.StandardIconClickImageCaptchaGenerator;
import cloud.tianai.captcha.resource.CrudResourceStore;
import cloud.tianai.captcha.resource.common.model.dto.Resource;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 测试期生成的最小图标/背景素材，不随主 jar 分发。
 */
public final class IconClickTestSupport {

    public static final int ICON_SIZE = 64;
    public static final int BACKGROUND_WIDTH = 600;
    public static final int BACKGROUND_HEIGHT = 360;
    public static final String DEFAULT_TAG = "default";

    private IconClickTestSupport() {
    }

    public static TestAssets createAssets(Path dir, int iconCount, int backgroundWidth, int backgroundHeight)
            throws IOException {
        return createAssets(dir, iconCount, backgroundWidth, backgroundHeight, DEFAULT_TAG);
    }

    public static TestAssets createAssets(Path dir, int iconCount, int backgroundWidth, int backgroundHeight,
                                          String tag) throws IOException {
        List<Resource> backgrounds = new ArrayList<>();
        Path backgroundPath = dir.resolve("background-" + backgroundWidth + "x" + backgroundHeight + "-" + tag + ".jpg");
        BufferedImage background = new BufferedImage(backgroundWidth, backgroundHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D bgGraphics = background.createGraphics();
        try {
            bgGraphics.setColor(new Color(42, 58, 76));
            bgGraphics.fillRect(0, 0, backgroundWidth, backgroundHeight);
            bgGraphics.setColor(new Color(180, 196, 210));
            bgGraphics.setStroke(new BasicStroke(3f));
            int step = Math.max(40, Math.min(backgroundWidth, backgroundHeight) / 4);
            for (int x = 0; x < backgroundWidth; x += step) {
                bgGraphics.drawLine(x, 0, backgroundWidth - x, backgroundHeight);
            }
            for (int y = 20; y < backgroundHeight; y += step) {
                bgGraphics.drawLine(0, y, backgroundWidth, y);
            }
        } finally {
            bgGraphics.dispose();
        }
        ImageIO.write(background, "jpg", backgroundPath.toFile());
        backgrounds.add(new Resource("file", backgroundPath.toString(), tag));

        List<Resource> icons = new ArrayList<>(iconCount);
        for (int i = 0; i < iconCount; i++) {
            Path iconPath = dir.resolve("icon-" + i + "-" + tag + ".png");
            BufferedImage icon = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = icon.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(Color.getHSBColor((i * 0.6180339f) % 1f, 0.72f, 0.92f));
                switch (i % 3) {
                    case 0:
                        g.fillOval(12, 12, 40, 40);
                        break;
                    case 1:
                        g.fillRoundRect(12, 12, 40, 40, 12, 12);
                        break;
                    default:
                        g.fillPolygon(new Polygon(
                                new int[]{32, 52, 12},
                                new int[]{10, 52, 52},
                                3));
                        break;
                }
            } finally {
                g.dispose();
            }
            ImageIO.write(icon, "png", iconPath.toFile());
            icons.add(new Resource("file", iconPath.toString(), tag));
        }
        return new TestAssets(backgrounds, icons, tag);
    }

    public static void register(CrudResourceStore resourceStore, TestAssets assets) {
        String tag = assets.getTag();
        for (Resource background : assets.getBackgrounds()) {
            resourceStore.addResource(CaptchaTypeConstant.ICON_CLICK,
                    new Resource("file", background.getData(), tag));
        }
        for (Resource icon : assets.getIcons()) {
            resourceStore.addResource(StandardIconClickImageCaptchaGenerator.ICON_CLICK_ICON,
                    new Resource("file", icon.getData(), tag));
        }
    }

    public static final class TestAssets {
        private final List<Resource> backgrounds;
        private final List<Resource> icons;
        private final String tag;

        TestAssets(List<Resource> backgrounds, List<Resource> icons, String tag) {
            this.backgrounds = backgrounds;
            this.icons = icons;
            this.tag = tag;
        }

        public List<Resource> getBackgrounds() {
            return backgrounds;
        }

        public List<Resource> getIcons() {
            return icons;
        }

        public String getTag() {
            return tag;
        }
    }
}
