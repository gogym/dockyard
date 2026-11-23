package com.dockyard.server.ssh;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Windows build machine PowerShell script delivery unit tests: the script travels through stdin,
 * and the payload must be a single line.
 * <p>
 * Two pitfalls confirmed by real testing: under {@code -Command -}, powershell.exe parses the input
 * incrementally line by line, so multi-line blocks (function bodies, foreach bodies) are discarded
 * as a whole at EOF without any error (manifesting as probes always coming back empty); if the
 * script is instead carried by {@code -EncodedCommand} on the command line, the Base64 of a long
 * script exceeds cmd's 8191-character command-line limit.
 */
class SshExecutorPowerShellInputTest {

    private static final String SCRIPT = String.join("\n",
            "$ErrorActionPreference='SilentlyContinue'",
            "function Send-Found([string]$t,[string]$h) {",
            "  if (-not $h) { return }",
            "  \"F|$t|$h\"",
            "}",
            "Send-Found 'jdk' 'D:\\tools\\jdk-21'");

    /** Decodes the Base64 segment carried in the payload and restores the original script. */
    private static String decodeScript(String payload) {
        int start = payload.indexOf("FromBase64String('") + "FromBase64String('".length();
        String encoded = payload.substring(start, payload.indexOf("')))", start));
        return new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
    }

    @Test
    void commandItselfCarriesNoScriptSoQuotingHellIsAvoided() {
        assertTrue(SshExecutor.WINDOWS_POWER_SHELL_COMMAND.endsWith("-Command -"),
                "the script body must go through stdin, never be assembled into the command line");
    }

    @Test
    void payloadIsSingleLineSoMultiLineBlocksSurviveParsing() {
        String payload = new String(SshExecutor.powerShellInput(SCRIPT), StandardCharsets.US_ASCII);
        assertEquals(1, payload.chars().filter(c -> c == '\n').count(),
                "the whole script must be compressed into a single statement line");
        assertEquals(-1, payload.indexOf('\r'));
        assertTrue(payload.startsWith("$OutputEncoding="));
    }

    @Test
    void payloadCarriesWholeScript() {
        String payload = new String(SshExecutor.powerShellInput(SCRIPT), StandardCharsets.US_ASCII);
        assertEquals(SCRIPT, decodeScript(payload));
    }

    @Test
    void longScriptIsFineBecauseItDoesNotGoOnCommandLine() {
        String big = SCRIPT + "\n".repeat(20000);
        String payload = new String(SshExecutor.powerShellInput(big), StandardCharsets.US_ASCII);
        assertTrue(payload.length() > 8191,
                "payload length may exceed cmd's command-line limit; it goes through stdin, not the command line");
        assertEquals(big, decodeScript(payload));
    }
}
