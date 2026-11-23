package com.dockyard.server.module.credential.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.PageUtils;
import com.dockyard.server.module.credential.repository.DeployCredentialRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.domain.entity.DeployCredential;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.CredentialListReq;
import com.dockyard.server.domain.dto.req.CredentialSaveReq;
import com.dockyard.server.domain.dto.resp.CredentialResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Credential management: centralizes git tokens / registry account-password pairs etc., stored encrypted,
 * referenced by name from pipeline step config.credential
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CredentialManager {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DeployCredentialRepository credentialRepository;
    private final DeployServiceRepository serviceRepository;
    private final CredentialCipher credentialCipher;

    /**
     * Paged query
     */
    public PageInfo<CredentialResp> getList(CredentialListReq req) {
        LambdaQueryWrapper<DeployCredential> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(StringUtils.hasText(req.getName()), DeployCredential::getName, req.getName())
               .eq(StringUtils.hasText(req.getType()), DeployCredential::getType, req.getType())
               .eq(req.getStatus() != null, DeployCredential::getStatus, req.getStatus())
               .orderByAsc(DeployCredential::getName);

        Page<DeployCredential> page = new Page<>(req.getPageNum(), req.getPageSize());
        Page<DeployCredential> resultPage = credentialRepository.selectPage(page, wrapper);
        return PageUtils.of(resultPage, this::convertToResp);
    }

    /**
     * Enabled credentials (step orchestrator dropdown)
     */
    public List<CredentialResp> listEnabled() {
        return credentialRepository.findEnabled().stream()
                .map(this::convertToResp)
                .toList();
    }

    /**
     * Create/update (an empty secret on edit means keep the existing ciphertext)
     */
    public CredentialResp save(CredentialSaveReq req) {
        req.validate();
        DeployCredential credential;
        if (req.getId() != null) {
            credential = requireCredential(req.getId());
            DeployCredential sameName = credentialRepository.findByName(req.getName());
            if (sameName != null && !sameName.getId().equals(req.getId())) {
                throw new IllegalArgumentException("Credential name already exists: " + req.getName());
            }
        } else {
            if (req.getSecret() == null || req.getSecret().isBlank()) {
                throw new IllegalArgumentException("A new credential requires a secret");
            }
            if (CredentialCipher.isMasked(req.getSecret())) {
                throw new IllegalArgumentException("The secret of a new credential cannot be the masked echo value; enter the real password or private key");
            }
            if (credentialRepository.findByName(req.getName()) != null) {
                throw new IllegalArgumentException("Credential name already exists: " + req.getName());
            }
            credential = new DeployCredential();
        }

        credential.setName(req.getName());
        credential.setType(req.getType());
        credential.setUsername(StringUtils.hasText(req.getUsername()) ? req.getUsername().trim() : null);
        // The mask is the echo value from the query API: submitting it unchanged means "not modified"; otherwise the real secret is overwritten with ******
        if (req.getSecret() != null && !req.getSecret().isBlank() && !CredentialCipher.isMasked(req.getSecret())) {
            credential.setSecret(credentialCipher.encrypt(req.getSecret()));
        }
        credential.setRemark(req.getRemark());
        credential.setStatus(req.getStatus() == null ? 1 : req.getStatus());

        if (credential.getId() == null) {
            credentialRepository.insert(credential);
        } else {
            credentialRepository.updateById(credential);
        }
        log.info("Saved credential: {} (type={})", credential.getName(), credential.getType());
        return convertToResp(credential);
    }

    /**
     * Delete (credentials referenced by pipelines are rejected)
     */
    public void delete(Long id) {
        DeployCredential credential = requireCredential(id);
        List<DeployService> referencing = findReferencingServices(credential.getName());
        if (!referencing.isEmpty()) {
            String names = String.join(", ", referencing.stream().map(DeployService::getName).toList());
            throw new IllegalStateException("Credential [" + credential.getName() + "] is referenced by service pipelines: " + names + "; remove the references first");
        }
        credentialRepository.deleteById(credential.getId());
        log.info("Deleted credential: {}", credential.getName());
    }

    /**
     * Resolves a credential by name (internal to the execution chain; returns the decrypted plaintext)
     */
    public CredentialValue resolve(String name) {
        DeployCredential credential = credentialRepository.findByName(name);
        if (credential == null) {
            throw new IllegalArgumentException("Credential not found: " + name);
        }
        if (credential.getStatus() == null || credential.getStatus() != 1) {
            throw new IllegalArgumentException("Credential is disabled: " + name);
        }
        String plain = credentialCipher.decrypt(credential.getSecret());
        if (plain == null) {
            throw new IllegalArgumentException("Credential decryption failed, re-enter it: " + name);
        }
        return new CredentialValue(credential.getName(), credential.getType(),
                credential.getUsername(), plain);
    }

    /**
     * Whether the credential name exists and is enabled (validates references when saving a service)
     */
    public boolean existsEnabled(String name) {
        DeployCredential credential = credentialRepository.findByName(name);
        return credential != null && credential.getStatus() != null && credential.getStatus() == 1;
    }

    /**
     * Scans services referencing a credential name (any occurrence by name in the pipeline_steps JSON counts as a reference)
     */
    private List<DeployService> findReferencingServices(String credentialName) {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        wrapper.like(DeployService::getPipelineSteps, "\"" + credentialName + "\"");
        return serviceRepository.selectList(wrapper);
    }

    private DeployCredential requireCredential(Long id) {
        DeployCredential credential = credentialRepository.selectById(id);
        if (credential == null) {
            throw new IllegalArgumentException("Credential not found");
        }
        return credential;
    }

    private CredentialResp convertToResp(DeployCredential credential) {
        return CredentialResp.builder()
                .id(credential.getId())
                .name(credential.getName())
                .type(credential.getType())
                .username(credential.getUsername())
                .secretMasked(credentialCipher.mask(credential.getSecret()))
                .remark(credential.getRemark())
                .status(credential.getStatus())
                .createdAt(credential.getCreatedAt() == null ? null : credential.getCreatedAt().format(FORMATTER))
                .updatedAt(credential.getUpdatedAt() == null ? null : credential.getUpdatedAt().format(FORMATTER))
                .build();
    }

    /**
     * Decrypted credential value (internal to the execution chain, never returned to callers)
     *
     * @param name     credential name
     * @param type     type
     * @param username username (registry/username_password type)
     * @param secret   secret plaintext
     */
    public record CredentialValue(String name, String type, String username, String secret) {
    }
}
