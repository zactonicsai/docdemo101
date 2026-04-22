package com.example.legaldoc.workflow;

import com.example.legaldoc.model.PageRef;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

/**
 * OCR activities. Registered on the dedicated {@code legal-doc-ocr-queue}
 * worker so OCR throughput (which is both CPU- and native-library-bound)
 * scales independently of page extraction and orchestration.
 *
 * <p>Called by the workflow for each page that has one or more images. The
 * resulting OCR text is persisted to S3 at
 * {@code {tmpPrefix}/pages/page-NNNN-ocr.txt} and referenced from the
 * returned {@link PageRef} via its {@code ocrTextS3Key} field.</p>
 */
@ActivityInterface
public interface OcrActivities {

    /**
     * OCR every image listed on {@code pageRef} (pulling each from S3),
     * concatenate the results, and upload them as the page's OCR sidecar.
     *
     * @return a {@link PageRef} copy with {@code ocrTextS3Key} + {@code ocrCharCount}
     *         filled in. If no OCR text was produced (no images, OCR disabled,
     *         or all images skipped), the returned ref has {@code ocrTextS3Key=null}.
     */
    @ActivityMethod
    PageRef ocrPageImages(PageRef pageRef, String tmpPrefix);
}
