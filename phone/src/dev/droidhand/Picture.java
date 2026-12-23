package dev.droidhand;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Looks for a word in a part of the screen, where an app draws a button and says nothing of it. */
final class Picture {
    private static Typeface[] faces;

    /** An app gets the phone's typefaces from the process it is made from. This process has to load them. */
    private static Typeface[] faces() throws Refusal {
        if (faces != null) return faces;
        try {
            java.lang.reflect.Method load = Typeface.class.getDeclaredMethod("loadPreinstalledSystemFontMap");
            load.setAccessible(true);
            load.invoke(null);
        } catch (ReflectiveOperationException e) {
            Throwable why = e.getCause() == null ? e : e.getCause();
            System.out.println("typefaces: " + why.getClass().getName());
            for (int i = 0; i < Math.min(8, why.getStackTrace().length); i++) System.out.println("  at " + why.getStackTrace()[i]);
            throw new Refusal("no_word_search", "this Android version does not let droidhand draw words, so it cannot look for one in a picture", "take a picture and press the place");
        }
        return faces = new Typeface[] { Typeface.create("sans-serif", Typeface.BOLD), Typeface.create("sans-serif", Typeface.NORMAL), Typeface.create("sans-serif-condensed", Typeface.BOLD) };
    }

    private Picture() { }

    /** The middle of the word on the screen. Null when it is not there. Refuses when it is there twice. */
    static int[] find(Bitmap screen, Rect part, String word, float density) throws Refusal {
        // One dot for a dot of the design is enough to tell words apart, and small enough to be quick.
        float scale = 1.25f / density;
        Bitmap cut = Bitmap.createBitmap(screen, part.left, part.top, part.width(), part.height());
        Bitmap small = Bitmap.createScaledBitmap(cut, Math.max(1, Math.round(part.width() * scale)), Math.max(1, Math.round(part.height() * scale)), true);
        Set<String> ways = new LinkedHashSet<>(List.of(word, word.toUpperCase(Locale.ROOT)));
        List<Words.Grey> drawings = new ArrayList<>();
        for (String way : ways) for (Typeface face : faces()) for (float size = 11; size <= 20; size += 1.5f) drawings.add(draw(way, size * 1.25f, face));
        Words.Hit best = Words.unique(Words.find(grey(small), drawings), word);
        if (best == null) return null;
        return new int[] { part.left + Math.round(best.x / scale), part.top + Math.round(best.y / scale) };
    }

    private static Words.Grey draw(String word, float size, Typeface face) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTextSize(size);
        p.setTypeface(face);
        Rect r = new Rect();
        p.getTextBounds(word, 0, word.length(), r);
        Bitmap b = Bitmap.createBitmap(r.width() + 2 * Words.EDGE, r.height() + 2 * Words.EDGE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.BLACK);
        c.drawText(word, Words.EDGE - r.left, Words.EDGE - r.top, p);
        return grey(b);
    }

    private static Words.Grey grey(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] all = new int[w * h];
        b.getPixels(all, 0, w, 0, 0, w, h);
        float[] out = new float[w * h];
        for (int i = 0; i < all.length; i++) out[i] = .3f * Color.red(all[i]) + .59f * Color.green(all[i]) + .11f * Color.blue(all[i]);
        return new Words.Grey(w, h, out);
    }
}
