package com.propertyapp.storage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Processes an upload and stores both sizes. Returns the full-size key. */
@Slf4j
@RequiredArgsConstructor
public class ImageUploadService {

    private static final long WAIT_SECONDS = 60;

    private final ImageProcessor processor;
    private final StorageService storage;
    /**
     * One photo is decoded at a time. A 12 MP phone photo needs well over 100 MB while it is processed,
     * so a few at once ran a 512 MB server out of memory and took every page down with it.
     */
    private final Semaphore processing = new Semaphore(1, true);

    public String store(byte[] upload) {
        ImageProcessor.Result result = processOneAtATime(upload);
        String key = "images/" + UUID.randomUUID() + result.extension();
        // Card first: a full-size key in the database always has its card next to it.
        storage.put(StorageKeys.cardKeyFor(key), result.card(), result.contentType());
        storage.put(key, result.full(), result.contentType());
        log.info("Stored image {} ({}x{}, {} bytes) in {}", key, result.width(), result.height(),
                result.full().length, storage.kind());
        return key;
    }

    private ImageProcessor.Result processOneAtATime(byte[] upload) {
        try {
            if (!processing.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Image processing is busy");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to process an image", e);
        }
        try {
            return processor.process(upload);
        } finally {
            processing.release();
        }
    }
}
