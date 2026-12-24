package it.app.avvisobus.core;

import org.json.*;
import java.time.*;
import java.util.*;

/** Un avviso: una o più linee (ognuna con la sua fermata), giorni, fascia oraria e anticipo. */
public class Avviso {
    public static class Tratta { public String linea = "", nomeLinea = "", verso = "", fermata = "", nomeFermata = ""; public int dir;
        /** Solo in memoria, per le voci "Posizione attuale" (vedi Vicino). */
        public boolean vicina; public int metri = -1; public String nota = "";
    }

    public String id = "", nome = "", saltaData = "";
    public List<Tratta> tratte = new ArrayList<>();
    /** bit 0 = lunedì ... bit 6 = domenica */
    public int giorni = 31;
    public int inizio = 420, fine = 480;           // minuti dalla mezzanotte
    public List<Integer> soglie = new ArrayList<>(Arrays.asList(10, 5));
    public boolean attivo = true;

    public Avviso copia() {
        Avviso a = new Avviso();
        a.id = id; a.nome = nome; a.saltaData = saltaData; a.tratte = new ArrayList<>(tratte); a.giorni = giorni;
        a.inizio = inizio; a.fine = fine; a.soglie = new ArrayList<>(soglie); a.attivo = attivo;
        return a;
    }

    public int sogliaMassima() { int m = 1; for (int s : soglie) m = Math.max(m, s); return m; }

    /** Finestra {inizio, fine} in secondi epoch per il giorno d, oppure null se quel giorno non vale. */
    public long[] finestra(LocalDate d, ZoneId z) {
        if ((giorni >> (d.getDayOfWeek().getValue() - 1) & 1) == 0 || d.toString().equals(saltaData)) return null;
        long a = d.atTime(inizio / 60, inizio % 60).atZone(z).toEpochSecond();
        LocalDate df = fine <= inizio ? d.plusDays(1) : d;
        return new long[]{a, df.atTime(fine / 60, fine % 60).atZone(z).toEpochSecond()};
    }

    /** Finestra in corso (controllo già partito, per l'anticipo più lungo) o null. */
    public long[] inCorso(long ora, ZoneId z) {
        if (!attivo || tratte.isEmpty()) return null;
        LocalDate oggi = Instant.ofEpochSecond(ora).atZone(z).toLocalDate();
        for (int k = -1; k <= 1; k++) {
            long[] f = finestra(oggi.plusDays(k), z);
            if (f != null && ora >= f[0] - partenza() && ora < f[1]) return f;
        }
        return null;
    }

    private long partenza() { return sogliaMassima() * 60L + 60; }

    /** Quando accendere il prossimo controllo (secondi epoch), 0 se mai. */
    public long prossimoControllo(long ora, ZoneId z) {
        if (!attivo || tratte.isEmpty()) return 0;
        if (inCorso(ora, z) != null) return ora;
        LocalDate oggi = Instant.ofEpochSecond(ora).atZone(z).toLocalDate();
        for (int k = 0; k <= 8; k++) {
            long[] f = finestra(oggi.plusDays(k), z);
            if (f != null && f[0] - partenza() > ora) return f[0] - partenza();
        }
        return 0;
    }

    /** Giorno a cui appartiene la finestra in corso: serve per "basta per oggi". */
    public String giornoInCorso(long ora, ZoneId z) {
        long[] f = inCorso(ora, z);
        return f == null ? "" : Instant.ofEpochSecond(f[0]).atZone(z).toLocalDate().toString();
    }

    public JSONObject json() throws JSONException {
        JSONArray t = new JSONArray();
        for (Tratta x : tratte) t.put(new JSONObject().put("linea", x.linea).put("nomeLinea", x.nomeLinea).put("verso", x.verso)
                .put("fermata", x.fermata).put("nomeFermata", x.nomeFermata).put("dir", x.dir));
        return new JSONObject().put("id", id).put("nome", nome).put("saltaData", saltaData).put("tratte", t).put("giorni", giorni)
                .put("inizio", inizio).put("fine", fine).put("soglie", new JSONArray(soglie)).put("attivo", attivo);
    }

    public static Avviso da(JSONObject o) throws JSONException {
        Avviso a = new Avviso();
        a.id = o.optString("id"); a.nome = o.optString("nome"); a.saltaData = o.optString("saltaData");
        a.giorni = o.optInt("giorni", 31); a.inizio = o.optInt("inizio", 420); a.fine = o.optInt("fine", 480); a.attivo = o.optBoolean("attivo", true);
        JSONArray s = o.optJSONArray("soglie");
        if (s != null && s.length() > 0) { a.soglie.clear(); for (int i = 0; i < s.length(); i++) a.soglie.add(s.getInt(i)); }
        JSONArray t = o.optJSONArray("tratte");
        if (t != null) for (int i = 0; i < t.length(); i++) {
            JSONObject x = t.getJSONObject(i); Tratta y = new Tratta();
            y.linea = x.optString("linea"); y.nomeLinea = x.optString("nomeLinea"); y.verso = x.optString("verso");
            y.fermata = x.optString("fermata"); y.nomeFermata = x.optString("nomeFermata"); y.dir = x.optInt("dir");
            a.tratte.add(y);
        }
        return a;
    }
}
