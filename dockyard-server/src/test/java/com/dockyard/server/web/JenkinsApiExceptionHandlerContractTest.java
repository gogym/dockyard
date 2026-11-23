package com.dockyard.server.web;

import com.dockyard.server.common.exception.GimException;
import com.dockyard.server.common.web.JenkinsApiExceptionHandler;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Exception → response" contract test: loads JenkinsApiExceptionHandler into MockMvc and locks
 * down the contract — legacy IAE/ISE map to HTTP 200 + business code (51101/51102/51000),
 * validation failures return field-level errors, and the 500 fallback carries a traceId
 * without leaking the original exception text.
 */
class JenkinsApiExceptionHandlerContractTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new JenkinsApiExceptionHandler())
                .build();
    }

    // ---------- 1. legacy IAE/ISE map to business codes instead of a raw 500 ----------

    @Test
    void legacyIllegalArgumentWithConflictMessage_mapsTo200AndDeployConflictCode() throws Exception {
        mockMvc.perform(get("/probe/legacy-conflict"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("51101"));
    }

    @Test
    void legacyIllegalArgument_defaultsToValidationFailedCode() throws Exception {
        mockMvc.perform(get("/probe/legacy-iae"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("51000"))
                .andExpect(jsonPath("$.msg").value("A new user must have a password"));
    }

    @Test
    void legacyIllegalState_defaultsToOperationNotAllowedCode() throws Exception {
        mockMvc.perform(get("/probe/legacy-ise"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("51102"))
                .andExpect(jsonPath("$.msg").value("Task is not in pending-approval state"));
    }

    @Test
    void legacyIllegalState_withNotFoundMessage_mapsToResourceNotFound() throws Exception {
        mockMvc.perform(get("/probe/legacy-not-found"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("51201"));
    }

    // ---------- 2. Target shape: JenkinsBizException ----------

    @Test
    void jenkinsBizException_returns200WithItsCode() throws Exception {
        mockMvc.perform(get("/probe/biz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("51101"));
    }

    @Test
    void jenkinsBizException_carriesStructuredData() throws Exception {
        mockMvc.perform(get("/probe/biz-data"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("51000"))
                .andExpect(jsonPath("$.data.errors[0].field").value("account"));
    }

    // ---------- 3. Validation failures: code + field-level errors ----------

    @Test
    void methodArgumentNotValid_returns200WithFieldErrors() throws Exception {
        mockMvc.perform(post("/probe/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"account\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("51000"))
                .andExpect(jsonPath("$.data.errors[0].field").value("account"))
                .andExpect(jsonPath("$.msg").isNotEmpty());
    }

    // ---------- 4. Fallback: 500 + generic text + traceId, no raw exception leakage ----------

    @Test
    void unhandledException_returns500WithTraceIdAndNoRawMessage() throws Exception {
        mockMvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("51999"))
                .andExpect(jsonPath("$.data.traceId").isNotEmpty())
                .andExpect(jsonPath("$.msg").value(
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret-sql-leak"))));
    }

    // ---------- 5. Shared semantic exceptions keep their status-code contract ----------

    @Test
    void gimException_stillReturns200WithOwnCode() throws Exception {
        mockMvc.perform(get("/probe/gim"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("4203"));
    }

    @Data
    public static class ProbeForm {
        @NotBlank(message = "Account cannot be empty")
        private String account;
    }

    @RestController
    static class ProbeController {

        @GetMapping("/probe/legacy-conflict")
        public void legacyConflict() {
            throw new IllegalStateException("Service [demo] already has a deploy task running");
        }

        @GetMapping("/probe/legacy-iae")
        public void legacyIae() {
            throw new IllegalArgumentException("A new user must have a password");
        }

        @GetMapping("/probe/legacy-ise")
        public void legacyIse() {
            throw new IllegalStateException("Task is not in pending-approval state");
        }

        @GetMapping("/probe/legacy-not-found")
        public void legacyNotFound() {
            throw new IllegalArgumentException("User not found");
        }

        @GetMapping("/probe/biz")
        public void biz() {
            throw new JenkinsBizException(JenkinsErrorCode.DEPLOY_CONFLICT, "Service [demo] already has a deploy task running");
        }

        @GetMapping("/probe/biz-data")
        public void bizData() {
            throw new JenkinsBizException(JenkinsErrorCode.VALIDATION_FAILED, "Invalid parameters",
                    java.util.Map.of("errors", java.util.List.of(java.util.Map.of(
                            "field", "account", "message", "Account cannot be empty"))));
        }

        @PostMapping("/probe/validate")
        public void validate(@Valid @RequestBody ProbeForm form) {
        }

        @GetMapping("/probe/boom")
        public void boom() {
            throw new RuntimeException("secret-sql-leak: StatementCallback; bad SQL");
        }

        @GetMapping("/probe/gim")
        public void gim() {
            throw new GimException("4203", "No permission to access this resource");
        }
    }
}
