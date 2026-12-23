package example.packinglist;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A small app to try droidhand on. It saves nothing. */
public final class PackingList extends Activity {
    private LinearLayout items;
    private TextView packed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        int gap = Math.round(16 * getResources().getDisplayMetrics().density);
        LinearLayout page = new LinearLayout(this), top = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(gap, gap, gap, gap);
        page.setFitsSystemWindows(true);
        EditText field = new EditText(this);
        field.setHint("New item");
        field.setSingleLine();
        Button add = new Button(this);
        add.setText("Add");
        add.setAllCaps(false);
        top.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(add);
        items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        packed = new TextView(this);
        packed.setPadding(0, gap, 0, 0);
        page.addView(top);
        page.addView(items);
        page.addView(packed);
        setContentView(page);
        for (String name : new String[] { "Tent", "Rain jacket", "Headlamp" }) insert(name);
        ((CheckBox) items.getChildAt(0)).setChecked(true);
        add.setOnClickListener(v -> {
            if (field.length() == 0) return;
            insert(field.getText().toString());
            field.setText("");
        });
    }

    private void insert(String name) {
        CheckBox box = new CheckBox(this);
        box.setText(name);
        box.setOnCheckedChangeListener((b, on) -> count());
        items.addView(box);
        count();
    }

    private void count() {
        int on = 0;
        for (int i = 0; i < items.getChildCount(); i++) if (((CheckBox) items.getChildAt(i)).isChecked()) on++;
        packed.setText(on + " of " + items.getChildCount() + " packed");
    }
}
