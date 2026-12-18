package it.guido.advisormnq;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Grafico a linea semplice (una serie), con punti evidenziati e valore al tocco. Nessuna libreria esterna. */
public class GraficoNav extends View {

    private static final int LINEA = 0xFF5B9BE6, GRIGLIA = 0x22FFFFFF, TESTO = 0xFF8FA3BF, VALORE = 0xFFFFFFFF,
            PUNTO = 0xFFF2B33D, SFONDO = 0xFF16263C;
    private static final DateTimeFormatter GM = DateTimeFormatter.ofPattern("dd/MM/yy");

    private double[] x = new double[0], y = new double[0];   // x = giorni (epoch day con frazione), y = valore
    private boolean[] evidenzia = new boolean[0];            // punti marcati (versamenti)
    private String titolo = "", unita = "";
    private boolean percento;
    private int tocco = -1;
    private final Paint pLinea, pGriglia, pTesto, pValore, pPunto, pAnello, pCroce, pSel;

    public GraficoNav(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        pLinea = new Paint(Paint.ANTI_ALIAS_FLAG);
        pLinea.setColor(LINEA);
        pLinea.setStyle(Paint.Style.STROKE);
        pLinea.setStrokeWidth(2 * d);
        pLinea.setStrokeJoin(Paint.Join.ROUND);
        pLinea.setStrokeCap(Paint.Cap.ROUND);
        pGriglia = new Paint(Paint.ANTI_ALIAS_FLAG);
        pGriglia.setColor(GRIGLIA);
        pGriglia.setStrokeWidth(1 * d);
        pTesto = new Paint(Paint.ANTI_ALIAS_FLAG);
        pTesto.setColor(TESTO);
        pTesto.setTextSize(11 * d);
        pValore = new Paint(Paint.ANTI_ALIAS_FLAG);
        pValore.setColor(VALORE);
        pValore.setTextSize(13 * d);
        pValore.setFakeBoldText(true);
        pPunto = new Paint(Paint.ANTI_ALIAS_FLAG);
        pPunto.setColor(PUNTO);
        pAnello = new Paint(Paint.ANTI_ALIAS_FLAG);
        pAnello.setColor(SFONDO);
        pCroce = new Paint(Paint.ANTI_ALIAS_FLAG);
        pCroce.setColor(0x66FFFFFF);
        pCroce.setStrokeWidth(1 * d);
        pSel = new Paint(Paint.ANTI_ALIAS_FLAG);
        pSel.setColor(LINEA);
        setBackgroundColor(SFONDO);
    }

    public void imposta(String titolo, String unita, boolean percento, double[] x, double[] y, boolean[] evidenzia) {
        this.titolo = titolo;
        this.unita = unita;
        this.percento = percento;
        this.x = x;
        this.y = y;
        this.evidenzia = evidenzia;
        tocco = -1;
        invalidate();
    }

    private String fmt(double v) {
        return percento ? String.format(Locale.ITALY, "%+.1f%%", v) : String.format(Locale.ITALY, "%,.0f", v) + unita;
    }

    private static String data(double giorno) {
        return LocalDate.ofEpochDay((long) Math.floor(giorno)).format(GM);
    }

    // area del grafico
    private float sx, dx, su, giu;
    private double xMin, xMax, yMin, yMax;

    private float px(double v) {
        return (float) (sx + (xMax == xMin ? 0.5 : (v - xMin) / (xMax - xMin)) * (dx - sx));
    }

    private float py(double v) {
        return (float) (giu - (yMax == yMin ? 0.5 : (v - yMin) / (yMax - yMin)) * (giu - su));
    }

    @Override
    protected void onMeasure(int w, int h) {
        int larg = MeasureSpec.getSize(w);
        setMeasuredDimension(larg, Math.round(200 * getResources().getDisplayMetrics().density));
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        c.drawText(titolo, 12 * d, 18 * d, pTesto);
        int n = y.length;
        if (n == 0) {
            c.drawText("Nessun dato: premi Eseguito o registra un versamento.", 12 * d, 60 * d, pTesto);
            return;
        }
        xMin = x[0]; xMax = x[n - 1];
        yMin = y[0]; yMax = y[0];
        for (double v : y) { yMin = Math.min(yMin, v); yMax = Math.max(yMax, v); }
        if (percento) { yMin = Math.min(yMin, 0); yMax = Math.max(yMax, 0); }
        double marg = (yMax - yMin) * 0.08;
        if (marg == 0) marg = Math.max(1, Math.abs(yMax) * 0.02);
        yMin -= marg; yMax += marg;

        sx = 12 * d; dx = getWidth() - 12 * d; su = 50 * d; giu = getHeight() - 22 * d;

        // griglia: tre linee orizzontali con etichetta, piu' lo zero per il grafico in percentuale
        for (int k = 0; k <= 2; k++) {
            double v = yMin + (yMax - yMin) * k / 2.0;
            float yy = py(v);
            c.drawLine(sx, yy, dx, yy, pGriglia);
            c.drawText(fmt(v), sx, yy - 3 * d, pTesto);
        }
        if (percento && yMin < 0 && yMax > 0) c.drawLine(sx, py(0), dx, py(0), pCroce);
        // date di inizio e fine
        c.drawText(data(xMin), sx, getHeight() - 6 * d, pTesto);
        String fine = data(xMax);
        c.drawText(fine, dx - pTesto.measureText(fine), getHeight() - 6 * d, pTesto);

        // linea
        if (n == 1) {
            c.drawCircle(px(x[0]), py(y[0]), 4 * d, pPunto);
        } else {
            Path p = new Path();
            p.moveTo(px(x[0]), py(y[0]));
            for (int i = 1; i < n; i++) p.lineTo(px(x[i]), py(y[i]));
            c.drawPath(p, pLinea);
        }
        // versamenti: punto con anello del colore dello sfondo
        for (int i = 0; i < n; i++) {
            if (i < evidenzia.length && evidenzia[i]) {
                c.drawCircle(px(x[i]), py(y[i]), 5.5f * d, pAnello);
                c.drawCircle(px(x[i]), py(y[i]), 4 * d, pPunto);
            }
        }

        // intestazione: ultimo valore, oppure il punto toccato
        int i = tocco >= 0 && tocco < n ? tocco : n - 1;
        String testa = fmt(y[i]) + "   " + data(x[i]) + (i < evidenzia.length && evidenzia[i] ? "  (versamento)" : "");
        c.drawText(testa, 12 * d, 38 * d, pValore);
        if (tocco >= 0 && tocco < n) {
            float xx = px(x[i]);
            c.drawLine(xx, su, xx, giu, pCroce);
            c.drawCircle(xx, py(y[i]), 5.5f * d, pAnello);
            c.drawCircle(xx, py(y[i]), 4 * d, evidenzia.length > i && evidenzia[i] ? pPunto : pSel);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (y.length == 0) return false;
        if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
            getParent().requestDisallowInterceptTouchEvent(true);
            float best = Float.MAX_VALUE;
            int idx = -1;
            for (int i = 0; i < x.length; i++) {
                float dd = Math.abs(px(x[i]) - e.getX());
                if (dd < best) { best = dd; idx = i; }
            }
            tocco = idx;
            invalidate();
            return true;
        }
        if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
            getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        return super.onTouchEvent(e);
    }
}
