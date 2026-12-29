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
    private static final String FILE_NAV = "nav.csv";
    private static final double DIP_LEVA = 3.0;      // 3 = come QQQ3 a peso pieno
    private static final int GIORNI_ROLL = 8;        // scadenza MNQ successiva quando mancano meno di questi giorni
    private static final double BANDA_MORTA = 0.125;  // ribilancio mensile QQQ3: vende solo oltre bersaglio + 0,125
    private static final double DIF_MIN_CASH = 1000;  // liquidita' lasciata sul conto quando si compra il difensivo
    private static final double IBS_SOGLIA = 0.2;

    private static final int VERDE = 0xFF1E8E5A, ROSSO = 0xFFC0392B, GRIGIO = 0xFF3A4556, BLU = 0xFF2563A8, SFONDO = 0xFF0F1B2D;
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private SharedPreferences pref;
    private TextView tOra, tAvvisi, tDettagli;
    private Scheda sQ, sM;

    // ultimo calcolo
    private int bersQuote = -1, bersMnq = -1, primaQuote, primaMnq;
    private boolean difDopo, difPrima;   // difensivo posseduto prima / dopo l'operazione delle 17:20
    private int oroPrima, trePrima, oroDopo, treDopo;   // quote di oro ETC e Treasury prima / dopo
    private String contratto = "", base = "";
    private String notaIbkr = "";   // riga di stato della lettura del conto da IBKR

    /** Una scheda colorata con titolo, azione, motivo e pulsante Eseguito. */
    private final class Scheda {
        LinearLayout box;
        TextView titolo, azione, motivo;
        Button eseguito;

        Scheda(LinearLayout col, String t, View.OnClickListener l) {
            box = new LinearLayout(MainActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(18), dp(14), dp(18), dp(16));
            box.setBackground(sfondo(GRIGIO));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(12), 0, 0);
            box.setLayoutParams(lp);
            titolo = testo(13, 0xFFDCE6F2, true);
            titolo.setText(t);
            azione = testo(26, Color.WHITE, true);
            azione.setGravity(Gravity.CENTER);
            azione.setPadding(0, dp(6), 0, 0);
            motivo = testo(14, 0xFFEAF1FA, false);
            motivo.setGravity(Gravity.CENTER);
            motivo.setPadding(0, dp(6), 0, dp(8));
            eseguito = new Button(MainActivity.this);
            eseguito.setText("Eseguito");
            eseguito.setAllCaps(false);
            eseguito.setTextColor(Color.WHITE);
            eseguito.setBackground(sfondo(0x33FFFFFF));
            eseguito.setOnClickListener(l);
            box.addView(titolo);
            box.addView(azione);
            box.addView(motivo);
            box.addView(eseguito);
            col.addView(box);
        }

        void mostra(String a, String m, int colore, boolean bottone) {
            azione.setText(a);
            motivo.setText(m);
            box.setBackground(sfondo(colore));
            eseguito.setVisibility(bottone ? View.VISIBLE : View.GONE);
        }
    }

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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), 1f);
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
        titolo.setText("Adaptive Advisor");
        col.addView(titolo);
        TextView sotto = testo(13, 0xFF8FA3BF, false);
        sotto.setText("Adaptive ibrido + difensivo + IBS - 17:20 QQQ3, 21:50 MNQ");
        col.addView(sotto);
        tOra = testo(14, 0xFFB8C7DC, false);
        tOra.setPadding(0, dp(10), 0, 0);
        col.addView(tOra);

        sQ = new Scheda(col, "17:20  -  QQQ3 / difensivo", v -> eseguitoQqq3());
        sM = new Scheda(col, "21:50  -  MNQ (dip-buy / IBS)", v -> eseguitoMnq());

        tAvvisi = testo(14, 0xFFFF8A80, true);
        tAvvisi.setPadding(dp(4), dp(12), dp(4), 0);
        col.addView(tAvvisi);

        LinearLayout r1 = new LinearLayout(this);
        r1.setPadding(0, dp(10), 0, 0);
        r1.addView(bottone("Aggiorna", v -> aggiorna()));
        r1.addView(bottone("Versamento", v -> versamento()));
        col.addView(r1);
        LinearLayout r2 = new LinearLayout(this);
        r2.addView(bottone("Impostazioni", v -> impostazioni()));
        r2.addView(bottone("Storico", v -> storico()));
        r2.addView(bottone("NAV", v -> mostraNav()));
        col.addView(r2);

        tDettagli = testo(13, 0xFFC9D6E8, false);
        tDettagli.setTypeface(Typeface.MONOSPACE);
        tDettagli.setPadding(dp(14), dp(14), dp(14), dp(14));
        tDettagli.setBackground(sfondo(0xFF16263C));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(12), 0, 0);
        tDettagli.setLayoutParams(lp);
        col.addView(tDettagli);

        setContentView(sv);
    }

    // ---------------------------------------------------------------- calcolo

    private void aggiorna() {
        sQ.mostra("...", "Scarico i dati da Yahoo", GRIGIO, false);
        sM.mostra("...", "", GRIGIO, false);
        tAvvisi.setText("");
        new Thread(() -> {
            leggiIbkr();
            try {
                Dati.Serie ndx = Dati.scarica("^NDX", "5y");
                Dati.Serie fx = null, q3 = null;
                try { fx = Dati.scarica("EURUSD=X", "5d"); } catch (Exception ignorata) { }
                Dati.Serie qqq = null;
                try { q3 = Dati.scarica("QQQ3.MI", "5d"); } catch (Exception ignorata) { }
                try { qqq = Dati.scarica("QQQ", "5d"); } catch (Exception ignorata) { }
                Dati.Serie oro = null, tre = null;
                try { oro = Dati.scarica(pref.getString("tk_oro", "SGLD.MI"), "5d"); } catch (Exception ignorata) { }
                try { tre = Dati.scarica(pref.getString("tk_tre", "US7.MI"), "5d"); } catch (Exception ignorata) { }
                final Dati.Serie f = fx, q = q3, b = qqq, go = oro, tt = tre;
                runOnUiThread(() -> calcola(ndx, f, q, b, go, tt));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    sQ.mostra("ERRORE DATI", e.getMessage() + "\nRiprova fra un minuto.", ROSSO, false);
                    sM.mostra("ERRORE DATI", "", ROSSO, false);
                    tDettagli.setText("");
                });
            }
        }).start();
    }

    private boolean flexAttivo() {
        return !pref.getString("flex_token", "").trim().isEmpty() && !pref.getString("flex_q_activity", "").trim().isEmpty();
    }

    /** Legge NAV e posizioni dal conto con il Flex Web Service (sola lettura). Al massimo una volta ogni 3 minuti. */
    private void leggiIbkr() {
        if (!flexAttivo()) { notaIbkr = ""; return; }
        long ora = System.currentTimeMillis();
        if (ora - pref.getLong("flex_ora", 0) < 3 * 60 * 1000) return;
        try {
            Ibkr.Conto c = Ibkr.leggi(pref.getString("flex_token", "").trim(), pref.getString("flex_q_activity", ""),
                    pref.getString("flex_q_trade", ""), pref.getString("tk_oro", "SGLD.MI"), pref.getString("tk_tre", "US7.MI"),
                    pref.getString("isin_oro", "IE00B579F325"), pref.getString("isin_tre", "LU1407887915"));
            SharedPreferences.Editor e = pref.edit().putLong("flex_ora", ora)
                    .putInt("quote", (int) Math.round(c.qqq3)).putInt("posseduti", (int) Math.round(c.mnq))
                    .putInt("quote_oro", (int) Math.round(c.oro)).putInt("quote_tre", (int) Math.round(c.tre))
                    .putBoolean("difensivo", Math.round(c.oro) + Math.round(c.tre) > 0);
            double nav = c.nav;
            if (!Double.isNaN(nav)) {
                // versamento registrato nell'app dopo la data del report: IBKR non lo vede ancora
                String vd = pref.getString("vers_data", "");
                if (!vd.isEmpty() && c.alGiorno != null && LocalDate.parse(vd).isAfter(c.alGiorno))
                    nav += Double.parseDouble(pref.getString("vers_importo", "0"));
                e.putString("nav", String.valueOf(nav));
            }
            // NAV giornalieri nuovi nello storico del NAV (con i depositi del giorno)
            LocalDate ultimoImport = LocalDate.parse(pref.getString("flex_ultimo_giorno", "1900-01-01"));
            for (java.util.Map.Entry<LocalDate, Double> g : c.navGiorni.entrySet()) {
                if (!g.getKey().isAfter(ultimoImport)) continue;
                registraNav(g.getKey(), "22:00", g.getValue(), c.versamenti.getOrDefault(g.getKey(), 0.0), "IBKR");
                ultimoImport = g.getKey();
            }
            e.putString("flex_ultimo_giorno", ultimoImport.toString()).apply();
            notaIbkr = "IBKR: posizioni al " + c.alGiorno + (c.operazioniOggi > 0 ? " + " + c.operazioniOggi + " operazioni recenti" : "")
                    + (Double.isNaN(c.nav) ? "" : String.format(Locale.ITALY, ", NAV %,.0f EUR", c.nav));
            if (!c.note.isEmpty()) notaIbkr += "\n" + String.join("\n", c.note);
        } catch (Exception ex) {
            notaIbkr = "IBKR non letto (" + ex.getMessage() + "): uso NAV e quantita' salvati nell'app.";
        }
    }

    private static double ultimo(Dati.Serie s) {
        if (s == null || s.chiusure.isEmpty()) return Double.NaN;
        return Double.isNaN(s.prezzoAdesso) ? s.chiusure.get(s.chiusure.size() - 1) : s.prezzoAdesso;
    }

    private void calcola(Dati.Serie ndx, Dati.Serie fx, Dati.Serie q3, Dati.Serie qqq, Dati.Serie oro, Dati.Serie tre) {
        List<String> avvisi = new ArrayList<>();
        ZonedDateTime adesso = ZonedDateTime.now(ZoneId.systemDefault());
        LocalDate oggiNy = adesso.withZoneSameInstant(Dati.NY).toLocalDate();
        LocalDate oggiIt = adesso.withZoneSameInstant(Promemoria.ROMA).toLocalDate();
        int n = ndx.chiusure.size();
        double[] px = new double[n];
        for (int i = 0; i < n; i++) px[i] = ndx.chiusure.get(i);
        if (ndx.date.get(n - 1).equals(oggiNy)) {
            if (!Double.isNaN(ndx.prezzoAdesso)) px[n - 1] = ndx.prezzoAdesso;
        } else {
            avvisi.add("L'ultimo dato del NDX e' del " + ndx.date.get(n - 1) + ": oggi la borsa USA e' chiusa o Yahoo non ha ancora il dato.");
        }
        ZonedDateTime chiusuraUsa = ZonedDateTime.of(oggiNy, LocalTime.of(16, 0), Dati.NY).withZoneSameInstant(ZoneId.systemDefault());
        long minUsa = Duration.between(adesso, chiusuraUsa).toMinutes();
        boolean feriale = oggiNy.getDayOfWeek() != DayOfWeek.SATURDAY && oggiNy.getDayOfWeek() != DayOfWeek.SUNDAY;
        tOra.setText(feriale ? "Chiusura Milano 17:30  |  Chiusura USA " + chiusuraUsa.format(HM) + (minUsa > 0 ? " (fra " + minUsa + " min)" : " (chiusa)")
                : "Oggi la borsa USA e' chiusa");

        Strategia s = new Strategia(px);
        int i = n - 1;
        double nav = Double.parseDouble(pref.getString("nav", "50000"));
        double leva = Double.parseDouble(pref.getString("leva", "1.0"));
        int max = Integer.parseInt(pref.getString("max", "4"));
        String oggiStr = oggiIt.toString();
        boolean ePac = oggiStr.equals(pref.getString("vers_data", "")) && !oggiStr.equals(pref.getString("vers_fatto", ""));
        double pacImporto = Double.parseDouble(pref.getString("vers_importo", "0"));
        boolean difOn = pref.getBoolean("dif_on", true), ibsOn = pref.getBoolean("ibs_on", true);
        double ibsLeva = Double.parseDouble(pref.getString("ibs_leva", "1.0"));
        difPrima = pref.getBoolean("difensivo", false);
        difDopo = difPrima;
        oroPrima = pref.getInt("quote_oro", 0); trePrima = pref.getInt("quote_tre", 0);
        oroDopo = oroPrima; treDopo = trePrima;
        String tkOro = pref.getString("tk_oro", "SGLD.MI").replace(".MI", ""), tkTre = pref.getString("tk_tre", "US7.MI").replace(".MI", "");
        double pOro = ultimo(oro), pTre = ultimo(tre);
        boolean prezziDif = !Double.isNaN(pOro) && pOro > 0 && !Double.isNaN(pTre) && pTre > 0;
        primaMnq = pref.getInt("posseduti", 0);
        primaQuote = pref.getInt("quote", 0);
        double eurusd = ultimo(fx);
        if (Double.isNaN(eurusd)) { eurusd = 1.08; avvisi.add("Cambio EUR/USD non disponibile: uso 1,08."); }
        double pQ3 = ultimo(q3);
        String[] nomi = {"spento", "trend (QQQ3)", "dip-buy"};

        // ---------- QQQ3 (17:20): peso = leva x dimensione se il trend e' acceso ----------
        double wOggi = s.stato[i] == 1 ? leva * s.dim[i] : 0.0;
        double wIeri = s.stato[i - 1] == 1 ? leva * s.dim[i - 1] : 0.0;
        String motQ;
        if (wOggi != wIeri) motQ = String.format(Locale.ITALY, "Peso cambiato: %.2f -> %.2f", wIeri, wOggi);
        else if (wOggi > 0 && ePac) motQ = String.format(Locale.ITALY, "Versamento di oggi (%,.0f EUR): ribilancio al peso %.2f", pacImporto, wOggi);
        else motQ = String.format(Locale.ITALY, "Peso invariato (%.2f)", wOggi);
        if (s.stato[i] == 1 && s.dim[i] == 0) motQ += " - volatilita' di crisi";
        if (s.stato[i] != 1) motQ += "\nTrend spento: niente QQQ3";
        bersQuote = 0;
        double metaDif = Math.max(0, nav - DIF_MIN_CASH) / 2;
        if (Double.isNaN(pQ3) || pQ3 <= 0) {
            bersQuote = -1;
            avvisi.add("Prezzo QQQ3 non disponibile: le quote vanno calcolate a mano (peso x NAV / prezzo).");
        }
        if (wOggi > 0 && bersQuote != -1) {
            int ideale = (int) Math.floor(wOggi * nav / pQ3);
            double levaAtt = primaQuote * pQ3 / nav;
            if (wOggi != wIeri || difPrima) bersQuote = ideale;
            else if (primaQuote == 0) { bersQuote = ideale; motQ += "\nNon hai QQQ3 ma il trend e' acceso: ingresso"; }
            else if (ePac && (levaAtt < wOggi || levaAtt > wOggi + BANDA_MORTA)) bersQuote = ideale;
            else bersQuote = primaQuote;
            difDopo = false; oroDopo = 0; treDopo = 0;
            int d = bersQuote - primaQuote;
            String pre = difPrima ? "VENDI " + oroPrima + " " + tkOro + " + " + trePrima + " " + tkTre + "\n" : "";
            if (difPrima) motQ += "\nPrima vendi tutto l'oro e i Treasury, poi compra QQQ3";
            if (d > 0) sQ.mostra(pre + "COMPRA " + d + " QQQ3", motQ, VERDE, true);
            else if (d < 0) sQ.mostra(pre + "VENDI " + (-d) + " QQQ3", motQ, ROSSO, true);
            else if (difPrima) sQ.mostra("VENDI " + oroPrima + " " + tkOro + "\n+ " + trePrima + " " + tkTre, motQ, ROSSO, true);
            else sQ.mostra("TIENI " + primaQuote + " QQQ3", motQ, BLU, false);
        } else if (wOggi > 0) {
            sQ.mostra(String.format(Locale.ITALY, "PESO QQQ3 %.0f%% DEL NAV", wOggi * 100), motQ + (difPrima ? "\nPrima vendi oro e Treasury" : ""), BLU, false);
        } else {
            // in liquidita': si esce da QQQ3 e (se attivo) si tiene il difensivo 50% oro ETC + 50% Treasury
            bersQuote = 0;
            difDopo = difOn;
            int qOro = prezziDif ? (int) Math.floor(metaDif / pOro) : 0, qTre = prezziDif ? (int) Math.floor(metaDif / pTre) : 0;
            String compra = prezziDif ? "COMPRA " + qOro + " " + tkOro + "\n+ " + qTre + " " + tkTre : "COMPRA DIFENSIVO";
            String dett = prezziDif ? String.format(Locale.ITALY, "%s %,.2f EUR, %s %,.2f EUR (circa %,.0f EUR ciascuno)", tkOro, pOro, tkTre, pTre, metaDif)
                    : String.format(Locale.ITALY, "Prezzi non disponibili: %,.0f EUR in %s + %,.0f EUR in %s", metaDif, tkOro, metaDif, tkTre);
            if (primaQuote > 0) {
                if (difOn && !difPrima) { oroDopo = qOro; treDopo = qTre; }
                sQ.mostra("VENDI " + primaQuote + " QQQ3" + (difOn && !difPrima ? "\n" + compra : ""),
                        motQ + (difOn && !difPrima ? "\nCon il ricavato. " + dett : ""), ROSSO, true);
            } else if (difOn && !difPrima) {
                oroDopo = qOro; treDopo = qTre;
                sQ.mostra(compra, motQ + "\n" + dett, VERDE, true);
            } else if (difOn && ePac && prezziDif) {
                int pOroQ = (int) Math.floor(pacImporto / 2 / pOro), pTreQ = (int) Math.floor(pacImporto / 2 / pTre);
                oroDopo = oroPrima + pOroQ; treDopo = trePrima + pTreQ;
                sQ.mostra("VERSAMENTO: COMPRA " + pOroQ + " " + tkOro + "\n+ " + pTreQ + " " + tkTre, motQ + String.format(Locale.ITALY, "\nMeta' del versamento (%,.0f EUR) in ciascuno", pacImporto), VERDE, true);
            } else if (difOn) {
                sQ.mostra("TIENI " + oroPrima + " " + tkOro + "\n+ " + trePrima + " " + tkTre, motQ, BLU, false);
            } else if (difPrima) {
                difDopo = false; oroDopo = 0; treDopo = 0;
                sQ.mostra("VENDI " + oroPrima + " " + tkOro + "\n+ " + trePrima + " " + tkTre, motQ + "\nDifensivo disattivato nelle impostazioni", ROSSO, true);
            } else {
                sQ.mostra("LIQUIDITA'", motQ, GRIGIO, false);
            }
        }

        // ---------- MNQ (21:50): dip-buy ----------
        if (feriale && minUsa > 30) avvisi.add("Per l'MNQ mancano " + minUsa + " minuti alla chiusura USA: il segnale delle 21:50 puo' ancora cambiare.");
        double peso = s.pesoDip(i);
        int calcolati = peso > 0 ? (int) Math.round(DIP_LEVA * leva * peso * nav * eurusd / (px[i] * 2)) : 0;
        // IBS di QQQ (solo in liquidita' e senza dip-buy attivo): long MNQ per una seduta
        double ibs = Double.NaN;
        boolean ibsSegnale = false;
        if (qqq != null && !qqq.date.isEmpty() && qqq.date.get(qqq.date.size() - 1).equals(oggiNy)) {
            int k = qqq.date.size() - 1;
            double h = qqq.massimi.get(k), l = qqq.minimi.get(k), c = ultimo(qqq);
            if (!Double.isNaN(h) && !Double.isNaN(l) && h > l) ibs = (c - l) / (h - l);
        } else if (ibsOn && feriale) {
            avvisi.add("Barra di oggi di QQQ non disponibile: IBS non calcolabile.");
        }
        if (ibsOn && peso == 0 && wOggi == 0 && !Double.isNaN(ibs) && ibs < IBS_SOGLIA) {
            ibsSegnale = true;
            calcolati = (int) Math.round(ibsLeva * nav * eurusd / (px[i] * 2));
        }
        bersMnq = Math.min(max, calcolati);
        if (calcolati > max) avvisi.add("Il calcolo MNQ dice " + calcolati + " contratti ma il tetto e' " + max + ": controlla NAV e prezzo, o alza il tetto.");
        contratto = nomeContratto(oggiNy);
        int oggi = s.stato[i], ieri = s.stato[i - 1];
        String motM;
        if (oggi == 2 && ieri != 2) motM = String.format(Locale.ITALY, "Entra nel dip-buy: RSI %.1f sotto %d, SMA200 in salita", s.rsi[i], (int) Strategia.RSI_SOGLIA);
        else if (oggi == 2) motM = "Dip-buy in corso";
        else if (ieri == 2 && oggi == 1) motM = "Il trend si e' acceso: chiudi l'MNQ, domani alle 17:20 passi su QQQ3";
        else if (ieri == 2) motM = "STOP: il NDX e' sotto l'ingresso di oltre il " + (int) (Strategia.STOP * 100) + "%";
        else if (oggi == 1) motM = "Trend acceso: la posizione e' su QQQ3, niente MNQ";
        else motM = "Trend spento, nessun dip-buy: liquidita'";
        if (ibsSegnale) motM = String.format(Locale.ITALY, "IBS %.2f sotto %.2f: long MNQ per una seduta (se domani si ripete tieni, senza chiudere)", ibs, IBS_SOGLIA);
        else if (ibsOn && oggi == 0 && !Double.isNaN(ibs)) motM += String.format(Locale.ITALY, "\nIBS %.2f: nessun segnale", ibs);
        if (oggi == 2 && s.dim[i] == 0) motM += " - ma volatilita' di crisi: peso zero";
        if (oggi == 2) motM += String.format(Locale.ITALY, "\nStop se il NDX chiude sotto %,.0f", s.ingresso[i] * (1 - Strategia.STOP));
        int dm = bersMnq - primaMnq;
        // si decide solo vicino alla chiusura USA: prima e' un segnale provvisorio, dopo vale l'ordine gia' fatto
        boolean finestra = feriale && minUsa <= 20 && minUsa >= -5;
        if (dm != 0 && !finestra) {
            String quando = chiusuraUsa.minusMinutes(15).format(HM);
            String nota = minUsa < -5
                    ? "\nSeduta USA chiusa: vale l'ordine delle " + quando + ". Il prossimo si decide domani alle " + quando + "."
                    : "\nSegnale provvisorio: l'ordine si decide alle " + quando + ".";
            if (primaMnq > 0) sM.mostra("TIENI " + primaMnq + " MNQ", motM + nota + (dm < 0 ? " (ora direbbe: vendi " + (-dm) + ")" : " (ora direbbe: compra " + dm + ")"), BLU, false);
            else sM.mostra("NESSUN ORDINE", motM + nota + " (ora direbbe: compra " + dm + ")", GRIGIO, false);
        }
        else if (dm > 0) sM.mostra("COMPRA " + dm + " " + contratto, motM, VERDE, true);
        else if (dm < 0) sM.mostra("VENDI " + (-dm) + " " + contratto, motM, ROSSO, true);
        else if (primaMnq > 0) sM.mostra("TIENI " + primaMnq + " MNQ", motM, BLU, false);
        else sM.mostra("NESSUN ORDINE", motM, GRIGIO, false);

        // ---------- dettagli ----------
        StringBuilder d = new StringBuilder();
        d.append(String.format(Locale.ITALY, "NDX          %,.2f%n", px[i]));
        d.append(String.format(Locale.ITALY, "SMA200       %,.0f  (%+.1f%%)%n", s.sma[i], (px[i] / s.sma[i] - 1) * 100));
        d.append(String.format(Locale.ITALY, "Rend. 100 g  %+.1f%%%n", s.roc[i] * 100));
        d.append(String.format(Locale.ITALY, "RSI 10       %.1f%n", s.rsi[i]));
        d.append(String.format(Locale.ITALY, "Vol 10/20/200 %.0f%% / %.0f%% / %.0f%%%n", s.vol10[i] * 100, s.vol20[i] * 100, s.vol200[i] * 100));
        d.append(String.format(Locale.ITALY, "Dimensione   %s%n", s.dim[i] == 1 ? "1 (piena)" : s.dim[i] == 0.5 ? "0,5 (meta')" : "0 (crisi)"));
        d.append("Stato        ieri ").append(nomi[ieri]).append(" -> oggi ").append(nomi[oggi]).append('\n');
        d.append(String.format(Locale.ITALY, "IBS QQQ      %s%n", Double.isNaN(ibs) ? "n/d" : String.format(Locale.ITALY, "%.2f", ibs)));
        d.append(String.format(Locale.ITALY, "Difensivo    %s%n", difPrima ? oroPrima + " " + tkOro + " + " + trePrima + " " + tkTre : (difOn ? "non posseduto" : "disattivato")));
        d.append(String.format(Locale.ITALY, "QQQ3         %s EUR, hai %d quote%n", Double.isNaN(pQ3) ? "n/d" : String.format(Locale.ITALY, "%,.2f", pQ3), primaQuote));
        d.append(String.format(Locale.ITALY, "MNQ          hai %d, bersaglio %d (tetto %d)%n", primaMnq, bersMnq, max));
        d.append(String.format(Locale.ITALY, "NAV          %,.0f EUR  (EUR/USD %.4f, leva %.2f)", nav, eurusd, leva));
        if (!notaIbkr.isEmpty()) d.append("\n").append(notaIbkr);
        tDettagli.setText(d.toString());
        tAvvisi.setText(String.join("\n", avvisi));

        base = String.format(Locale.US, "%s,%s,%.2f,%.1f,%s,%.1f", adesso.toLocalDate(), adesso.format(HM), px[i], s.rsi[i], nomi[oggi], s.dim[i]);
        String chiave = adesso.toLocalDate() + "|" + oggi + "|" + bersQuote + "|" + bersMnq + "|" + primaQuote + "|" + primaMnq + "|" + difPrima + "|" + ibsSegnale;
        if (!chiave.equals(pref.getString("ultimo_segnale", ""))) {     // una riga per segnale diverso, non a ogni aggiornamento
            pref.edit().putString("ultimo_segnale", chiave).apply();
            registra(base + ",QQQ3," + primaQuote + "," + bersQuote + ",segnale," + motQ.replace(",", ";").replace("\n", " "));
            registra(base + "," + contratto + "," + primaMnq + "," + bersMnq + ",segnale," + motM.replace(",", ";").replace("\n", " "));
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

    /** Riquadro di conferma con il campo del NAV letto su IBKR (precompilato con quello attuale). */
    private EditText campoNav(LinearLayout l, String domanda) {
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(10), dp(20), 0);
        TextView q = new TextView(this);
        q.setText(domanda + "\n");
        l.addView(q);
        if (flexAttivo()) {
            TextView t = new TextView(this);
            t.setText("NAV e quantita' si aggiornano da IBKR.");
            l.addView(t);
            EditText e = new EditText(this);
            e.setText(pref.getString("nav", "50000"));
            return e;                                   // non aggiunto alla schermata
        }
        return campo(l, "NAV del conto adesso (EUR, valore netto di liquidazione su IBKR)", pref.getString("nav", "50000"), true);
    }

    /** Legge il NAV dal campo: se valido lo salva come NAV attuale e lo registra nello storico del NAV. */
    private void salvaNav(EditText e, String evento) {
        try {
            double nav = Double.parseDouble(e.getText().toString().replace(',', '.'));
            if (nav > 0) {
                pref.edit().putString("nav", String.valueOf(nav)).apply();
                registraNav(nav, 0, evento);
            }
        } catch (Exception ignorata) {
            tAvvisi.setText("NAV non valido: non registrato.");
        }
    }

    private void eseguitoQqq3() {
        if (bersQuote < 0) return;
        LinearLayout l = new LinearLayout(this);
        EditText eNav = campoNav(l, "Confermi di avere ora " + bersQuote + " QQQ3, " + oroDopo + " quote di oro e " + treDopo + " di Treasury?");
        if (flexAttivo()) eNav.setVisibility(View.GONE);
        new AlertDialog.Builder(this)
                .setTitle("Operazione delle 17:20 eseguita?")
                .setView(l)
                .setPositiveButton("Si'", (d, w) -> {
                    if (!flexAttivo()) salvaNav(eNav, "17:20");
                    pref.edit().putString("vers_fatto", pref.getString("vers_data", "")).putInt("quote", bersQuote).putBoolean("difensivo", difDopo && (oroDopo + treDopo) > 0)
                            .putInt("quote_oro", oroDopo).putInt("quote_tre", treDopo).apply();
                    registra(base + ",QQQ3," + primaQuote + "," + bersQuote + ",ESEGUITO,da " + primaQuote + " a " + bersQuote + " quote; oro " + oroDopo + " tre " + treDopo);
                    aggiorna();
                })
                .setNegativeButton("No", null)
                .show();
    }

    private void eseguitoMnq() {
        if (bersMnq < 0) return;
        LinearLayout l = new LinearLayout(this);
        EditText eNav = campoNav(l, "Confermi di avere ora " + bersMnq + " MNQ?");
        if (flexAttivo()) eNav.setVisibility(View.GONE);
        new AlertDialog.Builder(this)
                .setTitle("Ordine MNQ eseguito?")
                .setView(l)
                .setPositiveButton("Si'", (d, w) -> {
                    if (!flexAttivo()) salvaNav(eNav, "21:50");
                    pref.edit().putInt("posseduti", bersMnq).apply();
                    registra(base + "," + contratto + "," + primaMnq + "," + bersMnq + ",ESEGUITO,da " + primaMnq + " a " + bersMnq);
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

    private void versamento() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(10), dp(20), 0);
        EditText e = campo(l, "Quanto hai versato oggi sul conto (EUR)?", pref.getString("pac_importo", "1000"), true);
        new AlertDialog.Builder(this)
                .setTitle("Versamento di oggi")
                .setView(l)
                .setPositiveButton("Registra", (d, w) -> {
                    try {
                        double imp = Double.parseDouble(e.getText().toString().replace(',', '.'));
                        if (imp <= 0) return;
                        double nav = Double.parseDouble(pref.getString("nav", "50000")) + imp;
                        String oggi = ZonedDateTime.now(Promemoria.ROMA).toLocalDate().toString();
                        pref.edit().putString("nav", String.valueOf(nav)).putString("vers_data", oggi)
                                .putString("vers_importo", String.valueOf(imp)).remove("vers_fatto").apply();
                        if (!flexAttivo()) registraNav(nav, imp, "versamento");
                        registra(oggi + "," + ZonedDateTime.now().format(HM) + ",,,,,VERSAMENTO,,," + "ESEGUITO," + String.format(Locale.US, "%.2f EUR; NAV %.0f", imp, nav));
                        aggiorna();
                    } catch (Exception ex) {
                        tAvvisi.setText("Importo non valido.");
                    }
                })
                .setNegativeButton("Annulla", null)
                .show();
    }

    private EditText campoLibero(LinearLayout l, String etichetta, String valore) {
        TextView t = new TextView(this);
        t.setText(etichetta);
        l.addView(t);
        EditText e = new EditText(this);
        e.setText(valore);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setSingleLine(true);
        l.addView(e);
        return e;
    }

    private EditText campoTesto(LinearLayout l, String etichetta, String valore) {
        TextView t = new TextView(this);
        t.setText(etichetta);
        l.addView(t);
        EditText e = new EditText(this);
        e.setText(valore);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        l.addView(e);
        return e;
    }

    private void impostazioni() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(10), dp(20), 0);
        EditText eNav = campo(l, "NAV del conto (EUR)", pref.getString("nav", "50000"), true);
        EditText eLeva = campo(l, "Leva (1.0 = come testato; vale per QQQ3 e MNQ)", pref.getString("leva", "1.0"), true);
        EditText eQuote = campo(l, "Quote QQQ3 che hai adesso", String.valueOf(pref.getInt("quote", 0)), false);
        EditText ePos = campo(l, "MNQ che hai adesso", String.valueOf(pref.getInt("posseduti", 0)), false);
        EditText eMax = campo(l, "Tetto contratti MNQ", pref.getString("max", "4"), false);
        EditText ePacImp = campo(l, "Importo abituale del versamento (EUR)", pref.getString("pac_importo", "1000"), true);
        EditText eIbsLeva = campo(l, "Leva IBS (nozionale MNQ = leva x NAV; testato 1.0)", pref.getString("ibs_leva", "1.0"), true);
        CheckBox cDif = new CheckBox(this);
        cDif.setText("Difensivo in liquidita' (50% oro ETC + 50% Treasury 7-10a)");
        cDif.setChecked(pref.getBoolean("dif_on", true));
        l.addView(cDif);
        EditText eTkOro = campoTesto(l, "Codice oro ETC su Yahoo (Borsa Italiana = .MI)", pref.getString("tk_oro", "SGLD.MI"));
        EditText eTkTre = campoTesto(l, "Codice Treasury 7-10a su Yahoo", pref.getString("tk_tre", "US7.MI"));
        EditText eQOro = campo(l, "Quote di oro che hai adesso", String.valueOf(pref.getInt("quote_oro", 0)), false);
        EditText eQTre = campo(l, "Quote di Treasury che hai adesso", String.valueOf(pref.getInt("quote_tre", 0)), false);
        CheckBox cIbs = new CheckBox(this);
        cIbs.setText("IBS su MNQ in liquidita' (senza dip-buy attivo)");
        cIbs.setChecked(pref.getBoolean("ibs_on", true));
        l.addView(cIbs);
        TextView tIb = new TextView(this);
        tIb.setText("\nLETTURA DEL CONTO IBKR (Flex Web Service, sola lettura). Vuoti = tutto a mano.");
        l.addView(tIb);
        EditText eTok = campoLibero(l, "Token Flex Web Service", pref.getString("flex_token", ""));
        EditText eQa = campoLibero(l, "Query ID Activity (posizioni + NAV + depositi, ultimi 30 giorni)", pref.getString("flex_q_activity", ""));
        EditText eQt = campoLibero(l, "Query ID Trade Confirmation (operazioni di oggi, facoltativa)", pref.getString("flex_q_trade", ""));
        EditText eIsO = campoLibero(l, "ISIN oro ETC", pref.getString("isin_oro", "IE00B579F325"));
        EditText eIsT = campoLibero(l, "ISIN Treasury", pref.getString("isin_tre", "LU1407887915"));
        CheckBox cProm = new CheckBox(this);
        cProm.setText("Promemoria alle 17:15 e " + Promemoria.MINUTI_PRIMA + " minuti prima della chiusura USA");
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
                        boolean navCambiato = Math.abs(nav - Double.parseDouble(pref.getString("nav", "50000"))) > 0.5;
                        double leva = Double.parseDouble(eLeva.getText().toString().replace(',', '.'));
                        int quote = Integer.parseInt(eQuote.getText().toString());
                        int pos = Integer.parseInt(ePos.getText().toString());
                        int max = Integer.parseInt(eMax.getText().toString());
                        double pacImp = Double.parseDouble(ePacImp.getText().toString().replace(',', '.'));
                        double ibsLeva = Double.parseDouble(eIbsLeva.getText().toString().replace(',', '.'));
                        pref.edit().putString("nav", String.valueOf(nav)).putString("leva", String.valueOf(leva))
                                .putInt("quote", quote).putInt("posseduti", pos).putString("max", String.valueOf(max))
                                .putBoolean("promemoria", cProm.isChecked())
                                .putString("pac_importo", String.valueOf(pacImp)).putString("ibs_leva", String.valueOf(ibsLeva))
                                .putBoolean("dif_on", cDif.isChecked())
                                .putString("tk_oro", eTkOro.getText().toString().trim().toUpperCase())
                                .putString("tk_tre", eTkTre.getText().toString().trim().toUpperCase())
                                .putInt("quote_oro", Integer.parseInt(eQOro.getText().toString()))
                                .putInt("quote_tre", Integer.parseInt(eQTre.getText().toString()))
                                .putBoolean("difensivo", Integer.parseInt(eQOro.getText().toString()) + Integer.parseInt(eQTre.getText().toString()) > 0)
                                .putBoolean("ibs_on", cIbs.isChecked())
                                .putString("flex_token", eTok.getText().toString().trim())
                                .putString("flex_q_activity", eQa.getText().toString().trim())
                                .putString("flex_q_trade", eQt.getText().toString().trim())
                                .putString("isin_oro", eIsO.getText().toString().trim().toUpperCase())
                                .putString("isin_tre", eIsT.getText().toString().trim().toUpperCase())
                                .putLong("flex_ora", 0).apply();
                        if (navCambiato) registraNav(nav, 0, "manuale");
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
                if (nuovo) w.write("data,ora,ndx,rsi,stato,dimensione,strumento,prima,bersaglio,tipo,nota\n");
                w.write(riga + "\n");
            }
        } catch (Exception ignorata) {
            // registro non scrivibile: non blocca l'app
        }
    }

    private void registraNav(double nav, double versato, String evento) {
        ZonedDateTime ora = ZonedDateTime.now(Promemoria.ROMA);
        registraNav(ora.toLocalDate(), ora.format(HM), nav, versato, evento);
    }

    private void registraNav(LocalDate giorno, String hm, double nav, double versato, String evento) {
        try {
            File f = new File(getFilesDir(), FILE_NAV);
            boolean nuovo = !f.exists();
            try (FileWriter w = new FileWriter(f, true)) {
                if (nuovo) w.write("data,ora,nav,versato,evento\n");
                w.write(String.format(Locale.US, "%s,%s,%.2f,%.2f,%s%n", giorno, hm, nav, versato, evento));
            }
        } catch (Exception ignorata) {
            // file non scrivibile: non blocca l'app
        }
    }

    /** Scheda NAV: grafico del NAV, grafico del rendimento al netto dei versamenti, riepilogo e CSV. */
    private void mostraNav() {
        try {
            File f = new File(getFilesDir(), FILE_NAV);
            List<String> righe = f.exists() ? Files.readAllLines(f.toPath()) : new ArrayList<>();
            List<double[]> pt = new ArrayList<>();    // giorno, nav, versato
            for (int k = 1; k < righe.size(); k++) {
                String[] c = righe.get(k).split(",");
                if (c.length < 4) continue;
                try {
                    LocalTime t = LocalTime.parse(c[1]);
                    double g = LocalDate.parse(c[0]).toEpochDay() + t.toSecondOfDay() / 86400.0;
                    pt.add(new double[]{g, Double.parseDouble(c[2]), Double.parseDouble(c[3])});
                } catch (Exception ignorata) { }
            }
            pt.sort((a, b) -> Double.compare(a[0], b[0]));
            int n = pt.size();
            double[] x = new double[n], nav = new double[n], rend = new double[n];
            boolean[] vers = new boolean[n];
            double indice = 1, versTot = 0;
            for (int i = 0; i < n; i++) {
                x[i] = pt.get(i)[0];
                nav[i] = pt.get(i)[1];
                vers[i] = pt.get(i)[2] > 0;
                if (i > 0) {
                    versTot += pt.get(i)[2];
                    if (nav[i - 1] > 0) indice *= (nav[i] - pt.get(i)[2]) / nav[i - 1];   // il versamento non e' rendimento
                }
                rend[i] = (indice - 1) * 100;
            }

            LinearLayout l = new LinearLayout(this);
            l.setOrientation(LinearLayout.VERTICAL);
            l.setPadding(dp(12), dp(8), dp(12), dp(8));
            GraficoNav gNav = new GraficoNav(this);
            gNav.imposta("NAV (EUR)  -  punti gialli = versamenti", " EUR", false, x, nav, vers);
            l.addView(gNav);
            GraficoNav gRend = new GraficoNav(this);
            gRend.imposta("Rendimento al netto dei versamenti", "", true, x, rend, vers);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(10), 0, 0);
            gRend.setLayoutParams(lp);
            l.addView(gRend);

            TextView t = testo(13, 0xFFE6EDF5, false);
            t.setTypeface(Typeface.MONOSPACE);
            t.setPadding(dp(4), dp(12), dp(4), dp(4));
            StringBuilder sb = new StringBuilder();
            if (n == 0) {
                sb.append("Ancora nessuna registrazione.\nIl NAV si registra quando premi Eseguito,\nregistri un versamento o lo cambi nelle Impostazioni.");
            } else {
                double guad = nav[n - 1] - nav[0] - versTot;
                sb.append(String.format(Locale.ITALY, "Dal %s:%n", LocalDate.ofEpochDay((long) x[0])));
                sb.append(String.format(Locale.ITALY, "NAV iniziale   %,12.0f EUR%n", nav[0]));
                sb.append(String.format(Locale.ITALY, "Versato dopo   %,12.0f EUR%n", versTot));
                sb.append(String.format(Locale.ITALY, "NAV attuale    %,12.0f EUR%n", nav[n - 1]));
                sb.append(String.format(Locale.ITALY, "Guadagno       %+,12.0f EUR%n", guad));
                sb.append(String.format(Locale.ITALY, "Rendimento     %+11.1f %%%n", rend[n - 1]));
                sb.append("\nUltime registrazioni:\n");
                List<String> ultime = new ArrayList<>(righe.subList(1, righe.size()));
                Collections.reverse(ultime);
                for (int k = 0; k < Math.min(15, ultime.size()); k++) sb.append(ultime.get(k)).append("\n");
            }
            t.setText(sb.toString());
            t.setTextIsSelectable(true);
            l.addView(t);
            ScrollView sv = new ScrollView(this);
            sv.addView(l);
            final String tutto = String.join("\n", righe);
            new AlertDialog.Builder(this)
                    .setTitle("Andamento del NAV")
                    .setView(sv)
                    .setPositiveButton("Chiudi", null)
                    .setNeutralButton("Condividi CSV", (d, w) -> {
                        Intent in = new Intent(Intent.ACTION_SEND);
                        in.setType("text/plain");
                        in.putExtra(Intent.EXTRA_SUBJECT, "NAV Adaptive Advisor");
                        in.putExtra(Intent.EXTRA_TEXT, tutto);
                        startActivity(Intent.createChooser(in, "Condividi NAV"));
                    })
                    .setNegativeButton("Togli l'ultima", (d, w) -> togliUltimaNav())
                    .show();
        } catch (Exception e) {
            tAvvisi.setText("Storico NAV non leggibile: " + e.getMessage());
        }
    }

    /** Per correggere un NAV inserito male: chiede conferma e toglie l'ultima riga di nav.csv. */
    private void togliUltimaNav() {
        try {
            File f = new File(getFilesDir(), FILE_NAV);
            if (!f.exists()) return;
            List<String> righe = new ArrayList<>(Files.readAllLines(f.toPath()));
            if (righe.size() <= 1) return;
            String ultima = righe.get(righe.size() - 1);
            new AlertDialog.Builder(this)
                    .setTitle("Togliere l'ultima registrazione?")
                    .setMessage(ultima + "\n\nIl NAV attuale dell'app non cambia: se serve correggilo nelle Impostazioni.")
                    .setPositiveButton("Togli", (d, w) -> {
                        try {
                            righe.remove(righe.size() - 1);
                            Files.write(f.toPath(), (String.join("\n", righe) + "\n").getBytes());
                        } catch (Exception ignorata) { }
                        mostraNav();
                    })
                    .setNegativeButton("Annulla", null)
                    .show();
        } catch (Exception ignorata) { }
    }

    private void storico() {
        try {
            File f = new File(getFilesDir(), FILE_REGISTRO);
            List<String> righe = f.exists() ? Files.readAllLines(f.toPath()) : new ArrayList<>();
            final String tutto = String.join("\n", righe);
            List<String> ultime = new ArrayList<>(righe.size() > 1 ? righe.subList(1, righe.size()) : new ArrayList<>());
            Collections.reverse(ultime);
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < Math.min(80, ultime.size()); k++) sb.append(ultime.get(k)).append("\n\n");
            TextView t = testo(12, 0xFFE6EDF5, false);
            t.setTypeface(Typeface.MONOSPACE);
            t.setPadding(dp(16), dp(10), dp(16), dp(10));
            t.setText(sb.length() == 0 ? "Ancora vuoto." : sb.toString());
            t.setTextIsSelectable(true);
            ScrollView sv = new ScrollView(this);
            sv.addView(t);
            new AlertDialog.Builder(this)
                    .setTitle("Storico (dal piu' recente)")
                    .setView(sv)
                    .setPositiveButton("Chiudi", null)
                    .setNeutralButton("Condividi CSV", (d, w) -> {
                        Intent in = new Intent(Intent.ACTION_SEND);
                        in.setType("text/plain");
                        in.putExtra(Intent.EXTRA_SUBJECT, "Registro Adaptive Advisor");
                        in.putExtra(Intent.EXTRA_TEXT, tutto);
                        startActivity(Intent.createChooser(in, "Condividi registro"));
                    })
                    .show();
        } catch (Exception e) {
            tAvvisi.setText("Registro non leggibile: " + e.getMessage());
        }
    }
}
