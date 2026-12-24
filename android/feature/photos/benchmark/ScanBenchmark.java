import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.stream.FileImageInputStream;

/**
 * Host-only timing probe. From this directory run java -Xmx2g ScanBenchmark.java on JDK 21.
 * TEST DATA generated one image at a time. Only fixture creation allocates source-sized pixels.
 * The desktop JPEG reader and Java equivalents of the quality and shared-luma dHash loops
 * are proxies for the Android pipeline. This does not time face detection, storage or the UI.
 */
public class ScanBenchmark {
    static final int SIDE = 512;
    static final int SAMPLES = 5;
    static volatile long consume;
    record Metrics(int score, float[] luma) {}

    public static void main(String[] args) throws Exception {
        int[] fixture = new int[SIDE * 384];
        for (int i = 0; i < fixture.length; i++) fixture[i] = pixel(i % SIDE, i / SIDE);
        var reference = analyze(fixture, SIDE, 384);
        System.out.println("Check against Kotlin: " + reference.score + " " + hash(reference.luma, SIDE, 384));
        for (int i = 0; i < 40; i++) {
            var m = analyze(fixture, SIDE, 384);
            consume = hash(m.luma, SIDE, 384) ^ m.score;
        }
        for (int[] shape : new int[][] {{4000, 3000}, {8000, 6250}, {16000, 12500}}) {
            File jpeg = Files.createTempFile("test-photo-", ".jpg").toFile();
            try {
                generate(jpeg, shape[0], shape[1]);
                double[][] ms = new double[3][SAMPLES];
                long lastHash = 0;
                int lastScore = 0;
                for (int i = -1; i < SAMPLES; i++) {
                    long start = System.nanoTime();
                    var pic = decode(jpeg);
                    int w = pic.getWidth(), h = pic.getHeight();
                    long decoded = System.nanoTime();
                    var m = analyze(pic.getRGB(0, 0, w, h, null, 0, w), w, h);
                    long measured = System.nanoTime();
                    long fingerprint = hash(m.luma, w, h);
                    long end = System.nanoTime();
                    consume = fingerprint ^ m.score;
                    if (i >= 0) {
                        if (lastHash != fingerprint || lastScore != m.score) throw new AssertionError("Unstable result");
                        ms[0][i] = (decoded - start) / 1e6;
                        ms[1][i] = (measured - decoded) / 1e6;
                        ms[2][i] = (end - measured) / 1e6;
                    }
                    lastHash = fingerprint;
                    lastScore = m.score;
                    pic.flush();
                }
                System.out.printf(Locale.ROOT, "%dx%d (%d bytes), median ms:", shape[0], shape[1], jpeg.length());
                for (var stage : ms) {
                    Arrays.sort(stage);
                    System.out.printf(Locale.ROOT, " %.3f", stage[SAMPLES / 2]);
                }
                System.out.println();
            } finally {
                Files.deleteIfExists(jpeg.toPath());
            }
        }
    }

    static int pixel(int x, int y) {
        int r = (x / 8 * 13 + y / 9 * 5) & 255;
        int g = (x / 5 * 3 + y / 7 * 11) & 255;
        int b = (x ^ y) & 255;
        return 0xff000000 | r << 16 | g << 8 | b;
    }

