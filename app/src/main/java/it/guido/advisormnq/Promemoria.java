package it.guido.advisormnq;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Due promemoria nei giorni feriali: 17:15 di Milano (QQQ3) e 15 minuti prima della chiusura USA (MNQ). Si riprogramma da solo. */
public class Promemoria extends BroadcastReceiver {

    public static final int MINUTI_PRIMA = 15;
    public static final ZoneId ROMA = ZoneId.of("Europe/Rome");
    private static final String CANALE = "promemoria";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        boolean milano = intent.getBooleanExtra("milano", false);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CANALE, "Promemoria segnali", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent apri = PendingIntent.getActivity(ctx, 0, new Intent(ctx, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(ctx, CANALE)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(milano ? "QQQ3 - segnale delle 17:20" : "MNQ - dip-buy delle 21:50")
                .setContentText(milano ? "Milano chiude alle 17:30: controlla il peso di QQQ3"
                        : "La borsa USA chiude fra " + MINUTI_PRIMA + " minuti: controlla il dip-buy")
                .setContentIntent(apri)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(milano ? 1 : 2, n);
        } catch (SecurityException ignorata) {
            // notifiche non permesse
        }
        programma(ctx);
    }

    private static boolean feriale(LocalDate g) {
        return g.getDayOfWeek() != DayOfWeek.SATURDAY && g.getDayOfWeek() != DayOfWeek.SUNDAY;
    }

    public static void programma(Context ctx) {
        ZonedDateTime adesso = ZonedDateTime.now();
        ZonedDateTime migliore = null;
        boolean milano = false;
        LocalDate g = adesso.withZoneSameInstant(ROMA).toLocalDate();
        for (int k = 0; k < 10; k++, g = g.plusDays(1)) {
            if (!feriale(g)) continue;
            ZonedDateTime m = ZonedDateTime.of(g, LocalTime.of(17, 15), ROMA);
            ZonedDateTime u = ZonedDateTime.of(g, LocalTime.of(16, 0), Dati.NY).minusMinutes(MINUTI_PRIMA);
            for (ZonedDateTime t : new ZonedDateTime[]{m, u}) {
                if (t.isAfter(adesso.plusMinutes(1)) && (migliore == null || t.isBefore(migliore))) {
                    migliore = t;
                    milano = t == m;
                }
            }
            if (migliore != null) break;
        }
        if (migliore == null) return;
        Intent in = new Intent(ctx, Promemoria.class).putExtra("milano", milano);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, in, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        am.setWindow(AlarmManager.RTC_WAKEUP, migliore.toInstant().toEpochMilli(), 3 * 60 * 1000L, pi);
    }

    public static void cancella(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, new Intent(ctx, Promemoria.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
    }
}
