package com.dockyard.server.module.auth.service;

import com.dockyard.server.domain.dto.base.SliderCaptchaResp;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CaptchaService unit tests (pure in-memory, no Spring context)
 */
class CaptchaServiceTest {

    private final CaptchaService captchaService = new CaptchaService();

    private SliderCaptchaResp generate() {
        SliderCaptchaResp resp = captchaService.generate();
        assertNotNull(resp.getCaptchaId());
        assertTrue(resp.getBackgroundImage().startsWith("data:image/png;base64,"));
        assertTrue(resp.getSliderImage().startsWith("data:image/png;base64,"));
        return resp;
    }

    /** The generated captcha image does not expose targetX directly, and the verify endpoint's tolerance needs a real drag;
     *  generating many captchas plus binary search is not feasible, so read the internally stored target coordinate via reflection */
    @SuppressWarnings("unchecked")
    private int targetXOf(String captchaId) throws Exception {
        var field = CaptchaService.class.getDeclaredField("captchaStore");
        field.setAccessible(true);
        var store = (java.util.concurrent.ConcurrentHashMap<String, Object>) field.get(captchaService);
        Object entry = store.get(captchaId);
        assertNotNull(entry);
        var accessor = entry.getClass().getDeclaredMethod("targetX");
        accessor.setAccessible(true);
        return (int) accessor.invoke(entry);
    }

    @Test
    void generateShouldReturnBase64ImagesAndConsistentSize() {
        SliderCaptchaResp resp = generate();
        assertEquals(310, resp.getImageWidth());
        assertEquals(155, resp.getImageHeight());
    }

    @Test
    void verifyShouldPassWithinTolerance() throws Exception {
        SliderCaptchaResp resp = generate();
        int targetX = targetXOf(resp.getCaptchaId());
        // Within tolerance (±15) should pass
        assertTrue(captchaService.verify(resp.getCaptchaId(), targetX + 10));
    }

    @Test
    void verifyShouldFailOutsideTolerance() throws Exception {
        SliderCaptchaResp resp = generate();
        int targetX = targetXOf(resp.getCaptchaId());
        // Outside tolerance should fail
        assertFalse(captchaService.verify(resp.getCaptchaId(), targetX + 40));
    }

    @Test
    void verifyShouldFailForUnknownOrExpiredId() {
        assertFalse(captchaService.verify("not-exist-id", 100));
        assertFalse(captchaService.verify(null, 100));
        assertFalse(captchaService.verify("", 100));
    }

    @Test
    void verifiedMarkShouldBeConsumedOnce() throws Exception {
        SliderCaptchaResp resp = generate();
        int targetX = targetXOf(resp.getCaptchaId());
        assertTrue(captchaService.verify(resp.getCaptchaId(), targetX));
        // First consume passes
        assertTrue(captchaService.consumeVerified(resp.getCaptchaId()));
        // Second consume fails (replay guard)
        assertFalse(captchaService.consumeVerified(resp.getCaptchaId()));
    }

    @Test
    void consumeShouldFailAfterRevealFailure() throws Exception {
        SliderCaptchaResp resp = generate();
        int targetX = targetXOf(resp.getCaptchaId());
        // A failed drag must not produce a verified mark
        assertFalse(captchaService.verify(resp.getCaptchaId(), targetX + 100));
        assertFalse(captchaService.consumeVerified(resp.getCaptchaId()));
    }

    @Test
    void blankCaptchaIdShouldBypassConsume() {
        // Captcha disabled (blank ID) passes straight through
        assertTrue(captchaService.consumeVerified(null));
        assertTrue(captchaService.consumeVerified("  "));
    }

    @Test
    void generateShouldProduceUniqueIds() {
        String id1 = captchaService.generate().getCaptchaId();
        String id2 = captchaService.generate().getCaptchaId();
        assertNotEquals(id1, id2);
    }
}
