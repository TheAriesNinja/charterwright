package com.ariesninja.charterwright.ai;

import javax.annotation.Nullable;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * SSRF and transport-security validator for configured AI provider endpoints.
 */
public final class EndpointValidator {

    private static final Set<String> BLOCKED_METADATA_HOSTS = Set.of(
            "metadata.google.internal",
            "metadata.goog",
            "metadata",
            "instance-data"
    );

    public record ValidationResult(boolean valid, @Nullable URI normalizedUri, String reason) {
        public static ValidationResult ok(URI uri) {
            return new ValidationResult(true, uri, "OK");
        }

        public static ValidationResult reject(String reason) {
            return new ValidationResult(false, null, reason);
        }
    }

    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private EndpointValidator() {}

    public static ValidationResult validate(AiProviderConfig config) {
        if (config == null) {
            return ValidationResult.reject("AI provider config must not be null.");
        }
        if (config.mode() == AiProviderMode.DISABLED) {
            return ValidationResult.reject("AI provider mode is DISABLED.");
        }
        return validate(config.baseUrl(), config.allowLocalLan(), null);
    }

    public static ValidationResult validate(String baseUrl) {
        return validate(baseUrl, false, null);
    }

    public static ValidationResult validate(String baseUrl, boolean allowLocalLan) {
        return validate(baseUrl, allowLocalLan, null);
    }

