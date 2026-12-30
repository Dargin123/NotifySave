package app.notificationinbox;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public final class MainActivity extends Activity {
    private static final int PAPER = 0xfff8f5fc;
    private static final int SURFACE = 0xffffffff;
    private static final int INK = 0xff231b31;
    private static final int MUTED = 0xff635a70;
    private static final int LINE = 0xffe6deee;
    private static final int PURPLE = 0xff65439c;
    private static final int LILAC = 0xffebe0ff;
    private static final int PLUM = 0xff29213d;
    private static final int PEACH = 0xffffdccb;
    private static final int PAGE_SIZE = 60;
    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", RU);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM uuuu", RU);

    private InboxStore store;
    private LinearLayout root;
    private FrameLayout content;
    private ListView list;
    private TextView empty;
    private TextView status;
    private TextView count;
    private TextView older;
    private Rows rows;
    private String source;
    private String label;
    private String query = "";
    private int limit = PAGE_SIZE;
    private int refreshVersion;
    private boolean foreground;
    private boolean scrollToEnd;
    private List<InboxStore.ThreadSummary> threads = Collections.emptyList();
    private final Map<String, Drawable> icons = new HashMap<>();
    private final Runnable observer = () -> runOnUiThread(this::refresh);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = InboxStore.get(this);
        if (state != null) {
            source = state.getString("source");
            label = state.getString("label");
            query = state.getString("query", "");
            limit = state.getInt("limit", PAGE_SIZE);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        } else {
            getWindow().setStatusBarColor(PAPER);
            getWindow().setNavigationBarColor(PAPER);
        }
        render();
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
        InboxStore.observe(observer);
    }

    @Override protected void onResume() {
        super.onResume();
        updateStatus();
        refresh();
    }

    @Override protected void onStop() {
        foreground = false;
        InboxStore.unobserve(observer);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("source", source);
        state.putString("label", label);
        state.putString("query", query);
        state.putInt("limit", limit);
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { goBack(); }

    private void goBack() {
        if (source == null) {
            finish();
            return;
        }
        source = null;
        label = null;
        render();
        refresh();
    }

    private void open(InboxStore.ThreadSummary thread) {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
        source = thread.source();
        label = thread.label();
        limit = PAGE_SIZE;
        scrollToEnd = true;
        render();
        refresh();
    }

    private void render() {
        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(PAPER);
        if (Build.VERSION.SDK_INT >= 30) {
            screen.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets edges = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return insets;
            });
        }
        root = column();
        root.setFocusableInTouchMode(true);
        screen.addView(root, new FrameLayout.LayoutParams(
                Math.min(getResources().getDisplayMetrics().widthPixels, dp(650)), -1, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setContentView(screen);
        status = null;
        count = null;
        older = null;
        if (source == null) home(); else conversation();
        root.requestFocus();
    }

    private void home() {
        LinearLayout header = row();
        pad(header, 20, 10, 20, 10);
        header.addView(mark(), new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView wordmark = text("Архив уведомлений", 17, INK, true);
        LinearLayout.LayoutParams titleSpace = new LinearLayout.LayoutParams(0, -2, 1);
        titleSpace.setMarginStart(dp(12));
        header.addView(wordmark, titleSpace);
        header.addView(menu(), new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);

        LinearLayout hero = column();
        hero.setBackground(round(PLUM, 26));
        pad(hero, 21, 17, 21, 17);
        status = action("", 13, PEACH, PLUM);
        status.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        status.setPadding(0, 0, 0, 0);
        hero.addView(status);
        heading(hero, "Входящие", 36, SURFACE);
        TextView subtitle = text("История уведомлений по приложениям", 15, 0xffe3d8f2, false);
        subtitle.setPadding(0, dp(3), 0, 0);
        hero.addView(subtitle);
        root.addView(hero, margins(20, 4, 20, 14));

        LinearLayout searchBar = row();
        pad(searchBar, 15, 0, 13, 0);
        searchBar.setBackground(round(0xffeee8f5, 24));
        TextView searchMark = text("⌕", 27, MUTED, false);
        searchMark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        searchBar.addView(searchMark, new LinearLayout.LayoutParams(dp(28), -2));
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setBackground(null);
        search.setHint("Найти приложение");
        search.setText(query);
        search.setSelectAllOnFocus(false);
        searchBar.addView(search, new LinearLayout.LayoutParams(0, dp(51), 1));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                query = value.toString();
                if (rows != null && source == null) showThreads();
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        root.addView(searchBar, margins(20, 0, 20, 13));

        LinearLayout section = row();
        pad(section, 23, 0, 24, 6);
        TextView sectionName = text("Приложения", 19, INK, true);
        markHeading(sectionName);
        section.addView(sectionName, new LinearLayout.LayoutParams(0, -2, 1));
        count = text("", 13, MUTED, true);
        section.addView(count);
        root.addView(section);
        createList("Пока здесь тихо");
        list.setOnItemClickListener((parent, view, position, id) ->
                open((InboxStore.ThreadSummary) rows.getItem(position)));
        showThreads();
        updateStatus();
    }

    private void conversation() {
        LinearLayout top = row();
        pad(top, 12, 8, 20, 8);
        TextView back = action("‹", 34, PURPLE, PAPER);
        back.setContentDescription("Назад");
        back.setOnClickListener(v -> goBack());
        top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        top.addView(avatar(source, label), new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout titles = column();
        pad(titles, 12, 0, 6, 0);
        TextView appName = text(label, 19, INK, true);
        appName.setMaxLines(2);
        appName.setEllipsize(TextUtils.TruncateAt.END);
        markHeading(appName);
        titles.addView(appName);
        count = text("", 13, MUTED, false);
        titles.addView(count);
        top.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(menu(), new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(top);
        View divider = new View(this);
        divider.setBackgroundColor(LINE);
        root.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        older = action("Показать более ранние", 14, PURPLE, LILAC);
        older.setOnClickListener(v -> {
            limit += PAGE_SIZE;
            refresh();
        });
        older.setVisibility(View.GONE);
        root.addView(older, margins(20, 8, 20, 0));
        createList("В этой ленте пока пусто");
        list.setStackFromBottom(true);
    }

    private void createList(String emptyTitle) {
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        list = new ListView(this);
        list.setClipToPadding(false);
        list.setDivider(null);
        list.setPadding(dp(20), dp(8), dp(20), dp(12));
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        rows = new Rows();
        list.setAdapter(rows);
        content.addView(list, new FrameLayout.LayoutParams(-1, -1));
        empty = text(emptyTitle, 16, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        pad(empty, 16, 16, 16, 16);
        content.addView(empty, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
    }

    private void updateStatus() {
        if (status == null) return;
        boolean granted;
        if (Build.VERSION.SDK_INT >= 27) {
            granted = getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
                    new ComponentName(this, InboxListener.class));
        } else {
            String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            granted = false;
            ComponentName listener = new ComponentName(this, InboxListener.class);
            if (enabled != null) {
                for (String component : enabled.split(":")) {
                    if (listener.equals(ComponentName.unflattenFromString(component))) granted = true;
                }
            }
        }
        status.setText(granted ? "●  Доступ включён  ›" : "○  Включить доступ  ›");
        status.setOnClickListener(view -> {
            if (view.getTag() == Boolean.TRUE) {
                accessSettings();
                return;
            }
            new AlertDialog.Builder(this).setTitle("Доступ к уведомлениям")
                    .setMessage("Архив сохраняет текст уведомлений в памяти этого телефона. В настройках Android выберите «Архив уведомлений» и разрешите доступ.")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Открыть настройки", (dialog, which) -> accessSettings()).show();
        });
        status.setTag(granted);
    }

    private void accessSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (android.content.ActivityNotFoundException error) {
            new AlertDialog.Builder(this).setMessage("Откройте настройки Android и найдите раздел «Доступ к уведомлениям».")
                    .setPositiveButton("ОК", null).show();
        }
    }

    private TextView menu() {
        TextView button = action("⋮", 25, PURPLE, LILAC);
        button.setContentDescription("Действия");
        button.setOnClickListener(view -> {
            PopupMenu popup = new PopupMenu(this, button);
            popup.getMenu().add(0, 1, 0, "Доступ к уведомлениям");
            popup.getMenu().add(0, 2, 1, source == null ? "Удалить весь архив" : "Удалить историю приложения");
            popup.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) accessSettings(); else confirmDelete();
                return true;
            });
            popup.show();
        });
        return button;
    }

    private void confirmDelete() {
        String selected = source;
        new AlertDialog.Builder(this)
                .setTitle(selected == null ? "Удалить весь архив?" : "Удалить историю приложения?")
                .setMessage("Сохранённые записи будут удалены с этого устройства.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> InboxStore.IO.execute(() -> store.clear(selected)))
                .show();
    }

    private void refresh() {
        if (!foreground || isFinishing()) return;
        int version = ++refreshVersion;
        String selected = source;
        int pageLimit = limit;
        InboxStore.IO.execute(() -> {
            List<InboxStore.ThreadSummary> summaries = store.threads();
            List<InboxStore.Message> messages = selected == null
                    ? Collections.emptyList() : store.messages(selected, pageLimit);
            runOnUiThread(() -> {
                if (!foreground || version != refreshVersion || !Objects.equals(selected, source)) return;
                threads = summaries;
                if (selected == null) {
                    showThreads();
                } else {
                    int total = 0;
                    for (InboxStore.ThreadSummary summary : summaries) {
                        if (selected.equals(summary.source())) total = summary.count();
                    }
                    showMessages(messages, total);
                }
            });
        });
    }

    private void showThreads() {
        String filter = query.trim().toLowerCase(RU);
        List<InboxStore.ThreadSummary> visible = new ArrayList<>();
        for (InboxStore.ThreadSummary item : threads) {
            if (item.label().toLowerCase(RU).contains(filter) || item.source().toLowerCase(RU).contains(filter)) {
                visible.add(item);
            }
        }
        rows.replace(visible);
        count.setText(String.format(RU, "%d", visible.size()));
        empty.setText(filter.isEmpty() ? "Пока здесь тихо\nНовые уведомления появятся здесь" : "Приложения не найдены");
        empty.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showMessages(List<InboxStore.Message> messages, int total) {
        boolean follow = scrollToEnd || !list.canScrollVertically(1) && limit == PAGE_SIZE;
        int first = list.getFirstVisiblePosition();
        Object anchor = first < rows.getCount() ? rows.getItem(first) : null;
        int top = list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop();
        rows.replace(messages);
        count.setText(String.format(RU, "%d %s", total, plural(total)));
        older.setVisibility(total > messages.size() ? View.VISIBLE : View.GONE);
        empty.setVisibility(messages.isEmpty() ? View.VISIBLE : View.GONE);
        if (!messages.isEmpty()) {
            if (follow) {
                list.setSelection(messages.size() - 1);
            } else if (anchor instanceof InboxStore.Message) {
                long id = ((InboxStore.Message) anchor).id();
                for (int i = 0; i < messages.size(); i++) {
                    if (messages.get(i).id() == id) {
                        list.setSelectionFromTop(i, top);
                        break;
                    }
                }
            }
        }
        scrollToEnd = false;
    }

    private View threadView(InboxStore.ThreadSummary item) {
        LinearLayout wrapper = column();
        pad(wrapper, 0, 0, 0, 7);
        LinearLayout card = row();
        card.setBackground(ripple(SURFACE, 20));
        pad(card, 13, 12, 13, 12);
        card.setMinimumHeight(dp(82));
        card.addView(avatar(item.source(), item.label()), new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout preview = column();
        pad(preview, 12, 0, 8, 0);
        TextView name = text(item.label(), 16, INK, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        preview.addView(name);
        TextView snippet = text(item.body().isEmpty() ? item.title() : item.body(), 14, MUTED, false);
        snippet.setMaxLines(2);
        snippet.setEllipsize(TextUtils.TruncateAt.END);
        preview.addView(snippet);
        card.addView(preview, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout end = column();
        end.setGravity(Gravity.END);
        end.addView(text(shortTime(item.posted()), 11, MUTED, false));
        TextView badge = text(Integer.toString(item.count()), 12, PURPLE, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(round(LILAC, 20));
        badge.setMinWidth(dp(25));
        pad(badge, 6, 2, 6, 2);
        LinearLayout.LayoutParams badgeSpace = new LinearLayout.LayoutParams(-2, -2);
        badgeSpace.topMargin = dp(4);
        end.addView(badge, badgeSpace);
        card.addView(end);
        wrapper.addView(card);
        return wrapper;
    }

    private View messageView(InboxStore.Message item, InboxStore.Message previous) {
        LinearLayout wrapper = column();
        pad(wrapper, 0, 0, 0, 9);
        if (previous == null || !day(previous.posted()).equals(day(item.posted()))) {
            TextView date = text(day(item.posted()).format(DATE), 12, MUTED, true);
            date.setGravity(Gravity.CENTER);
            date.setBackground(round(0xffeee8f5, 16));
            pad(date, 12, 5, 12, 5);
            LinearLayout.LayoutParams dateSpace = new LinearLayout.LayoutParams(-2, -2);
            dateSpace.gravity = Gravity.CENTER_HORIZONTAL;
            dateSpace.topMargin = dp(8);
            dateSpace.bottomMargin = dp(11);
            wrapper.addView(date, dateSpace);
        }
        LinearLayout bubble = column();
        GradientDrawable bg = round(SURFACE, 20);
        bg.setCornerRadii(new float[]{dp(20), dp(20), dp(20), dp(20), dp(20), dp(20), dp(5), dp(5)});
        bubble.setBackground(bg);
        pad(bubble, 15, 10, 15, 9);
        if (!item.title().isEmpty()) {
            TextView title = text(item.title(), 15, INK, true);
            title.setTextIsSelectable(true);
            bubble.addView(title);
        }
        if (!item.body().isEmpty()) {
            TextView body = text(item.body(), 16, INK, false);
            body.setTextIsSelectable(true);
            body.setLineSpacing(dp(2), 1f);
            bubble.addView(body);
        }
        TextView time = text(moment(item.posted()).format(CLOCK), 11, MUTED, false);
        time.setGravity(Gravity.END);
        time.setPadding(0, dp(4), 0, 0);
        bubble.addView(time);
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(-1, -2);
        box.setMarginEnd(dp(36));
        wrapper.addView(bubble, box);
        return wrapper;
    }

    private final class Rows extends BaseAdapter {
        private List<?> items = Collections.emptyList();

        void replace(List<?> updated) {
            items = updated;
            notifyDataSetChanged();
        }

        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) {
            Object item = getItem(position);
            return item instanceof InboxStore.Message ? ((InboxStore.Message) item).id() : position;
        }
        @Override public boolean isEnabled(int position) { return getItem(position) instanceof InboxStore.ThreadSummary; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            Object item = getItem(position);
            if (item instanceof InboxStore.ThreadSummary) return threadView((InboxStore.ThreadSummary) item);
            InboxStore.Message previous = position == 0 ? null : (InboxStore.Message) getItem(position - 1);
            return messageView((InboxStore.Message) item, previous);
        }
    }

    private ImageView mark() {
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.inbox_mark);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return mark;
    }

    private View avatar(String packageName, String name) {
        FrameLayout circle = new FrameLayout(this);
        int[] fills = {LILAC, PEACH, 0xffdbefe5, 0xffe0e8ff};
        circle.setBackground(round(fills[Math.floorMod(packageName.hashCode(), fills.length)], 32));
        circle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (!icons.containsKey(packageName)) {
            try {
                icons.put(packageName, getPackageManager().getApplicationIcon(packageName));
            } catch (PackageManager.NameNotFoundException error) {
                icons.put(packageName, null);
            }
        }
        Drawable icon = icons.get(packageName);
        if (icon != null && icon.getConstantState() != null) {
            ImageView image = new ImageView(this);
            image.setImageDrawable(icon.getConstantState().newDrawable(getResources()).mutate());
            circle.addView(image, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));
        } else {
            String initial = name == null || name.isEmpty() ? "?" :
                    new String(Character.toChars(name.codePointAt(0))).toUpperCase(RU);
            TextView letter = text(initial, 19, PLUM, true);
            letter.setGravity(Gravity.CENTER);
            circle.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        }
        return circle;
    }

    private static String plural(int number) {
        int last = number % 10;
        int pair = number % 100;
        if (pair >= 11 && pair <= 14) return "уведомлений";
        if (last == 1) return "уведомление";
        return last >= 2 && last <= 4 ? "уведомления" : "уведомлений";
    }

    private static java.time.ZonedDateTime moment(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
    }

    private static LocalDate day(long millis) { return moment(millis).toLocalDate(); }

    private static String shortTime(long millis) {
        return day(millis).equals(LocalDate.now()) ? moment(millis).format(CLOCK) :
                moment(millis).format(DateTimeFormatter.ofPattern("d MMM", RU));
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private void heading(LinearLayout parent, String value, int size, int color) {
        TextView title = text(value, size, color, true);
        markHeading(title);
        parent.addView(title);
    }

    private static void markHeading(TextView view) {
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    private TextView action(String value, int size, int color, int background) {
        TextView view = text(value, size, color, true);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setBackground(ripple(background, 24));
        view.setFocusable(true);
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private RippleDrawable ripple(int color, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x2465439c), round(color, radius), null);
    }

    private LinearLayout.LayoutParams margins(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private void pad(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
