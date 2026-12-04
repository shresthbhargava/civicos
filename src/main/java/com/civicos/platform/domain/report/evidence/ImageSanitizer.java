package com.civicos.platform.domain.report.evidence;

import com.civicos.platform.common.exception.CivicOSException;
import com.civicos.platform.common.exception.ErrorCode;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.Semaphore;

/**
 * Turns an uploaded file into an image that is safe to keep: the type comes from the content, the
 * size is checked before decoding, and re-encoding drops every piece of metadata.
 */
@Component
public class ImageSanitizer {

    static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final long MAX_PIXELS = 24_000_000L;
    private static final int MAX_SIDE = 10_000;
    private static final int OUTPUT_SIDE = 2048;

    // A decoded photo is large, so only a couple are held in memory at once
    private final Semaphore decoding = new Semaphore(2);

    public CleanImage clean(byte[] upload) {
        if (upload == null || upload.length == 0) {
            throw invalid("The photo is empty");
        }
        if (upload.length > MAX_BYTES) {
            throw new CivicOSException(ErrorCode.FILE_TOO_LARGE);
        }
        decoding.acquireUninterruptibly();
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(upload))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw notSupported();
            }
            ImageReader reader = readers.next();
            try {
                return reencode(reader, input, upload);
            } finally {
                reader.dispose();
            }
        } catch (CivicOSException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // Decoders fail in many ways on damaged files
            throw invalid("The photo could not be read");
        } finally {
            decoding.release();
        }
    }

    private CleanImage reencode(ImageReader reader, ImageInputStream input, byte[] upload) throws IOException {
        String format = reader.getFormatName().toLowerCase();
        boolean jpeg = format.equals("jpeg");
        if (!jpeg && !format.equals("png")) {
            throw notSupported();
        }
        reader.setInput(input);
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if (width > MAX_SIDE || height > MAX_SIDE || (long) width * height > MAX_PIXELS) {
            throw invalid("The photo's dimensions are too large");
        }
        BufferedImage upright = draw(reader.read(0), jpeg ? ExifOrientation.of(upload) : 1, jpeg);
        return new CleanImage(write(upright, jpeg), jpeg ? "image/jpeg" : "image/png",
                upright.getWidth(), upright.getHeight());
    }

    /** Copies the pixels, shrinking and turning them the right way up. */
    private static BufferedImage draw(BufferedImage source, int orientation, boolean opaque) {
        double scale = Math.min(1.0, (double) OUTPUT_SIDE / Math.max(source.getWidth(), source.getHeight()));
        int w = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(source.getHeight() * scale));
        boolean sideways = orientation >= 5;
        BufferedImage target = new BufferedImage(sideways ? h : w, sideways ? w : h,
                opaque ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        AffineTransform turn = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.transform(turn);
            graphics.drawImage(source, 0, 0, w, h, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private static byte[] write(BufferedImage image, boolean jpeg) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName(jpeg ? "jpeg" : "png").next();
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ImageOutputStream output = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(output);
            ImageWriteParam settings = writer.getDefaultWriteParam();
            if (jpeg) {
                settings.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                settings.setCompressionQuality(0.85f);
            }
            // No metadata is passed on
            writer.write(null, new IIOImage(image, null, null), settings);
            output.flush();
            return bytes.toByteArray();
        } finally {
            writer.dispose();
        }
    }

    private static CivicOSException notSupported() {
        return invalid("Only JPEG and PNG photos are accepted");
    }

    private static CivicOSException invalid(String message) {
        return new CivicOSException(ErrorCode.VALIDATION_FAILED, message);
    }
}
