package app.notificationinbox;

import android.app.Notification;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

public final class InboxListener extends NotificationListenerService {
    @Override public void onListenerConnected() {
        super.onListenerConnected();
        StatusBarNotification[] active = getActiveNotifications();
        if (active == null) return;
        List<InboxStore.Entry> entries = new ArrayList<>();
        for (StatusBarNotification notification : active) {
            InboxStore.Entry entry = read(notification);
            if (entry != null) entries.add(entry);
        }
        persist(entries);
    }

    @Override public void onNotificationPosted(StatusBarNotification notification) {
        InboxStore.Entry entry = read(notification);
        if (entry != null) persist(Collections.singletonList(entry));
    }

    private void persist(List<InboxStore.Entry> entries) {
        InboxStore store = InboxStore.get(this);
        InboxStore.IO.execute(() -> {
            try {
                store.save(entries);
            } catch (android.database.sqlite.SQLiteException error) {
                // A failed write must never expose the content of a notification in logs.
                Log.w("NotificationInbox", "Archive write failed: " + error.getClass().getSimpleName());
            }
        });
    }

    private InboxStore.Entry read(StatusBarNotification status) {
        if (status == null) return null;
        try {
            Notification notification = status.getNotification();
            Bundle extras = notification.extras;
            if (extras == null) return null;
            String title = first(extras.getCharSequence(Notification.EXTRA_TITLE_BIG),
                    extras.getCharSequence(Notification.EXTRA_TITLE),
                    extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
            String body = messageLines(extras);
            if (body.isEmpty()) {
                body = first(extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
                        join(extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)),
                        extras.getCharSequence(Notification.EXTRA_TEXT), notification.tickerText);
            }
            LinkedHashSet<String> parts = new LinkedHashSet<>();
            for (String part : new String[]{body, first(extras.getCharSequence(Notification.EXTRA_SUB_TEXT)),
                    first(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)),
                    first(extras.getCharSequence(Notification.EXTRA_INFO_TEXT))}) {
                if (!part.isEmpty() && !part.equals(title)) parts.add(part);
            }
            body = String.join("\n", parts);
            if (title.isEmpty() && body.isEmpty()) return null;

            String source = status.getPackageName();
            return new InboxStore.Entry(source, label(source), status.getKey(), status.getPostTime(), title, body);
        } catch (RuntimeException error) {
            Log.w("NotificationInbox", "Unsupported notification payload: " + error.getClass().getSimpleName());
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private static String messageLines(Bundle extras) {
        Parcelable[] payload = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (payload == null) return "";
        List<String> lines = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 30) {
            for (Notification.MessagingStyle.Message message :
                    Notification.MessagingStyle.Message.getMessagesFromBundleArray(payload)) {
                CharSequence sender = message.getSenderPerson() == null
                        ? message.getSender() : message.getSenderPerson().getName();
                addMessage(lines, message.getText(), sender);
            }
        } else {
            // MessagingStyle exposed the serialized message fields before the parser became public.
            for (Parcelable item : payload) {
                if (!(item instanceof Bundle)) continue;
                Bundle message = (Bundle) item;
                CharSequence sender = message.getCharSequence("sender");
                if (Build.VERSION.SDK_INT >= 28
                        && message.getParcelable("sender_person") instanceof android.app.Person) {
                    sender = ((android.app.Person) message.getParcelable("sender_person")).getName();
                }
                addMessage(lines, message.getCharSequence("text"), sender);
            }
        }
        return String.join("\n", lines);
    }

    private static void addMessage(List<String> lines, CharSequence content, CharSequence sender) {
        String text = first(content);
        if (!text.isEmpty()) lines.add(TextUtils.isEmpty(sender) ? text : sender + ": " + text);
    }

    private static String join(CharSequence[] lines) {
        if (lines == null) return "";
        List<String> result = new ArrayList<>();
        for (CharSequence line : lines) if (!TextUtils.isEmpty(line)) result.add(line.toString());
        return String.join("\n", result);
    }

    private static String first(CharSequence... values) {
        for (CharSequence value : values) {
            if (value != null && !value.toString().trim().isEmpty()) return value.toString();
        }
        return "";
    }

    private String label(String source) {
        PackageManager manager = getPackageManager();
        try {
            return manager.getApplicationLabel(manager.getApplicationInfo(source, 0)).toString();
        } catch (PackageManager.NameNotFoundException error) {
            return source.equals("com.android.shell") ? "Android Shell" : source;
        }
    }
}
