package com.kubo.ui.look;

import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Reads a picture of the user's own: no larger than a screen, and the right way up. Called off the JavaFX thread. */
final class Pictures {

    /** What can be read, for the window that chooses a file. */
    static final List<String> ENDS = List.of("png", "jpg", "jpeg", "gif", "bmp");
    private static final int MOST = 2560;
    /** What the pictures of a moving one may take in memory, all together, and how small they may get for it. */
    private static final double ROOM = 160e6;

    private Pictures() {
    }

    static String end(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.substring(name.lastIndexOf('.') + 1);
    }

    /** @throws IOException when it is no picture that can be read */
    static Image read(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw new IOException("not a picture: " + file.getFileName());
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                int wide = reader.getWidth(0);
                int tall = reader.getHeight(0);
                if (reader.getFormatName().equalsIgnoreCase("gif")) {
                    int count = reader.getNumImages(true);
                    if (count > 1) {
                        double k = Math.min(1, Math.min(MOST / 2.0 / wide, Math.sqrt(ROOM / 4 / count / wide / tall)));
                        Image moving = new Image(new ByteArrayInputStream(bytes), wide * k, tall * k, true, true);
                        if (moving.isError()) {
                            throw new IOException(moving.getException());
                        }
                        return moving;
                    }
                }
                ImageReadParam how = reader.getDefaultReadParam();
                // A photograph of a phone is several times a screen: every other dot of it is enough.
                int step = Math.max(1, Math.max(wide, tall) / MOST);
                how.setSourceSubsampling(step, step, 0, 0);
                return fit(reader.read(0, how), turned(bytes));
            } finally {
                reader.dispose();
            }
        } catch (RuntimeException | OutOfMemoryError e) {
            throw new IOException("not read: " + file.getFileName(), e);
        }
    }

    static boolean moves(Path file) {
        return end(file).equals("gif");
    }

    private static Image fit(BufferedImage read, int turned) {
        boolean lying = turned >= 5;
        int wide = lying ? read.getHeight() : read.getWidth();
        int tall = lying ? read.getWidth() : read.getHeight();
        double k = Math.min(1, MOST / (double) Math.max(wide, tall));
        BufferedImage all = new BufferedImage((int) Math.max(1, Math.round(wide * k)), (int) Math.max(1, Math.round(tall * k)), BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D draw = all.createGraphics();
        draw.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        AffineTransform way = AffineTransform.getScaleInstance(k, k);
        way.concatenate(upright(turned, read.getWidth(), read.getHeight()));
        draw.drawImage(read, way, null);
        draw.dispose();
        int[] dots = ((java.awt.image.DataBufferInt) all.getRaster().getDataBuffer()).getData();
        WritableImage image = new WritableImage(all.getWidth(), all.getHeight());
        image.getPixelWriter().setPixels(0, 0, all.getWidth(), all.getHeight(), PixelFormat.getIntArgbPreInstance(), dots, 0, all.getWidth());
        return image;
    }

    /** What puts a photograph upright, by how it says the camera was held. */
    private static AffineTransform upright(int turned, int w, int h) {
        return switch (turned) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
        };
    }

    /** How the camera was held, from 1 to 8, as a JPEG says it in its Exif part; 1 when it says nothing. */
    static int turned(byte[] file) {
        try {
            ByteBuffer in = ByteBuffer.wrap(file);
            if (file.length < 4 || (in.getShort(0) & 0xffff) != 0xffd8) {
                return 1;
            }
            int at = 2;
            while (at + 10 < file.length && (file[at] & 0xff) == 0xff) {
                int kind = file[at + 1] & 0xff;
                int length = in.getShort(at + 2) & 0xffff;
                if (kind == 0xe1 && in.getInt(at + 4) == 0x45786966) {
                    int start = at + 10;
                    ByteBuffer exif = ByteBuffer.wrap(file).order(in.getShort(start) == 0x4949 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                    int tags = start + exif.getInt(start + 4);
                    int count = exif.getShort(tags) & 0xffff;
                    for (int i = 0; i < count; i++) {
                        if ((exif.getShort(tags + 2 + i * 12) & 0xffff) == 0x0112) {
                            int value = exif.getShort(tags + 2 + i * 12 + 8) & 0xffff;
                            return value >= 1 && value <= 8 ? value : 1;
                        }
                    }
                    return 1;
                }
                if (kind == 0xda) {
                    return 1;
                }
                at += 2 + length;
            }
        } catch (IndexOutOfBoundsException e) {
            // Cut short: it says nothing.
            return 1;
        }
        return 1;
    }
}
