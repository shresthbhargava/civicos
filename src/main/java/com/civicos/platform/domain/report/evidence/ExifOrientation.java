package com.civicos.platform.domain.report.evidence;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Reads the one piece of EXIF that must survive removing the rest: which way up the photo is.
 * Anything unreadable counts as upright.
 */
final class ExifOrientation {

    private static final byte[] EXIF = "Exif\0\0".getBytes(StandardCharsets.US_ASCII);
    private static final int ORIENTATION_TAG = 0x0112;

    private ExifOrientation() {
    }

    static int of(byte[] jpeg) {
        try {
            ByteBuffer data = ByteBuffer.wrap(jpeg);
            int position = 2;
            while (position + 4 <= jpeg.length && (jpeg[position] & 0xFF) == 0xFF) {
                int marker = jpeg[position + 1] & 0xFF;
                int length = data.getShort(position + 2) & 0xFFFF;
                if (marker == 0xDA || length < 2) {
                    break;
                }
                if (marker == 0xE1 && startsWithExif(jpeg, position + 4)) {
                    return fromTiff(jpeg, position + 4 + EXIF.length);
                }
                position += 2 + length;
            }
        } catch (IndexOutOfBoundsException e) {
            return 1;
        }
        return 1;
    }

    private static boolean startsWithExif(byte[] jpeg, int from) {
        for (int i = 0; i < EXIF.length; i++) {
            if (from + i >= jpeg.length || jpeg[from + i] != EXIF[i]) {
                return false;
            }
        }
        return true;
    }

    private static int fromTiff(byte[] jpeg, int start) {
        ByteBuffer tiff = ByteBuffer.wrap(jpeg, start, jpeg.length - start).slice();
        tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int directory = tiff.getInt(4);
        int entries = tiff.getShort(directory) & 0xFFFF;
        for (int i = 0; i < entries; i++) {
            int entry = directory + 2 + i * 12;
            if ((tiff.getShort(entry) & 0xFFFF) == ORIENTATION_TAG) {
                int value = tiff.getShort(entry + 8) & 0xFFFF;
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }
}
