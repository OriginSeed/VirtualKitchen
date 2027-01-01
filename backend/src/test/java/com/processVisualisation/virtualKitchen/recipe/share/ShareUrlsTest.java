package com.processVisualisation.virtualKitchen.recipe.share;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Where a shared recipe's link points, with and without the two addresses configured. */
class ShareUrlsTest {

    private static final List<String> LOCAL = List.of("http://localhost:5173", "http://127.0.0.1:5173");

    @Test
    void usesTheConfiguredAddresses() {
        ShareUrls urls = new ShareUrls("https://api.example/", "https://app.example/", List.of("https://other.example"));

        assertThat(urls.shareUrl("tok")).isEqualTo("https://api.example/s/r/tok");
        assertThat(urls.appUrl("tok")).isEqualTo("https://app.example/r/tok");
    }

    @Test
    void aDeployedServerWithoutThemSharesTheSiteItAllowsNeverLocalhost() {
        ShareUrls urls = new ShareUrls("", "", List.of("http://localhost:5173", " https://app.example/ ", "https://b.example"));

        assertThat(urls.shareUrl("tok")).isEqualTo("https://app.example/r/tok");
        assertThat(urls.appUrl("tok")).isEqualTo("https://app.example/r/tok");
        assertThat(urls.frontendBaseUrl()).isEqualTo("https://app.example");
    }

    @Test
    void theAndroidAppsOwnAddressIsNeverShared() {
        ShareUrls urls = new ShareUrls("", "", List.of("https://localhost", "https://app.example"));

        assertThat(urls.shareUrl("tok")).isEqualTo("https://app.example/r/tok");
    }

    @Test
    void aSiteThatOnlyStartsLikeLocalhostIsNotLocal() {
        assertThat(new ShareUrls("", "", List.of("https://localhost.example")).shareUrl("tok"))
                .isEqualTo("https://localhost.example/r/tok");
    }

    @Test
    void onADevelopersComputerTheLinkOpensTheLocalSite() {
        assertThat(new ShareUrls("", "", LOCAL).shareUrl("tok")).isEqualTo("http://localhost:5173/r/tok");
        assertThat(new ShareUrls("", "", List.of()).shareUrl("tok")).isEqualTo("http://localhost:5173/r/tok");
    }
}
