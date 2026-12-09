package com.ariesninja.charterwright.ai;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EndpointValidatorTest {

    @Test
    void allowsValidHttpsAndLocalLoopbackOllamaEndpoints() {
        assertTrue(EndpointValidator.validate("http://localhost:11434").valid());
        assertTrue(EndpointValidator.validate("http://localhost:11434/v1").valid());
        assertTrue(EndpointValidator.validate("http://127.0.0.1:11434").valid());
        assertTrue(EndpointValidator.validate("http://[::1]:11434").valid());
        assertTrue(EndpointValidator.validate("https://localhost:8443/v1").valid());
        assertTrue(EndpointValidator.validate("https://api.openai.com/v1").valid());
    }

    @Test
    void rejectsMalformedSchemesUserinfoAndNonLoopbackHttp() {
        assertFalse(EndpointValidator.validate((String) null).valid());
        assertFalse(EndpointValidator.validate("   ").valid());
        assertFalse(EndpointValidator.validate("not a url").valid());
        assertFalse(EndpointValidator.validate("file:///etc/passwd").valid());
        assertFalse(EndpointValidator.validate("ftp://example.com/model").valid());
        assertFalse(EndpointValidator.validate("https://user:pass@api.openai.com/v1").valid());
        assertFalse(EndpointValidator.validate("https://api.openai.com/v1#frag").valid());
        assertFalse(EndpointValidator.validate("http://api.openai.com/v1").valid(),
                "Non-loopback plain HTTP must be rejected");
        assertFalse(EndpointValidator.validate("http://example.org:11434").valid());
    }

    @Test
    void blocksCloudMetadataLinkLocalUnspecifiedAndObfuscatedIpsEvenWithAllowLocalLan() {
        String[] alwaysBlocked = {
                "https://169.254.169.254/latest/meta-data/",
                "http://169.254.169.254/latest/meta-data/",
                "https://169.254.10.20/api",
                "https://0.0.0.0:8080/v1",
                "https://[::]:8080/v1",
                "https://[fe80::1]:8080/v1",
                "https://[::ffff:169.254.169.254]/v1",
                "https://metadata.google.internal/computeMetadata/v1/",
                "https://2852039166/latest/meta-data/",
                "https://0177.0.0.1:11434",
                "https://0x7f.0.0.1:11434"
        };

        for (String url : alwaysBlocked) {
            assertFalse(EndpointValidator.validate(url, false).valid(),
                    "Should block (lan=false): " + url);
            assertFalse(EndpointValidator.validate(url, true).valid(),
                    "Should STILL block (lan=true): " + url);
        }
    }

    @Test
    void blocksPrivateLanByDefaultAndRequiresHttpsWhenAllowed() {
        String[] privateHttps = {
                "https://10.0.0.5:8443/v1",
                "https://172.16.0.1/v1",
                "https://172.31.255.10/v1",
                "https://192.168.1.50:8443/v1",
                "https://[fc00::1]:8443/v1",
                "https://[fd12:3456:789a::1]:8443/v1"
        };

        for (String url : privateHttps) {
            assertFalse(EndpointValidator.validate(url, false).valid(),
                    "Private LAN must be blocked by default: " + url);
            assertTrue(EndpointValidator.validate(url, true).valid(),
                    "Private LAN HTTPS should pass when allowLocalLan=true: " + url);
        }

        // Plain HTTP on private LAN remains blocked even when allowLocalLan=true
        assertFalse(EndpointValidator.validate("http://192.168.1.50:11434", true).valid());
        assertFalse(EndpointValidator.validate("http://10.0.0.5:11434", true).valid());
    }

    @Test
    void blocksDomainsResolvingToPrivateOrMetadataIpsViaHostResolver() {
        EndpointValidator.HostResolver metadataResolver =
                host -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{(byte) 169, (byte) 254, (byte) 169, (byte) 254})};
        assertFalse(EndpointValidator.validate("https://evil.example.com/v1", true, metadataResolver).valid());

        EndpointValidator.HostResolver lanResolver =
                host -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{10, 0, 0, 42})};
        assertFalse(EndpointValidator.validate("https://internal.example.com/v1", false, lanResolver).valid());
        assertTrue(EndpointValidator.validate("https://internal.example.com/v1", true, lanResolver).valid());

        EndpointValidator.HostResolver publicResolver =
                host -> new InetAddress[]{InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})};
        assertTrue(EndpointValidator.validate("https://api.example.com/v1", false, publicResolver).valid());
    }

    @Test
    void validatesWholeAiProviderConfig() {
        assertFalse(EndpointValidator.validate(AiProviderConfig.defaults()).valid(), "DISABLED config must reject");

        AiProviderConfig validOllama = new AiProviderConfig(
                AiProviderMode.OLLAMA, "http://localhost:11434", "llama3.1", null,
                20, 2, 10, 24, 24, 3, false);
        assertTrue(EndpointValidator.validate(validOllama).valid());

        AiProviderConfig badRemoteHttp = new AiProviderConfig(
                AiProviderMode.OPENAI_COMPATIBLE, "http://api.openai.com/v1", "gpt-4o-mini", "sk-test",
                20, 2, 10, 24, 24, 3, false);
        assertFalse(EndpointValidator.validate(badRemoteHttp).valid());
    }
}
