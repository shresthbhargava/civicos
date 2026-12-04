package com.civicos.platform.domain.report.evidence;

import com.civicos.platform.common.exception.CivicOSException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageSanitizerTest {

    private final ImageSanitizer sanitizer = new ImageSanitizer();

    private static BufferedImage read(byte[] bytes) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    private static boolean isRed(int rgb) {
        Color color = new Color(rgb);
        return color.getRed() > 200 && color.getBlue() < 60;
    }

    @Test
    void metadata_isRemoved() {
        byte[] photo = TestImages.withExif(TestImages.image("jpg", 40, 20), 1);
        assertThat(new String(photo, StandardCharsets.ISO_8859_1)).contains("SECRET-GPS");

        CleanImage clean = sanitizer.clean(photo);

        assertThat(new String(clean.bytes(), StandardCharsets.ISO_8859_1))
                .doesNotContain("SECRET-GPS").doesNotContain("Exif");
        assertThat(clean.contentType()).isEqualTo("image/jpeg");
    }

    @Test
    void orientation_isApplied() throws IOException {
        // 6 means "rotate 90 degrees clockwise to view": the left half ends up on top
        CleanImage clean = sanitizer.clean(TestImages.withExif(TestImages.image("jpg", 40, 20), 6));

        BufferedImage upright = read(clean.bytes());
        assertThat(upright.getWidth()).isEqualTo(20);
        assertThat(upright.getHeight()).isEqualTo(40);
        assertThat(isRed(upright.getRGB(10, 5))).isTrue();
        assertThat(isRed(upright.getRGB(10, 35))).isFalse();
    }

    @Test
    void orientationThree_turnsUpsideDown() throws IOException {
        BufferedImage turned = read(sanitizer.clean(
                TestImages.withExif(TestImages.image("jpg", 40, 20), 3)).bytes());

        assertThat(isRed(turned.getRGB(35, 10))).isTrue();
        assertThat(isRed(turned.getRGB(5, 10))).isFalse();
    }

    @Test
    void png_staysPng_andLargeImagesShrink() throws IOException {
        assertThat(sanitizer.clean(TestImages.image("png", 30, 30)).contentType()).isEqualTo("image/png");

        CleanImage clean = sanitizer.clean(TestImages.image("jpg", 4096, 1024));

        assertThat(clean.width()).isEqualTo(2048);
        assertThat(clean.height()).isEqualTo(512);
        assertThat(read(clean.bytes()).getWidth()).isEqualTo(2048);
    }

    @Test
    void notAnImage_isRefused() {
        byte[] jpeg = TestImages.image("jpg", 40, 20);
        for (byte[] bad : new byte[][]{
                new byte[0],
                "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8),
                TestImages.image("gif", 10, 10),
                Arrays.copyOf(jpeg, 20),
                {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0, 1}}) {
            assertThatThrownBy(() -> sanitizer.clean(bad)).isInstanceOf(CivicOSException.class);
        }
    }

    @Test
    void hugeImage_isRefusedFromItsHeader() {
        assertThatThrownBy(() -> sanitizer.clean(TestImages.pngClaiming(100_000, 100_000)))
                .isInstanceOf(CivicOSException.class).hasMessageContaining("too large");
        assertThatThrownBy(() -> sanitizer.clean(TestImages.pngClaiming(6000, 5000)))
                .isInstanceOf(CivicOSException.class).hasMessageContaining("too large");
    }

    @Test
    void storage_keepsFilesUnderRandomNames(@TempDir Path folder) throws IOException {
        LocalEvidenceStorage storage = new LocalEvidenceStorage(folder.toString());

        String first = storage.save(new byte[]{1, 2, 3});
        String second = storage.save(new byte[]{1, 2, 3});

        assertThat(first).isNotEqualTo(second).matches("[0-9a-f]{32}");
        assertThat(storage.load(first)).containsExactly(1, 2, 3);
        storage.delete(first);
        assertThat(Files.exists(folder.resolve(first))).isFalse();
        for (String key : new String[]{"../x", "a/b", "", "C:\\x"}) {
            assertThatThrownBy(() -> storage.load(key)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
