package com.example.legaldoc.workflow;

import com.example.legaldoc.model.PageRef;
import com.example.legaldoc.service.S3Service;
import com.example.legaldoc.service.ocr.OcrService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class OcrActivitiesImpl implements OcrActivities {

    private final S3Service s3Service;
    private final OcrService ocrService;

    @Override
    public PageRef ocrPageImages(PageRef pageRef, String tmpPrefix) {
        List<String> imageKeys = pageRef.getImageS3Keys();
        if (imageKeys == null || imageKeys.isEmpty()) {
            // Nothing to OCR. Return the ref unchanged so the workflow can
            // still treat fan-out results uniformly.
            return pageRef;
        }
        if (!ocrService.isAvailable()) {
            log.debug("OCR service unavailable; skipping page {}", pageRef.getPageNumber());
            return pageRef;
        }

        log.info("OCR activity: page={} images={}", pageRef.getPageNumber(), imageKeys.size());

        StringBuilder combined = new StringBuilder();
        int ocrd = 0;
        for (int i = 0; i < imageKeys.size(); i++) {
            String key = imageKeys.get(i);
            byte[] bytes;
            try {
                bytes = s3Service.downloadFileAsBytes(key);
            } catch (IOException e) {
                log.warn("OCR: could not fetch image {}: {}", key, e.getMessage());
                continue;
            }
            String text = ocrService.ocrImage(bytes);
            if (text == null || text.isBlank()) continue;

            // Delimit image sections clearly so downstream TF-IDF + readers
            // can see which image each OCR chunk came from.
            combined.append("\n--- [page ").append(pageRef.getPageNumber())
                    .append(" image ").append(i + 1).append("] ---\n")
                    .append(text.trim())
                    .append('\n');
            ocrd++;
        }

        if (combined.length() == 0) {
            log.info("OCR activity: page={} produced no text from {} image(s)",
                    pageRef.getPageNumber(), imageKeys.size());
            return pageRef;
        }

        String paddedNum = String.format("%04d", pageRef.getPageNumber());
        String ocrKey = tmpPrefix + "pages/page-" + paddedNum + "-ocr.txt";
        s3Service.uploadBytes(ocrKey, combined.toString().getBytes(StandardCharsets.UTF_8),
                "text/plain; charset=utf-8");

        log.info("OCR activity: page={} ocrd {}/{} images, {} chars -> {}",
                pageRef.getPageNumber(), ocrd, imageKeys.size(), combined.length(), ocrKey);

        // Build a shallow copy of the PageRef with the OCR fields populated.
        // PageRef is a Lombok @Data so we rebuild via the builder.
        return PageRef.builder()
                .pageNumber(pageRef.getPageNumber())
                .textS3Key(pageRef.getTextS3Key())
                .charCount(pageRef.getCharCount())
                .imageS3Keys(new ArrayList<>(imageKeys))
                .ocrTextS3Key(ocrKey)
                .ocrCharCount(combined.length())
                .build();
    }
}
