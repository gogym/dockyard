package com.dockyard.server.module.auth.controller;

import com.dockyard.server.common.auth.AuthConstants;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.domain.dto.base.SliderCaptchaResp;
import com.dockyard.server.domain.dto.req.ChangePasswordReq;
import com.dockyard.server.domain.dto.req.LoginReq;
import com.dockyard.server.domain.dto.req.ProfileUpdateReq;
import com.dockyard.server.domain.dto.req.VerifyCaptchaReq;
import com.dockyard.server.domain.dto.resp.LoginResp;
import com.dockyard.server.domain.dto.resp.ProfileResp;
import com.dockyard.server.domain.dto.resp.UserInfoResp;
import com.dockyard.server.common.auth.Anonymous;
import com.dockyard.server.common.auth.LoginOnly;
import com.dockyard.server.module.auth.service.AuthService;
import com.dockyard.server.module.auth.service.CaptchaService;
import com.dockyard.server.module.user.service.ProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin console login (with slider captcha)
 */
@Slf4j
@Tag(name = "Admin Console Login")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @Autowired
    private AuthService authService;

    @Autowired
    private CaptchaService captchaService;

    @Autowired
    private ProfileService profileService;

    @Operation(summary = "Get the slider captcha")
    @Anonymous
    @GetMapping("/captcha/slider")
    public Result<SliderCaptchaResp> sliderCaptcha() {
        return Result.success(captchaService.generate());
    }

    @Operation(summary = "Verify the slider captcha")
    @Anonymous
    @PostMapping("/captcha/slider/verify")
    public Result<Boolean> verifySliderCaptcha(@Valid @RequestBody VerifyCaptchaReq req) {
        return Result.success(captchaService.verify(req.getCaptchaId(), req.getX()));
    }

    @Operation(summary = "Login")
    @Anonymous
    @PostMapping("/login")
    public Result<LoginResp> login(@Valid @RequestBody LoginReq req) {
        return Result.success(authService.login(req));
    }

    @Operation(summary = "Current logged-in user info")
    @LoginOnly
    @PostMapping("/info")
    public Result<UserInfoResp> info() {
        // Resolve real roles and permissions from the userId in the JWT (userId=0 is the config
        // super admin holding all permissions)
        // The nickname takes the latest DB value so an old nickname in the JWT never lingers
        // after the user changed it
        ProfileResp profile = profileService.detail();
        UserInfoResp resp = UserInfoResp.builder()
                .account(profile.getAccount())
                .nickname(profile.getNickname())
                .roles(profile.getRoles())
                .permissions(profile.getPermissions())
                .build();
        return Result.success(resp);
    }

    @Operation(summary = "Current logged-in user profile")
    @LoginOnly
    @PostMapping("/profile")
    public Result<ProfileResp> profile() {
        return Result.success(profileService.detail());
    }

    @Operation(summary = "Update my nickname")
    @LoginOnly
    @PostMapping("/profile/nickname")
    public Result<Void> updateNickname(@Valid @RequestBody ProfileUpdateReq req) {
        profileService.updateNickname(req.getNickname());
        return Result.success(null);
    }

    @Operation(summary = "Change my password")
    @LoginOnly
    @PostMapping("/profile/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordReq req) {
        profileService.changePassword(req.getOldPassword(), req.getNewPassword());
        return Result.success(null);
    }

    @Operation(summary = "Logout")
    @LoginOnly
    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        authService.logout(extractToken(request), UserContext.getUserId());
        return Result.success(null);
    }

    /**
     * Extract the raw token from the Authorization header (null when there is no Bearer prefix)
     */
    private String extractToken(HttpServletRequest request) {
        String bearerToken = request.getHeader(AuthConstants.HEADER_AUTHORIZATION);
        if (bearerToken != null && bearerToken.startsWith(AuthConstants.BEARER_PREFIX)) {
            return bearerToken.substring(AuthConstants.BEARER_PREFIX_LENGTH);
        }
        return null;
    }
}