    static void generate(File jpeg, int w, int h) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) row[x] = pixel(x, y);
            image.setRGB(0, y, w, 1, row, 0, w);
        }
        if (!ImageIO.write(image, "jpg", jpeg)) throw new AssertionError("JPEG encoder missing");
        image.flush();
    }

    static BufferedImage decode(File jpeg) throws Exception {
        var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
        try (var in = new FileImageInputStream(jpeg)) {
            reader.setInput(in, true, true);
            int w = reader.getWidth(0), h = reader.getHeight(0);
            int step = Math.max(2, w / SIDE);
            var options = reader.getDefaultReadParam();
            options.setSourceSubsampling(step, step, 0, 0);
            var small = reader.read(0, options);
            if (small.getWidth() > w / 2 + 1) throw new AssertionError("Not sampled");
            var out = new BufferedImage(SIDE, (int)Math.round((double)h * SIDE / w), BufferedImage.TYPE_INT_RGB);
            var g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(small, 0, 0, out.getWidth(), out.getHeight(), null);
            g.dispose();
            small.flush();
            return out;
        } finally {
            reader.dispose();
        }
    }

    static double unit(double n) { return Math.clamp(n, 0.0, 1.0); }

    // Same metric calculations and default single-image weights as PhotoMetrics and QualityScorer.
    static Metrics analyze(int[] pixels, int w, int h) {
        float[] luma = new float[pixels.length];
        double sum = 0, sq = 0, rg = 0, rg2 = 0, yb = 0, yb2 = 0, blacks = 0, whites = 0;
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i], r = p >>> 16 & 255, g = p >>> 8 & 255, b = p & 255;
            double v = luma[i] = .2126f * r + .7152f * g + .0722f * b;
            sum += v;
            sq += v * v;
            if (v <= 5) blacks++;
            if (v >= 250) whites++;
            double a = r - g, c = .5 * (r + g) - b;
            rg += a;
            rg2 += a * a;
            yb += c;
            yb2 += c * c;
        }
        double lap = 0, lap2 = 0, residual = 0;
        for (int y = 1; y < h - 1; y++) {
            for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                float edges = luma[i-w] + luma[i+w] + luma[i-1] + luma[i+1];
                float corners = luma[i-w-1] + luma[i-w+1] + luma[i+w-1] + luma[i+w+1];
                double l = edges - 4f * luma[i];
                lap += l;
                lap2 += l * l;
                residual += Math.abs(corners - 2f * edges + 4f * luma[i]);
            }
        }
        double n = pixels.length, interior = (w - 2) * (h - 2);
        double mean = sum / n, light = mean / 255;
        double contrast = Math.sqrt(Math.max(0, sq / n - mean * mean)) / 255;
        double colorMean = (rg * rg + yb * yb) / (n * n);
        double color = Math.sqrt(Math.max(0, (rg2 + yb2) / n - colorMean)) + .3 * Math.sqrt(colorMean);
        double noise = Math.sqrt(Math.PI / 2) / 6 * residual / interior;
        double sharpness = lap2 / interior - (lap / interior) * (lap / interior);
        double adjusted = Math.max(0, sharpness - unit((noise - 3) / 5) * 22 * noise * noise);
        double clip = Math.max(0, blacks / n - .03) + Math.max(0, whites / n - .03);
        double exposure = .6 * unit(Math.min(light, 1 - light) / .3) + .4 * (1 - unit(clip / .4));
        double score = .35 * (1 - Math.exp(-adjusted / 140)) + .25 * exposure + .15 * unit(contrast / .16)
            + .15 * unit(1 - (noise - 4) / 24) + .10 * unit(color / 35);
        return new Metrics((int)Math.round(score * 100), luma);
    }

    // DifferenceHash.computeFromLuma uses a 9 by 8 area-weighted grid.
    static long hash(float[] luma, int w, int h) {
        float[] grid = new float[72];
        for (int gy = 0; gy < 8; gy++) {
            double y0 = gy * (h / 8.0), y1 = (gy + 1) * (h / 8.0);
            for (int gx = 0; gx < 9; gx++) {
                double x0 = gx * (w / 9.0), x1 = gx == 8 ? w : (gx + 1) * (w / 9.0);
                double sum = 0, weight = 0;
                for (int y = (int)y0; y < y1; y++) {
                    double wy = Math.min(y1, y + 1) - Math.max(y0, y);
                    double row = 0, total = 0;
                    for (int x = (int)x0; x < x1; x++) {
                        double wx = Math.min(x1, x + 1) - Math.max(x0, x);
                        row += luma[y * w + x] * wx;
                        total += wx;
                    }
                    sum += row * wy;
                    weight += total * wy;
                }
                grid[gy * 9 + gx] = (float)(sum / weight);
            }
        }
        long bits = 0;
        for (int i = 0; i < 64; i++) {
            int k = i + i / 8;
            if (grid[k] > grid[k + 1]) bits |= 1L << i;
        }
        return bits;
    }
}
