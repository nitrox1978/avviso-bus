package it.app.avvisobus.core;

import org.json.*;
import java.time.*;
import java.util.*;

/** Unisce orario previsto, previsioni e posizione dei mezzi per dire quando arriva il prossimo. */
public class Arrivi {
    public static final ZoneId ROMA = ZoneId.of("Europe/Rome");
    /** ORARIO = solo tabella; STIMA = previsione della centrale; VISTO = il mezzo trasmette la posizione. */
    public static final int ORARIO = 0, STIMA = 1, VISTO = 2;
    private static final long POSIZIONE_VECCHIA = 600;

    public static class Arrivo {
        public String corsa = "", linea = "", nomeLinea = "", verso = "", fermata = "", nomeFermata = "", mezzo = "";
        public long quando, vistoAlle; public int fonte, fermateMancanti = -1; public double lat, lon; public boolean capolinea, vicina; public int metri = -1;
        public int minuti(long ora) { return (int) Math.max(0, Math.floorDiv(quando - ora, 60)); }
        public JSONObject json(long ora) throws JSONException {
            return new JSONObject().put("corsa", corsa).put("linea", linea).put("nomeLinea", nomeLinea).put("verso", verso).put("fermata", fermata)
                    .put("nomeFermata", nomeFermata).put("mezzo", mezzo).put("quando", quando).put("minuti", minuti(ora)).put("vistoAlle", vistoAlle)
                    .put("fonte", fonte).put("mancanti", fermateMancanti).put("lat", lat).put("lon", lon).put("capolinea", capolinea).put("vicina", vicina).put("metri", metri);
        }
    }

    static long mezzanotte(LocalDate d) { return d.atTime(12, 0).atZone(ROMA).toEpochSecond() - 43200; }

    public static List<Arrivo> per(Rete r, Avviso a, TempoReale t, long ora) {
        List<Arrivo> tutti = new ArrayList<>();
        Set<String> visti = new HashSet<>();
        for (Avviso.Tratta x : a.tratte) if (!x.fermata.isEmpty()) for (Arrivo v : per(r, x, t, ora)) if (visti.add(v.corsa + "|" + v.fermata)) tutti.add(v);
        tutti.sort(Comparator.comparingLong(v -> v.quando));
        return tutti;
    }

    public static List<Arrivo> per(Rete r, Avviso.Tratta tr, TempoReale t, long ora) {
        LocalDate oggi = Instant.ofEpochSecond(ora).atZone(ROMA).toLocalDate();
        Map<String, Arrivo> esito = new LinkedHashMap<>();
        Set<String> escluse = new HashSet<>();
        boolean riconosciute = false, sconosciute = false;

        Map<String, TempoReale.Mezzo> mezzi = new HashMap<>();
        if (t != null) for (TempoReale.Mezzo m : t.mezzi) if (!m.corsa.isEmpty() && (m.ora == 0 || ora - m.ora < POSIZIONE_VECCHIA)) mezzi.put(m.corsa, m);

        // 1. Previsioni della centrale
        if (t != null) for (TempoReale.Aggiornamento g : t.aggiornamenti) {
            Rete.Corsa c = r.corse.get(g.corsa);
            if (c != null) {
                if (!c.percorso.linea.equals(tr.linea)) continue;
                riconosciute = true;
                int k = indiceUtile(c.percorso, tr);
                if (k < 0) continue;
                if (g.stato == 3 || g.stato == 7) { escluse.add(c.id); continue; }      // corsa soppressa
                long base = mezzanotte(giornoCorsa(r, c, k, g.data, oggi, ora));
                long q = previsione(c, k, g, base);
                if (q == 0) continue;
                if (q < 0) { escluse.add(c.id); continue; }
                Arrivo v = nuovo(r, tr, c.id, c.percorso.verso, q, STIMA); v.capolinea = k == 0;
                esito.put(c.id, v);
            } else if (g.linea.equals(tr.linea) && (g.dir < 0 || g.dir == tr.dir) && g.stato != 3 && g.stato != 7) {
                sconosciute = true;                                                     // orari cambiati dopo l'ultimo scarico
                for (int i = 0; i < g.passaggi.size(); i++) {
                    TempoReale.Passaggio p = g.passaggi.get(i);
                    if (!p.fermata.equals(tr.fermata) || p.stato == 1) continue;
                    long q = p.arr > 0 ? p.arr : p.part;
                    if (q > 0) esito.put(g.corsa, nuovo(r, tr, g.corsa, tr.verso, q, STIMA));
                    break;
                }
            }
        }

        // 2. Posizione dei mezzi
        for (TempoReale.Mezzo m : mezzi.values()) {
            Rete.Corsa c = r.corse.get(m.corsa);
            Arrivo v = esito.get(m.corsa);
            if (c == null) {
                if (v != null) posizione(v, m);
                continue;
            }
            if (!c.percorso.linea.equals(tr.linea)) continue;
            riconosciute = true;
            int k = indiceUtile(c.percorso, tr);
            if (k < 0 || escluse.contains(c.id)) continue;
            int qui = m.seq >= 0 ? c.percorso.indiceSeq(m.seq) : -1;
            if (qui < 0 && !m.fermata.isEmpty()) qui = c.percorso.indice(m.fermata);
            if (qui > k) { escluse.add(c.id); esito.remove(c.id); continue; }            // già passato
            if (v == null) {
                if (qui < 0) continue;
                // al capolinea parte all'orario previsto; in marcia conta la distanza in tempo
                long base = mezzanotte(giornoCorsa(r, c, k, m.data, oggi, ora));
                long q = qui == 0 ? Math.max(base + c.orari[k], ora + c.orari[k] - c.orari[0]) : ora + c.orari[k] - c.orari[qui];
                v = nuovo(r, tr, c.id, c.percorso.verso, q, STIMA); v.capolinea = k == 0;
                esito.put(c.id, v);
            }
            posizione(v, m);
            if (qui >= 0) {
                v.fermateMancanti = k - qui;
                if (qui == k && v.quando < ora) v.quando = ora;                          // è alla fermata adesso
            }
        }

        // 3. Orario di tabella per le corse di cui non si sa nulla
        if (!(sconosciute && !riconosciute)) for (Rete.Corsa c : r.corse.values()) {
            if (!c.percorso.linea.equals(tr.linea) || esito.containsKey(c.id) || escluse.contains(c.id)) continue;
            int k = indiceUtile(c.percorso, tr);
            if (k < 0) continue;
            for (int g = -1; g <= 1; g++) {
                LocalDate d = oggi.plusDays(g);
                long q = mezzanotte(d) + c.orari[k];
                if (q < ora || q > ora + 3 * 3600 || !r.attiva(c, d)) continue;
                Arrivo v = nuovo(r, tr, c.id, c.percorso.verso, q, ORARIO); v.capolinea = k == 0;
                esito.put(c.id, v);
                break;
            }
        }

        List<Arrivo> l = new ArrayList<>();
        for (Arrivo v : esito.values()) if (v.quando >= ora - 30 && v.quando <= ora + 3 * 3600) l.add(v);
        l.sort(Comparator.comparingLong(v -> v.quando));
        return l;
    }

