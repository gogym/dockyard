package com.dockyard.server.module.credential.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Credential resolver (decoupling entry point for step executors referencing credentials by name)
 */
@Component
@RequiredArgsConstructor
public class CredentialResolver {

    private final CredentialManager credentialManager;

    /**
     * Resolve an enabled credential by name (returns the decrypted plaintext)
     */
    public CredentialManager.CredentialValue resolve(String name) {
        return credentialManager.resolve(name);
    }
}
