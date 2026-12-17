package it.guido.advisormnq;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileWriter;
import java.nio.file.Files;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    public static final String PREF = "advisormnq";
    private static final String FILE_REGISTRO = "registro.csv";
    private static final double DIP_LEVA = 3.0;   // 3 = come QQQ3 a peso pieno
    private static final int GIORNI_ROLL = 8;     // scadenza successiva quando mancano meno di questi giorni

    private static final int VERDE = 0xFF1E8E5A, ROSSO = 0xFFC0392B, GRIGIO = 0xFF3A4556, BLU = 0xFF2563A8, SFONDO = 0xFF0F1B2D;

    private SharedPreferences pref;
    private TextView tOra, tAzione, tMotivo, tAvvisi, tDettagli;
    private LinearLayout card;
    private Button bEseguito;

    // ultimo calcolo
    private int bersaglio = -1, possedutiCalcolo = 0;
    private String contratto = "", riepilogo = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pref = getSharedPreferences(PREF, MODE_PRIVATE);
        costruisciSchermata();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (pref.getBoolean("promemoria", true)) Promemoria.programma(this);
        aggiorna();
    }

    // ---------------------------------------------------------------- interfaccia

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView testo(float sp, int colore, boolean grassetto) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(colore);
        if (grassetto) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable sfondo(int colore) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(colore);
        g.setCornerRadius(dp(18));
        return g;
    }

    private Button bottone(String s, View.OnClickListener l) {
        Button x = new Button(this);
        x.setText(s);
        x.setAllCaps(false);
        x.setTextColor(Color.WHITE);
        x.setBackground(sfondo(0xFF22324A));
        x.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        x.setLayoutParams(lp);
        return x;
    }

    private void costruisciSchermata() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(SFONDO);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(28), dp(18), dp(24));
        sv.addView(col);

        TextView titolo = testo(26, Color.WHITE, true);
        titolo.setText("Advisor MNQ");
        col.addView(titolo);
        TextView sotto = testo(13, 0xFF8FA3BF, false);
        sotto.setText("Adaptive Trend ibrido - dip-buy delle 21:50");
        col.addView(sotto);
        tOra = testo(14, 0xFFB8C7DC, false);
        tOra.setPadding(0, dp(10), 0, dp(10));
        col.addView(tOra);

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(22), dp(20), dp(22));
        card.setBackground(sfondo(GRIGIO));
        tAzione = testo(30, Color.WHITE, true);
        tAzione.setGravity(Gravity.CENTER);
        tMotivo = testo(15, 0xFFEAF1FA, false);
        tMotivo.setGravity(Gravity.CENTER);
        tMotivo.setPadding(0, dp(8), 0, 0);
        card.addView(tAzione);
        card.addView(tMotivo);
        col.addView(card);

        tAvvisi = testo(14, 0xFFFF8A80, true);
        tAvvisi.setPadding(dp(4), dp(12), dp(4), 0);
        col.addView(tAvvisi);

        LinearLayout r1 = new LinearLayout(this);
        r1.setPadding(0, dp(14), 0, 0);
        r1.addView(bottone("Aggiorna", v -> aggiorna()));
        bEseguito = bottone("Eseguito", v -> eseguito());
        r1.addView(bEseguito);
        col.addView(r1);
        LinearLayout r2 = new LinearLayout(this);
        r2.addView(bottone("Impostazioni", v -> impostazioni()));
        r2.addView(bottone("Storico", v -> storico()));
        col.addView(r2);

        tDettagli = testo(14, 0xFFC9D6E8, false);
        tDettagli.setTypeface(Typeface.MONOSPACE);
        tDettagli.setPadding(dp(14), dp(14), dp(14), dp(14));
        tDettagli.setBackground(sfondo(0xFF16263C));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(14), 0, 0);
        tDettagli.setLayoutParams(lp);
        col.addView(tDettagli);

        setContentView(sv);
    }

    private void mostra(String azione, String motivo, int colore) {
        tAzione.setText(azione);
        tMotivo.setText(motivo);
        card.setBackground(sfondo(colore));
    }

    // ---------------------------------------------------------------- calcolo

    private static ZonedDateTime chiusuraUsa(LocalDate g) {
        return ZonedDateTime.of(g, LocalTime.of(16, 0), Dati.NY).withZoneSameInstant(ZoneId.systemDefault());
    }

    private void aggiorna() {
        mostra("...", "Scarico i dati da Yahoo", GRIGIO);
        tAvvisi.setText("");
        bEseguito.setEnabled(false);
        new Thread(() -> {
            try {
                Dati.Serie ndx = Dati.scarica("^NDX", "5y");
                Dati.Serie fx = Dati.scarica("EURUSD=X", "5d");
                runOnUiThread(() -> calcola(ndx, fx));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    mostra("ERRORE DATI", e.getMessage() + "\nRiprova fra un minuto.", ROSSO);
                    tDettagli.setText("");
                });
            }
        }).start();
    }

    private void calcola(Dati.Serie ndx, Dati.Serie fx) {
        List<String> avvisi = new ArrayList<>();
        ZonedDateTime adesso = ZonedDateTime.now(ZoneId.systemDefault());
        LocalDate oggiNy = adesso.withZoneSameInstant(Dati.NY).toLocalDate();
        int n = ndx.chiusure.size();
        double[] px = new double[n];
        for (int i = 0; i < n; i++) px[i] = ndx.chiusure.get(i);
        LocalDate ultimo = ndx.date.get(n - 1);
        if (ultimo.equals(oggiNy)) {
            if (!Double.isNaN(ndx.prezzoAdesso)) px[n - 1] = ndx.prezzoAdesso;
        } else {
            avvisi.add("L'ultimo dato del NDX e' del " + ultimo + ": oggi la borsa USA e' chiusa o Yahoo non ha ancora il dato.");
        }

        ZonedDateTime chiusura = chiusuraUsa(oggiNy);
        long min = Duration.between(adesso, chiusura).toMinutes();
        DateTimeFormatter hm = DateTimeFormatter.ofPattern("HH:mm");
        boolean feriale = oggiNy.getDayOfWeek() != DayOfWeek.SATURDAY && oggiNy.getDayOfWeek() != DayOfWeek.SUNDAY;
        tOra.setText(feriale ? ("Chiusura USA oggi alle " + chiusura.format(hm) + (min > 0 ? "  (fra " + min + " min)" : "  (gia' chiusa)"))
                : "Oggi la borsa USA e' chiusa");
        if (feriale && min > 30) avvisi.add("Mancano " + min + " minuti alla chiusura: il prezzo di adesso non e' ancora una buona stima.");

        Strategia s = new Strategia(px);
        int i = n - 1;
        int oggi = s.stato[i], ieri = s.stato[i - 1];
        double peso = s.pesoDip(i);
        double eurusd = fx.chiusure.isEmpty() ? 1.08 : fx.chiusure.get(fx.chiusure.size() - 1);
        double nav = Double.parseDouble(pref.getString("nav", "50000"));
        double leva = Double.parseDouble(pref.getString("leva", "1.0"));
        int max = Integer.parseInt(pref.getString("max", "4"));
        int posseduti = pref.getInt("posseduti", 0);

        int calcolati = peso > 0 ? (int) Math.round(DIP_LEVA * leva * peso * nav * eurusd / (px[i] * 2)) : 0;
        bersaglio = Math.min(max, calcolati);
        if (calcolati > max) avvisi.add("Il calcolo dice " + calcolati + " contratti ma il tetto e' " + max + ": controlla NAV e prezzo, o alza il tetto.");
        possedutiCalcolo = posseduti;
        contratto = nomeContratto(oggiNy);
        int diff = bersaglio - posseduti;

        String motivo;
        if (oggi == 2 && ieri != 2) motivo = String.format(Locale.ITALY, "Entra nel dip-buy: RSI %.1f sotto %d, SMA200 in salita", s.rsi[i], (int) Strategia.RSI_SOGLIA);
        else if (oggi == 2) motivo = "Dip-buy in corso";
        else if (ieri == 2 && oggi == 1) motivo = "Il trend si e' acceso: chiudi l'MNQ, domani alle 17:20 passi su QQQ3";
        else if (ieri == 2) motivo = "STOP: il NDX e' sotto l'ingresso di oltre il " + (int) (Strategia.STOP * 100) + "%";
        else if (oggi == 1) motivo = "Trend acceso: la posizione e' su QQQ3, niente MNQ";
        else motivo = "Trend spento, nessun dip-buy: liquidita'";
        if (oggi == 2 && s.dim[i] == 0) motivo += " - ma volatilita' di crisi: peso zero";
        if (oggi == 2) motivo += String.format(Locale.ITALY, "\nStop se il NDX chiude sotto %,.0f", s.ingresso[i] * (1 - Strategia.STOP));

        if (diff > 0) mostra("COMPRA " + diff + " " + contratto, motivo, VERDE);
        else if (diff < 0) mostra("VENDI " + (-diff) + " " + contratto, motivo, ROSSO);
        else if (posseduti > 0) mostra("TIENI " + posseduti + " MNQ", motivo, BLU);
        else mostra("NESSUN ORDINE", motivo, GRIGIO);
        bEseguito.setEnabled(diff != 0);

        String[] nomi = {"spento", "trend (QQQ3)", "dip-buy"};
        StringBuilder d = new StringBuilder();
        d.append(String.format(Locale.ITALY, "NDX          %,.2f%n", px[i]));
        d.append(String.format(Locale.ITALY, "SMA200       %,.0f  (%+.1f%%)%n", s.sma[i], (px[i] / s.sma[i] - 1) * 100));
        d.append(String.format(Locale.ITALY, "Rend. 100 g  %+.1f%%%n", s.roc[i] * 100));
        d.append(String.format(Locale.ITALY, "RSI 10       %.1f%n", s.rsi[i]));
        d.append(String.format(Locale.ITALY, "Vol 10/20/200 %.0f%% / %.0f%% / %.0f%%%n", s.vol10[i] * 100, s.vol20[i] * 100, s.vol200[i] * 100));
        d.append(String.format(Locale.ITALY, "Dimensione   %s%n", s.dim[i] == 1 ? "1 (piena)" : s.dim[i] == 0.5 ? "0,5 (meta')" : "0 (crisi)"));
        d.append("Stato        ieri ").append(nomi[ieri]).append(" -> oggi ").append(nomi[oggi]).append('\n');
        d.append(String.format(Locale.ITALY, "Contratti    hai %d, bersaglio %d (tetto %d)%n", posseduti, bersaglio, max));
        d.append(String.format(Locale.ITALY, "NAV          %,.0f EUR  (EUR/USD %.4f, leva %.2f)", nav, eurusd, leva));
        tDettagli.setText(d.toString());
        tAvvisi.setText(String.join("\n", avvisi));

        riepilogo = String.format(Locale.US, "%s,%s,%.2f,%.1f,%s,%.1f,%d,%d", adesso.toLocalDate(), adesso.format(hm), px[i], s.rsi[i],
                nomi[oggi], s.dim[i], bersaglio, posseduti);
        String chiave = adesso.toLocalDate() + "|" + oggi + "|" + bersaglio + "|" + posseduti;
        if (!chiave.equals(pref.getString("ultimo_segnale", ""))) {        // una riga per segnale diverso, non a ogni aggiornamento
            pref.edit().putString("ultimo_segnale", chiave).apply();
            registra(riepilogo + "," + posseduti + "," + contratto + ",segnale," + motivo.replace(",", ";").replace("\n", " "));
        }
    }

    /** Scadenza trimestrale (terzo venerdi' di mar/giu/set/dic); quella dopo se mancano meno di GIORNI_ROLL giorni. */
    private static String nomeContratto(LocalDate oggi) {
        String[] mesi = {"MAR", "JUN", "SEP", "DEC"};
        String[] lettere = {"H", "M", "U", "Z"};
        LocalDate g = oggi;
        for (int k = 0; k < 8; k++) {
            int m = ((g.getMonthValue() - 1) / 3 + 1) * 3;
            LocalDate quindici = LocalDate.of(g.getYear(), m, 15);
            int spost = (DayOfWeek.FRIDAY.getValue() - quindici.getDayOfWeek().getValue() + 7) % 7;
            LocalDate scad = quindici.plusDays(spost);
            if (Duration.between(oggi.atStartOfDay(), scad.atStartOfDay()).toDays() >= GIORNI_ROLL) {
                int q = m / 3 - 1, a = scad.getYear() % 100;
                return "MNQ " + mesi[q] + String.format(Locale.US, "%02d", a) + " (MNQ" + lettere[q] + (a % 10) + ")";
            }
            g = LocalDate.of(g.getYear(), m, 1).plusMonths(1);
        }
        return "MNQ";
    }

    // ---------------------------------------------------------------- azioni

    private void eseguito() {
        if (bersaglio < 0) return;
        new AlertDialog.Builder(this)
                .setTitle("Ordine eseguito?")
                .setMessage("Confermi di avere ora " + bersaglio + " MNQ?")
                .setPositiveButton("Si'", (d, w) -> {
                    pref.edit().putInt("posseduti", bersaglio).apply();
                    registra(riepilogo + "," + bersaglio + "," + contratto + ",ESEGUITO,da " + possedutiCalcolo + " a " + bersaglio);
                    aggiorna();
                })
                .setNegativeButton("No", null)
                .show();
    }

    private EditText campo(LinearLayout l, String etichetta, String valore, boolean decimale) {
        TextView t = new TextView(this);
        t.setText(etichetta);
        l.addView(t);
        EditText e = new EditText(this);
        e.setText(valore);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | (decimale ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        l.addView(e);
        return e;
    }

    private void impostazioni() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(10), dp(20), 0);
        EditText eNav = campo(l, "NAV del conto (EUR)", pref.getString("nav", "50000"), true);
        EditText eLeva = campo(l, "Leva (1.0 = come testato)", pref.getString("leva", "1.0"), true);
        EditText eMax = campo(l, "Tetto contratti MNQ", pref.getString("max", "4"), false);
        EditText ePos = campo(l, "MNQ che hai adesso", String.valueOf(pref.getInt("posseduti", 0)), false);
        CheckBox cProm = new CheckBox(this);
        cProm.setText("Promemoria " + Promemoria.MINUTI_PRIMA + " minuti prima della chiusura USA");
        cProm.setChecked(pref.getBoolean("promemoria", true));
        l.addView(cProm);
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        new AlertDialog.Builder(this)
                .setTitle("Impostazioni")
                .setView(sv)
                .setPositiveButton("Salva", (d, w) -> {
                    try {
                        double nav = Double.parseDouble(eNav.getText().toString().replace(',', '.'));
                        double leva = Double.parseDouble(eLeva.getText().toString().replace(',', '.'));
                        int max = Integer.parseInt(eMax.getText().toString());
                        int pos = Integer.parseInt(ePos.getText().toString());
                        pref.edit().putString("nav", String.valueOf(nav)).putString("leva", String.valueOf(leva))
                                .putString("max", String.valueOf(max)).putInt("posseduti", pos)
                                .putBoolean("promemoria", cProm.isChecked()).apply();
                        if (cProm.isChecked()) Promemoria.programma(this); else Promemoria.cancella(this);
                        aggiorna();
                    } catch (Exception e) {
                        tAvvisi.setText("Valore non valido: impostazioni non salvate.");
                    }
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private void registra(String riga) {
        try {
            File f = new File(getFilesDir(), FILE_REGISTRO);
            boolean nuovo = !f.exists();
            try (FileWriter w = new FileWriter(f, true)) {
                if (nuovo) w.write("data,ora,ndx,rsi,stato,dimensione,bersaglio,prima,dopo,contratto,tipo,nota\n");
                w.write(riga + "\n");
            }
        } catch (Exception ignorata) {
            // registro non scrivibile: non blocca l'app
        }
    }

    private void storico() {
        String contenuto;
        try {
            File f = new File(getFilesDir(), FILE_REGISTRO);
            List<String> righe = f.exists() ? Files.readAllLines(f.toPath()) : new ArrayList<>();
            contenuto = String.join("\n", righe);
            List<String> ultime = new ArrayList<>(righe.size() > 1 ? righe.subList(1, righe.size()) : new ArrayList<>());
            Collections.reverse(ultime);
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < Math.min(60, ultime.size()); k++) sb.append(ultime.get(k)).append("\n\n");
            TextView t = testo(12, 0xFFE6EDF5, false);
            t.setTypeface(Typeface.MONOSPACE);
            t.setPadding(dp(16), dp(10), dp(16), dp(10));
            t.setText(sb.length() == 0 ? "Ancora vuoto." : sb.toString());
            t.setTextIsSelectable(true);
            ScrollView sv = new ScrollView(this);
            sv.addView(t);
            final String tutto = contenuto;
            new AlertDialog.Builder(this)
                    .setTitle("Storico (dal piu' recente)")
                    .setView(sv)
                    .setPositiveButton("Chiudi", null)
                    .setNeutralButton("Condividi CSV", (d, w) -> {
                        Intent in = new Intent(Intent.ACTION_SEND);
                        in.setType("text/plain");
                        in.putExtra(Intent.EXTRA_SUBJECT, "Registro Advisor MNQ");
                        in.putExtra(Intent.EXTRA_TEXT, tutto);
                        startActivity(Intent.createChooser(in, "Condividi registro"));
                    })
                    .show();
        } catch (Exception e) {
            tAvvisi.setText("Registro non leggibile: " + e.getMessage());
        }
    }
}
