package dev.droidhand;

import android.app.UiAutomation;
import android.graphics.Bitmap;
import android.graphics.Color;

import java.util.List;

/**
 * Some browsers name a box without reporting its state. A ticked box is filled or has a dot; an
 * empty one shows the page in its middle. The state is given as what it looks like, not as a fact.
 */
final class Ticks {
    /** Whether any box got a state. */
    static boolean fill(UiAutomation ui, List<Node> nodes) {
        Bitmap screen = null;
        boolean any = false;
        for (Node n : nodes) {
            if (n.checked >= 0 || !n.visible || n.width() < 12 || n.width() > 160 || Math.abs(n.width() - n.height()) > n.width() / 3) continue;
            if (screen == null) {
                Bitmap taken = ui.takeScreenshot();
                if (taken == null) return false;
                screen = taken.copy(Bitmap.Config.ARGB_8888, false);
                taken.recycle();
            }
            int w = n.width(), h = n.height(), cx = n.left + w / 2, cy = n.top + h / 2;
            int around = 0, first = 0, same = 0;
            // The page beside the box: four spots just outside its corners.
            for (int[] d : new int[][] { { -1, -1 }, { 1, -1 }, { -1, 1 }, { 1, 1 } }) {
                int x = cx + d[0] * (w / 2 + 5), y = cy + d[1] * (h / 2 + 5);
                if (x < 0 || y < 0 || x >= screen.getWidth() || y >= screen.getHeight()) continue;
                int c = screen.getPixel(x, y);
                if (around++ == 0) first = c;
                if (apart(c, first) < 40) same++;
            }
            // Something lies over the box, or the app forbids pictures.
            if (around < 3 || same < 3 || (first & 0xffffff) == 0) continue;
            int filled = 0, all = 0;
            for (int x = cx - w / 5; x <= cx + w / 5; x += Math.max(1, w / 12)) for (int y = cy - h / 5; y <= cy + h / 5; y += Math.max(1, h / 12)) {
                if (x < 0 || y < 0 || x >= screen.getWidth() || y >= screen.getHeight()) continue;
                all++;
                if (apart(screen.getPixel(x, y), first) > 90) filled++;
            }
            if (all == 0) continue;
            n.checked = filled * 3 > all ? 1 : 0;
            n.lookedAt = any = true;
        }
        if (screen != null) screen.recycle();
        return any;
    }

    private static int apart(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b)) + Math.abs(Color.blue(a) - Color.blue(b));
    }
}
