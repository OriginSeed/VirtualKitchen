package com.processVisualisation.virtualKitchen.analytics.event;

import jakarta.servlet.http.HttpServletRequest;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Coarse, non-identifying facts about the caller's client, read from request headers on the request thread (the
 * event is written later on another thread). The raw User-Agent and IP address are never kept.
 *
 * @param country ISO 3166 alpha-2 code from a CDN / proxy geo header, or null when the app is not behind one
 */
public record ClientInfo(String device, String os, String browser, String language, String country) {

    public static final ClientInfo UNKNOWN = new ClientInfo(null, null, null, null, null);

    /** Geo headers set by common CDNs / load balancers. Spoofable, which is acceptable for coarse statistics. */
    private static final List<String> COUNTRY_HEADERS = List.of(
            "CF-IPCountry", "CloudFront-Viewer-Country", "X-Vercel-IP-Country", "X-Country-Code", "X-AppEngine-Country");
    private static final Pattern COUNTRY = Pattern.compile("^[A-Z]{2}$");
    private static final Pattern LANGUAGE = Pattern.compile("^[a-z]{2,3}$");

    public static ClientInfo from(HttpServletRequest request) {
        if (request == null) {
            return UNKNOWN;
        }
        String ua = request.getHeader("User-Agent");
        return new ClientInfo(device(ua), os(ua), browser(ua), language(request.getHeader("Accept-Language")),
                country(request));
    }

    static String device(String ua) {
        if (ua == null) {
            return null;
        }
        String s = ua.toLowerCase(Locale.ROOT);
        if (s.contains("ipad") || s.contains("tablet") || (s.contains("android") && !s.contains("mobile"))) {
            return "tablet";
        }
        if (s.contains("mobi") || s.contains("iphone") || s.contains("android")) {
            return "mobile";
        }
        return "desktop";
    }

    static String os(String ua) {
        if (ua == null) {
            return null;
        }
        String s = ua.toLowerCase(Locale.ROOT);
        if (s.contains("android")) return "android";
        if (s.contains("iphone") || s.contains("ipad") || s.contains("ipod")) return "ios";
        if (s.contains("windows")) return "windows";
        if (s.contains("mac os x") || s.contains("macintosh")) return "macos";
        if (s.contains("cros")) return "chromeos";
        if (s.contains("linux")) return "linux";
        return "other";
    }

    static String browser(String ua) {
        if (ua == null) {
            return null;
        }
        String s = ua.toLowerCase(Locale.ROOT);
        // Order matters: Edge and Opera also say "chrome", Chrome also says "safari".
        if (s.contains("edg/")) return "edge";
        if (s.contains("opr/") || s.contains("opera")) return "opera";
        if (s.contains("samsungbrowser")) return "samsung";
        if (s.contains("firefox") || s.contains("fxios")) return "firefox";
        if (s.contains("chrome") || s.contains("crios")) return "chrome";
        if (s.contains("safari")) return "safari";
        return "other";
    }

    static String language(String acceptLanguage) {
        if (acceptLanguage == null || acceptLanguage.isBlank()) {
            return null;
        }
        String first = acceptLanguage.split(",")[0].trim().split("[-;_]")[0].toLowerCase(Locale.ROOT);
        return LANGUAGE.matcher(first).matches() ? first : null;
    }

    static String country(HttpServletRequest request) {
        for (String header : COUNTRY_HEADERS) {
            String value = request.getHeader(header);
            if (value != null) {
                String code = value.trim().toUpperCase(Locale.ROOT);
                // "XX" / "T1" are Cloudflare's unknown / Tor markers.
                if (COUNTRY.matcher(code).matches() && !"XX".equals(code)) {
                    return code;
                }
            }
        }
        return null;
    }
}
