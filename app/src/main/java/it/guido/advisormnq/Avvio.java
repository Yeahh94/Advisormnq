package it.guido.advisormnq;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Dopo il riavvio del telefono riprogramma il promemoria (se attivo). */
public class Avvio extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && ctx.getSharedPreferences(MainActivity.PREF, Context.MODE_PRIVATE).getBoolean("promemoria", true)) {
            Promemoria.programma(ctx);
        }
    }
}
