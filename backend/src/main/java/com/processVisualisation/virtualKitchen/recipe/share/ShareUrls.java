package com.processVisualisation.virtualKitchen.recipe.share;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Builds the two URLs of a share link:
 * <ul>
 *   <li>the <b>share URL</b> ({@code app.share.public-base-url} + {@code /s/r/{token}}), the one people post. It is
 *       served by this backend as a small HTML page carrying Open Graph tags, because social-network crawlers don't
 *       run the single-page app; browsers are redirected on to the app page. Hosting may proxy {@code /s/*} from the
 *       frontend's domain and set the base URL to that domain;</li>
 *   <li>the <b>app URL</b> ({@code app.frontend.base-url} + {@code /r/{token}}), the frontend's public recipe page.</li>
 * </ul>
 */
@Component
public class ShareUrls {

    public static final String SHARE_PATH = "/s/r/";
    public static final String APP_PATH = "/r/";

    private final String shareBaseUrl;
    private final String frontendBaseUrl;

    public ShareUrls(@Value("${app.share.public-base-url:http://localhost:8080}") String shareBaseUrl,
                     @Value("${app.frontend.base-url:http://localhost:5173}") String frontendBaseUrl) {
        this.shareBaseUrl = trimSlash(shareBaseUrl);
        this.frontendBaseUrl = trimSlash(frontendBaseUrl);
    }

    public String shareUrl(String token) {
        return shareBaseUrl + SHARE_PATH + token;
    }

    public String appUrl(String token) {
        return frontendBaseUrl + APP_PATH + token;
    }

    public String frontendBaseUrl() {
        return frontendBaseUrl;
    }

    private static String trimSlash(String url) {
        String trimmed = url == null ? "" : url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
