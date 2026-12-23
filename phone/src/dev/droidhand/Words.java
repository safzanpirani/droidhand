package dev.droidhand;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds one known word in a grey picture, for buttons that an app draws and does not tell about. It
 * does not read: it slides a drawing of the word over the picture and measures how alike the two
 * are, which holds for other typefaces, for light on dark, and on top of a photograph.
 */
final class Words {
    /** Brightness from 0 to 255, row by row. */
    static final class Grey {
        final int width, height;
        final float[] at;
        Grey(int width, int height, float[] at) { this.width = width; this.height = height; this.at = at; }
    }

    /** Where a word was found: its middle, and how alike it is, up to 1. */
    static final class Hit {
        final int x, y, width, height;
        final double alike;
        Hit(int x, int y, int width, int height, double alike) { this.x = x; this.y = y; this.width = width; this.height = height; this.alike = alike; }
        boolean meets(Hit o) { return Math.abs(x - o.x) < (width + o.width) / 2 && Math.abs(y - o.y) < (height + o.height) / 2; }
    }

    /** This alike it has to be. Other words of the same length stay below. */
    static final double SURE = .72;

    /** The empty edge that a drawing has around its word. */
    static final int EDGE = 2;

    private Words() { }

    /** Two distinct readable words are ambiguous even if one is a closer typeface match. */
    static Hit unique(List<Hit> hits, String word) throws Refusal {
        if (hits.isEmpty() || hits.get(0).alike < SURE) return null;
        if (hits.size() > 1 && hits.get(1).alike >= SURE) throw new Refusal("ambiguous_target", Outline.quote(word) + " is there more than once in the picture");
        return hits.get(0);
    }

    /** The places that look like one of the drawings, best first, without two for one word. */
    static List<Hit> find(Grey picture, List<Grey> drawings) {
        List<Hit> best = new ArrayList<>();
        int w = picture.width, h = picture.height;
        // Sums over everything above and to the left, so that a box's sum takes four look-ups.
        double[] sum = new double[(w + 1) * (h + 1)], squares = new double[(w + 1) * (h + 1)];
        for (int y = 0; y < h; y++) {
            double row = 0, rowSquares = 0;
            for (int x = 0; x < w; x++) {
                float v = picture.at[y * w + x];
                row += v;
                rowSquares += v * v;
                sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + row;
                squares[(y + 1) * (w + 1) + x + 1] = squares[y * (w + 1) + x + 1] + rowSquares;
            }
        }
        for (Grey d : drawings) {
            int n = d.width * d.height;
            if (d.width > w || d.height > h || n == 0) continue;
            double mean = 0, spread = 0;
            for (float v : d.at) mean += v;
            mean /= n;
            float[] t = new float[n];
            for (int i = 0; i < n; i++) { t[i] = (float) (d.at[i] - mean); spread += t[i] * t[i]; }
            if (spread == 0) continue;
            for (int y = 0; y + d.height <= h; y++) for (int x = 0; x + d.width <= w; x++) {
                double s = box(sum, w, x, y, d.width, d.height), all = box(squares, w, x, y, d.width, d.height) - s * s / n;
                // Nothing is written on an even surface.
                if (all < 200.0 * n) continue;
                double both = 0;
                for (int j = 0, i = 0; j < d.height; j++) for (int k = (y + j) * w + x, end = k + d.width; k < end; k++, i++) both += picture.at[k] * t[i];
                double alike = Math.abs(both) / Math.sqrt(all * spread);
                if (alike < SURE - .12) continue;
                // A word ends where it ends: ADD is not the beginning of ADDED.
                int gap = Math.max(2, Math.round((d.height - 2 * EDGE) * .3f));
                double most = all / n * .15;
                if (spread(sum, squares, w, h, x + EDGE - gap, y, gap, d.height) > most || spread(sum, squares, w, h, x + d.width - EDGE, y, gap, d.height) > most) continue;
                add(best, new Hit(x + d.width / 2, y + d.height / 2, d.width, d.height, alike));
            }
        }
        best.sort((a, b) -> Double.compare(b.alike, a.alike));
        return best;
    }

    /** How uneven a part is. What lies outside the picture is even. */
    private static double spread(double[] sum, double[] squares, int w, int h, int x, int y, int width, int height) {
        int left = Math.max(0, x), right = Math.min(w, x + width);
        if (right <= left) return 0;
        double n = (right - left) * height, s = box(sum, w, left, y, right - left, height);
        return (box(squares, w, left, y, right - left, height) - s * s / n) / n;
    }

    private static double box(double[] sum, int w, int x, int y, int width, int height) {
        int top = y * (w + 1), bottom = (y + height) * (w + 1);
        return sum[bottom + x + width] - sum[bottom + x] - sum[top + x + width] + sum[top + x];
    }

    private static void add(List<Hit> hits, Hit h) {
        for (Hit o : hits) if (o.meets(h) && o.alike >= h.alike) return;
        hits.removeIf(o -> o.meets(h));
        hits.add(h);
    }
}
