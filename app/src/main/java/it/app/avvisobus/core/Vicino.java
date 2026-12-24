package it.app.avvisobus.core;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Trasforma le voci "Posizione attuale" nella fermata più vicina di ogni linea e direzione. */
public class Vicino {
    public static final String QUI = "*";
    public static final int LIMITE = 1000, SCARTO = 60, VECCHIA = 180, SCADUTA = 1800;
    private Rete rete;
    private final Map<String, List<Rete.Fermata>> candidate = new HashMap<>();
    private final Map<String, String> scelte = new HashMap<>();

    public static boolean serve(Avviso a) { for (Avviso.Tratta t : a.tratte) if (t.fermata.equals(QUI)) return true; return false; }
    public static boolean serve(List<Avviso> l) { for (Avviso a : l) if (serve(a)) return true; return false; }

    /** Copia dell'avviso con le fermate vere; le voci senza fermata vicina hanno fermata vuota e una nota. */
    public synchronized Avviso risolvi(Rete r, Avviso a, Posizione p, long ora) {
        if (!serve(a)) return a;
        if (r != rete) { rete = r; candidate.clear(); scelte.clear(); }
        Avviso n = a.copia(); n.tratte.clear();
        for (Avviso.Tratta t : a.tratte) {
            if (!t.fermata.equals(QUI)) { n.tratte.add(t); continue; }
            for (Rete.Direzione d : r.direzioni(t.linea)) if (t.dir < 0 || t.dir == d.dir) n.tratte.add(una(r, a.id, t, d, p, ora));
        }
        return n;
    }

    private Avviso.Tratta una(Rete r, String id, Avviso.Tratta t, Rete.Direzione d, Posizione p, long ora) {
        Avviso.Tratta x = new Avviso.Tratta();
        x.linea = t.linea; x.nomeLinea = t.nomeLinea; x.dir = d.dir; x.verso = d.verso; x.vicina = true;
        if (p == null || ora - p.quando > SCADUTA) { x.nota = "posizione non disponibile"; return x; }
        String k = id + "|" + t.linea + "|" + d.dir, prima = scelte.get(k);
        Rete.Fermata migliore = null, attuale = null; double m = Double.MAX_VALUE, ma = Double.MAX_VALUE;
        for (Rete.Fermata f : candidate(r, t.linea, d.dir)) {
            double q = Posizione.metri(p.lat, p.lon, f.lat, f.lon);
            if (q < m) { m = q; migliore = f; }
            if (f.id.equals(prima)) { ma = q; attuale = f; }
        }
        if (attuale != null && ma - m < SCARTO) { migliore = attuale; m = ma; }         // non saltare tra due fermate vicine
        if (migliore == null || m > LIMITE) { scelte.remove(k); x.nota = "nessuna fermata entro 1 km"; return x; }
        scelte.put(k, migliore.id);
        x.fermata = migliore.id; x.nomeFermata = migliore.nome; x.metri = (int) (Math.round(m / 10) * 10);
        if (ora - p.quando > VECCHIA) x.nota = "posizione delle " + DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochSecond(p.quando).atZone(Arrivi.ROMA));
        return x;
    }

    /** Fermate dove si può salire, senza quelle toccate solo da qualche corsa speciale. */
    private List<Rete.Fermata> candidate(Rete r, String linea, int dir) {
        return candidate.computeIfAbsent(linea + "|" + dir, k -> {
            Map<String, Integer> corse = new LinkedHashMap<>(); int massimo = 0;
            for (Rete.Percorso p : r.percorsi) if (p.linea.equals(linea) && p.dir == dir) {
                Set<String> viste = new HashSet<>();
                for (int i = 0; i < p.fermate.length - 1; i++) if (viste.add(p.fermate[i])) massimo = Math.max(massimo, corse.merge(p.fermate[i], p.corse, Integer::sum));
            }
            List<Rete.Fermata> l = new ArrayList<>();
            for (Map.Entry<String, Integer> e : corse.entrySet()) if (e.getValue() * 5 >= massimo && r.fermate.containsKey(e.getKey())) l.add(r.fermate.get(e.getKey()));
            return l;
        });
    }
}
