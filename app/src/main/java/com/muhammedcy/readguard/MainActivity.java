package com.muhammedcy.readguard;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private BookStore store;
    private TextView tvBookName, tvPages, tvRemaining, tvRemainingLabel, tvPct, tvToday, tvAvg, tvDaysLeft;
    private TextView tvPhase, tvTimer, tvTimerSub, tvCycles, tvDnd;
    private RingView ringBook, ringTimer;
    private Button btnStart, btnDnd;
    private View timerCard;
    private Switch swDnd;
    private boolean wasRunning = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refreshTimer();
            ui.postDelayed(this, 250);
        }
    };

    public static String formatTime(long ms) {
        long s = (ms + 999) / 1000;
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        store = new BookStore(this);

        tvBookName = findViewById(R.id.tvBookName);
        tvPages = findViewById(R.id.tvPages);
        tvRemaining = findViewById(R.id.tvRemaining);
        tvToday = findViewById(R.id.tvToday);
        tvRemainingLabel = findViewById(R.id.tvRemainingLabel);
        tvPct = findViewById(R.id.tvPct);
        tvAvg = findViewById(R.id.tvAvg);
        tvDaysLeft = findViewById(R.id.tvDaysLeft);
        tvTimerSub = findViewById(R.id.tvTimerSub);
        ringBook = findViewById(R.id.ringBook);
        ringTimer = findViewById(R.id.ringTimer);
        ringBook.setStrokeDp(9);
        ringBook.setColors(getColor(R.color.white_15), 0xFFFFFFFF);
        ringTimer.setStrokeDp(12);
        ((TextView) findViewById(R.id.tvDate)).setText(
                new java.text.SimpleDateFormat("EEEE, d MMMM", Locale.US).format(new java.util.Date()).toUpperCase(Locale.US));
        tvPhase = findViewById(R.id.tvPhase);
        tvTimer = findViewById(R.id.tvTimer);
        tvCycles = findViewById(R.id.tvCycles);
        tvDnd = findViewById(R.id.tvDnd);
        btnStart = findViewById(R.id.btnStart);
        btnDnd = findViewById(R.id.btnDnd);
        timerCard = findViewById(R.id.timerCard);
        swDnd = findViewById(R.id.swDnd);
        swDnd.setChecked(TimerService.useDnd(this));
        swDnd.setOnCheckedChangeListener((b, on) -> {
            TimerService.setUseDnd(this, on);
            if (TimerService.running) {
                startService(new Intent(this, TimerService.class).setAction(TimerService.ACTION_APPLY_DND));
            }
            refreshDnd();
        });

        findViewById(R.id.btnLog).setOnClickListener(v -> logPagesDialog());
        findViewById(R.id.btnBooks).setOnClickListener(v -> booksDialog());
        findViewById(R.id.btnHistory).setOnClickListener(v -> historyDialog());
        btnStart.setOnClickListener(v -> toggleSession());
        btnDnd.setOnClickListener(v -> openDndSettings());

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        wasRunning = TimerService.running;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshBook();
        refreshDnd();
        ui.removeCallbacks(refresher);
        ui.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(refresher);
    }

    // ---------------- Book ----------------

    private void refreshBook() {
        BookStore.Book b = store.current();
        if (b == null) {
            tvBookName.setText("Add your first book");
            tvPages.setText("Tap \"My books\" to begin");
            tvRemaining.setText("—");
            tvRemainingLabel.setText("pages left");
            ringBook.setProgress(0);
            tvPct.setText("0%");
            tvToday.setText("0");
            tvAvg.setText("—");
            tvDaysLeft.setText("—");
            return;
        }
        int read = b.read();
        int rem = b.remaining();
        float frac = b.total > 0 ? Math.min(1f, (float) read / b.total) : 0f;
        tvBookName.setText(b.name);
        tvPages.setText("Page " + read + " of " + b.total);
        ringBook.setProgress(frac);
        tvPct.setText(Math.round(frac * 100) + "%");
        if (rem == 0) {
            tvRemaining.setText("Done");
            tvRemainingLabel.setText("Book finished — well done!");
        } else {
            tvRemaining.setText(String.valueOf(rem));
            tvRemainingLabel.setText(rem == 1 ? "page left" : "pages left");
        }
        tvToday.setText(String.valueOf(b.pagesOn(BookStore.today())));

        int days = b.activeDays();
        int loggedPages = read - b.startRead;
        if (days > 0 && loggedPages > 0) {
            double avg = (double) loggedPages / days;
            tvAvg.setText(String.format(Locale.US, "%.0f", avg));
            tvDaysLeft.setText(rem == 0 ? "0" : String.valueOf((int) Math.ceil(rem / avg)));
        } else {
            tvAvg.setText("—");
            tvDaysLeft.setText("—");
        }
    }

    private EditText numberField(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        return e;
    }

    private LinearLayout padded() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * getResources().getDisplayMetrics().density);
        l.setPadding(p, p / 2, p, 0);
        return l;
    }

    private int parse(EditText e) {
        try {
            return Integer.parseInt(e.getText().toString().trim());
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private void booksDialog() {
        final List<BookStore.Book> books = store.all();
        String[] items = new String[books.size() + 1];
        for (int i = 0; i < books.size(); i++) {
            BookStore.Book b = books.get(i);
            items[i] = (i == store.currentIndex() ? "✔ " : "    ") + b.name + "  (" + b.remaining() + " left)";
        }
        items[books.size()] = "+ Add new book";

        AlertDialog.Builder d = new AlertDialog.Builder(this)
                .setTitle("Books")
                .setItems(items, (dialog, which) -> {
                    if (which == books.size()) {
                        newBookDialog();
                    } else {
                        store.setCurrent(which);
                        refreshBook();
                    }
                })
                .setNegativeButton("Close", null);
        if (!books.isEmpty()) {
            d.setNeutralButton("Delete current", (dialog, which) -> confirmDelete());
        }
        d.show();
    }

    private void newBookDialog() {
        LinearLayout l = padded();
        final EditText name = new EditText(this);
        name.setHint("Book name");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        final EditText total = numberField("Total pages");
        final EditText already = numberField("Pages already read (optional)");
        l.addView(name);
        l.addView(total);
        l.addView(already);

        new AlertDialog.Builder(this)
                .setTitle("New book")
                .setView(l)
                .setPositiveButton("Save", (dialog, which) -> {
                    String n = name.getText().toString().trim();
                    int t = parse(total);
                    int a = Math.max(0, parse(already));
                    if (n.isEmpty() || t <= 0) {
                        Toast.makeText(this, "Enter a name and the total pages", Toast.LENGTH_LONG).show();
                        return;
                    }
                    BookStore.Book b = new BookStore.Book();
                    b.name = n;
                    b.total = t;
                    b.startRead = Math.min(a, t);
                    store.addBook(b);
                    refreshBook();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDelete() {
        BookStore.Book b = store.current();
        if (b == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Delete \"" + b.name + "\"?")
                .setMessage("Its reading history will be removed.")
                .setPositiveButton("Delete", (dialog, which) -> {
                    store.deleteCurrent();
                    refreshBook();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void logPagesDialog() {
        final BookStore.Book b = store.current();
        if (b == null) {
            newBookDialog();
            return;
        }
        LinearLayout l = padded();
        final EditText pages = numberField("Number");
        l.addView(pages);

        new AlertDialog.Builder(this)
                .setTitle(b.name)
                .setMessage("How many pages did you read? Or type the page you are on now.")
                .setView(l)
                .setPositiveButton("Add pages", (dialog, which) -> {
                    int n = parse(pages);
                    if (n <= 0) return;
                    b.add(BookStore.today(), n);
                    store.save();
                    refreshBook();
                })
                .setNeutralButton("I'm on this page", (dialog, which) -> {
                    int page = parse(pages);
                    if (page < 0) return;
                    int delta = Math.min(page, b.total) - b.read();
                    if (delta <= 0) {
                        Toast.makeText(this, "You already passed that page. Edit a day in History.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    b.add(BookStore.today(), delta);
                    store.save();
                    refreshBook();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void historyDialog() {
        final BookStore.Book b = store.current();
        if (b == null) {
            Toast.makeText(this, "Add a book first", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<String> days = new ArrayList<>(b.log.descendingKeySet());
        if (days.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("History")
                    .setMessage("No pages logged yet.").setPositiveButton("OK", null).show();
            return;
        }
        String[] items = new String[days.size()];
        for (int i = 0; i < days.size(); i++) {
            items[i] = days.get(i) + "   —   " + b.pagesOn(days.get(i)) + " pages";
        }
        new AlertDialog.Builder(this)
                .setTitle("History · " + b.name + " (tap to edit)")
                .setItems(items, (dialog, which) -> editDayDialog(b, days.get(which)))
                .setNegativeButton("Close", null)
                .show();
    }

    private void editDayDialog(final BookStore.Book b, final String day) {
        LinearLayout l = padded();
        final EditText pages = numberField("Pages (0 = delete)");
        pages.setText(String.valueOf(b.pagesOn(day)));
        l.addView(pages);
        new AlertDialog.Builder(this)
                .setTitle(day)
                .setView(l)
                .setPositiveButton("Save", (dialog, which) -> {
                    int n = parse(pages);
                    if (n < 0) return;
                    b.setDay(day, n);
                    store.save();
                    refreshBook();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---------------- Timer ----------------

    private void refreshTimer() {
        boolean running = TimerService.running;
        if (running) {
            long left = Math.max(0, TimerService.phaseEnd - SystemClock.elapsedRealtime());
            boolean rest = TimerService.resting;
            long len = rest ? TimerService.REST_MS : TimerService.READ_MS;
            int main = getColor(rest ? R.color.rest : R.color.accent);
            int soft = getColor(rest ? R.color.rest_soft : R.color.accent_soft);
            tvPhase.setText(rest ? "REST  ·  LOOK FAR AWAY" : "READING");
            tvPhase.setTextColor(getColor(rest ? R.color.rest_dark : R.color.accent));
            tvPhase.setBackgroundTintList(ColorStateList.valueOf(soft));
            ringTimer.setColors(soft, main);
            ringTimer.setProgress(1f - (float) left / len);
            tvTimer.setText(formatTime(left));
            tvTimerSub.setText(rest ? "until reading resumes" : "until your eye break");
            int r = TimerService.cycles;
            tvCycles.setText(r + (r == 1 ? " round" : " rounds") + " completed"
                    + (TimerService.dndActive ? "   ·   Do Not Disturb on" : ""));
            btnStart.setText("Stop session");
            btnStart.setBackgroundResource(R.drawable.btn_stop);
            wasRunning = true;
        } else {
            tvPhase.setText("READY");
            tvPhase.setTextColor(getColor(R.color.muted));
            tvPhase.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.idle_soft)));
            ringTimer.setColors(getColor(R.color.idle_soft), getColor(R.color.accent));
            ringTimer.setProgress(0f);
            tvTimer.setText(formatTime(TimerService.READ_MS));
            tvTimerSub.setText("minutes of reading");
            tvCycles.setText("20 min reading  →  alarm  →  1 min rest  →  alarm");
            btnStart.setText("Start reading");
            btnStart.setBackgroundResource(R.drawable.btn_primary);
            if (wasRunning) {
                // Session just ended (e.g. from the notification): ask for pages.
                wasRunning = false;
                logPagesDialog();
            }
        }
    }

    private void toggleSession() {
        if (TimerService.running) {
            startService(new Intent(this, TimerService.class).setAction(TimerService.ACTION_STOP));
            return;
        }
        if (TimerService.useDnd(this) && !dndGranted()) {
            new AlertDialog.Builder(this)
                    .setTitle("Do Not Disturb")
                    .setMessage("To silence calls and notifications while you read, allow Do Not Disturb access for Reading Guard.")
                    .setPositiveButton("Open settings", (d, w) -> openDndSettings())
                    .setNegativeButton("Start without it", (d, w) -> startSession())
                    .show();
            return;
        }
        startSession();
    }

    private void startSession() {
        startForegroundService(new Intent(this, TimerService.class).setAction(TimerService.ACTION_START));
    }

    // ---------------- DND ----------------

    private boolean dndGranted() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationPolicyAccessGranted();
    }

    private void refreshDnd() {
        if (!TimerService.useDnd(this)) {
            tvDnd.setText("OFF — calls and messages will come through while you read (e.g. at work). The 20/1 min alarms still work.");
            btnDnd.setVisibility(View.GONE);
        } else if (dndGranted()) {
            tvDnd.setText("Do Not Disturb: allowed ✔\nIt turns on automatically while you read and turns off when you stop.");
            btnDnd.setVisibility(View.GONE);
        } else {
            tvDnd.setText("Do Not Disturb: permission needed.\nFind \"Reading Guard\" in the list and switch it on.");
            btnDnd.setVisibility(View.VISIBLE);
        }
    }

    private void openDndSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }
}
