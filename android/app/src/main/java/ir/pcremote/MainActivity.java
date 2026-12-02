package ir.pcremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Html;
import android.text.InputType;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Map;

public class MainActivity extends Activity implements RemoteClient.Listener {
    private static final int REMOTE = 0, TOUCHPAD = 1, KEYBOARD = 2, SETTINGS = 3;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

    private final Handler main = new Handler(Looper.getMainLooper());
    private RemoteClient client;
    private SharedPreferences prefs;
    private LinearLayout root, body, header, nav;
    private TextView status, powerHint;
    private View statusDot;
    private PowerButton powerButton;
    private TouchpadView pad;
    private EditText ipField, codeField, macField;
    private final View[] pages = new View[4];
    private final LinearLayout[] navItems = new LinearLayout[4];
    private final ImageView[] navIcons = new ImageView[4];
    private final TextView[] navLabels = new TextView[4];
    private int currentPage;
    private boolean visible, autoReconnect, openRemoteOnConnect;

    private final Runnable reconnect = () -> {
        if (visible && autoReconnect && !client.isConnected()) connect(false);
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("pcremote", MODE_PRIVATE);
        client = new RemoteClient(this);

        root = column();
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setBackgroundColor(Ui.BG);

        header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(14), dp(16), dp(8));
        header.addView(Ui.text(this, "PC Remote", 22, Ui.TEXT, true), new LinearLayout.LayoutParams(0, WRAP, 1));
        status = Ui.text(this, "", 12, Ui.MUTED, true);
        status.setBackground(Ui.round(this, Ui.PANEL, 20));
        status.setPadding(dp(12), dp(7), dp(12), dp(7));
        status.setMaxWidth(dp(220));
        status.setOnClickListener(v -> showPage(SETTINGS));
        header.addView(status);

        pages[REMOTE] = scroll(remotePage());
        pages[TOUCHPAD] = touchPage();
        pages[KEYBOARD] = new KeyboardPanel(this, client);
        pages[SETTINGS] = scroll(settingsPage());
        pages[KEYBOARD].setPadding(dp(4), dp(4), dp(4), dp(4));
        FrameLayout content = new FrameLayout(this);
        for (View p : pages) content.addView(p, new FrameLayout.LayoutParams(MATCH, MATCH));

