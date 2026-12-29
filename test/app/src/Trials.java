package example.trials;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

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
            case "Cart": cart(); break;
            case "Form": form(); break;
            case "Gaps": gaps(); break;
            case "Files": files(); break;
            case "Chips": chips(); break;
            case "Asks": asks(); break;
            case "Pager": pager(); break;
            case "Opened": opened(); break;
            default: list();
        }
    }

    private void menu() {
        LinearLayout all = column();
        for (String page : new String[] { "Shop", "Drawn shop", "Search", "Late bar", "Order", "Deaf box", "Paste field", "Camera", "Long list", "Cart", "Form", "Gaps", "Chips", "Pager", "Asks", "Files" }) {
            Button b = button(page);
            b.setOnClickListener(v -> startActivity(new Intent(this, Trials.class).putExtra("page", page)));
            all.addView(b);
        }
        ScrollView page = new ScrollView(this);
        page.addView(all);
        show(page);
    }

    /** Many rows, each told to a screen reader as one sentence around the words it shows. A row opens a page that is slow to come. */
    private void files() {
        LinearLayout all = column();
        for (int i = 1; i <= 90; i++) {
            String name = i == 2 ? "copy_of_note_9.txt" : "note_" + i + ".txt";
            LinearLayout row = column();
            row.setPadding(dp(8), dp(16), dp(8), dp(16));
            row.addView(text(name));
            row.addView(text("12/29/2026"));
            row.setContentDescription("File " + name + " 12/29/2026");
            row.setOnClickListener(v -> startActivity(new Intent(this, Trials.class).putExtra("page", "Opened").putExtra("name", name)));
            all.addView(row);
        }
        ScrollView page = new ScrollView(this);
        page.addView(all);
        show(page);
    }

    /** A row that goes on to the side, and a long text that is one control. */
    private void chips() {
        LinearLayout all = column(), row = new LinearLayout(this);
        all.addView(said = text("Nothing chosen"));
        for (String name : new String[] { "Income", "Food", "Housing", "Social", "Entertainment", "Transportation", "Clothes", "Health", "Education", "Donation" }) {
            Button b = button(name);
            b.setOnClickListener(v -> said.setText("Chosen: " + name));
            row.addView(b);
        }
        android.widget.HorizontalScrollView side = new android.widget.HorizontalScrollView(this);
        side.addView(row);
        all.addView(side);
        StringBuilder file = new StringBuilder();
        for (int i = 1; i <= 120; i++) file.append("Entry ").append(i).append("|$").append(i * 7).append(".50|").append(i % 60 == 0 ? "to pay back" : "paid").append('\n');
        all.addView(text(file.toString()));
        show(all);
    }

    /** Pages side by side, which call themselves something that scrolls. */
    private void pager() {
        String[] pages = { "First page", "Second page", "Third page" };
        int[] at = { 0 };
        said = text(pages[0]);
        android.widget.FrameLayout pager = new android.widget.FrameLayout(this) {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName("androidx.viewpager.widget.ViewPager");
                info.setScrollable(true);
                if (at[0] < 2) info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
                if (at[0] > 0) info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            }
            @Override public boolean performAccessibilityAction(int action, Bundle args) {
                int to = at[0] + (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ? -1 : 0);
                if (to == at[0] || to < 0 || to > 2) return super.performAccessibilityAction(action, args);
                said.setText(pages[at[0] = to]);
                return true;
            }
        };
        pager.setContentDescription("Pages");
        pager.addView(said);
        setContentView(pager, new android.view.ViewGroup.LayoutParams(-1, -1));
    }

    /** A button that asks something before it does anything. */
    private void asks() {
        LinearLayout all = column();
        all.addView(said = text("Not saved"));
        Button save = button("Keep it");
        save.setOnClickListener(v -> new android.app.AlertDialog.Builder(this).setTitle("Disclaimer").setMessage("Reminders may come late.")
            .setPositiveButton("Fine", (d, w) -> said.setText("Saved")).show());
        all.addView(save);
        Button late = button("Wakes late");
        late.setEnabled(false);
        late.setOnClickListener(v -> said.setText("Woken"));
        Button wake = button("Wake it");
        wake.setOnClickListener(v -> { said.setText("Waking"); late.postDelayed(() -> late.setEnabled(true), 900); });
        all.addView(wake);
        all.addView(late);
        show(all);
    }

    private void opened() {
        android.os.SystemClock.sleep(1200);
        LinearLayout all = column();
        all.addView(text("This is " + getIntent().getStringExtra("name")));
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

    /** Rows whose boxes are used again: when one is removed, the next ones move up into the boxes that are there. */
    private void cart() {
        LinearLayout all = column();
        all.addView(said = text("Nothing was removed"));
        List<String> names = new ArrayList<>(List.of("Milk", "Bread", "Eggs", "Tea"));
        TextView[] boxes = new TextView[names.size()];
        Runnable fill = () -> {
            for (int i = 0; i < boxes.length; i++) {
                ((View) boxes[i].getParent()).setVisibility(i < names.size() ? View.VISIBLE : View.GONE);
                if (i < names.size()) boxes[i].setText(names.get(i));
            }
        };
        for (int i = 0; i < boxes.length; i++) {
            int at = i;
            LinearLayout row = new LinearLayout(this);
            Button b = button("Remove");
            b.setOnClickListener(v -> { said.append("; " + names.remove(at)); fill.run(); });
            row.addView(boxes[i] = text(""), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(b);
            all.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        fill.run();
        show(all);
    }

    private void form() {
        LinearLayout all = column();
        EditText to = new EditText(this), amount = new EditText(this);
        to.setHint("To");
        amount.setHint("Amount");
        Button send = button("Submit");
        send.setOnClickListener(v -> said.setText("Submitted " + amount.getText() + " to " + to.getText()));
        for (View v : new View[] { to, amount, send, said = text("Not submitted") }) all.addView(v);
        show(all);
    }

    /** After a press it names a part that is gone when it is asked for, as a timer does at the moment it is stopped. */
    private void gaps() {
        LinearLayout all = column();
        Button stop = button("Stop");
        stop.setOnClickListener(v -> {
            said.setText("It was stopped");
            all.addView(new Gap(this), new LinearLayout.LayoutParams(-1, dp(80)));
        });
        all.addView(stop);
        all.addView(said = text("It runs"));
        show(all);
    }

    private static final class Gap extends View {
        Gap(Context c) { super(c); }

        @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
            return new AccessibilityNodeProvider() {
                @Override public AccessibilityNodeInfo createAccessibilityNodeInfo(int id) {
                    if (id == 1) return null;
                    AccessibilityNodeInfo info = id == HOST_VIEW_ID ? new AccessibilityNodeInfo(Gap.this) : new AccessibilityNodeInfo(Gap.this, id);
                    if (id == HOST_VIEW_ID) {
                        onInitializeAccessibilityNodeInfo(info);
                        for (int part = 1; part < 3; part++) info.addChild(Gap.this, part);
                        return info;
                    }
                    Rect r = new Rect();
                    getGlobalVisibleRect(r);
                    info.setParent(Gap.this);
                    info.setPackageName(getContext().getPackageName());
                    info.setClassName("android.widget.TextView");
                    info.setText("What is left");
                    info.setBoundsInScreen(r);
                    info.setVisibleToUser(true);
                    info.setEnabled(true);
                    return info;
                }
            };
        }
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
