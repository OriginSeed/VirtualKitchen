package com.processVisualisation.virtualKitchen.feedback;

import com.processVisualisation.virtualKitchen.auth.service.AppMailProperties;
import com.processVisualisation.virtualKitchen.auth.service.ResendEmailClient;
import com.processVisualisation.virtualKitchen.recipe.share.ShareUrls;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FeedbackNotifierTest {

    private static Feedback feedback(String description) {
        Feedback feedback = new Feedback();
        feedback.setId("f1");
        feedback.setType(FeedbackType.IMPROVEMENT);
        feedback.setTitle("Dark   mode\nfor cook mode");
        feedback.setDescription(description);
        feedback.setContext(Map.of("page", "/kitchen/recipes"));
        return feedback;
    }

    @Test
    void theNoteNamesTheReportButNotTheReporter() {
        String body = FeedbackNotifier.body(feedback("x".repeat(900)), "https://app.example/kitchen/admin/feedback?id=f1");

        assertThat(FeedbackNotifier.subject(feedback("x"))).isEqualTo("[Virtual Kitchen feedback] Idea: Dark mode for cook mode");
        assertThat(body).contains("Page: /kitchen/recipes").contains("https://app.example/kitchen/admin/feedback?id=f1");
        assertThat(body).contains("x".repeat(FeedbackNotifier.EXCERPT) + "…").doesNotContain("x".repeat(FeedbackNotifier.EXCERPT + 1));
    }

    @Test
    void sendsToConfiguredAddressesAndSurvivesFailures() {
        ResendEmailClient email = mock(ResendEmailClient.class);
        AppMailProperties mail = new AppMailProperties();
        mail.setFrom("Kitchen <no-reply@example.com>");
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(email.send(anyString(), eq("a@example.com"), anyString(), anyString()))
                .thenThrow(new IllegalStateException("send failed"));
        FeedbackNotifier notifier = new FeedbackNotifier(email, mail, mongo,
                new ShareUrls("http://api", "https://app.example", List.of()), "a@example.com, b@example.com", true);

        assertThatCode(() -> notifier.send(feedback("Please add it"))).doesNotThrowAnyException();

        verify(email, times(2)).send(eq("Kitchen <no-reply@example.com>"), anyString(), anyString(), anyString());
        verifyNoInteractions(mongo);
    }

    @Test
    void doesNothingWhenTurnedOff() {
        ResendEmailClient email = mock(ResendEmailClient.class);
        FeedbackNotifier notifier = new FeedbackNotifier(email, new AppMailProperties(), mock(MongoTemplate.class),
                new ShareUrls("http://api", "https://app.example", List.of()), "", false);

        notifier.notifyNew(feedback("x"));

        verify(email, times(0)).send(any(), any(), any(), any());
    }
}
