package com.processVisualisation.virtualKitchen.recipe.share;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Builds the two URLs of a share link:
 * <ul>
 *   <li>the <b>share URL</b> ({@code app.share.public-base-url} + {@code /s/r/{token}}), the one people post. It is
 *       served by this backend as a small HTML page carrying Open Graph tags, because social-network crawlers don't
 *       run the single-page app; browsers are redirected on to the app page. Hosting may proxy {@code /s/*} from the
 *       frontend's domain and set the base URL to that domain;</li>
 *   <li>the <b>app URL</b> ({@code app.frontend.base-url} + {@code /r/{token}}), the frontend's public recipe page.</li>
 * </ul>
 * Neither has to be set for a link that works: without the first, people post the app URL (it opens the recipe, only
 * without a preview card); without the second, the site is the first allowed frontend origin that isn't this computer.
 */
@Component
public class ShareUrls {

    public static final String SHARE_PATH = "/s/r/";
    public static final String APP_PATH = "/r/";

    private static final String LOCAL_SITE = "http://localhost:5173";
    private static final String LOCAL_ORIGIN = "https?://(localhost|127\\.0\\.0\\.1|\\[::1])(:\\d+)?";

    /** Empty when it isn't set. */
    private final String shareBaseUrl;
    private final String frontendBaseUrl;

    public ShareUrls(@Value("${app.share.public-base-url:}") String shareBaseUrl,
                     @Value("${app.frontend.base-url:}") String frontendBaseUrl,
                     @Value("${app.cors.allowed-origins:}") List<String> allowedOrigins) {
        this.shareBaseUrl = trimSlash(shareBaseUrl);
        String configured = trimSlash(frontendBaseUrl);
        this.frontendBaseUrl = configured.isEmpty() ? siteAmong(allowedOrigins) : configured;
    }

    public String shareUrl(String token) {
        return shareBaseUrl.isEmpty() ? appUrl(token) : shareBaseUrl + SHARE_PATH + token;
    }

    public String appUrl(String token) {
        return frontendBaseUrl + APP_PATH + token;
    }

    public String frontendBaseUrl() {
        return frontendBaseUrl;
    }

    /** The deployed site: a server that allows its website to call it already knows the address. */
    private static String siteAmong(List<String> allowedOrigins) {
        return allowedOrigins.stream()
                .map(ShareUrls::trimSlash)
                .filter(origin -> !origin.isEmpty() && !origin.matches(LOCAL_ORIGIN))
                .findFirst()
                .orElse(LOCAL_SITE);
    }

    private static String trimSlash(String url) {
        String trimmed = url == null ? "" : url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
