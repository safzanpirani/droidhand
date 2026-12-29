package dev.droidhand;

import java.util.ArrayList;
import java.util.List;

/** Runs without Android and without a test library: `sh phone/test.sh`. */
public final class OutlineTest {
    private static int failed;

    public static void main(String[] args) {
        // A settings row: the box is pressed, its switch only shows the state.
        Node row = box(0, 100, 1000, 200);
        row.clickable = true;
        text(row, "Wi-Fi");
        text(row, "Home_5G");
        Node toggle = add(row, "android.widget.Switch");
        toggle.checkable = true;
        toggle.checked = 1;
        is("a row is one line with its words and its switch's state", "Switch \"Wi-Fi, Home_5G\" (on)", listing(row));

        // The same row when the switch can be pressed by itself.
        toggle.clickable = true;
        is("a switch of its own keeps its own line", "Item \"Wi-Fi, Home_5G\"\n  Switch (on)", listing(row));

        // The app says one thing in two ways.
        Node button = box(0, 0, 10, 10);
        button.clickable = true;
        button.className = "android.widget.Button";
        button.description = "Search the web";
        text(button, "Search");
        is("words that the name holds already are not said twice", "Button \"Search the web\"", listing(button));

        Node field = box(0, 0, 10, 10);
        field.editable = field.clickable = field.focused = true;
        field.hint = "City";
        field.text = "Pune \u200e🙂";
        is("a field is called by its hint and holds its text", "Edit \"City\" = \"Pune 🙂\" (has the cursor)", listing(field));
        field.password = true;
        field.hint = "Password";
        field.description = field.state = field.error = field.text;
        field.hidePassword();
        is("password characters are absent from the listing", "Edit \"Password\" (password, has the cursor)", listing(field));
        is("reading a password field cannot save its contents", "", field.text);

        Node box = web(null, "android.webkit.WebView", "");
        box.children.clear();
        web(box, "android.widget.TextView", "This is the ");
        Node link = web(box, "android.view.View", "latest revision");
        link.clickable = true;
        link.roleHint = "link";
        web(box, "android.widget.TextView", ", of May.");
        is("a sentence in pieces is one line, with its links below", "Web\n  Text \"This is the latest revision, of May.\"\n    Link \"latest revision\"", listing(box));

        Node tick = web(null, "android.widget.CheckBox", "");
        tick.description = "Bacon";
        tick.clickable = tick.checkable = true;
        tick.checked = -1;
        is("a state that the page keeps to itself is not guessed", "CheckBox \"Bacon\" (state not told)", listing(tick));

        // A hidden wrapper in a web page can hold visible things.
        Node page = web(null, "android.webkit.WebView", "");
        Node wrapper = web(page, "android.view.View", "");
        wrapper.visible = false;
        web(wrapper, "android.widget.TextView", "Still here");
        is("a hidden box in a page does not hide what is in it", "Web\n  Text \"Still here\"", listing(page));

        Node results = box(0, 0, 1000, 2000);
        results.scrollable = true;
        Node song = box(0, 0, 1000, 200), menu = box(900, 0, 1000, 100);
        song.clickable = menu.clickable = true;
        menu.className = "android.widget.ImageButton";
        menu.description = "Action menu";
        song.parent = results;
        results.children.add(song);
        menu.parent = song;
        song.children.add(menu);
        is("a row without words is told, so that it can be pressed", "List (scrolls)\n  Item\n    Button \"Action menu\"", listing(results));

        Node sound = add(null, "FrameLayout");
        text(sound, "Media");
        Node bar = add(sound, "android.widget.SeekBar");
        bar.hasRange = true;
        bar.rangeMax = 10;
        bar.rangeValue = 3;
        is("a slider is called what stands before it", "Text \"Media\"\nSlider \"Media\" = \"3 of 0–10\"", listing(sound));

        guards();
        discreet();
        numbers();
        neighbours();
        otherRows();
        besideTheBox();
        rows();
        scrolls();
        kept();
        names();
        touch();
        pages();
        words();
        System.out.println(failed == 0 ? "outline: all passed" : "outline: " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static void pages() {
        Node window = box(0, 0, 400, 800), menu = box(0, 0, 400, 800), search = box(0, 0, 400, 800);
        window.className = "FrameLayout";
        for (Node page : new Node[] { menu, search }) {
            page.className = "LinearLayout";
            page.parent = window;
            window.children.add(page);
            for (int i = 0; i < 12; i++) {
                Node t = box(10, i * 60 + (page == menu ? 0 : 30), 200, i * 60 + (page == menu ? 20 : 50));
                t.className = "android.widget.TextView";
                t.text = "Dish " + i;
                t.parent = page;
                page.children.add(t);
            }
        }
        is("what lies behind another page", "true", String.valueOf(menu.children.get(5).isBehind()));
        is("what lies on the page above", "false", String.valueOf(search.children.get(5).isBehind()));
        search.children.subList(2, 12).clear();
        is("a bar on a page that is empty otherwise hides nothing", "false", String.valueOf(menu.children.get(5).isBehind()));
        search.children.get(0).top = menu.children.get(5).top;
        search.children.get(0).bottom = menu.children.get(5).bottom;
        is("words on top of words hide them", "true", String.valueOf(menu.children.get(5).isBehind()));
        search.order = 1;
        menu.order = 2;
        is("the app says which page it draws last", "false", String.valueOf(menu.children.get(5).isBehind()));

        Node list = box(0, 0, 400, 800);
        list.className = "RecyclerView";
        list.scrollable = true;
        for (int i = 0; i < 2; i++) {
            Node row = box(0, i * 100, 400, i * 100 + 90), left = box(0, i * 100, 300, i * 100 + 90), name = box(0, i * 100, 300, i * 100 + 40);
            row.className = left.className = "LinearLayout";
            name.className = "android.widget.TextView";
            name.text = "Dish " + i;
            row.parent = list; left.parent = row; name.parent = left;
            list.children.add(row); row.children.add(left); left.children.add(name);
        }
        is("the row that words belong to", "true", String.valueOf(list.children.get(1).children.get(0).children.get(0).row(400) == list.children.get(1)));
        Node first = list.children.get(0), second = list.children.get(1);
        Node a = add(first, "Button"), b = add(second, "Button");
        a.clickable = b.clickable = true;
        a.text = "Add";
        b.text = "Add";
        b.description = "Another serving";
        List<Outline.Line> rows = Outline.of(list);
        is("a better name outside the chosen row cannot win", "true", String.valueOf(Outline.inRow(rows, second, "Add").get(0).node == b));
        is("a row is not found by a part of a word", "false true true", Outline.hasWords("milkshake, ₹90", "milk") + " " + Outline.hasWords("soy milk, ₹60", "milk") + " " + Outline.hasWords("the long na…", "long na"));
        is("the button moved to another row", "0", String.valueOf(Outline.inRow(rows, new Node(), "Add").size()));

        Node old = add(null, "TextView");
        old.text = "x".repeat(1600) + "Old result";
        old.covered = true;
        is("a long hidden line cannot win a wait", "false", String.valueOf(Outline.shows(Outline.of(old), "Old result", false)));
        old.covered = false;
        is("uncovering the page reveals the result", "true", String.valueOf(Outline.shows(Outline.of(old), "Old result", true)));
        old.editable = true;
        old.text = "New result";
        is("a typed query is not a new result", "false", String.valueOf(Outline.shows(Outline.of(old), old.text, true)));
    }

    /** The words of real typefaces on a real screen are tried in test/emulator.sh. */
    private static void words() {
        String[] add = { ".##..###..###..", "#..#.#..#.#..#.", "####.#..#.#..#.", "#..#.#..#.#..#.", "#..#.###..###.." }, end = { "####.###..", "#....#..#.", "###..#..#.", "#....#..#.", "####.###.." };
        Words.Grey drawing = dots(add, 0, 255, 19, 9, 2, 2);
        List<Words.Hit> hits = Words.find(dots(add, 200, 30, 90, 40, 50, 20), List.of(drawing));
        is("a word that is dark on light", "57,22", hits.isEmpty() ? "" : hits.get(0).x + "," + hits.get(0).y);
        String[] added = new String[5], view = { "#..#.#.###.#...#", "#..#.#.#...#...#", "#..#.#.##..#.#.#", "#..#.#.#...#.#.#", ".##..#.###..#.#." };
        for (int i = 0; i < 5; i++) added[i] = add[i] + "." + end[i];
        is("nor the beginning of a longer word", "0", String.valueOf(sure(Words.find(dots(added, 200, 30, 90, 40, 30, 20), List.of(drawing)))));
        is("nor another word", "0", String.valueOf(sure(Words.find(dots(view, 200, 30, 90, 40, 50, 20), List.of(drawing)))));
        is("an even surface says nothing", "0", String.valueOf(Words.find(dots(new String[0], 90, 0, 90, 40, 0, 0), List.of(drawing)).size()));
        List<Words.Hit> two = List.of(new Words.Hit(10, 10, 20, 10, .99), new Words.Hit(50, 10, 20, 10, .76));
        is("two readable words in different typefaces", "ambiguous_target", refusal(() -> Words.unique(two, "ADD")));
    }

    private static long sure(List<Words.Hit> hits) { return hits.stream().filter(h -> h.alike >= Words.SURE).count(); }

    /** A picture of a word made of dots, at a place on an even ground. */
    private static Words.Grey dots(String[] word, int ground, int ink, int width, int height, int x, int y) {
        float[] at = new float[width * height];
        java.util.Arrays.fill(at, ground);
        for (int j = 0; j < word.length; j++) for (int i = 0; i < word[j].length(); i++) if (word[j].charAt(i) == '#') at[(y + j) * width + x + i] = ink;
        return new Words.Grey(width, height, at);
    }

    private interface Attempt { void run() throws Refusal; }

    private static String refusal(Attempt attempt) {
        try { attempt.run(); return "allowed"; } catch (Refusal e) { return e.code; }
    }

    private static void guards() {
        boolean[] gone = { false };
        Guard guard = new Guard(30_000, 100, () -> gone[0]);
        is("a touch before this batch is over", "allowed", refusal(() -> guard.check(5000, 99)));
        is("a wait cannot erase an interruption", "human_interrupted", refusal(() -> guard.check(20_000, 101)));
        is("a request that expired in the queue cannot start", "deadline", refusal(() -> guard.check(30_000, -1)));
        gone[0] = true;
        is("nothing goes on when the caller has gone", "caller_gone", refusal(() -> guard.check(5000, -1)));
        is("no input on the lock screen", "locked", refusal(() -> Guard.screen(true, false)));
        is("a permission dialog takes over", "permission_dialog", refusal(() -> Guard.screen(false, true)));
        is("a permission controller is recognized without an activity name", "true", String.valueOf(Guard.permissionController("system.permissioncontroller", "")));
        is("the system can name another permission package", "true", String.valueOf(Guard.permissionController("system.dialogs", "system.dialogs")));
        java.util.Map<String, List<String>> apps = java.util.Map.of("Calendar", List.of("com.android.calendar", "com.simplemobiletools.calendar.pro"), "Gallery", List.of("com.simplemobiletools.gallery.pro"), "Pro Expense", List.of("com.arduia.expense"),
            "Notes", List.of("org.example.notes"), "Automation", List.of("com.example.android.automation"));
        is("an app is found by the full name that only its package has", "com.simplemobiletools.calendar.pro", String.valueOf(AppNames.byPackage(apps, "Simple Calendar Pro")));
        is("not by a name that several packages have", "null", String.valueOf(AppNames.byPackage(java.util.Map.of("Simple", List.of("com.simple.calendar.pro", "com.simple.gallery.pro")), "Simple Pro")));
        is("nor an app that is called something else", "null", String.valueOf(AppNames.byPackage(apps, "Android Auto")));
        is("nor an app for a web address", "null", String.valueOf(AppNames.byPackage(apps, "notes.org")));
        is("a web address can begin like a package", "false", String.valueOf(AppNames.isPackage("android.example.com")));
        is("a package is no web address", "true false false", AppNames.isPackage("com.android.permissioncontroller") + " " + AppNames.isPackage("en.wikipedia.org") + " " + AppNames.isPackage("example.com"));
        is("nor by one word", "null", String.valueOf(AppNames.byPackage(apps, "expense")));
        String asks = "com.android.permissioncontroller", security = asks + ".safetycenter.ui.SafetyCenterActivity", grant = asks + ".permission.ui.GrantPermissionsActivity";
        is("the page Security & privacy asks for nothing", "false", String.valueOf(Guard.asks(asks, asks, security, asks, () -> false)));
        is("a question that is still in front of it does", "true", String.valueOf(Guard.asks(asks, asks, security, asks, () -> true)));
        is("a question about a permission", "true true true", Guard.asks(asks, asks, grant, asks, () -> false) + " " + Guard.asks("example.app", asks, grant, asks, () -> false) + " " + Guard.asks(asks, "example.app", "example.app.Main", asks, () -> false));
        is("another app's page of that name does not hide it", "true", String.valueOf(Guard.asks(asks, "example.app", "example.app.safetycenter.Main", asks, () -> false)));
        is("only the actual deny button is a decline", "true false false", Guard.decline("permission_deny_button") + " " + Guard.decline("permission_deny_and_allow") + " " + Guard.decline("permission_allow_button"));
        is("ordinary app", "allowed", refusal(() -> Guard.screen(false, false)));
        is("touches that nobody notices", "touches_not_watched", refusal(() -> Guard.touches("permission denied", false)));
        is("nobody can be there", "allowed", refusal(() -> Guard.touches("permission denied", true)));
        is("touches that are noticed", "allowed", refusal(() -> Guard.touches(null, false)));
    }

    private static void numbers() {
        Node list = add(null, "RecyclerView");
        list.scrollable = true;
        Node row = add(list, "LinearLayout");
        row.clickable = true;
        row.source = 7;
        row.text = "Bluetooth";
        Outline.Numbers numbers = new Outline.Numbers();
        int first = number(numbers, list, 1);
        is("a control keeps its number", String.valueOf(first), String.valueOf(number(numbers, list, 1)));
        row.text = "Battery";
        is("a box that a list fills with another row gets another number", "true", String.valueOf(number(numbers, list, 1) != first));
        row.text = "Bluetooth";
        is("an old number stays stale after recycling", "true", String.valueOf(number(numbers, list, 1) != first));
        Node button = add(row, "Button");
        button.clickable = true;
        button.source = 8;
        button.text = "Delete";
        int before = number(numbers, list, 2);
        row.text = "Battery";
        is("the same button in a different row has a new number", "true", String.valueOf(number(numbers, list, 2) != before));
        before = number(numbers, list, 2);
        numbers.assign(List.of(), 0);
        is("a moment without a window changes no number", String.valueOf(before), String.valueOf(number(numbers, list, 2)));
    }

    /** A press by number must hit the row that the listing showed, also when the box shows another row by now. */
    private static void neighbours() {
        // Rows that are boxes, which nothing but the button in them can be pressed in.
        Outline.Numbers numbers = new Outline.Numbers();
        Node list = shop(new String[] { "Milk", "₹27" }, new String[] { "Bread", "₹40" }, new String[] { "Eggs", "₹60" });
        List<Integer> seen = buttons(numbers, list, "Remove");
        is("three buttons of one name have three numbers", "3", String.valueOf(new java.util.HashSet<>(seen).size()));
        is("they keep their numbers while nothing changes", seen.toString(), buttons(numbers, list, "Remove").toString());
        List<Integer> now = buttons(numbers, shop(new String[] { "Bread", "₹40" }, new String[] { "Eggs", "₹60" }), "Remove");
        is("a button whose box shows the next row gets another number", "[]", common(seen, now).toString());

        // An app that keeps the boxes of its rows.
        numbers = new Outline.Numbers();
        seen = buttons(numbers, list, "Remove");
        list.children.remove(0);
        for (Node row : list.children) move(row, -100);
        is("the rows that stay keep their numbers", seen.subList(1, 3).toString(), buttons(numbers, list, "Remove").toString());
        list.children.remove(0);
        move(list.children.get(0), -100);
        is("also the last one", seen.subList(2, 3).toString(), buttons(numbers, list, "Remove").toString());
        list.children.get(0).children.get(0).text = "Milk";
        is("and the only one has another number when it stands for something else", "[]", common(seen, buttons(numbers, list, "Remove")).toString());

        // The words and the buttons of all rows side by side, as Compose tells them.
        for (boolean scrolls : new boolean[] { true, false }) {
            numbers = new Outline.Numbers();
            seen = buttons(numbers, flat(scrolls, 0, "Milk", "Bread", "Eggs"), "Remove");
            is("rows without boxes: used again for the next row", "[]", common(seen, buttons(numbers, flat(scrolls, 0, "Bread", "Eggs"), "Remove")).toString());
            numbers = new Outline.Numbers();
            seen = buttons(numbers, flat(scrolls, 0, "Milk", "Bread", "Eggs"), "Remove");
            // The row after the one that has gone stands below the title now, which could be its name.
            is("rows without boxes: the first is gone, the one after the next stays", seen.subList(2, 3).toString(), common(seen, buttons(numbers, flat(scrolls, 1, "Bread", "Eggs"), "Remove")).toString());
            is("rows without boxes: the last one for another thing", "[]", common(seen, buttons(numbers, flat(scrolls, 2, "Milk"), "Remove")).toString());
        }

        // A box before its words, and rows that differ in an amount only.
        numbers = new Outline.Numbers();
        seen = buttons(numbers, ticks("Milk", "Bread"), "");
        is("a box to tick belongs to the words after it", "[]", common(seen, buttons(numbers, ticks("Bread", "Eggs"), "")).toString());
        numbers = new Outline.Numbers();
        seen = buttons(numbers, shop("Repeat", new String[] { "Swiggy", "₹240" }, new String[] { "Swiggy", "₹75" }), "Repeat");
        is("two payments to one shop are two rows", "[]", common(seen, buttons(numbers, shop("Repeat", new String[] { "Swiggy", "₹75" }, new String[] { "Swiggy", "₹90" }), "Repeat")).toString());

        // An amount that counts on does not make another row of it.
        numbers = new Outline.Numbers();
        list = shop("Pause", new String[] { "Tea", "4m 31s" }, new String[] { "Eggs", "10m 0s" });
        seen = buttons(numbers, list, "Pause");
        list.children.get(0).children.get(1).text = "4m 30s";
        is("a timer runs on in its row", seen.toString(), buttons(numbers, list, "Pause").toString());

        // A row with more words than fit in its line, and pictures without words.
        numbers = new Outline.Numbers();
        Node orders = node(null, "RecyclerView", 1, 0, 0, 1000, 2000);
        orders.scrollable = true;
        Node order = node(orders, "LinearLayout", 2, 0, 100, 1000, 300);
        order.clickable = true;
        for (int i = 0; i < 9; i++) node(order, "TextView", 3 + i, 0, 100 + i * 20, 500, 120 + i * 20).text = "Word " + (char) ('a' + i);
        int first = number(numbers, orders, 1);
        order.children.get(0).text = "Another order";
        is("a row that is told by the words in it", "true", String.valueOf(number(numbers, orders, 1) != first));
        numbers = new Outline.Numbers();
        Node photos = node(null, "RecyclerView", 1, 0, 0, 1000, 2000);
        photos.scrollable = true;
        for (int i = 0; i < 3; i++) node(photos, "ImageView", 2 + i, 0, i * 300, 1000, i * 300 + 300).clickable = true;
        seen = buttons(numbers, photos, "");
        is("pictures without words keep their numbers where they are", seen.toString(), buttons(numbers, photos, "").toString());
        photos.children.get(0).top = 900;
        photos.children.get(0).bottom = 1200;
        is("a picture that turns up elsewhere can be another one", seen.subList(1, 3).toString(), common(seen, buttons(numbers, photos, "")).toString());

        // A page without rows says as a whole what its button is for.
        numbers = new Outline.Numbers();
        Node page = node(null, "LinearLayout", 1, 0, 0, 1000, 2000), said = node(page, "TextView", 2, 0, 0, 1000, 100), go = node(page, "Button", 3, 0, 200, 1000, 300);
        said.text = "Resend in 28 s";
        go.clickable = true;
        go.text = "Submit";
        seen = buttons(numbers, page, "Submit");
        said.text = "That code is wrong";
        is("a button of a page that says something else", "[]", common(seen, buttons(numbers, page, "Submit")).toString());
        Node bar = node(page, "FrameLayout", 4, 0, 1800, 1000, 1900), sum = node(bar, "TextView", 5, 0, 1800, 500, 1900), pay = node(bar, "Button", 6, 500, 1800, 1000, 1900);
        sum.text = "₹450";
        pay.text = "Pay";
        pay.clickable = true;
        seen = buttons(numbers, page, "Pay");
        sum.text = "₹900";
        is("what pays does not keep it beside another amount", "[]", common(seen, buttons(numbers, page, "Pay")).toString());
    }

    /** The number of a control before and after something in its row has changed, or its box was used for another row. */
    private static String press(Node root, long source, Runnable change) { return press(root, source, change, 1000); }

    private static String press(Node root, long source, Runnable change, long ms) {
        Outline.Numbers numbers = new Outline.Numbers();
        int[] number = { 0, 0 };
        for (int look = 0; look < 2; look++) {
            if (look == 1) change.run();
            List<Outline.Line> lines = Outline.of(root);
            numbers.assign(lines, look * ms);
            for (Outline.Line l : lines) if (l.node.source == source) number[look] = l.number;
        }
        return number[0] == number[1] ? "pressed" : "refused";
    }

    private static Node child(Node n, int... way) {
        for (int i : way) n = n.children.get(i);
        return n;
    }

    /** What a review found, with the app's boxes as it gave them. */
    private static void otherRows() {
        // A card that is pressed as a whole, with a button in it, becomes the card of another size.
        Node cards = shop(new String[] { "Milk", "500 ml" }, new String[] { "Bread", "400 g" });
        for (Node row : cards.children) row.clickable = true;
        is("another size of the same thing", "refused", press(cards, 19, () -> child(cards, 0, 1).text = "1 L"));

        // A name above, and the price beside the button, all in one box.
        for (boolean scrolls : new boolean[] { true, false }) {
            Node list = node(null, "View", 1, 0, 0, 1000, 2000);
            list.scrollable = scrolls;
            String[] names = { "Milk", "Eggs", "Bread" };
            for (int i = 0; i < 3; i++) {
                node(list, "TextView", 10 + i * 10, 0, i * 200, 1000, i * 200 + 80).text = names[i];
                button(list, 11 + i * 10, 0, i * 200 + 90, 300, "Remove");
                node(list, "TextView", 12 + i * 10, 400, i * 200 + 90, 600, i * 200 + 170).text = "₹" + (40 + i);
            }
            is("a name above the button", "refused", press(list, 11, () -> child(list, 0).text = "Tea"));
            is("the same of a row in the middle", "refused", press(list, 21, () -> child(list, 3).text = "Tea"));
            is("and of the last", "refused", press(list, 31, () -> child(list, 6).text = "Tea"));
        }

        // Digits say which account, order or payment it is. Only a timer and a quantity may run on.
        String[][] changes = { { "Repeat", "Alex", "••1234", "••9876", "refused" }, { "Repeat", "Order 1234", "₹240", "₹75", "refused" }, { "Details", "Swiggy", "12 Dec", "9 Dec", "refused" },
            { "Pay", "Rent", "₹900", "₹9,000", "refused" }, { "ADD", "Milk", "500 ml", "200 ml", "refused" }, { "Edit", "Alarm", "07:00", "07:30", "refused" }, { "Call", "Asha", "98200 12345", "98200 12346", "refused" },
            { "Pause", "Eggs", "4m 33s", "4m 32s", "pressed" }, { "Pause", "Eggs", "1h 4m 33s", "1h 4m 32s", "pressed" }, { "Pause", "Eggs", "28 s", "27 s", "pressed" },
            { "Pause", "Eggs", "04:33", "04:32", "pressed" }, { "Pause", "Eggs", "0 hours 4 minutes 33 seconds", "0 hours 4 minutes 32 seconds", "pressed" }, { "Stop", "Eggs", "1:00", "59", "pressed" }, { "Stop", "Eggs", "18", "17", "pressed" }, { "Stop", "Eggs", "0:01", "-0:01", "pressed" }, { "Stop", "Eggs", "18", "7", "refused" }, { "Pause", "Eggs", "04:33", "04:12", "refused" }, { "Pause", "Eggs", "10m 0s", "4m 33s", "refused" },
            { "Buy", "iPhone", "6S", "5S", "refused" }, { "ADD", "iPhone", "6S", "5S", "refused" }, { "Delete", "Eggs", "04:33", "04:32", "refused" }, { "+", "Eggs", "Qty: 1", "Qty: 2", "pressed" }, { "+", "Eggs", "Quantity 9", "Quantity 10", "pressed" } };
        for (String[] c : changes) for (int rows = 1; rows < 3; rows++) {
            Node list = rows == 1 ? shop(c[0], new String[] { c[1], c[2] }) : shop(c[0], new String[] { c[1], c[2] }, new String[] { "Something else", c[2] });
            is(c[1] + ", " + c[2] + " and then " + c[3] + ", " + rows, c[4], press(list, 19, () -> child(list, 0, 1).text = c[3]));
        }
        for (String[] signs : new String[][] { { "−", "+" }, { "Decrease quantity", "Increase quantity" } }) {
            Node list = shop("Remove", new String[] { "Eggs", "₹60" }, new String[] { "Milk", "₹27" });
            button(child(list, 0), 14, 600, 10, 650, signs[0]);
            Node count = node(child(list, 0), "TextView", 15, 660, 10, 700, 90);
            count.text = "1";
            button(child(list, 0), 16, 710, 10, 760, signs[1]);
            is("a number between " + signs[0] + " and " + signs[1], "pressed", press(list, 16, () -> count.text = "2"));
            is("the same number and another price", "refused", press(list, 16, () -> child(list, 0, 1).text = "₹120"));
        }
        // Then the timer is all that tells them apart.
        Node timers = shop("Delete", new String[] { "Timer", "4m 33s" }, new String[] { "Timer", "10m 0s" }, new String[] { "Timer", "12m 0s" });
        is("timers that are called the same", "refused", press(timers, 19, () -> child(timers, 0, 1).text = "10m 0s"));
        Node bare = shop("Delete", new String[] { "4m 33s" });
        is("a timer without a name", "refused", press(bare, 19, () -> child(bare, 0, 0).text = "10m 0s"));
        Node same = shop("Remove", new String[] { "Milk" }, new String[] { "Milk" }, new String[] { "Milk" });
        is("one of several rows that say the same", "refused", press(same, 19, () -> same.children.remove(2)));

        // The title above a row is of the row at most, and what happens in the rows below it is not.
        Node group = shop("Switch", new String[] { "Dark theme", "Off" }, new String[] { "Screen timeout", "30 seconds" });
        child(group, 1).children.remove(2);
        child(group, 1).clickable = true;
        Node heading = node(group, "TextView", 5, 0, 0, 1000, 10);
        heading.text = "Appearance";
        group.children.remove(heading);
        group.children.add(0, heading);
        is("the first row below a title", "pressed", press(group, 19, () -> child(group, 2, 1).text = "1 minute"));

        // The row is pressed as a whole, and the switch in it by itself.
        Node pressed = shop("Switch", new String[] { "Dark theme", "Off" }, new String[] { "Screen timeout", "30 seconds" });
        for (Node row : pressed.children) row.clickable = true;
        child(pressed, 1).children.remove(2);
        is("a switch in a row that has a name", "pressed", press(pressed, 19, () -> { child(pressed, 1, 1).text = "1 minute"; move(pressed.children.get(0), 40); }));
        is("the same row for another thing", "refused", press(pressed, 19, () -> child(pressed, 0, 0).text = "Lock screen"));

        // A list that goes to the side, in a row of one that goes down.
        for (boolean boxes : new boolean[] { true, false }) {
            Node stores = node(null, "RecyclerView", 1, 0, 0, 1000, 2000);
            stores.scrollable = true;
            for (int i = 0; i < 2; i++) {
                Node store = boxes ? node(stores, "LinearLayout", 100 + i * 100, 0, i * 500, 1000, i * 500 + 500) : stores;
                node(store, "TextView", 101 + i * 100, 0, i * 500, 1000, i * 500 + 100).text = i == 0 ? "Store A" : "Store Z";
                Node shelf = node(store, "RecyclerView", 102 + i * 100, 0, i * 500 + 100, 1000, i * 500 + 500);
                shelf.scrollable = true;
                for (int k = 0; k < 2; k++) {
                    Node tile = node(shelf, "LinearLayout", 110 + i * 100 + k * 10, k * 500, i * 500 + 100, k * 500 + 480, i * 500 + 500);
                    node(tile, "TextView", 111 + i * 100 + k * 10, k * 500, i * 500 + 100, k * 500 + 480, i * 500 + 200).text = k == 0 ? "Milk" : "Bread";
                    button(tile, 112 + i * 100 + k * 10, k * 500, i * 500 + 300, k * 500 + 480, "ADD");
                }
            }
            is("the same milk in another store", "refused", press(stores, 112, () -> (boxes ? child(stores, 0, 0) : child(stores, 0)).text = "Store B"));
            is("the other store stays", "pressed", press(stores, 212, () -> (boxes ? child(stores, 0, 0) : child(stores, 0)).text = "Store B"));
        }

        // Words that stand beside a box, and words in it that every row could have.
        Node loose = node(null, "View", 1, 0, 0, 1000, 2000);
        loose.scrollable = true;
        for (int i = 0; i < 2; i++) {
            node(loose, "TextView", 10 + i * 10, 0, i * 200, 1000, i * 200 + 80).text = i == 0 ? "Milk" : "Eggs";
            Node box = node(loose, "View", 11 + i * 10, 0, i * 200 + 90, 1000, i * 200 + 190);
            node(box, "TextView", 12 + i * 10, 0, i * 200 + 90, 500, i * 200 + 190).text = i == 0 ? "In stock" : "Two left";
            button(box, 13 + i * 10, 600, i * 200 + 90, 1000, "ADD");
        }
        is("a name beside the box of its button", "refused", press(loose, 13, () -> child(loose, 0).text = "Tea"));
        for (Node box : List.of(child(loose, 1), child(loose, 3))) box.children.get(0).text = "In stock";
        is("words that stand in every row", "refused", press(loose, 13, () -> child(loose, 0).text = "Soup"));

        // A row that is pressed as a whole says itself what it is; a wide button below a name does not.
        for (String below : new String[] { "Battery, 85%", "View details" }) {
            Node list = node(null, "View", 1, 0, 0, 1000, 2000);
            list.scrollable = true;
            node(list, "TextView", 2, 0, 0, 1000, 80).text = "Milk";
            Node item = node(list, "View", 3, 0, 100, 1000, 180);
            item.clickable = true;
            for (String w : below.split(", ")) text(item, w);
            is(below, below.startsWith("B") ? "pressed" : "refused", press(list, 3, () -> child(list, 0).text = "Tea"));
        }

        // Plain text has a number too, by which a drawn button in its row is found again.
        Node words = shop(new String[] { "Milk", "500 ml" }, new String[] { "Eggs", "12" });
        is("text in a row that says something else", "refused", press(words, 11, () -> child(words, 0, 1).text = "1 L"));
    }

    /** What a second review found. */
    private static void besideTheBox() {
        // The account, or the price, stands below the box with the name and the button.
        for (String below : new String[] { "••1234", "₹240" }) for (boolean boxed : new boolean[] { false, true }) for (int rows = 1; rows < 3; rows++) {
            Node list = node(null, "RecyclerView", 1, 0, 0, 1000, 2000);
            list.scrollable = true;
            Node first = null;
            for (int i = 0; i < rows; i++) {
                Node box = node(list, "LinearLayout", 10 + i * 10, 0, i * 200, 1000, i * 200 + 100);
                node(box, "TextView", 11 + i * 10, 0, i * 200, 500, i * 200 + 100).text = i == 0 ? "Alex" : "Asha";
                button(box, 12 + i * 10, 600, i * 200, 1000, "Repeat");
                Node under = boxed ? node(list, "LinearLayout", 13 + i * 10, 0, i * 200 + 100, 1000, i * 200 + 200) : list;
                Node text = node(under, "TextView", 14 + i * 10, 0, i * 200 + 100, 1000, i * 200 + 200);
                text.text = i == 0 ? below : "₹75";
                if (i == 0) first = text;
            }
            Node text = first;
            is(below + " below the box, " + rows, "refused", press(list, 12, () -> text.text = "₹9,876"));
        }

        // What a button confirms stands in the fields, also when those scroll and the button does not.
        for (String button : new String[] { "Pay", "Send", "Submit", "Delete", "Next" }) for (boolean apart : new boolean[] { false, true }) {
            Node page = node(null, "FrameLayout", 1, 0, 0, 1000, 2000), form = apart ? node(page, "ScrollView", 2, 0, 0, 1000, 1700) : page;
            form.scrollable = apart;
            Node amount = node(form, "EditText", 3, 0, 1000, 1000, 1100);
            amount.editable = true;
            amount.hint = "Amount";
            amount.text = "450";
            Node upi = node(form, "RadioButton", 4, 0, 1200, 1000, 1300);
            upi.checkable = upi.clickable = true;
            upi.text = "UPI";
            button(page, 5, 0, 1800, 1000, button);
            String want = button.equals("Next") ? "pressed" : "refused";
            is(button + " after another amount", want, press(page, 5, () -> amount.text = "900"));
            is(button + " beside an error", want, press(page, 5, () -> amount.error = "Too much"));
            is(button + " after another choice", want, press(page, 5, () -> upi.checked = 1));
            is(button + " and the cursor", "pressed", press(page, 5, () -> amount.focused = true));
        }

        // A shelf that goes to the side, on a page that does not move.
        Node page = node(null, "LinearLayout", 1, 0, 0, 1000, 2000);
        Node title = node(page, "TextView", 2, 0, 0, 1000, 100), ends = node(page, "TextView", 3, 0, 100, 1000, 200), shelf = node(page, "RecyclerView", 4, 0, 200, 1000, 700);
        title.text = "Store A";
        ends.text = "Offer ends in 04:33";
        shelf.scrollable = true;
        for (int k = 0; k < 2; k++) {
            Node tile = node(shelf, "LinearLayout", 10 + k * 10, k * 500, 200, k * 500 + 480, 700);
            node(tile, "TextView", 11 + k * 10, k * 500, 200, k * 500 + 480, 300).text = k == 0 ? "Milk" : "Bread";
            button(tile, 12 + k * 10, k * 500, 400, k * 500 + 480, "ADD");
        }
        Node total = node(page, "TextView", 5, 0, 1800, 1000, 1900);
        total.text = "Total ₹40";
        is("the total below the list", "pressed", press(page, 12, () -> total.text = "Total ₹80"));
        is("an offer that runs out", "pressed", press(page, 12, () -> ends.text = "Offer ends in 04:32"));
        is("another store on the same shelf", "refused", press(page, 12, () -> title.text = "Store B"));
        for (String action : new String[] { "Pause", "Details" }) {
            Node one = shop(action, new String[] { "04:33" });
            is("the only timer needs no name, " + action, action.equals("Pause") ? "pressed" : "refused", press(one, 19, () -> child(one, 0, 0).text = "03:20", 73_000));
        }
        Node two = shop("Pause", new String[] { "04:33" }, new String[] { "10:00" });
        is("two timers without names", "refused", press(two, 19, () -> child(two, 0, 0).text = "04:32"));

        // Keys mean what is written on them, whatever the display says.
        String[][] pads = { { "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "+", "=", "AC" }, { "1", "2, ABC", "3, DEF", "4, GHI", "5, JKL", "6, MNO", "7, PQRS", "8, TUV", "9, WXYZ", "*", "0, +", "#", "Call" }, { "1", "2", "3", "Buy" } };
        for (String[] pad : pads) {
            Node keys = node(null, "View", 1, 0, 0, 1000, 2000), display = node(keys, "TextView", 2, 0, 0, 1000, 200);
            display.text = "Result 3";
            for (int i = 0; i < pad.length; i++) button(keys, 10 + i, i % 3 * 300, 300 + i / 3 * 100, i % 3 * 300 + 280, pad[i]);
            is("a key, " + pad.length, pad.length > 10 ? "pressed" : "refused", press(keys, 11, () -> display.text = "Result 38"));
            is(pad[pad.length - 1], pad[pad.length - 1].equals("AC") ? "pressed" : "refused", press(keys, 9 + pad.length, () -> display.text = "Result 389"));
        }
    }

    private static Node button(Node parent, long source, int left, int top, int right, String text) {
        Node b = node(parent, "Button", source, left, top, right, top + 80);
        b.clickable = true;
        b.text = text;
        return b;
    }

    /** A list whose places on the screen are used again for whatever row stands there. */
    private static void scrolls() {
        for (String button : new String[] { "Remove", "" }) {
            Rows rows = new Rows();
            for (int from : new int[] { 0, 3 }) {
                String[][] orders = new String[5][];
                for (int i = 0; i < 5; i++) orders[i] = new String[] { "Order " + (char) ('A' + from + i) };
                Node list = shop(button, orders);
                move(list, 100);
                list.moreBefore = from > 0;
                list.moreAfter = from == 0;
                if (button.isEmpty()) for (Node row : list.children) { row.children.remove(1); row.clickable = true; }
                // Scrolled by a little less than three rows, as a finger does it.
                if (from > 0) for (Node row : list.children) move(row, 20);
                rows.look(Outline.of(list), list, "order");
            }
            String all = String.join(" ", rows.first(20)).replaceAll("(Item|Text) \"Order (.)\"", "$2");
            is("eight orders in five boxes" + button, "A B C D E F G H", all);
            is("and nothing was missed", "false", String.valueOf(rows.jumped));
        }
        // Words that stay above the rows are more than the rows that both looks have.
        Rows below = new Rows();
        for (int from : new int[] { 0, 3 }) {
            Node list = shop("Remove", new String[] { "Order " + (char) ('A' + from) }, new String[] { "Order " + (char) ('B' + from) }, new String[] { "Order " + (char) ('C' + from) }, new String[] { "Order " + (char) ('D' + from) });
            move(list, 100);
            for (Node row : list.children) move(row, 100);
            for (int i = 0; i < 3; i++) node(list, "TextView", 5 + i, i * 300, 110, i * 300 + 290, 190).text = List.of("All", "Open", "Done").get(i);
            below.look(Outline.of(list), list, "order");
        }
        is("rows below a title that stays", "A B C D E F G", String.join(" ", below.first(20)).replaceAll("Text \"Order (.)\"", "$1"));
        // A finger that moved the list by less than a row brings nothing new, and still it goes on.
        Rows slow = new Rows();
        String went = "";
        for (int at : new int[] { 0, 40, 80, 80 }) {
            Node list = payments(at, false);
            went += slow.look(Outline.of(list), list, "") + (slow.stood ? " stood " : " ");
        }
        is("a list that goes on slowly", "5 1 0 0 stood ", went);
        // A page that scrolls has a search field and a list of its own.
        Node whole = node(null, "ScrollView", 1, 0, 0, 1000, 2000), search = node(whole, "LinearLayout", 2, 0, 0, 1000, 100), shelf = node(whole, "RecyclerView", 3, 0, 100, 1000, 300), inside = node(whole, "RecyclerView", 4, 0, 300, 1000, 2000);
        whole.scrollable = shelf.scrollable = inside.scrollable = search.clickable = true;
        search.text = "Search settings";
        for (int i = 0; i < 4; i++) node(shelf, "Button", 10 + i, i * 250, 100, i * 250 + 240, 300).text = "Tile " + i;
        for (int i = 0; i < 3; i++) node(inside, "TextView", 20 + i, 0, 300 + i * 100, 1000, 400 + i * 100).text = "Row " + i;
        is("the list with the rows", "true", String.valueOf(Rows.inner(Outline.of(whole), whole) == inside));
        // A title that stays says nothing about the rows below it.
        for (String title : new String[] { "Today", "" }) {
            Rows apart = new Rows();
            for (int from : new int[] { 0, 6 }) {
                String[][] orders = new String[5][];
                for (int i = 0; i < 5; i++) orders[i] = new String[] { "Order " + (char) ('A' + from + i) };
                Node list = shop(orders);
                move(list, 200);
                if (!title.isEmpty()) node(list, "TextView", 5, 0, 210, 1000, 290).text = title;
                for (Node row : list.children) if (row.source != 5) move(row, 100);
                apart.look(Outline.of(list), list, "order");
            }
            is("rows that have all changed below a title" + title, "A B C D E G H I J K true", String.join(" ", apart.first(20)).replaceAll("Text \"Order (.)\"", "$1") + " " + apart.jumped);
        }
        // Two whole rows at one place, in one box.
        Rows rows = new Rows();
        for (String second : new String[] { "Bread", "Tea" }) {
            Node list = shop(new String[] { "Milk" }, new String[] { second }, new String[] { "Eggs" });
            move(list, 100);
            rows.look(Outline.of(list), list, "e");
        }
        is("a row that was put in the place of another", "true", String.valueOf(rows.first(20).toString().contains("Bread") && rows.first(20).toString().contains("Tea")));
    }

    private static Node node(Node parent, String className, long source, int left, int top, int right, int bottom) {
        Node n = box(left, top, right, bottom);
        n.className = className;
        n.source = source;
        n.parent = parent;
        if (parent != null) parent.children.add(n);
        return n;
    }

    private static Node shop(String[]... rows) { return shop("Remove", rows); }

    /** Rows in boxes that are numbered by their place, 100 high, with their words on the left and a button on the right. */
    private static Node shop(String button, String[]... rows) {
        Node list = node(null, "RecyclerView", 1, 0, 0, 1000, 2000);
        list.scrollable = true;
        for (int i = 0; i < rows.length; i++) {
            Node row = node(list, "LinearLayout", 10 + i * 10, 0, i * 100, 1000, i * 100 + 100);
            for (int w = 0; w < rows[i].length; w++) node(row, "TextView", 11 + i * 10 + w, 0, i * 100 + w * 30, 600, i * 100 + w * 30 + 30).text = rows[i][w];
            Node b = node(row, "Button", 19 + i * 10, 800, i * 100 + 10, 1000, i * 100 + 90);
            b.clickable = true;
            b.text = button;
        }
        return list;
    }

    /** The same without boxes, below a title. `from` is the number of the first control. */
    private static Node flat(boolean scrolls, int from, String... names) {
        Node list = node(null, "View", 1, 0, 0, 1000, 2000);
        list.scrollable = scrolls;
        node(list, "TextView", 2, 0, 0, 1000, 80).text = names.length + " things in the cart";
        for (int i = 0; i < names.length; i++) {
            node(list, "TextView", 10 + (from + i) * 10, 0, 100 + i * 100, 600, 180 + i * 100).text = names[i];
            Node b = node(list, "Button", 11 + (from + i) * 10, 800, 100 + i * 100, 1000, 180 + i * 100);
            b.clickable = true;
            b.text = "Remove";
        }
        return list;
    }

    private static Node ticks(String... names) {
        Node page = node(null, "View", 1, 0, 0, 1000, 2000);
        node(page, "TextView", 2, 0, 0, 1000, 80).text = "To buy";
        for (int i = 0; i < names.length; i++) {
            Node b = node(page, "CheckBox", 10 + i * 10, 0, 100 + i * 100, 100, 180 + i * 100);
            b.clickable = b.checkable = true;
            node(page, "TextView", 11 + i * 10, 200, 100 + i * 100, 1000, 180 + i * 100).text = names[i];
        }
        return page;
    }

    private static void move(Node n, int by) {
        n.top += by;
        n.bottom += by;
        for (Node c : n.children) move(c, by);
    }

    /** The numbers of what can be pressed and is called so. */
    private static List<Integer> buttons(Outline.Numbers numbers, Node root, String name) {
        List<Outline.Line> lines = Outline.of(root);
        numbers.assign(lines, 0);
        List<Integer> out = new ArrayList<>();
        for (Outline.Line l : lines) if (l.node.isActionable() && l.name.equals(name)) out.add(l.number);
        return out;
    }

    private static List<Integer> common(List<Integer> a, List<Integer> b) {
        List<Integer> out = new ArrayList<>(a);
        out.retainAll(b);
        return out;
    }

    private static final String[] PAYMENTS = { "Swiggy|₹240|12 Dec", "Swiggy|₹1,180|11 Dec", "Amazon|₹99|10 Dec", "Swiggy|₹75|9 Dec", "Swiggy|₹75|9 Dec", "Rent|₹900|8 Dec", "Swiggy|₹75|9 Dec", "Amazon|₹99|10 Dec" };

    /** What a list of rows, 200 high in a window of 1000, shows when it has been scrolled so far. `fresh` boxes are new in every look. */
    private static Node payments(int scrolled, boolean fresh) {
        Node list = node(null, "RecyclerView", 1, 0, 100, 1000, 1100);
        list.scrollable = true;
        list.moreBefore = scrolled > 0;
        list.moreAfter = scrolled + 1000 < PAYMENTS.length * 200;
        for (int i = 0; i < PAYMENTS.length; i++) {
            int top = 100 + i * 200 - scrolled;
            if (top + 200 <= 100 || top >= 1100) continue;
            Node row = node(list, "LinearLayout", 10 + (fresh ? scrolled + i : i % 6) * 10, 0, Math.max(100, top), 1000, Math.min(1100, top + 200));
            row.clickable = true;
            String[] words = PAYMENTS[i].split("\\|");
            // A row that is cut at the lower edge does not have all its words yet.
            for (int w = 0; w < words.length; w++) if (top + w * 60 < 1100) node(row, "TextView", 0, 0, Math.max(100, top + w * 60), 500, top + w * 60 + 60).text = words[w];
        }
        return list;
    }

    private static String read(boolean fresh, String words, int... scrolled) {
        Rows rows = new Rows();
        for (int at : scrolled) {
            Node list = payments(at, fresh);
            rows.look(Outline.of(list), list, words);
        }
        return String.join("\n", rows.first(20)) + (rows.jumped ? "\njumped" : "");
    }

    private static void rows() {
        List<String> all = new ArrayList<>(), swiggy = new ArrayList<>();
        for (String p : PAYMENTS) all.add("Item \"" + p.replace("|", ", ") + "\"");
        for (String line : all) if (line.contains("Swiggy")) swiggy.add(line);
        is("rows that begin alike are rows of their own", String.join("\n", all.subList(0, 5)), read(false, "", 0));
        for (boolean fresh : new boolean[] { false, true }) {
            is("a row that is seen again after a scroll is told once", String.join("\n", all), read(fresh, "", 0, 350, 600));
            is("a list that did not move has no more rows", String.join("\n", all.subList(0, 5)), read(fresh, "", 0, 0));
        }
        is("rows with certain words", String.join("\n", swiggy), read(false, "swiggy", 0, 350, 600));
        Node list = payments(0, false);
        Node order = list.children.get(1);
        for (int i = 0; i < 9; i++) node(order, "TextView", 0, 0, 300, 500, 360).text = "Dish " + i;
        Rows long_ = new Rows();
        long_.look(Outline.of(list), list, "");
        is("a row with many words is not left out", "true", String.valueOf(long_.size() == 5 && long_.first(2).get(1).contains("Swiggy, ₹1,180, 11 Dec, Dish 0")));
        Rows apart = new Rows();
        apart.look(Outline.of(list), list, "");
        Node other = shop(new String[] { "Milk" });
        apart.look(Outline.of(other), other, "");
        is("two looks without a common row", "true", String.valueOf(apart.jumped));
    }

    private static void kept() {
        Node cart = add(null, "FrameLayout");
        cart.bottom = 1000;
        text(cart, "Subtotal ₹400");
        is("a word is not found inside another one", "not_found", refusal(() -> Kept.meant(Outline.of(cart), "Total")));
        is("what is not there is no value", "not_found", refusal(() -> Kept.meant(Outline.of(cart), "Tax")));
        is("nor is the first line, when nothing was asked for", "invalid_request", refusal(() -> Kept.meant(Outline.of(cart), "")));
        text(cart, "Total ₹450");
        text(cart, "Total savings of ₹50");
        is("the name with a figure after it comes first", "Total ₹450", meant(cart, "total"));
        is("part of a name, when there is one", "Total savings of ₹50", meant(cart, "savings"));
        text(cart, "Total ₹450");
        is("the same said twice is one value", "Total ₹450", meant(cart, "Total"));
        text(cart, "Total ₹470");
        is("two values are not guessed at", "ambiguous_target", meant(cart, "Total"));
        text(cart, "合计金额 ₹450");
        is("languages that write their words together", "合计金额 ₹450", meant(cart, "合计"));
        Node field = add(cart, "EditText");
        field.editable = true;
        field.hint = field.text = "City";
        is("a field that shows its hint holds nothing", "", meant(cart, "City"));

        Kept kept = new Kept();
        kept.name("sum");
        kept.name("vendor");
        is("nothing was read, nothing is typed", "not_found", refusal(() -> kept.fill("{\"text\":\"{sum}\"}", "", v -> v)));
        is("an empty value is no value", "not_found", refusal(() -> kept.put("sum", " ", "the field")));
        is("a code is left out", "left_out", refusal(() -> kept.put("sum", Discreet.CODE, "the field")));
        try {
            kept.name("a");
            kept.put("a", "{sum}", "");
            kept.put("sum", "₹450", "");
            is("each name is replaced once, others stay", "₹450 {sum} {x} {", kept.fill("{sum} {a} {x} {", "", v -> v));
        } catch (Refusal e) { is("values are carried on", "", e.getMessage()); }
        // The second step cannot be put together, and the third must not use what the first has read.
        is("a step that fails before it reads", "not_found", refusal(() -> kept.fill("{\"text\":\"{vendor}\",\"as\":\"sum\"}", "sum", v -> v)));
        is("leaves no older value under its name", "not_found", refusal(() -> kept.fill("{sum}", "", v -> v)));
    }

    private static String meant(Node root, String words) {
        for (int i = 0; i < root.children.size(); i++) { root.children.get(i).top = i * 10; root.children.get(i).bottom = i * 10 + 10; }
        try { return Kept.value(Kept.meant(Outline.of(root), words)); } catch (Refusal e) { return e.code; }
    }

    private static void discreet() {
        String left = Discreet.CODE;
        String[][] cases = {
            { "123456 is your OTP for login", left + " is your OTP for login" },
            { "Your code: 4821", "Your code: " + left },
            { "4821 is your ride code", left + " is your ride code" },
            { "Use G-583920 to verify your account", "Use " + left + " to verify your account" },
            { "Verification code 123 456, valid for 10 minutes", "Verification code " + left + ", valid for 10 minutes" },
            { "Dein Code lautet 90210", "Dein Code lautet " + left },
            { "【App】验证码 834512，请勿泄露", "【App】验证码 " + left + "，请勿泄露" },
            { "Enter the code X7K9PQ", "Enter the code " + left },
            { "Pune, PIN code 411001", "Pune, PIN code 411001" },
            { "Error code 40404", "Error code 40404" },
            { "Order 123456 is on its way", "Order 123456 is on its way" },
            { "Meeting at 12:30 on 2026-12-23", "Meeting at 12:30 on 2026-12-23" },
            { "₹ 5,000.00 was paid", "₹ 5,000.00 was paid" },
            { "Written in clean code in 1991 by hand", "Written in clean code in 1991 by hand" },
        };
        for (String[] c : cases) is(c[0], c[1], Discreet.codes(c[0]));

        Node page = add(null, "FrameLayout");
        text(page, "Your verification code is");
        text(page, "583920");
        Node field = add(page, "EditText");
        field.editable = true;
        field.text = "583920";
        field.error = "Your code: 583920";
        List<Node> all = List.of(page, page.children.get(0), page.children.get(1), field);
        Discreet.hide(all, "mail", false, "Chat"::equals);
        is("a code in a line of its own", left, page.children.get(1).text);
        is("a verification field can be filled by the system", left, field.text);
        is("an error can repeat a code", "Your code: " + left, field.error);

        Node number = add(null, "TextView");
        number.text = "583 920";
        Discreet.hide(List.of(number), "example.authenticator", false, "Chat"::equals);
        is("an app that shows codes", left, number.text);
        number.text = "583920";
        Discreet.hide(List.of(number), "calculator", false, "Chat"::equals);
        is("a number in another app", "583920", number.text);

        Node shade = add(null, "ScrollView"), row = add(shade, "FrameLayout"), top = add(row, "LinearLayout");
        shade.scrollable = true;
        row.id = "expandableNotificationRow";
        row.clickable = true;
        row.description = "Rent is due";
        Node icon = add(top, "ImageView");
        icon.id = "icon";
        icon.description = "Chat";
        text(top, "Asha").id = "title";
        text(top, "Rent is due").id = "text";
        Node reply = add(row, "Button");
        reply.clickable = true;
        reply.id = "action0";
        reply.text = "Copy 583920";
        reply.hint = reply.error = reply.state = "Rent is due";
        List<Node> nodes = new java.util.ArrayList<>();
        gather(shade, nodes);
        Discreet.hide(nodes, "com.android.systemui", true, "Chat"::equals);
        String said = listing(shade);
        is("a notification keeps its app and its buttons", "true", String.valueOf(said.contains("Chat") && said.contains(Discreet.CONTENT) && said.contains("Copy " + left)));
        is("and not what it says", "false", String.valueOf(said.contains("Asha") || said.contains("Rent")));
        is("a notification cannot leak through its hints", "", reply.hint + reply.state + reply.error);
    }

    private static void gather(Node n, List<Node> out) {
        out.add(n);
        for (Node c : n.children) gather(c, out);
    }

    private static void names() {
        Node screen = add(null, "FrameLayout");
        text(screen, "Alarms");
        Node tab = add(screen, "TextView");
        tab.roleHint = "Tab";
        tab.description = "Alarms";
        Node all = add(screen, "Button");
        all.clickable = true;
        all.text = "Delete all";
        Node wifi = add(screen, "LinearLayout");
        wifi.clickable = true;
        wifi.text = "Wi-Fi assistant";
        List<Outline.Line> lines = Outline.of(screen);
        Node chips = box(0, 0, 1000, 100);
        chips.scrollable = chips.moreAfter = true;
        for (int i = 0; i < 4; i++) { Node c = box(i * 250, 0, i * 250 + 240, 100); c.clickable = true; c.text = "Chip " + i; chips.children.add(c); c.parent = chips; }
        is("a row that goes on to the side says so", "List (more to the right)", Outline.of(chips).get(0).says());
        Node pages = box(0, 0, 1000, 2000);
        pages.scrollable = pages.moreAfter = true;
        pages.rows = 1;
        pages.columns = 4;
        is("pages side by side of which one shows", "List (1 rows, more to the right)", Outline.of(pages).get(0).says());
        Node turning = box(0, 0, 1000, 2000), page = box(0, 0, 1000, 2000);
        turning.className = "androidx.recyclerview.widget.RecyclerView";
        turning.children.add(page);
        is("a list whose one row fills it is a pager", "true", String.valueOf(turning.isPager()));
        turning.rows = 5;
        turning.columns = 1;
        is("one long row of a list does not make it a pager", "false", String.valueOf(turning.isPager()));
        turning.rows = turning.columns = -1;
        page.bottom = 300;
        is("a list with one row is none", "false", String.valueOf(turning.isPager()));
        chips.rows = 6;
        chips.columns = 4;
        is("nor is a grid that shows one of its rows a list to the side", "List (6 rows, more below)", Outline.of(chips).get(0).says());
        Node rows = box(0, 0, 1000, 400);
        rows.scrollable = rows.moreAfter = true;
        for (int i = 0; i < 4; i++) { Node c = box(0, i * 100, 1000, i * 100 + 100); c.clickable = true; c.text = "Row " + i; rows.children.add(c); c.parent = rows; }
        is("a list goes on below", "List (more below)", Outline.of(rows).get(0).says());
        is("a tab comes before a title of the same name", "Tab", Outline.named(lines, "alarms").get(0).role);
        Node words = add(screen, "TextView"), torch = add(screen, "Switch");
        words.clickable = torch.clickable = torch.checkable = true;
        words.text = "Torch";
        torch.description = "Torch";
        is("of a switch and its words the switch is meant", "Switch", Outline.named(Outline.of(screen), "Torch").get(0).role);
        is("a name that begins a longer one is enough", "Wi-Fi assistant", Outline.nearly(lines, "wi-fi").name);
        Node times = add(screen, "Button");
        times.clickable = true;
        times.description = "multiply";
        is("a sign finds the key that is called by its word", "multiply", Outline.named(Outline.of(screen), "×").get(0).name);
        Node copy = box(0, 0, 100, 50), plan = box(0, 50, 100, 100);
        copy.clickable = plan.clickable = true;
        copy.description = "File copy_of_plan.txt 12/29/2026";
        text(copy, "copy_of_plan.txt");
        plan.description = "File plan.txt 12/29/2026";
        text(plan, "plan.txt");
        is("a row is found by the words it shows inside its name", "File plan.txt 12/29/2026", Outline.named(Outline.of(plan), "plan.txt").get(0).name);
        Node ask = box(0, 0, 100, 100);
        text(ask, "Disclaimer");
        text(ask, "Please check your reminders.");
        Node ok = add(ask, "android.widget.Button");
        ok.clickable = true;
        ok.text = "OK";
        is("a dialog in one line", "Disclaimer Please check your reminders. [OK]", Outline.summary(Outline.of(ask)));
        is("other commas and spaces make no other name", "File plan.txt 12/29/2026", Outline.named(Outline.of(plan), "File plan.txt, 12/29/2026").get(0).name);
        for (String[] two : new String[][] { { "Speed 1.5", "Speed 15" }, { "note_1_1.txt", "note_11.txt" }, { "Zoom +", "Zoom -" }, { "Learn C++", "Learn C#" }, { "Room 1 23", "Room 12 3" }, { "plan.txt.bak", "plan.txt" } }) {
            Node other = box(0, 0, 100, 50);
            other.clickable = true;
            other.text = two[0];
            is(two[0] + " is not " + two[1], "0 null", Outline.named(Outline.of(other), two[1]).size() + " " + Outline.nearly(Outline.of(other), two[1]));
        }
        is("another file's row is not", "0", String.valueOf(Outline.named(Outline.of(copy), "plan.txt").size()));
        is("a part of another file's name does not mention that file", "false", String.valueOf(Outline.mentions(Outline.of(copy), "plan.txt")));
        is("nor does a name that goes on", "false", String.valueOf(Outline.mentions(Outline.of(plan), "plan")));
        is("words of their own do", "true", String.valueOf(Outline.mentions(Outline.of(plan), "PLAN.txt")));
        is("one alarm finds the page of alarms", "Alarms", Outline.named(lines, "Alarm").get(0).name);
        is("a line copied from the listing is a name", "Delete all", Outline.named(lines, "Button \"Delete all\" @12,34").get(0).name);
        is("names that share a word", "true false", Outline.akin("About phone", "About device") + " " + Outline.akin("Storage", "About device"));
        is("half a word is not", "null", String.valueOf(Outline.nearly(lines, "wi-fi ass")));
        is("words in the middle are not: a search is no voice search", "null", String.valueOf(Outline.nearly(lines, "assistant")));
        Node all2 = add(screen, "Button");
        all2.clickable = true;
        all2.text = "Pay now";
        is("what pays is pressed by its whole name only", "null", String.valueOf(Outline.nearly(Outline.of(screen), "delete")));
        is("also when the words begin its name", "null", String.valueOf(Outline.nearly(Outline.of(screen), "pay")));
        all.id = "remove";
        is("an id does not choose a destructive action", "0", String.valueOf(Outline.named(Outline.of(screen), "remove").size()));
        Node send = add(screen, "Button");
        send.clickable = true;
        send.text = "Send";
        send.description = "Message";
        is("one word of a combined name cannot send", "0", String.valueOf(Outline.named(Outline.of(screen), "Message").size()));
        send.description = "";
        send.text = "Delete";
        is("a keyboard alias cannot delete", "0", String.valueOf(Outline.named(Outline.of(screen), "backspace").size()));
        is("its exact name still works", "Delete", Outline.named(Outline.of(screen), "Delete").get(0).name);
        send.text = "Delete all";
        is("two identical labels stay ambiguous", "2", String.valueOf(Outline.named(Outline.of(screen), "Button \"Delete all\"").size()));
    }

    private static void touch() {
        Node row = box(0, 0, 1000, 100);
        row.clickable = true;
        Node button = box(400, 0, 600, 100);
        int[] p = Outline.touchPoint(row, List.of(button));
        is("the finger avoids a button inside the row", "250,50", p[0] + "," + p[1]);
        is("nothing free, no point", "null", String.valueOf((Object) Outline.touchPoint(row, List.of(box(0, 0, 1000, 100)))));
        Node bar = add(null, "FrameLayout"), under = add(bar, "View"), over = add(bar, "View");
        under.order = 2;
        over.order = 1;
        is("the order in which things are drawn decides, not the order in the tree", "false", String.valueOf(over.isOver(under, true)));
    }

    private static int number(Outline.Numbers numbers, Node root, int line) {
        List<Outline.Line> lines = Outline.of(root);
        numbers.assign(lines, 0);
        return lines.get(line).number;
    }

    private static Node box(int left, int top, int right, int bottom) {
        Node n = new Node();
        n.left = left; n.top = top; n.right = right; n.bottom = bottom;
        return n;
    }

    private static Node add(Node parent, String className) {
        Node n = box(0, 0, 10, 10);
        n.className = className;
        n.parent = parent;
        if (parent != null) parent.children.add(n);
        return n;
    }

    private static Node text(Node parent, String text) {
        Node n = add(parent, "android.widget.TextView");
        n.text = text;
        return n;
    }

    private static Node web(Node parent, String className, String text) {
        Node n = add(parent, className);
        n.web = true;
        n.text = text;
        return n;
    }

    private static String listing(Node root) {
        List<String> out = new ArrayList<>();
        for (Outline.Line l : Outline.of(root)) out.add("  ".repeat(l.depth) + l.label() + (l.value.isEmpty() ? "" : " = " + Outline.quote(l.value)) + (l.states.isEmpty() ? "" : " (" + l.states + ")"));
        return String.join("\n", out);
    }

    private static void is(String what, String want, String got) {
        if (want.equals(got)) return;
        failed++;
        System.out.println("FAILED " + what + "\n  want: " + want.replace("\n", "\n        ") + "\n  got:  " + got.replace("\n", "\n        "));
    }
}