        body = column();
        body.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));
        body.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1));
        buildNav();
        setContentView(root);

        setStatus("Not connected", Ui.MUTED);
        boolean configured = !prefs.getString("code", "").isEmpty();
        showPage(configured ? prefs.getInt("tab", REMOTE) : SETTINGS);
        autoReconnect = configured;
    }

    // ---------- navigation ----------

    /** A bottom bar in portrait, a side rail in landscape. */
    private void buildNav() {
        nav = new LinearLayout(this);
        nav.setBackgroundColor(Ui.PANEL);
        nav.setGravity(Gravity.CENTER);
        statusDot = new View(this);
        nav.addView(statusDot);
        int[] icons = {R.drawable.ic_remote, R.drawable.ic_touchpad, R.drawable.ic_keyboard, R.drawable.ic_settings};
        String[] names = {"Remote", "Touchpad",
                "Keyboard", "Settings"};
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            navIcons[i] = Ui.icon(this, icons[i], Ui.MUTED);
            item.addView(navIcons[i], new LinearLayout.LayoutParams(dp(24), dp(24)));
            navLabels[i] = Ui.text(this, names[i], 11, Ui.MUTED, true);
            navLabels[i].setGravity(Gravity.CENTER);
            item.addView(navLabels[i]);
            item.setClickable(true);
            item.setFocusable(true);
            item.setOnClickListener(v -> showPage(index));
            navItems[i] = item;
            nav.addView(item);
        }
    }

    private void arrange(boolean landscape) {
        root.removeAllViews();
        root.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        nav.setOrientation(landscape ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        nav.setPadding(dp(6), dp(6), dp(6), dp(6));
        statusDot.setVisibility(landscape ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams dot = new LinearLayout.LayoutParams(dp(10), dp(10));
        dot.setMargins(0, dp(4), 0, dp(4));
        statusDot.setLayoutParams(dot);
        for (LinearLayout item : navItems) {
            LinearLayout.LayoutParams p = landscape ? new LinearLayout.LayoutParams(MATCH, 0, 1)
                    : new LinearLayout.LayoutParams(0, dp(54), 1);
            p.setMargins(dp(2), dp(2), dp(2), dp(2));
            item.setLayoutParams(p);
        }
        if (landscape) {
            root.addView(nav, new LinearLayout.LayoutParams(dp(72), MATCH));
            root.addView(body, new LinearLayout.LayoutParams(0, MATCH, 1));
        } else {
            root.addView(body, new LinearLayout.LayoutParams(MATCH, 0, 1));
            root.addView(nav, new LinearLayout.LayoutParams(MATCH, WRAP));
        }
    }

    private void showPage(int index) {
        View focus = getCurrentFocus();
        if (focus != null) {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
        currentPage = index;
        prefs.edit().putInt("tab", index).apply();
        boolean landscape = index == TOUCHPAD || index == KEYBOARD;
        arrange(landscape);
        header.setVisibility(landscape ? View.GONE : View.VISIBLE);
        for (int i = 0; i < pages.length; i++) {
            boolean on = i == index;
            pages[i].setVisibility(on ? View.VISIBLE : View.GONE);
            navIcons[i].setColorFilter(on ? Ui.AMBER : Ui.MUTED);
            navLabels[i].setTextColor(on ? Ui.AMBER : Ui.MUTED);
            navItems[i].setBackground(Ui.round(this, on ? Ui.KEY : Ui.CLEAR, 14));
        }
        setRequestedOrientation(landscape ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        // The keys keep their size while the phone keyboard is open.
        getWindow().setSoftInputMode(index == KEYBOARD ? WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                : WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        applyFullScreen();
    }

    /** Touchpad and keyboard hide the system bars; swipe from an edge to peek at them. */
    @SuppressWarnings("deprecation")
    private void applyFullScreen() {
        boolean full = currentPage == TOUCHPAD || currentPage == KEYBOARD;
        getWindow().getDecorView().setSystemUiVisibility(!full ? View.SYSTEM_UI_FLAG_VISIBLE
                : View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if (full) getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyFullScreen();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (currentPage != REMOTE) showPage(REMOTE);
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(reconnect);
        client.shutdown();
    }

    // ---------- pages ----------

    private LinearLayout remotePage() {
        LinearLayout page = page();

        powerButton = new PowerButton(this);
        powerButton.setContentDescription("Power");
        powerButton.setOnClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            if (client.isConnected()) confirm("Shut down the PC?", "shutdown");
            else wake();
        });
        LinearLayout.LayoutParams hero = new LinearLayout.LayoutParams(dp(188), dp(188));
        hero.gravity = Gravity.CENTER_HORIZONTAL;
        hero.setMargins(0, dp(6), 0, dp(6));
        page.addView(powerButton, hero);
        powerHint = Ui.text(this, "", 14, Ui.MUTED, true);
        powerHint.setGravity(Gravity.CENTER);
        powerHint.setPadding(0, 0, 0, dp(12));
        page.addView(powerHint, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout row = row(page);
        add(row, power(R.drawable.ic_restart, "Restart", "restart", true), 72);
        add(row, power(R.drawable.ic_sleep, "Sleep", "sleep", true), 72);
        add(row, power(R.drawable.ic_lock, "Lock", "lock", false), 72);
        add(row, power(R.drawable.ic_cancel, "Cancel", "cancel", false), 72);

        LinearLayout panel = panel(page, "Volume");
        row = row(panel);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        View down = Ui.tile(this, R.drawable.ic_vol_down, null, Ui.KEY, Ui.TEXT, null);
        Ui.repeat(down, () -> client.media("voldown"));
        add(row, down, 68);
        add(row, Ui.tile(this, R.drawable.ic_mute, null, Ui.KEY_DARK, Ui.MUTED, v -> client.media("mute")), 68);
        View up = Ui.tile(this, R.drawable.ic_vol_up, null, Ui.KEY, Ui.TEXT, null);
        Ui.repeat(up, () -> client.media("volup"));
        add(row, up, 68);

        panel = panel(page, "Media");
        row = row(panel);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        add(row, Ui.tile(this, R.drawable.ic_prev, null, Ui.KEY, Ui.TEXT, v -> client.media("prev")), 60);
        add(row, Ui.tile(this, R.drawable.ic_play, null, Ui.AMBER, Ui.BG, v -> client.media("playpause")), 60);
        add(row, Ui.tile(this, R.drawable.ic_next, null, Ui.KEY, Ui.TEXT, v -> client.media("next")), 60);

        page.addView(credit());
        return page;
    }

    private LinearLayout settingsPage() {
        LinearLayout page = page();

        LinearLayout panel = panel(page, "Your PC");
        add(row(panel), Ui.tile(this, R.drawable.ic_search, "Find PC on this network",
                Ui.KEY, Ui.TEXT, v -> search()), 64);
        ipField = field(panel, "IP address", "192.168.1.10", "ip", InputType.TYPE_CLASS_PHONE);
        codeField = field(panel, "Pairing code",
                "8 digits shown on the PC", "code", InputType.TYPE_CLASS_NUMBER);
        macField = field(panel, "MAC address (for turning on)",
                "Filled after the first connection", "mac",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        add(row(panel), Ui.tile(this, 0, "Connect", Ui.AMBER, Ui.BG, v -> connect(true)), 54);

        panel = panel(page, "Pointer speed");
        SeekBar speed = new SeekBar(this);
        speed.setMax(30);
        speed.setProgress(prefs.getInt("speed", 9));
        speed.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        speed.setPadding(dp(14), dp(12), dp(14), dp(12));
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
                pad.sensitivity = 0.5f + value / 10f;
                prefs.edit().putInt("speed", value).apply();
            }
            public void onStartTrackingTouch(SeekBar s) { }
            public void onStopTrackingTouch(SeekBar s) { }
        });
        panel.addView(speed, new LinearLayout.LayoutParams(MATCH, WRAP));

        page.addView(credit());
        return page;
    }

    private LinearLayout touchPage() {
        LinearLayout page = column();
        page.setPadding(dp(8), dp(8), dp(8), dp(4));
        pad = new TouchpadView(this, client);
        pad.sensitivity = 0.5f + prefs.getInt("speed", 9) / 10f;
        LinearLayout.LayoutParams big = new LinearLayout.LayoutParams(MATCH, 0, 1);
        big.setMargins(dp(4), 0, dp(4), dp(4));
        page.addView(pad, big);

        LinearLayout row = row(page);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.addView(mouseButton("Left", "left"), Ui.weighted(this, 3, 60));
        row.addView(mouseButton("Middle", "middle"), Ui.weighted(this, 1, 60));
        row.addView(mouseButton("Right", "right"), Ui.weighted(this, 3, 60));
        return page;
    }

    private TextView credit() {
        TextView t = Ui.text(this, "", 13, Ui.MUTED, false);
        t.setText(Html.fromHtml("Developed with &#160;<font color=\"#FF4D5E\">\u2665\uFE0E</font>&#160;&#160; by <a href=\"https://github.com/Raawvie\">Raawvie</a>",
                Html.FROM_HTML_MODE_LEGACY));
        t.setMovementMethod(LinkMovementMethod.getInstance());
        t.setLinkTextColor(Ui.AMBER);
        t.setTextDirection(View.TEXT_DIRECTION_LTR);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(22), 0, dp(10));
        t.setLayoutParams(new LinearLayout.LayoutParams(MATCH, WRAP));
        return t;
    }

    private View mouseButton(String text, String name) {
        View b = Ui.tile(this, 0, text, Ui.KEY, Ui.TEXT, null);
        b.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                client.button(name, "down");
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                client.button(name, "up");
            }
            return true;
        });
        return b;
    }

    private View power(int icon, String text, String action, boolean ask) {
        return Ui.tile(this, icon, text, Ui.KEY_DARK, Ui.TEXT, v -> {
            if (!client.isConnected()) toast("Connect to the PC first");
            else if (ask) confirm(text + "?", action);
            else client.power(action);
        });
    }

    private void confirm(String question, String action) {
        new AlertDialog.Builder(this)
                .setMessage(question)
                .setPositiveButton("Yes", (d, w) -> client.power(action))
                .setNegativeButton("No", null)
                .show();
    }

    /** Keeps the header pill, the rail dot and the power button in step. */
    private void setStatus(String text, int color) {
        status.setText("●  " + text);
        status.setTextColor(color);
        statusDot.setBackground(Ui.round(this, color, 5));
        boolean online = client.isConnected();
        powerButton.setOnline(online);
        powerHint.setText(online ? "PC is on. Tap to shut down"
                : "Tap to turn on your PC");
    }

    // ---------- actions ----------

    private String value(EditText f) {
        return f.getText().toString().trim();
    }

    private void save() {
        prefs.edit().putString("ip", value(ipField)).putString("code", value(codeField))
                .putString("mac", value(macField)).apply();
    }

    private void connect(boolean byUser) {
        String ip = value(ipField), code = value(codeField);
        if (ip.isEmpty() || code.isEmpty()) {
            if (byUser) toast("Enter the IP and the code");
            return;
        }
        save();
        if (byUser) openRemoteOnConnect = true;
        autoReconnect = true;
        main.removeCallbacks(reconnect);
        setStatus("Connecting…", Ui.AMBER);
        client.connect(ip, RemoteClient.TCP_PORT, code);
    }

    private void search() {
        toast("Searching…");
        new Thread(() -> {
            try {
                Map<String, String> found = RemoteClient.discover(RemoteClient.UDP_PORT);
                main.post(() -> pick(found));
            } catch (Exception e) {
                main.post(() -> toast("Search failed"));
            }
        }).start();
    }

    private void pick(Map<String, String> found) {
        if (isFinishing()) return;
        if (found.isEmpty()) {
            toast("No PC found. Check the desktop app, Wi-Fi and firewall");
            return;
        }
        ArrayList<String> ips = new ArrayList<>(found.keySet());
        String[] items = new String[ips.size()];
        for (int i = 0; i < items.length; i++) items[i] = found.get(ips.get(i)) + "  (" + ips.get(i) + ")";
        new AlertDialog.Builder(this).setTitle("Choose a computer").setItems(items, (d, which) -> {
            ipField.setText(ips.get(which));
            if (!value(codeField).isEmpty()) connect(true);
        }).show();
    }

    private void wake() {
        save();
        String mac = value(macField), ip = value(ipField);
        if (mac.isEmpty()) {
            toast("Connect once while the PC is on to save its MAC");
            showPage(SETTINGS);
            return;
        }
        autoReconnect = !value(codeField).isEmpty();
        new Thread(() -> {
            String result;
            try {
                RemoteClient.wake(mac, ip);
                result = "Wake signal sent";
            } catch (IllegalArgumentException e) {
                result = "Invalid MAC address";
            } catch (Exception e) {
                result = "Not sent. Check Wi-Fi";
            }
            String message = result;
            main.post(() -> {
                toast(message);
                main.removeCallbacks(reconnect);
                main.postDelayed(reconnect, 4000);
            });
        }).start();
    }

    // ---------- client callbacks ----------

    @Override
    public void onConnected(String pcName, String mac) {
        main.post(() -> {
            setStatus("Connected to " + pcName, Ui.MINT);
            if (!mac.isEmpty()) {
                macField.setText(mac);
                save();
            }
            if (openRemoteOnConnect && currentPage == SETTINGS) showPage(REMOTE);
            openRemoteOnConnect = false;
        });
    }

    @Override
    public void onDisconnected(String reason) {
        main.post(() -> {
            if (reason.equals("auth")) {
                autoReconnect = false;
                setStatus("Wrong pairing code", Ui.RED);
            } else if (reason.equals("locked")) {
                autoReconnect = false;
                setStatus("Wait one minute, then retry", Ui.RED);
            } else {
                setStatus("Not connected", Ui.RED);
                main.removeCallbacks(reconnect);
                main.postDelayed(reconnect, 4000);
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        main.post(reconnect);
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
        main.removeCallbacks(reconnect);
        client.disconnect();
        setStatus("Not connected", Ui.MUTED);
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (client.isConnected() && (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            client.media(code == KeyEvent.KEYCODE_VOLUME_UP ? "volup" : "voldown");
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (client.isConnected() && (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            return true;
        }
        return super.onKeyUp(code, e);
    }

    // ---------- view helpers ----------

    private int dp(float v) { return Ui.dp(this, v); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout page() {
        LinearLayout p = column();
        p.setPadding(dp(12), 0, dp(12), 0);
        return p;
    }

    private ScrollView scroll(View child) {
        ScrollView s = new ScrollView(this);
        s.addView(child);
        return s;
    }

    private LinearLayout panel(LinearLayout page, String title) {
        LinearLayout c = column();
        c.setBackground(Ui.round(this, Ui.PANEL, 22));
        c.setPadding(dp(8), dp(10), dp(8), dp(8));
        TextView t = Ui.text(this, title, 15, Ui.TEXT, true);
        t.setPadding(dp(8), 0, dp(8), dp(4));
        c.addView(t);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.setMargins(dp(2), dp(10), dp(2), 0);
        page.addView(c, p);
        return c;
    }

    private EditText field(LinearLayout parent, String title, String hint, String key, int type) {
        TextView t = Ui.text(this, title, 12, Ui.MUTED, false);
        t.setPadding(dp(8), dp(8), dp(8), dp(2));
        parent.addView(t);
        EditText f = new EditText(this);
        f.setHint(hint);
        f.setTextSize(16);
        f.setTextColor(Ui.TEXT);
        f.setHintTextColor(Ui.MUTED);
        f.setSingleLine(true);
        f.setInputType(type);
        f.setText(prefs.getString(key, ""));
        f.setBackground(Ui.round(this, Ui.BG, 12));
        f.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.setMargins(dp(4), 0, dp(4), dp(2));
        parent.addView(f, p);
        return f;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        parent.addView(r, new LinearLayout.LayoutParams(MATCH, WRAP));
        return r;
    }

    private void add(LinearLayout row, View v, int height) {
        row.addView(v, Ui.weighted(this, 1, height));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
