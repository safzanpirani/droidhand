package example.trials;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

/** Pages that behave as badly as real apps do. It saves nothing. */
public final class Trials extends Activity {
    private TextView said;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String page = getIntent().getStringExtra("page");
        if (page == null) { menu(); return; }
        switch (page) {
            case "Shop": shop(false); break;
            case "Drawn shop": shop(true); break;
            case "Search": search(); break;
            case "Late bar": lateBar(); break;
            case "Order": order(); break;
            case "Deaf box": deafBox(); break;
            case "Paste field": pasteField(); break;
            case "Camera": camera(); break;
            default: list();
        }
    }

    private void menu() {
        LinearLayout all = column();
        for (String page : new String[] { "Shop", "Drawn shop", "Search", "Late bar", "Order", "Deaf box", "Paste field", "Camera", "Long list" }) {
            Button b = button(page);
            b.setOnClickListener(v -> startActivity(new Intent(this, Trials.class).putExtra("page", page)));
            all.addView(b);
        }
        show(all);
    }

    // Three rows with the same button. Drawn, it is known to the finger only.

    private void shop(boolean drawn) {
        LinearLayout all = column();
        all.addView(said = text("The cart is empty"));
        for (String name : new String[] { "2pcs Churros", "4pcs Churros", "Rice Bowl" }) {
            LinearLayout row = new LinearLayout(this);
            row.setPadding(dp(8), dp(16), dp(8), dp(16));
            LinearLayout words = column();
            words.addView(text(name));
            words.addView(text("89.00 each"));
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            Runnable add = () -> said.setText("In the cart: " + name);
            if (drawn) {
                row.setContentDescription(name + ", 89.00 each, add button");
                row.setOnClickListener(v -> said.setText("Details of " + name));
                words.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                row.addView(new Drawn(this, add), new LinearLayout.LayoutParams(dp(110), dp(90)));
            } else {
                Button b = button("ADD");
                b.setOnClickListener(v -> add.run());
                row.addView(b);
            }
            all.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        show(all);
    }

    /** A picture with a button on its lower part. The upper part does nothing. */
    private static final class Drawn extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Runnable add;

        Drawn(Context c, Runnable add) {
            super(c);
            this.add = add;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            for (int i = 0; i < 40; i++) {
                paint.setColor(Color.rgb(120 + i * 3, 80 + i * 37 % 90, 60 + i * 53 % 120));
                c.drawCircle(i * 61 % w, i * 37 % h, h / 6f, paint);
            }
            paint.setColor(Color.WHITE);
            c.drawRoundRect(w * .1f, h * .62f, w * .9f, h * .98f, 16, 16, paint);
            paint.setColor(Color.rgb(27, 166, 114));
            paint.setTextSize(h * .2f);
            paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
            paint.setTextAlign(Paint.Align.CENTER);
            c.drawText("ADD", w / 2f, h * .87f, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_UP && e.getY() > getHeight() * .62f) add.run();
            return true;
        }
    }

    /** A search that lies over the page it began on, which the app still reports. */
    private void search() {
        FrameLayout both = new FrameLayout(this);
        LinearLayout below = column(), above = column();
        for (int i = 1; i <= 14; i++) below.addView(text(i == 9 ? "Rice Bowl from the menu" : "Dish " + i));
        for (int i = 1; i <= 14; i++) above.addView(text("Result " + i));
        above.setBackgroundColor(Color.WHITE);
        both.addView(below);
        both.addView(above, new FrameLayout.LayoutParams(-1, -1));
        show(both);
    }

    /** A bar that comes late and lies over the button below it. */
    private void lateBar() {
        FrameLayout both = new FrameLayout(this);
        LinearLayout page = column();
        page.addView(said = text("Nothing was pressed"));
        both.addView(page);
        FrameLayout.LayoutParams low = new FrameLayout.LayoutParams(-1, dp(64), Gravity.BOTTOM);
        Button coupon = button("Coupon"), pay = button("Pay");
        coupon.setOnClickListener(v -> said.setText("Coupon was pressed"));
        pay.setOnClickListener(v -> said.setText("Pay was pressed"));
        both.addView(coupon, low);
        show(both);
        both.postDelayed(() -> both.addView(pay, new FrameLayout.LayoutParams(-1, dp(80), Gravity.BOTTOM)), 700);
    }

    /** Something else happens than what was hoped for. */
    private void order() {
        LinearLayout all = column();
        Button go = button("Go to the cart");
        all.addView(said = text("Two things"));
        all.addView(go);
        go.setOnClickListener(v -> said.postDelayed(() -> said.setText("Some items are no longer available"), 900));
        show(all);
    }

    /** A box that does not hear the first press. */
    private void deafBox() {
        LinearLayout all = column();
        CheckBox box = new CheckBox(this);
        box.setText("Wake me");
        said = text("Pressed 0 times");
        int[] times = { 0 };
        box.setOnClickListener(v -> {
            if (++times[0] == 1) box.setChecked(false);
            said.setText("Pressed " + times[0] + " times");
        });
        all.addView(box);
        all.addView(said);
        show(all);
    }

    /** A field that takes text only from the keyboard and the clipboard. */
    private void pasteField() {
        LinearLayout all = column();
        EditText field = new EditText(this) {
            @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT);
            }
        };
        field.setHint("Greeting");
        all.addView(field);
        show(all);
    }

    private void camera() {
        LinearLayout all = column();
        Button ask = button("Take a picture");
        ask.setOnClickListener(v -> requestPermissions(new String[] { "android.permission.CAMERA" }, 1));
        all.addView(ask);
        all.addView(said = text("Not asked"));
        show(all);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        said.setText(results.length > 0 && results[0] == 0 ? "It was given" : "It was declined");
    }

    private void list() {
        ListView all = new ListView(this);
        String[] rows = new String[60];
        for (int i = 0; i < rows.length; i++) rows[i] = "Row " + (i + 1);
        all.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows));
        show(all);
    }

    private void show(View v) {
        v.setFitsSystemWindows(true);
        setContentView(v, new ViewGroup.LayoutParams(-1, -1));
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(18);
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        return t;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        return b;
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
}
