package com.pmd.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class ImageTypesTest {

    @Test
    void recognisesJpegPngAndWebp() {
        assertThat(ImageTypes.detect(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10))).contains("image/jpeg");
        assertThat(ImageTypes.detect(bytes(0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0))).contains("image/png");
        assertThat(ImageTypes.detect("RIFF$\0\0\0WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1)))
                .contains("image/webp");
    }

    @Test
    void refusesEverythingElse() {
        assertThat(ImageTypes.detect("GIF89a....".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageTypes.detect("RIFF\0\0\0\0WAVEfmt ".getBytes(StandardCharsets.ISO_8859_1))).isEmpty(); // audio
        assertThat(ImageTypes.detect("<svg xmlns=...>".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageTypes.detect("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageTypes.detect(bytes(0xFF, 0xD8))).isEmpty(); // too short
        assertThat(ImageTypes.detect(new byte[0])).isEmpty();
        assertThat(ImageTypes.detect(null)).isEmpty();
    }

    private static byte[] bytes(int... values) {
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            result[i] = (byte) values[i];
        }
        return result;
    }
}