    public static ValidationResult validate(
            @Nullable String baseUrl,
            boolean allowLocalLan,
            @Nullable HostResolver resolver
    ) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return ValidationResult.reject("Endpoint URL must not be blank.");
        }

        URI uri;
        try {
            uri = new URI(baseUrl.trim());
        } catch (URISyntaxException ex) {
            return ValidationResult.reject("Malformed endpoint URL: " + ex.getReason());
        }

        if (uri.getRawUserInfo() != null) {
            return ValidationResult.reject("Endpoint URL must not contain embedded credentials or userinfo.");
        }
        if (uri.getFragment() != null) {
            return ValidationResult.reject("Endpoint URL must not contain a fragment.");
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return ValidationResult.reject("Unsupported endpoint scheme '" + scheme + "'; only http and https are allowed.");
        }

        String rawHost = uri.getHost();
        if (rawHost == null || rawHost.isBlank()) {
            return ValidationResult.reject("Endpoint URL must include a valid host.");
        }
        if (uri.getPort() != -1 && (uri.getPort() < 1 || uri.getPort() > 65535)) {
            return ValidationResult.reject("Endpoint port out of range: " + uri.getPort());
        }

        String host = stripBrackets(rawHost).toLowerCase(Locale.ROOT);

        if (BLOCKED_METADATA_HOSTS.contains(host) || host.endsWith(".metadata.google.internal")) {
            return ValidationResult.reject("Blocked cloud metadata hostname: " + host);
        }

        if (isObfuscatedNumericHost(host)) {
            return ValidationResult.reject("Obfuscated numeric host literals are not permitted: " + host);
        }

        boolean isNumericLiteral = isStandardIpv4Literal(host) || isIpv6Literal(host);
        boolean isLoopback = isLoopbackHostname(host);

        if (isNumericLiteral) {
            InetAddress address;
            try {
                address = InetAddress.getByName(host);
            } catch (UnknownHostException ex) {
                return ValidationResult.reject("Invalid IP literal '" + host + "': " + ex.getMessage());
            }
            String addrRejection = validateAddress(address, allowLocalLan);
            if (addrRejection != null) {
                return ValidationResult.reject(addrRejection);
            }
            isLoopback = address.isLoopbackAddress();
        } else if (resolver != null && !isLoopback) {
            InetAddress[] resolved;
            try {
                resolved = resolver.resolve(host);
            } catch (UnknownHostException ex) {
                return ValidationResult.reject("Failed to resolve host '" + host + "': " + ex.getMessage());
            }
            if (resolved == null || resolved.length == 0) {
                return ValidationResult.reject("Host resolved to no addresses: " + host);
            }
            boolean allLoopback = true;
            for (InetAddress address : resolved) {
                String addrRejection = validateAddress(address, allowLocalLan);
                if (addrRejection != null) {
                    return ValidationResult.reject(addrRejection);
                }
                if (!address.isLoopbackAddress()) {
                    allLoopback = false;
                }
            }
            isLoopback = allLoopback;
        }

        if ("http".equals(scheme) && !isLoopback) {
            return ValidationResult.reject(
                    "Plain HTTP is allowed only on loopback hosts (localhost, 127.0.0.1, ::1); HTTPS is required for " + host);
        }

        return ValidationResult.ok(uri.normalize());
    }

    @Nullable
    private static String validateAddress(InetAddress address, boolean allowLocalLan) {
        if (address.isAnyLocalAddress()) {
            return "Unspecified/wildcard address is blocked: " + address.getHostAddress();
        }
        if (address.isLinkLocalAddress()) {
            return "Link-local / cloud metadata address is blocked: " + address.getHostAddress();
        }
        if (address.isMulticastAddress()) {
            return "Multicast address is blocked: " + address.getHostAddress();
        }
        if (address.isLoopbackAddress()) {
            return null;
        }

        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;

            // 169.254.0.0/16 cloud metadata / link-local
            if (b0 == 169 && b1 == 254) {
                return "Cloud metadata / link-local address is blocked: " + address.getHostAddress();
            }
            // 0.0.0.0/8 "this network"
            if (b0 == 0) {
                return "Unspecified 0.0.0.0/8 address is blocked: " + address.getHostAddress();
            }
            // 127.0.0.0/8 loopback
            if (b0 == 127) {
                return null;
            }
            // Private RFC1918 & CGNAT ranges
            boolean isPrivate = b0 == 10
                    || (b0 == 172 && b1 >= 16 && b1 <= 31)
                    || (b0 == 192 && b1 == 168)
                    || (b0 == 100 && b1 >= 64 && b1 <= 127);
            if (isPrivate && !allowLocalLan) {
                return "Private/LAN address is blocked unless allowLocalLan is enabled: " + address.getHostAddress();
            }
        } else if (bytes.length == 16) {
            int b0 = bytes[0] & 0xFF;
            int b1 = bytes[1] & 0xFF;
            // fe80::/10 link-local
            if (b0 == 0xFE && (b1 & 0xC0) == 0x80) {
                return "IPv6 link-local address is blocked: " + address.getHostAddress();
            }
            // fc00::/7 Unique Local Address (ULA)
            boolean isUla = (b0 & 0xFE) == 0xFC;
            if (isUla && !allowLocalLan) {
                return "Private IPv6 ULA address is blocked unless allowLocalLan is enabled: " + address.getHostAddress();
            }
        } else if (address.isSiteLocalAddress() && !allowLocalLan) {
            return "Private/site-local address is blocked unless allowLocalLan is enabled: " + address.getHostAddress();
        }

        return null;
    }

    private static String stripBrackets(String host) {
        if (host.startsWith("[") && host.endsWith("]") && host.length() >= 2) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    private static boolean isLoopbackHostname(String host) {
        return "localhost".equals(host)
                || host.endsWith(".localhost")
                || "127.0.0.1".equals(host)
                || "::1".equals(host)
                || "0:0:0:0:0:0:0:1".equals(host);
    }

    private static boolean isIpv6Literal(String host) {
        return host.indexOf(':') >= 0;
    }

    private static boolean isStandardIpv4Literal(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) {
                return false;
            }
            if (part.length() > 1 && part.startsWith("0")) {
                return false;
            }
            for (int i = 0; i < part.length(); i++) {
                if (!Character.isDigit(part.charAt(i))) {
                    return false;
                }
            }
            int val = Integer.parseInt(part);
            if (val < 0 || val > 255) {
                return false;
            }
        }
        return true;
    }

    private static boolean isObfuscatedNumericHost(String host) {
        if (isIpv6Literal(host) || isStandardIpv4Literal(host)) {
            return false;
        }
        String[] parts = host.split("\\.", -1);
        if (parts.length < 1 || parts.length > 4) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty()) {
                return false;
            }
            if (!isNumericToken(part)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNumericToken(String token) {
        if (token.startsWith("0x")) {
            if (token.length() <= 2) {
                return false;
            }
            for (int i = 2; i < token.length(); i++) {
                char c = token.charAt(i);
                if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                    return false;
                }
            }
            return true;
        }
        for (int i = 0; i < token.length(); i++) {
            if (!Character.isDigit(token.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
