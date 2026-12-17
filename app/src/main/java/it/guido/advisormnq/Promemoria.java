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

/** Notifica MINUTI_PRIMA minuti prima della chiusura USA, nei giorni feriali; si riprogramma da sola. */
public class Promemoria extends BroadcastReceiver {

    public static final int MINUTI_PRIMA = 15;
    private static final String CANALE = "promemoria";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CANALE, "Promemoria chiusura USA", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent apri = PendingIntent.getActivity(ctx, 0, new Intent(ctx, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(ctx, CANALE)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Dip-buy MNQ")
                .setContentText("La borsa USA chiude fra " + MINUTI_PRIMA + " minuti: controlla il segnale")
                .setContentIntent(apri)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(1, n);
        } catch (SecurityException ignorata) {
            // notifiche non permesse: pazienza
        }
        programma(ctx);
    }

    /** Prossima chiusura USA (16:00 di New York, giorni feriali) meno MINUTI_PRIMA, nell'ora del telefono. */
    public static ZonedDateTime prossima() {
        ZonedDateTime adesso = ZonedDateTime.now(ZoneId.systemDefault());
        LocalDate g = adesso.withZoneSameInstant(Dati.NY).toLocalDate();
        for (int k = 0; k < 10; k++, g = g.plusDays(1)) {
            if (g.getDayOfWeek() == DayOfWeek.SATURDAY || g.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            ZonedDateTime t = ZonedDateTime.of(g, LocalTime.of(16, 0), Dati.NY).minusMinutes(MINUTI_PRIMA);
            if (t.isAfter(adesso.plusMinutes(1))) return t.withZoneSameInstant(ZoneId.systemDefault());
        }
        return adesso.plusDays(1);
    }

    public static void programma(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, new Intent(ctx, Promemoria.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long quando = prossima().toInstant().toEpochMilli();
        am.setWindow(AlarmManager.RTC_WAKEUP, quando, 3 * 60 * 1000L, pi);
    }

    public static void cancella(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, 0, new Intent(ctx, Promemoria.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
    }
}
