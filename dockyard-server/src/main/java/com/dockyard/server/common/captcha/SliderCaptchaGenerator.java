package com.dockyard.server.common.captcha;

import lombok.Data;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Random;

/**
 * Slider captcha generator (pixel-exact variant): cut the slider out of the
 * background first, then punch the hole, so the two pieces always match exactly.
 */
public class SliderCaptchaGenerator {

    private static final Random RANDOM = new Random();

    /**
     * Generate a slider captcha.
     *
     * @param bgWidth    background width
     * @param bgHeight   background height
     * @param sliderSize slider edge length (square)
     * @return captcha data with Base64 images and the target position
     */
    public static CaptchaData generate(int bgWidth, int bgHeight, int sliderSize) {
        // 1. Random slider position
        int maxX = bgWidth - sliderSize - 10;
        int maxY = bgHeight - sliderSize - 10;
        int targetX = RANDOM.nextInt(maxX - 100) + 100; // leave room on the left
        int targetY = RANDOM.nextInt(maxY - 50) + 50;   // leave room on the top

        // 2. Draw the background
        BufferedImage background = createBackground(bgWidth, bgHeight);

        // 3. Cut the slider out of the pristine background (keeps border pixels exact)
        BufferedImage slider = cutoutSlider(background, targetX, targetY, sliderSize);

        // 4. Punch the hole into the background (including the border pixels)
        drawHoleInBackground(background, targetX, targetY, sliderSize);

        // 5. Encode as Base64 PNG
        String bgBase64 = toBase64(background);
        String sliderBase64 = toBase64(slider);

        return new CaptchaData(bgBase64, sliderBase64, targetX, targetY);
    }

    /** Background with anti-aliasing disabled for pixel-level precision */
    private static BufferedImage createBackground(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = image.createGraphics();

        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);

        // 1. Gradient background
        Color[] colors = getRandomGradient();
        GradientPaint gradient = new GradientPaint(0, 0, colors[0], width, height, colors[1]);
        g2d.setPaint(gradient);
        g2d.fillRect(0, 0, width, height);

        // 2. Interference lines
        drawInterferenceLines(g2d, width, height);

        // 3. Interference shapes (random geometry)
        drawInterferenceShapes(g2d, width, height);

        // 4. Noise dots
        drawNoise(image, width, height);

        g2d.dispose();
        return image;
    }

    /** Cut the slider out using the same image type as the background for identical rendering */
    private static BufferedImage cutoutSlider(BufferedImage background, int x, int y, int size) {
        // TYPE_INT_RGB (not ARGB) avoids rendering differences between the two images
        BufferedImage slider = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);

        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int rgb = background.getRGB(x + i, y + j);
                slider.setRGB(i, j, rgb);
            }
        }
        return slider;
    }

    /** Punch the hole with a 2px gray fill so slider and hole match perfectly */
    private static void drawHoleInBackground(BufferedImage background, int x, int y, int size) {
        Color holeColor = new Color(180, 180, 180);
        int holeRgb = holeColor.getRGB();

        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                background.setRGB(x + i, y + j, holeRgb);
            }
        }
    }

    /** Draw 5-8 random semi-transparent interference lines */
    private static void drawInterferenceLines(Graphics2D g2d, int width, int height) {
        int lineCount = 5 + RANDOM.nextInt(4);

        for (int i = 0; i < lineCount; i++) {
            Color lineColor = new Color(
                    RANDOM.nextInt(256),
                    RANDOM.nextInt(256),
                    RANDOM.nextInt(256),
                    80 + RANDOM.nextInt(80) // alpha 80-160
            );
            g2d.setColor(lineColor);
            g2d.setStroke(new BasicStroke(1 + RANDOM.nextInt(2)));

            int x1 = RANDOM.nextInt(width);
            int y1 = RANDOM.nextInt(height);
            int x2 = RANDOM.nextInt(width);
            int y2 = RANDOM.nextInt(height);
            g2d.drawLine(x1, y1, x2, y2);
        }
    }

    /** Draw 3-6 random semi-transparent geometric shapes */
    private static void drawInterferenceShapes(Graphics2D g2d, int width, int height) {
        int shapeCount = 3 + RANDOM.nextInt(4);

        for (int i = 0; i < shapeCount; i++) {
            Color shapeColor = new Color(
                    RANDOM.nextInt(256),
                    RANDOM.nextInt(256),
                    RANDOM.nextInt(256),
                    60 + RANDOM.nextInt(60) // alpha 60-120
            );
            g2d.setColor(shapeColor);

            int shapeType = RANDOM.nextInt(3);
            int x = RANDOM.nextInt(width - 40);
            int y = RANDOM.nextInt(height - 40);
            int size = 20 + RANDOM.nextInt(30);

            switch (shapeType) {
                case 0: // circle
                    g2d.drawOval(x, y, size, size);
                    break;
                case 1: // rectangle
                    g2d.drawRect(x, y, size, size);
                    break;
                case 2: // triangle
                    int[] xPoints = {x, x + size / 2, x + size};
                    int[] yPoints = {y + size, y, y + size};
                    g2d.drawPolygon(xPoints, yPoints, 3);
                    break;
            }
        }
    }

    /** Add noise dots (1 per 100 pixels) */
    private static void drawNoise(BufferedImage image, int width, int height) {
        int noiseCount = width * height / 100;

        for (int i = 0; i < noiseCount; i++) {
            int x = RANDOM.nextInt(width);
            int y = RANDOM.nextInt(height);
            Color noiseColor = new Color(
                    RANDOM.nextInt(256),
                    RANDOM.nextInt(256),
                    RANDOM.nextInt(256)
            );
            image.setRGB(x, y, noiseColor.getRGB());
        }
    }

    private static Color[] getRandomGradient() {
        Color[][] schemes = {
                {new Color(66, 133, 244), new Color(52, 168, 83)},
                {new Color(251, 188, 4), new Color(234, 67, 53)},
                {new Color(142, 68, 173), new Color(52, 152, 219)},
                {new Color(22, 160, 133), new Color(41, 128, 185)},
                {new Color(192, 57, 43), new Color(230, 126, 34)},
                {new Color(44, 62, 80), new Color(52, 73, 94)},
        };
        return schemes[RANDOM.nextInt(schemes.length)];
    }

    private static String toBase64(BufferedImage image) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", baos);
            return Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (IOException e) {
            throw new RuntimeException("Failed to encode image as Base64", e);
        }
    }

    /** Captcha payload */
    @Data
    public static class CaptchaData {
        private final String backgroundBase64;
        private final String sliderBase64;
        private final int targetX;
        private final int targetY;
    }
}
