package com.propertyapp.storage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ImageUploadServiceTest {

    private final ImageProcessor processor = mock(ImageProcessor.class);
    private final ImageUploadService service = new ImageUploadService(processor, mock(StorageService.class));
    private final ImageProcessor.Result result =
            new ImageProcessor.Result(new byte[1], new byte[1], ".jpg", "image/jpeg", 1, 1);

    /** A 512 MB server cannot decode several large photos at once. */
    @Test
    void decodesOnePhotoAtATime() {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger mostAtOnce = new AtomicInteger();
        when(processor.process(any())).thenAnswer(call -> {
            mostAtOnce.accumulateAndGet(running.incrementAndGet(), Math::max);
            Thread.sleep(20);
            running.decrementAndGet();
            return result;
        });

        try (ExecutorService pool = Executors.newFixedThreadPool(6)) {
            List<CompletableFuture<String>> uploads = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                uploads.add(CompletableFuture.supplyAsync(() -> service.store(new byte[1]), pool));
            }
            uploads.forEach(CompletableFuture::join);
        }

        assertThat(mostAtOnce.get()).isEqualTo(1);
    }

    @Test
    void aRefusedPhotoDoesNotBlockTheNextOne() {
        when(processor.process(any())).thenThrow(new IllegalArgumentException("bad")).thenReturn(result);

        assertThatThrownBy(() -> service.store(new byte[1])).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.store(new byte[1])).startsWith("images/");
    }
}
