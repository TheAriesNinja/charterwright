package com.ariesninja.charterwright.ai;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiProviderConfigTest {

    @Test
    void defaultsMatchSafeDisabledBaseline() {
        AiProviderConfig defaults = AiProviderConfig.defaults();

        assertEquals(AiProviderMode.DISABLED, defaults.mode());
        assertEquals("http://localhost:11434/api", defaults.baseUrl());
        assertEquals("llama3.1:8b", defaults.model());
        assertNull(defaults.apiKey());
        assertFalse(defaults.hasApiKey());
        assertEquals(20, defaults.requestTimeoutSeconds());
        assertEquals(2, defaults.maxConcurrentRequests());
        assertEquals(10, defaults.perPlayerCooldownSeconds());
        assertEquals(24, defaults.maxFootprintWidth());
        assertEquals(24, defaults.maxFootprintLength());
        assertEquals(3, defaults.maxFloors());
        assertFalse(defaults.allowLocalLan());

        // Safe fallback when NeoForge SERVER_SPEC is not loaded in standalone tests
        assertEquals(AiProviderMode.DISABLED, AiProviderConfig.fromServerConfig().mode());
    }

    @Test
    void redactsApiKeyInToStringToRedactedStringAndErrorMessages() {
        String secret = "sk-test-super-secret-987654321";
        AiProviderConfig config = new AiProviderConfig(
                AiProviderMode.OPENAI_COMPATIBLE,
                "https://api.openai.com/v1",
                "gpt-4o-mini",
                secret,
                20,
                2,
                10,
                24,
                24,
                3,
                false
        );

        assertTrue(config.hasApiKey());
        assertFalse(config.toRedactedString().contains(secret));
        assertFalse(config.toString().contains(secret));
        assertTrue(config.toRedactedString().contains("<redacted>"));

        String rawError = "Auth failed using token " + secret + " against endpoint";
        String safeError = config.redactSecret(rawError);
        assertFalse(safeError.contains(secret));
        assertTrue(safeError.contains("<redacted>"));

        AiProviderConfig blankKeyConfig = new AiProviderConfig(
                AiProviderMode.OLLAMA,
                "http://localhost:11434",
                "llama3.1",
                "   ",
                20,
                2,
                10,
                24,
                24,
                3,
                false
        );
        assertNull(blankKeyConfig.apiKey());
        assertFalse(blankKeyConfig.hasApiKey());
        assertTrue(blankKeyConfig.toRedactedString().contains("<none>"));
    }
}
