package com.processVisualisation.virtualKitchen.recipe.share;

/**
 * A recipe's public share link.
 *
 * @param token    the link's token
 * @param shareUrl the URL to post (it shows a rich preview on social networks)
 * @param appUrl   the app's public recipe page the share URL leads to
 */
public record ShareLinkDTO(String token, String shareUrl, String appUrl) {
}
