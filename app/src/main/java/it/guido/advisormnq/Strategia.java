package it.guido.advisormnq;

/**
 * Regola Adaptive Trend (parametri dell'autore, uguali a qqq3_adaptive_ibrido.py e dip_mnq_telefono.py).
 * Riceve le chiusure giornaliere del NDX (l'ultima = prezzo di adesso) e calcola, per ogni giorno,
 * stato (0 spento, 1 trend, 2 dip-buy), dimensione (1 / 0,5 / 0) e prezzo d'ingresso del dip.
 */
public final class Strategia {

    // parametri della regola (non toccare senza un nuovo test)
    public static final int SMA = 200, ROC_N = 100, RSI_N = 10, SALITA_N = 50, VOL_S = 20, VOL_L = 200, CRISI_N = 10;
    public static final double BANDA = 0.03, ROC_SOGLIA = 0.05, RSI_SOGLIA = 30, STOP = 0.02, VOL_MIN = 0.20, CRISI = 0.45;

    public final int n;
    public final double[] px, sma, roc, rsi, vol10, vol20, vol200, dim, ingresso;
    public final int[] stato;

    public Strategia(double[] chiusure) {
        n = chiusure.length;
        px = chiusure.clone();
        sma = nan(n); roc = nan(n); rsi = nan(n); dim = new double[n]; ingresso = nan(n); stato = new int[n];
        double[] r = nan(n);
        for (int i = 1; i < n; i++) r[i] = px[i] / px[i - 1] - 1;
        // SMA
        double somma = 0;
        for (int i = 0; i < n; i++) {
            somma += px[i];
            if (i >= SMA) somma -= px[i - SMA];
            if (i >= SMA - 1) sma[i] = somma / SMA;
        }
        // rendimento su ROC_N sedute
        for (int i = ROC_N; i < n; i++) roc[i] = px[i] / px[i - ROC_N] - 1;
        // RSI di Wilder (come pandas ewm(alpha=1/N, adjust=False) partendo dalla prima variazione)
        double a = 1.0 / RSI_N, ag = Double.NaN, al = Double.NaN;
        for (int i = 1; i < n; i++) {
            double ch = px[i] - px[i - 1], g = Math.max(ch, 0), l = Math.max(-ch, 0);
            if (i == 1) { ag = g; al = l; } else { ag = (1 - a) * ag + a * g; al = (1 - a) * al + a * l; }
            if (al == 0) rsi[i] = ag > 0 ? 100 : Double.NaN; else rsi[i] = 100 - 100 / (1 + ag / al);
        }
        // volatilita' (deviazione standard campionaria dei rendimenti x radice di 252)
        vol10 = vol(r, CRISI_N); vol20 = vol(r, VOL_S); vol200 = vol(r, VOL_L);
        for (int i = 0; i < n; i++) {
            double vl = Double.isNaN(vol200[i]) ? 0 : vol200[i];
            double d = Double.isNaN(vol20[i]) ? 1.0 : (vol20[i] <= Math.max(VOL_MIN, vl) ? 1.0 : 0.5);
            if (!Double.isNaN(vol10[i]) && vol10[i] > CRISI) d = 0.0;
            dim[i] = d;
        }
        // macchina a stati
        int s = 0; double entry = Double.NaN;
        for (int t = 0; t < n; t++) {
            int nuovo = s;
            boolean ok = !Double.isNaN(sma[t]) && !Double.isNaN(roc[t]);
            if (ok) {
                boolean buy = px[t] > sma[t] * (1 + BANDA) && roc[t] > ROC_SOGLIA;
                boolean sell = px[t] < sma[t] * (1 - BANDA) || roc[t] < -ROC_SOGLIA;
                boolean low = !Double.isNaN(rsi[t]) && rsi[t] < RSI_SOGLIA;
                boolean su = t >= SALITA_N && !Double.isNaN(sma[t - SALITA_N]) && sma[t] > sma[t - SALITA_N];
                if (s == 1 && sell) nuovo = 0;
                if (s != 1 && buy) nuovo = 1;
                if (s == 2 && !buy && px[t] / entry - 1 <= -STOP) nuovo = 0;
                if (s == 0 && !buy && low && su) { nuovo = 2; entry = px[t]; }
            }
            s = nuovo;
            stato[t] = s;
            ingresso[t] = s == 2 ? entry : Double.NaN;
        }
    }

    private static double[] nan(int n) {
        double[] x = new double[n];
        java.util.Arrays.fill(x, Double.NaN);
        return x;
    }

    private static double[] vol(double[] r, int k) {
        double[] v = nan(r.length);
        for (int i = k; i < r.length; i++) {
            double m = 0;
            for (int j = i - k + 1; j <= i; j++) m += r[j];
            m /= k;
            double q = 0;
            for (int j = i - k + 1; j <= i; j++) q += (r[j] - m) * (r[j] - m);
            v[i] = Math.sqrt(q / (k - 1)) * Math.sqrt(252);
        }
        return v;
    }

    /** Peso del dip-buy oggi (0 se non c'e' dip-buy). */
    public double pesoDip(int i) {
        return stato[i] == 2 ? dim[i] : 0.0;
    }
}
