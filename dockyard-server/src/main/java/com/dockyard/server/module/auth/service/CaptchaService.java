package com.dockyard.server.module.auth.service;

import com.dockyard.server.common.captcha.SliderCaptchaGenerator;
import com.dockyard.server.domain.dto.base.SliderCaptchaResp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Slider captcha service (in-memory store)
 * <p>
 * Uses the bundled SliderCaptchaGenerator to render images; the server is deployed as a single
 * instance, so captcha state lives in memory (unlike the previous Redis-backed design), and
 * generating a new captcha opportunistically purges expired entries
 */
@Slf4j
@Service
public class CaptchaService {

    /** Image and slider dimensions (aligned with the frontend renderer) */
    private static final int IMAGE_WIDTH = 310;
    private static final int IMAGE_HEIGHT = 155;
    private static final int SLIDER_SIZE = 55;
    /** Captcha TTL (milliseconds) */
    private static final long EXPIRE_MS = 5 * 60 * 1000L;
    /** Drag position tolerance (pixels) */
    private static final int TOLERANCE = 15;

    /** captchaId → captcha awaiting verification */
    private final Map<String, CaptchaEntry> captchaStore = new ConcurrentHashMap<>();
    /** captchaId → verified drag marker (consumed at login, anti-replay) */
    private final Map<String, Long> verifiedStore = new ConcurrentHashMap<>();

    private record CaptchaEntry(int targetX, long expireAt) {
    }

    /**
     * Generates a slider captcha
     */
    public SliderCaptchaResp generate() {
        cleanExpired();
        String captchaId = UUID.randomUUID().toString();
        SliderCaptchaGenerator.CaptchaData captcha =
                SliderCaptchaGenerator.generate(IMAGE_WIDTH, IMAGE_HEIGHT, SLIDER_SIZE);

        captchaStore.put(captchaId, new CaptchaEntry(captcha.getTargetX(), System.currentTimeMillis() + EXPIRE_MS));
        log.debug("Generated slider captcha captchaId={}", captchaId);

        return SliderCaptchaResp.builder()
                .captchaId(captchaId)
                .backgroundImage("data:image/png;base64," + captcha.getBackgroundBase64())
                .sliderImage("data:image/png;base64," + captcha.getSliderBase64())
                .imageWidth(IMAGE_WIDTH)
                .imageHeight(IMAGE_HEIGHT)
                .sliderWidth(SLIDER_SIZE)
                .sliderY(captcha.getTargetY())
                .build();
    }

    /**
     * Drag verification: passes when the X delta is within tolerance; on pass, marks verified for the login-time recheck
     */
    public boolean verify(String captchaId, int x) {
        cleanExpired();
        if (captchaId == null || captchaId.isBlank()) {
            return false;
        }
        CaptchaEntry entry = captchaStore.remove(captchaId);
        if (entry == null) {
            log.debug("Captcha missing or expired captchaId={}", captchaId);
            return false;
        }
        boolean passed = Math.abs(x - entry.targetX()) <= TOLERANCE;
        if (passed) {
            verifiedStore.put(captchaId, System.currentTimeMillis() + EXPIRE_MS);
        }
        return passed;
    }

    /**
     * Verifies the captcha marker at login (single-use, anti-replay); a blank captchaId means captcha is not enabled
     */
    public boolean consumeVerified(String captchaId) {
        if (captchaId == null || captchaId.isBlank()) {
            return true;
        }
        Long expireAt = verifiedStore.remove(captchaId);
        return expireAt != null && expireAt > System.currentTimeMillis();
    }

    private void cleanExpired() {
        long now = System.currentTimeMillis();
        captchaStore.entrySet().removeIf(e -> e.getValue().expireAt() < now);
        verifiedStore.entrySet().removeIf(e -> e.getValue() < now);
    }
}
