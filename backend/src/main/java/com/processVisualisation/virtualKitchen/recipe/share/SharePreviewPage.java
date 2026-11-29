package com.processVisualisation.virtualKitchen.recipe.share;

import org.springframework.web.util.HtmlUtils;

/**
 * The small HTML page behind a share URL. Social networks' link-preview crawlers don't run JavaScript, so this
 * page carries the Open Graph / Twitter card tags they read; a person's browser is sent straight on to the app's
 * public recipe page by a script (crawlers ignore it, so they keep these tags rather than following a meta refresh
 * or canonical link to the bare single-page app). Every value is HTML-escaped, and the redirect target is read from
 * the page's link rather than written into the script.
 */
public final class SharePreviewPage {

    static final String SITE_NAME = "Virtual Kitchen";
    private static final int MAX_DESCRIPTION = 200;

    private SharePreviewPage() {
    }

    /** The preview page for a shared recipe. */
    public static String render(PublicRecipeDTO recipe, String shareUrl, String appUrl) {
        String title = recipe.name() == null || recipe.name().isBlank() ? SITE_NAME : recipe.name().trim();
        String description = describe(recipe);
        StringBuilder html = head(title + " · " + SITE_NAME, appUrl);
        meta(html, "name", "description", description);
        meta(html, "property", "og:type", "article");
        meta(html, "property", "og:site_name", SITE_NAME);
        meta(html, "property", "og:title", title);
        meta(html, "property", "og:description", description);
        meta(html, "property", "og:url", shareUrl);
        meta(html, "name", "twitter:title", title);
        meta(html, "name", "twitter:description", description);
        if (recipe.imageUrl() != null) {
            meta(html, "property", "og:image", recipe.imageUrl());
            meta(html, "name", "twitter:image", recipe.imageUrl());
            meta(html, "name", "twitter:card", "summary_large_image");
        } else {
            meta(html, "name", "twitter:card", "summary");
        }
        return body(html, title, appUrl);
    }

    /** The page for a link that no longer opens a recipe: it sends people to the app's home page. */
    public static String notFound(String homeUrl) {
        StringBuilder html = head("Recipe not available · " + SITE_NAME, homeUrl);
        meta(html, "name", "robots", "noindex");
        meta(html, "property", "og:title", "Recipe not available");
        meta(html, "property", "og:site_name", SITE_NAME);
        return body(html, "This recipe is no longer shared.", homeUrl);
    }

    static String describe(PublicRecipeDTO recipe) {
        String text = recipe.description();
        if (text == null || text.isBlank()) {
            int steps = recipe.steps() == null ? 0 : recipe.steps().size();
            text = (recipe.authorName() != null ? "A recipe by " + recipe.authorName() : "A recipe")
                    + (steps > 0 ? ", " + steps + " step" + (steps == 1 ? "" : "s") : "")
                    + " on " + SITE_NAME + ".";
        }
        text = text.trim().replaceAll("\\s+", " ");
        return text.length() <= MAX_DESCRIPTION ? text : text.substring(0, MAX_DESCRIPTION - 1).trim() + "…";
    }

    private static StringBuilder head(String title, String targetUrl) {
        StringBuilder html = new StringBuilder(1024);
        html.append("<!doctype html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<title>").append(escape(title)).append("</title>\n");
        return html;
    }

    private static void meta(StringBuilder html, String attribute, String key, String value) {
        html.append("<meta ").append(attribute).append("=\"").append(escape(key)).append("\" content=\"")
                .append(escape(value)).append("\">\n");
    }

    private static String body(StringBuilder html, String heading, String targetUrl) {
        return html.append("</head>\n<body>\n<p>").append(escape(heading)).append("</p>\n")
                .append("<p><a id=\"vk-open\" href=\"").append(escape(targetUrl)).append("\">Open in ").append(SITE_NAME)
                .append("</a></p>\n")
                .append("<script>location.replace(document.getElementById('vk-open').href);</script>\n")
                .append("</body>\n</html>\n")
                .toString();
    }

    private static String escape(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
