package org.cardioledger;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.time.ZoneId;

public final class MealReminder extends BroadcastReceiver {
    static final String ENABLED = "meal_reminders";
    private static final String CHANNEL = "post_meal";
    private static final String REMIND = "org.cardioledger.REMIND_AFTER_MEAL";

    static boolean enabled(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean(ENABLED, false);
    }

    static boolean notificationsAllowed(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled() && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    private static PendingIntent alarm(Context c, long id, int flags) {
        Intent intent = new Intent(c, MealReminder.class).setAction(REMIND)
                .setData(Uri.parse("cardioledger://meal/" + id));
        return PendingIntent.getBroadcast(c, 0, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT | flags);
    }

    static void cancel(Context c, long id) {
        PendingIntent pending = alarm(c, id, PendingIntent.FLAG_NO_CREATE);
        if (pending != null) c.getSystemService(AlarmManager.class).cancel(pending);
        c.getSystemService(NotificationManager.class).cancel(Long.toString(id), 0);
    }

    private static void schedule(Context c, long id, long mealTime) {
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                Logic.mealReminderDue(mealTime), alarm(c, id, 0));
    }

    static void update(Context c, long id, long mealTime) {
        cancel(c, id);
        if (enabled(c) && Logic.scheduleMealReminder(mealTime, System.currentTimeMillis(), ZoneId.systemDefault())) {
            schedule(c, id, mealTime);
        }
    }

    static void reschedule(Context c, Store store) {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        boolean on = enabled(c);
        for (Store.Entry meal : store.entries(now - Logic.REMINDER_LOOKBACK, now + 1, "meal")) {
            if (!on) cancel(c, meal.id);
            else if (Logic.mealReminderDue(meal.time) > now) {
                if (Logic.scheduleMealReminder(meal.time, now, zone)) schedule(c, meal.id, meal.time);
                else cancel(c, meal.id);
            }
        }
    }

    @Override public void onReceive(Context c, Intent intent) {
        if (!enabled(c)) return;
        try (Store store = new Store(c)) {
            if (!REMIND.equals(intent.getAction())) {
                reschedule(c, store);
                return;
            }
            if (!notificationsAllowed(c)) return;
            long id = Long.parseLong(intent.getData().getLastPathSegment());
            Long time = store.mealTime(id);
            if (time == null || !Logic.deliverMealReminder(time, System.currentTimeMillis(), ZoneId.systemDefault())) return;
            NotificationManager manager = c.getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Post-meal reminders", NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
            manager.notify(Long.toString(id), 0, new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(R.drawable.ic_launcher_monochrome)
                    .setContentTitle("Glucose check reminder")
                    .setContentText("It's been about two hours since your logged meal.")
                    .setVisibility(Notification.VISIBILITY_PRIVATE)
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build());
        }
    }
}
