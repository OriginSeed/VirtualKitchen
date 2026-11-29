package com.processVisualisation.virtualKitchen.feedback;

import com.processVisualisation.virtualKitchen.auth.event.UserDeletedEvent;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.MyFeedback;
import com.processVisualisation.virtualKitchen.feedback.FeedbackDtos.SubmitRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FeedbackServiceTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H'};

    private FeedbackRepository repository;
    private FeedbackScreenshotStore screenshots;
    private FeedbackNotifier notifier;
    private FeedbackService service;

    @BeforeEach
    void setUp() {
        repository = mock(FeedbackRepository.class);
        screenshots = mock(FeedbackScreenshotStore.class);
        notifier = mock(FeedbackNotifier.class);
        service = new FeedbackService(repository, screenshots, notifier, mock(MongoTemplate.class));
        when(repository.save(any())).thenAnswer(call -> {
            Feedback feedback = call.getArgument(0);
            if (feedback.getId() == null) feedback.setId("f1");
            return feedback;
        });
    }

    private static SubmitRequest request() {
        return new SubmitRequest(FeedbackType.BUG, "  Steps vanish  ", " The steps disappear after saving. ",
                Map.of("page", "/kitchen/recipes/5/tool/editor"), 5L);
    }

    @Test
    void savesTheReportTrimmedAndNotifiesAdmins() {
        MyFeedback result = service.submit(7L, request(), null);

        ArgumentCaptor<Feedback> saved = ArgumentCaptor.forClass(Feedback.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getUserId()).isEqualTo(7L);
        assertThat(saved.getValue().getTitle()).isEqualTo("Steps vanish");
        assertThat(saved.getValue().getStatus()).isEqualTo(FeedbackStatus.NEW);
        assertThat(saved.getValue().getContext()).containsEntry("page", "/kitchen/recipes/5/tool/editor");
        assertThat(result.hasScreenshot()).isFalse();
        verify(notifier).notifyNew(saved.getValue());
        verifyNoInteractions(screenshots);
    }

    @Test
    void storesAPngScreenshotPrivately() {
        when(screenshots.store(any(), eq("image/png"), eq(7L))).thenReturn("blob1");

        MyFeedback result = service.submit(7L, request(), new MockMultipartFile("screenshot", "s.png", "image/png", PNG));

        assertThat(result.hasScreenshot()).isTrue();
        verify(screenshots).store(PNG, "image/png", 7L);
    }

    @Test
    void rejectsFilesThatArentImagesWhateverTheyClaim() {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes();

        assertThatThrownBy(() -> service.submit(7L, request(), new MockMultipartFile("screenshot", "s.png", "image/png", html)))
                .isInstanceOf(FeedbackRejectedException.class)
                .hasMessageContaining("PNG, JPEG or WebP");
        verify(repository, never()).save(any());
    }

    @Test
    void rejectsScreenshotsOverTwoMegabytes() {
        byte[] big = new byte[FeedbackService.MAX_SCREENSHOT_BYTES + 1];
        System.arraycopy(PNG, 0, big, 0, PNG.length);

        assertThatThrownBy(() -> service.submit(7L, request(), new MockMultipartFile("screenshot", "s.png", "image/png", big)))
                .isInstanceOf(FeedbackRejectedException.class);
    }

    @Test
    void capsReportsPerUserPerHour() {
        when(repository.countByUserIdAndCreatedAtAfter(eq(7L), any())).thenReturn((long) FeedbackService.MAX_PER_HOUR);

        assertThatThrownBy(() -> service.submit(7L, request(), null)).isInstanceOf(FeedbackRejectedException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void keepsOnlySmallSimpleContext() {
        Map<String, String> context = new LinkedHashMap<>();
        context.put("page", "/kitchen");
        context.put("bad key", "x");
        context.put("$where", "x");
        context.put("blank", "  ");
        context.put("long", "y".repeat(500));
        for (int i = 0; i < 30; i++) context.put("k" + i, "v");

        Map<String, String> clean = FeedbackService.cleanContext(context);

        assertThat(clean).containsEntry("page", "/kitchen").doesNotContainKeys("bad key", "$where", "blank");
        assertThat(clean.get("long")).hasSize(FeedbackService.MAX_CONTEXT_VALUE);
        assertThat(clean).hasSize(FeedbackService.MAX_CONTEXT_ENTRIES);
    }

    @Test
    void recognisesImagesByTheirBytes() {
        assertThat(FeedbackService.imageType(PNG)).isEqualTo("image/png");
        assertThat(FeedbackService.imageType(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0}))
                .isEqualTo("image/jpeg");
        assertThat(FeedbackService.imageType("RIFF....WEBPVP8 ".getBytes())).isEqualTo("image/webp");
        assertThat(FeedbackService.imageType("GIF89a......".getBytes())).isNull();
        assertThat(FeedbackService.imageType(new byte[3])).isNull();
    }

    @Test
    void deletedAccountsTakeTheirReportsAndScreenshots() {
        Feedback withShot = new Feedback();
        withShot.setAttachmentId("blob1");
        when(repository.findByUserId(7L)).thenReturn(List.of(withShot, new Feedback()));
        when(repository.deleteByUserId(7L)).thenReturn(2L);

        service.onUserDeleted(new UserDeletedEvent(7L));

        verify(screenshots).delete("blob1");
        verify(repository).deleteByUserId(7L);
    }

    @Test
    void usersSeeOnlyTheirOwnReports() {
        service.mine(7L);
        verify(repository).findTop50ByUserIdOrderByCreatedAtDesc(7L);
        verify(repository, never()).findTop50ByUserIdOrderByCreatedAtDesc(8L);
    }
}
