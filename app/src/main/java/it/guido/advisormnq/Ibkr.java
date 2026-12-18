package it.guido.advisormnq;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Lettura del conto IBKR con il Flex Web Service (sola lettura: con il token non si possono mandare ordini).
 * Due query create in Client Portal (Reportistica > Flex Queries):
 *   - Activity Flex Query: Open Positions + Net Asset Value (NAV) in Base + Cash Transactions, periodo "Last 30 Calendar Days";
 *   - Trade Confirmation Flex Query (facoltativa): operazioni di oggi, per aggiornare le posizioni prima della chiusura.
 * Da chiamare fuori dal thread principale.
 */
public final class Ibkr {

    private static final String BASE = "https://ndcdyn.interactivebrokers.com/AccountManagement/FlexWebService/";
    private static final String BASE_VECCHIA = "https://gdcdyn.interactivebrokers.com/Universal/servlet/FlexStatementService.";
    public static final String ISIN_QQQ3 = "IE00BLRPRL42";

    public static final class Conto {
        public LocalDate alGiorno;                                   // data delle posizioni (fine del periodo della query)
        public double nav = Double.NaN;                              // NAV in valuta base all'ultima data
        public final TreeMap<LocalDate, Double> navGiorni = new TreeMap<>();
        public final TreeMap<LocalDate, Double> versamenti = new TreeMap<>();   // depositi/prelievi in valuta base
        public double qqq3, oro, tre, mnq;
        public int operazioniOggi;
        public final List<String> note = new ArrayList<>();
    }

