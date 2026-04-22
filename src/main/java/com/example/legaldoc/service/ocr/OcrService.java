package com.example.legaldoc.service.ocr;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import net.sourceforge.tess4j.ITesseract;
import net.sourceforge.tess4j.Tesseract;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Thin wrapper around Tess4J (native Tesseract via JNA).
 *
 * <p>
 * This service is <b>fail-soft</b>: if the native tesseract library, the
 * tessdata directory, or the requested language pack is missing, the first
 * OCR call will catch the error, log a one-time warning, and every subsequent
 * call returns an empty string. The rest of the pipeline continues to run,
 * documents are indexed without OCR text, and the deploy isn't blocked on a
 * missing native dependency.
 * </p>
 *
 * <p>
 * Tess4J's {@link Tesseract} is not thread-safe; we construct a fresh
 * instance per call. This is cheap compared to the OCR itself (hundreds of
 * ms to several seconds per image).
 * </p>
 */
@Service
@Slf4j
public class OcrService {

    @Value("${ocr.enabled:true}")
    private boolean enabled;

    /** Language code(s) passed to Tesseract; e.g. "eng", "eng+spa". */
    @Value("${ocr.language:eng}")
    private String language;

    /**
     * Optional explicit tessdata path. When blank, Tess4J falls back to the
     * {@code TESSDATA_PREFIX} env var, then to its bundled tessdata. Setting
     * this explicitly is usually safer on production hosts.
     */
    @Value("${ocr.datapath:}")
    private String datapath;

    /** Images smaller than this are usually decorations / icons; skip them. */
    @Value("${ocr.min-image-bytes:2048}")
    private int minImageBytes;

    /**
     * Once OCR fails with a native/setup error, we flip this and stop trying
     * for the rest of the JVM's lifetime. Per-image retries against a missing
     * libtesseract just waste time.
     */
    private volatile boolean nativeBroken = false;

    @PostConstruct
    void logConfig() {
        log.info("OcrService configured: enabled={} language='{}' datapath='{}' minImageBytes={}",
                enabled, language, datapath == null ? "" : datapath, minImageBytes);
    }

    /**
     * OCR a single image's bytes. Never throws — returns {@code ""} on any
     * failure (missing native lib, unreadable image, Tesseract error, etc.).
     */
    public String ocrImage(byte[] imageBytes) {
        if (!enabled || nativeBroken)
            return "";
        if (imageBytes == null || imageBytes.length < minImageBytes) {
            log.debug("Skipping OCR: image below min size ({} bytes)",
                    imageBytes == null ? 0 : imageBytes.length);
            return "";
        }

        BufferedImage img;
        try {
            img = ImageIO.read(new ByteArrayInputStream(imageBytes));
        } catch (IOException e) {
            log.warn("OCR skipped: could not decode image ({})", e.getMessage());
            return "";
        }
        if (img == null) {
            log.warn("OCR skipped: unsupported image format");
            return "";
        }

        ITesseract tess = new Tesseract();
        if (datapath != null && !datapath.isBlank()) {
            tess.setDatapath(datapath);
        }
        tess.setLanguage(language);

        tess.setOcrEngineMode(1); // 1 = LSTM (best)

        // 🔥 PAGE SEGMENTATION MODE (critical)
        tess.setPageSegMode(6); // 6 = uniform block of text (best general)

        try {
            String text = tess.doOCR(img);
            return text == null ? "" : text;
        } catch (Throwable t) {
            // Throwable to cover UnsatisfiedLinkError / NoClassDefFoundError
            // raised when the native lib is absent. After the first such
            // failure, flip the kill-switch so the rest of the pipeline stops
            // spending time on OCR attempts.
            log.warn("OCR failed; disabling OCR for the rest of this JVM. Cause: {}: {}",
                    t.getClass().getSimpleName(), t.getMessage());
            nativeBroken = true;
            return "";
        }
    }

    /** @return true iff OCR is believed to be working (best-effort, cached). */
    public boolean isAvailable() {
        return enabled && !nativeBroken;
    }
}
