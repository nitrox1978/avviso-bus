package it.app.avvisobus.core;

import org.json.*;
import java.util.*;

/** Gli avvisi devono essere già passati da Vicino. Prepara per la pagina gli arrivi di ogni avviso e quanto serve alla mappa. */
public class Vista {
    public static JSONObject io(Posizione p) throws JSONException {
        return new JSONObject().put("lat", p.lat).put("lon", p.lon).put("precisione", Math.round(p.precisione)).put("quando", p.quando);
    }

    public static JSONObject tutto(Rete r, List<Avviso> avvisi, TempoReale t, long ora, String errore, Posizione io, boolean veloce) throws JSONException {
        JSONObject per = new JSONObject();
        for (Avviso a : avvisi) {
            JSONArray v = new JSONArray();
            List<Arrivi.Arrivo> l = Arrivi.per(r, a, t, ora);
            for (int i = 0; i < Math.min(8, l.size()); i++) v.put(l.get(i).json(ora));
            JSONArray note = new JSONArray(), tratte = new JSONArray(), mezzi = new JSONArray(); Set<String> visti = new HashSet<>();
            for (Avviso.Tratta x : a.tratte) {
                JSONArray linea = new JSONArray();
                for (Rete.Percorso p : r.percorsi) if (p.linea.equals(x.linea) && p.dir == x.dir && (x.fermata.isEmpty() || p.indice(x.fermata) >= 0)) {
                    for (String f : p.fermate) { Rete.Fermata q = r.fermate.get(f); if (q != null) linea.put(new JSONArray().put(q.lat).put(q.lon).put(q.nome)); }
                    break;
                }
                if (!x.nota.isEmpty()) note.put(new JSONObject().put("linea", x.linea).put("nome", x.nomeLinea).put("verso", x.verso).put("testo", x.nota));
                Rete.Fermata q = r.fermate.get(x.fermata);
                tratte.put(new JSONObject().put("linea", x.linea).put("nome", x.nomeLinea).put("percorso", linea).put("fermata", x.nomeFermata).put("lat", q == null ? 0 : q.lat).put("lon", q == null ? 0 : q.lon));
                if (t != null) for (TempoReale.Mezzo m : t.mezzi) {
                    Rete.Corsa c = r.corse.get(m.corsa);
                    boolean giusto = c != null ? c.percorso.linea.equals(x.linea) && c.percorso.dir == x.dir : m.linea.equals(x.linea) && (m.dir < 0 || m.dir == x.dir);
                    if (!giusto || m.lat == 0 || (m.ora > 0 && ora - m.ora > 600) || !visti.add(m.corsa + m.id)) continue;
                    mezzi.put(new JSONObject().put("nome", x.nomeLinea).put("lat", m.lat).put("lon", m.lon).put("sigla", m.sigla.isEmpty() ? m.id : m.sigla).put("ora", m.ora));
                }
            }
            per.put(a.id, new JSONObject().put("arrivi", v).put("tratte", tratte).put("mezzi", mezzi).put("note", note));
        }
        JSONObject o = new JSONObject();
        if (io != null) o.put("io", io(io));
        return o.put("veloce", veloce).put("ora", ora).put("oraDati", t == null ? 0 : t.ora).put("errore", errore).put("avvisi", per);
    }
}