    private static int indiceUtile(Rete.Percorso p, Avviso.Tratta t) {
        if (!p.linea.equals(t.linea) || p.dir != t.dir) return -1;
        int k = p.indice(t.fermata);
        return k == p.fermate.length - 1 ? -1 : k;       // a fine corsa non si sale
    }

    private static Arrivo nuovo(Rete r, Avviso.Tratta t, String corsa, String verso, long q, int fonte) {
        Arrivo v = new Arrivo();
        v.corsa = corsa; v.linea = t.linea; v.nomeLinea = r.nomeLinea(t.linea); v.verso = verso; v.fermata = t.fermata;
        v.nomeFermata = r.nomeFermata(t.fermata); v.quando = q; v.fonte = fonte; v.vicina = t.vicina; v.metri = t.metri;
        return v;
    }

    private static void posizione(Arrivo v, TempoReale.Mezzo m) {
        v.fonte = VISTO; v.lat = m.lat; v.lon = m.lon; v.vistoAlle = m.ora; v.mezzo = m.sigla.isEmpty() ? m.id : m.sigla;
    }

    private static LocalDate giornoCorsa(Rete r, Rete.Corsa c, int k, String data, LocalDate oggi, long ora) {
        if (data.length() == 8) try { return LocalDate.parse(data, Rete.GIORNO); } catch (Exception ignorata) { }
        LocalDate scelta = oggi; long minima = Long.MAX_VALUE;
        for (int g = -1; g <= 1; g++) {
            LocalDate d = oggi.plusDays(g);
            long dist = Math.abs(mezzanotte(d) + c.orari[k] - ora) + (r.attiva(c, d) ? 0 : 86400);
            if (dist < minima) { minima = dist; scelta = d; }
        }
        return scelta;
    }

    /** Ora prevista alla fermata k; 0 = non si sa, -1 = non ci passa più. */
    private static long previsione(Rete.Corsa c, int k, TempoReale.Aggiornamento g, long base) {
        Integer ritardo = null; boolean dopo = false;
        for (TempoReale.Passaggio p : g.passaggi) {
            int i = p.seq >= 0 ? c.percorso.indiceSeq(p.seq) : -1;
            if (i < 0 && !p.fermata.isEmpty()) i = c.percorso.indice(p.fermata);
            if (i < 0) continue;
            if (i == k && p.stato == 1) return -1;
            if (i > k) { dopo = true; continue; }
            if (p.stato != 0) continue;
            long prev = base + c.orari[i];
            Integer rit;
            if (i == 0) rit = p.part > 0 ? Integer.valueOf((int) (p.part - prev)) : p.ritPart != null ? p.ritPart : p.arr > 0 ? Integer.valueOf((int) (p.arr - prev)) : p.ritArr;
            else rit = p.arr > 0 ? Integer.valueOf((int) (p.arr - prev)) : p.ritArr != null ? p.ritArr : p.part > 0 ? Integer.valueOf((int) (p.part - prev)) : p.ritPart;
            if (rit == null) continue;
            ritardo = rit;
            if (i == k) return prev + rit;
        }
        if (ritardo != null) return base + c.orari[k] + ritardo;
        if (dopo) return -1;
        return g.ritardo != null ? base + c.orari[k] + g.ritardo : 0;
    }
}
