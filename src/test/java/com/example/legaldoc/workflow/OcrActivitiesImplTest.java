package com.example.legaldoc.workflow;

import com.example.legaldoc.model.PageRef;
import com.example.legaldoc.service.S3Service;
import com.example.legaldoc.service.ocr.OcrService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OcrActivitiesImplTest {

    private S3Service s3;
    private OcrService ocr;
    private OcrActivitiesImpl activity;

    @BeforeEach
    void setUp() throws IOException {
        s3 = mock(S3Service.class);
        ocr = mock(OcrService.class);
        activity = new OcrActivitiesImpl(s3, ocr);

        when(s3.uploadBytes(anyString(), any(byte[].class), anyString()))
                .thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void returnsUnchangedRefWhenNoImages() {
        PageRef ref = PageRef.builder()
                .pageNumber(1)
                .textS3Key("tmp/d/f/pages/page-0001.txt")
                .charCount(100)
                .imageS3Keys(List.of())
                .build();

        PageRef out = activity.ocrPageImages(ref, "tmp/d/f/");

        assertThat(out).isSameAs(ref);
        try {
            verify(s3, never()).downloadFileAsBytes(anyString());
        } catch (IOException e) {
            // TODO Auto-generated catch block
            e.printStackTrace();
        }
    }

    @Test
    void returnsUnchangedRefWhenOcrUnavailable() {
        when(ocr.isAvailable()).thenReturn(false);

        PageRef ref = PageRef.builder()
                .pageNumber(1)
                .imageS3Keys(List.of("tmp/d/f/images/page-0001-img-01.png"))
                .build();

        PageRef out = activity.ocrPageImages(ref, "tmp/d/f/");

        assertThat(out).isSameAs(ref);
        verify(ocr, never()).ocrImage(any());
    }

    @Test
    void writesCombinedOcrToPageSidecarAndPopulatesFields() throws IOException {
        when(ocr.isAvailable()).thenReturn(true);

        String k1 = "tmp/d/f/images/page-0002-img-01.png";
        String k2 = "tmp/d/f/images/page-0002-img-02.png";
        when(s3.downloadFileAsBytes(k1)).thenReturn(new byte[]{1});
        when(s3.downloadFileAsBytes(k2)).thenReturn(new byte[]{2});
        when(ocr.ocrImage(new byte[]{1})).thenReturn("first image text");
        when(ocr.ocrImage(new byte[]{2})).thenReturn("second image text");

        PageRef ref = PageRef.builder()
                .pageNumber(2)
                .textS3Key("tmp/d/f/pages/page-0002.txt")
                .charCount(0)
                .imageS3Keys(List.of(k1, k2))
                .build();

        PageRef out = activity.ocrPageImages(ref, "tmp/d/f/");

        assertThat(out.getOcrTextS3Key()).isEqualTo("tmp/d/f/pages/page-0002-ocr.txt");
        assertThat(out.getOcrCharCount()).isGreaterThan(0);
        assertThat(out.getImageS3Keys()).containsExactly(k1, k2);
        assertThat(out.getTextS3Key()).isEqualTo(ref.getTextS3Key());

        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        verify(s3).uploadBytes(
                eq("tmp/d/f/pages/page-0002-ocr.txt"),
                body.capture(),
                eq("text/plain; charset=utf-8"));

        String written = new String(body.getValue(), StandardCharsets.UTF_8);
        assertThat(written).contains("first image text");
        assertThat(written).contains("second image text");
        assertThat(written).contains("page 2 image 1");
        assertThat(written).contains("page 2 image 2");
    }

    @Test
    void skipsOcrWriteIfAllImagesProduceBlankText() throws IOException {
        when(ocr.isAvailable()).thenReturn(true);
        when(s3.downloadFileAsBytes(anyString())).thenReturn(new byte[]{0});
        when(ocr.ocrImage(any())).thenReturn("   ");

        PageRef ref = PageRef.builder()
                .pageNumber(1)
                .imageS3Keys(List.of("k1", "k2"))
                .build();

        PageRef out = activity.ocrPageImages(ref, "tmp/d/f/");

        assertThat(out.getOcrTextS3Key()).isNull();
        verify(s3, never()).uploadBytes(anyString(), any(byte[].class), anyString());
    }
}
