package it.guido.advisormnq;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Chiusure giornaliere da Yahoo (l'ultima riga di oggi e' il prezzo di adesso). Da chiamare fuori dal thread principale. */
public final class Dati {

    public static final ZoneId NY = ZoneId.of("America/New_York");

    public static final class Serie {
        public final List<LocalDate> date = new ArrayList<>();
        public final List<Double> chiusure = new ArrayList<>();
        public final List<Double> massimi = new ArrayList<>();
        public final List<Double> minimi = new ArrayList<>();
        public double prezzoAdesso = Double.NaN;
    }

    public static Serie scarica(String ticker, String periodo) throws Exception {
        Exception ultimo = null;
        for (String host : new String[]{"query1", "query2"}) {
            try {
                return leggi(host, ticker, periodo);
            } catch (Exception e) {
                ultimo = e;
            }
        }
        throw new Exception("Yahoo non risponde: " + (ultimo == null ? "?" : ultimo.getMessage()));
    }

    private static Serie leggi(String host, String ticker, String periodo) throws Exception {
        URL url = new URL("https://" + host + ".finance.yahoo.com/v8/finance/chart/" + URLEncoder.encode(ticker, "UTF-8")
                + "?range=" + periodo + "&interval=1d");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
        int codice = c.getResponseCode();
        if (codice != 200) throw new Exception("HTTP " + codice);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            String riga;
            while ((riga = br.readLine()) != null) sb.append(riga);
        }
        JSONObject r = new JSONObject(sb.toString()).getJSONObject("chart").getJSONArray("result").getJSONObject(0);
        JSONArray t = r.getJSONArray("timestamp");
        JSONObject qt = r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0);
        JSONArray cl = qt.getJSONArray("close");
        JSONArray hi = qt.optJSONArray("high"), lo = qt.optJSONArray("low");
        Serie s = new Serie();
        for (int i = 0; i < t.length(); i++) {
            if (cl.isNull(i)) continue;
            LocalDate d = Instant.ofEpochSecond(t.getLong(i)).atZone(NY).toLocalDate();
            double v = cl.getDouble(i);
            double h = hi == null || hi.isNull(i) ? Double.NaN : hi.getDouble(i);
            double l = lo == null || lo.isNull(i) ? Double.NaN : lo.getDouble(i);
            if (!s.date.isEmpty() && s.date.get(s.date.size() - 1).equals(d)) {
                int k = s.chiusure.size() - 1;
                s.chiusure.set(k, v); s.massimi.set(k, h); s.minimi.set(k, l);
            } else {
                s.date.add(d);
                s.chiusure.add(v); s.massimi.add(h); s.minimi.add(l);
            }
        }
        JSONObject meta = r.getJSONObject("meta");
        if (meta.has("regularMarketPrice")) s.prezzoAdesso = meta.getDouble("regularMarketPrice");
        return s;
    }
}