    /** Legge il conto. tkOro/tkTre: codici Yahoo dell'app (es. SGLD.MI): si usa la parte prima del punto come simbolo. */
    public static Conto leggi(String token, String qActivity, String qTrade, String tkOro, String tkTre,
                              String isinOro, String isinTre) throws Exception {
        Conto c = new Conto();
        String symOro = simbolo(tkOro), symTre = simbolo(tkTre);
        XmlPullParser p = parser(scarica(token, qActivity));
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.getEventType() != XmlPullParser.START_TAG) continue;
            String n = p.getName();
            if (n.equals("FlexStatement")) {
                LocalDate d = data(p.getAttributeValue(null, "toDate"));
                if (d != null) c.alGiorno = d;
            } else if (n.equals("EquitySummaryByReportDateInBase")) {
                LocalDate d = data(p.getAttributeValue(null, "reportDate"));
                double v = num(p.getAttributeValue(null, "total"));
                if (d != null && !Double.isNaN(v)) c.navGiorni.put(d, v);
            } else if (n.equals("CashTransaction")) {
                String liv = val(p, "levelOfDetail");
                if (!liv.isEmpty() && !liv.equals("DETAIL")) continue;          // niente righe di riepilogo: contate due volte
                String tipo = p.getAttributeValue(null, "type");
                if (tipo != null && tipo.toLowerCase(Locale.US).startsWith("deposit")) {
                    String dt = p.getAttributeValue(null, "reportDate");
                    if (dt == null || dt.isEmpty()) dt = p.getAttributeValue(null, "dateTime");
                    LocalDate d = data(dt);
                    double v = num(p.getAttributeValue(null, "amount"));
                    double fx = num(p.getAttributeValue(null, "fxRateToBase"));
                    if (Double.isNaN(fx)) fx = 1;
                    if (d != null && !Double.isNaN(v)) c.versamenti.merge(d, v * fx, Double::sum);
                }
            } else if (n.equals("OpenPosition")) {
                String liv = val(p, "levelOfDetail");
                if (!liv.isEmpty() && !liv.equals("SUMMARY")) continue;         // i singoli lotti no: contati due volte
                double q = num(p.getAttributeValue(null, "position"));
                if (Double.isNaN(q)) q = num(p.getAttributeValue(null, "quantity"));
                if (Double.isNaN(q)) continue;
                aggiungi(c, p, q, symOro, symTre, isinOro, isinTre);
            }
        }
        if (c.alGiorno == null && !c.navGiorni.isEmpty()) c.alGiorno = c.navGiorni.lastKey();
        if (!c.navGiorni.isEmpty()) c.nav = c.navGiorni.lastEntry().getValue();
        if (c.navGiorni.isEmpty()) c.note.add("La query Activity non ha la sezione 'Net Asset Value (NAV) in Base': NAV non letto.");

        // operazioni piu' recenti della data delle posizioni (di solito: quelle di oggi)
        if (qTrade != null && !qTrade.trim().isEmpty()) {
            try {
                String xml = scarica(token, qTrade);
                String livello = xml.contains("levelOfDetail=\"EXECUTION\"") ? "EXECUTION" : xml.contains("levelOfDetail=\"ORDER\"") ? "ORDER" : "";
                XmlPullParser t = parser(xml);
                while (t.next() != XmlPullParser.END_DOCUMENT) {
                    if (t.getEventType() != XmlPullParser.START_TAG || !t.getName().equals("TradeConfirm")) continue;
                    if (!livello.isEmpty() && !livello.equals(val(t, "levelOfDetail"))) continue;
                    LocalDate d = data(t.getAttributeValue(null, "tradeDate"));
                    if (d == null || (c.alGiorno != null && !d.isAfter(c.alGiorno))) continue;
                    double q = Math.abs(num(t.getAttributeValue(null, "quantity")));
                    if (Double.isNaN(q)) continue;
                    String bs = t.getAttributeValue(null, "buySell");
                    if (bs != null && bs.toUpperCase(Locale.US).startsWith("SELL")) q = -q;
                    aggiungi(c, t, q, symOro, symTre, isinOro, isinTre);
                    c.operazioniOggi++;
                }
            } catch (Exception e) {
                c.note.add("Operazioni di oggi non lette (" + e.getMessage() + "): posizioni al " + c.alGiorno + ".");
            }
        }
        return c;
    }

    private static void aggiungi(Conto c, XmlPullParser p, double q, String symOro, String symTre, String isinOro, String isinTre) {
        String sym = val(p, "symbol"), und = val(p, "underlyingSymbol"), isin = val(p, "isin"), cat = val(p, "assetCategory");
        if (cat.equals("FUT") && (und.equals("MNQ") || sym.startsWith("MNQ"))) c.mnq += q;
        else if (isin.equals(ISIN_QQQ3) || sym.equals("QQQ3") || sym.equals("LQQ3") || sym.equals("3QQQ")) c.qqq3 += q;
        else if ((!isinOro.isEmpty() && isin.equals(isinOro)) || sym.equals(symOro)) c.oro += q;
        else if ((!isinTre.isEmpty() && isin.equals(isinTre)) || sym.equals(symTre)) c.tre += q;
    }

    private static String val(XmlPullParser p, String a) {
        String v = p.getAttributeValue(null, a);
        return v == null ? "" : v.trim().toUpperCase(Locale.US);
    }

    private static String simbolo(String tk) {
        if (tk == null) return "";
        int k = tk.indexOf('.');
        return (k > 0 ? tk.substring(0, k) : tk).trim().toUpperCase(Locale.US);
    }

    private static double num(String s) {
        if (s == null || s.trim().isEmpty()) return Double.NaN;
        try { return Double.parseDouble(s.replace(",", "").trim()); } catch (Exception e) { return Double.NaN; }
    }

    /** Date Flex nel formato predefinito (20261217) o con separatori (2026-12-17, 2026-12-17;10:30:00). */
    private static LocalDate data(String s) {
        if (s == null) return null;
        String d = s.replaceAll("[^0-9]", "");
        if (d.length() < 8) return null;
        try {
            return LocalDate.of(Integer.parseInt(d.substring(0, 4)), Integer.parseInt(d.substring(4, 6)), Integer.parseInt(d.substring(6, 8)));
        } catch (Exception e) {
            return null;
        }
    }

    private static XmlPullParser parser(String xml) throws Exception {
        XmlPullParser p = XmlPullParserFactory.newInstance().newPullParser();
        p.setInput(new StringReader(xml));
        return p;
    }

    /** SendRequest -> codice di riferimento -> GetStatement (riprova finche' il report e' pronto). */
    private static String scarica(String token, String query) throws Exception {
        String r = get(BASE + "SendRequest?t=" + enc(token) + "&q=" + enc(query.trim()) + "&v=3");
        String stato = tag(r, "Status");
        if (!"Success".equalsIgnoreCase(stato)) {                 // riprova con l'indirizzo storico del servizio
            Thread.sleep(1500);
            String r2 = get(BASE_VECCHIA + "SendRequest?t=" + enc(token) + "&q=" + enc(query.trim()) + "&v=3");
            if (!"Success".equalsIgnoreCase(tag(r2, "Status"))) throw new Exception(errore(r) + " [query " + query.trim() + "]");
            r = r2;
        }
        String rif = tag(r, "ReferenceCode");
        String url = tag(r, "Url");
        if (url == null || url.isEmpty()) url = BASE + "GetStatement";
        for (int k = 0; k < 12; k++) {
            Thread.sleep(k == 0 ? 2000 : 3000);
            String s = get(url + "?t=" + enc(token) + "&q=" + enc(rif) + "&v=3");
            if (s.contains("<FlexQueryResponse")) return s;
            String codice = tag(s, "ErrorCode");
            if (!"1019".equals(codice) && !"1021".equals(codice)) throw new Exception(errore(s));   // 1019/1021 = in preparazione
        }
        throw new Exception("IBKR non ha preparato il report in tempo: riprova fra un minuto.");
    }

    private static String errore(String r) {
        String c = tag(r, "ErrorCode"), m = tag(r, "ErrorMessage");
        return "IBKR Flex: " + (m != null ? m : "risposta inattesa") + (c != null ? " (codice " + c + ")" : "");
    }

    private static String tag(String xml, String nome) {
        int a = xml.indexOf("<" + nome + ">");
        if (a < 0) return null;
        int b = xml.indexOf("</" + nome + ">", a);
        return b < 0 ? null : xml.substring(a + nome.length() + 2, b).trim();
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    private static String get(String indirizzo) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(indirizzo).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
        int codice = c.getResponseCode();
        if (codice != 200) throw new Exception("IBKR Flex: HTTP " + codice);
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
            String riga;
            while ((riga = br.readLine()) != null) sb.append(riga).append('\n');
        }
        return sb.toString();
    }
}
