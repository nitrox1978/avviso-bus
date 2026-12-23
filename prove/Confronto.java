import it.app.avvisobus.core.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;

/** Quanto cambia la stima usando solo il file delle posizioni invece di entrambi. Uso: Confronto cartella (dopo ProvaReale "*") */
public class Confronto {
    public static void main(String[] x) throws Exception {
        Rete r = Rete.carica(new File(x[0], "rete.bin"));
        TempoReale tutto = new TempoReale(), soli = new TempoReale();
        byte[] m = Files.readAllBytes(Paths.get(x[0], "mezzi.pb"));
        tutto.leggi(Files.readAllBytes(Paths.get(x[0], "previsioni.pb"))); tutto.leggi(m); soli.leggi(m);
        long ora = tutto.ora;
        Map<Integer, List<Long>> d = new TreeMap<>(); int persi = 0, tot = 0;
        for (Rete.Linea l : r.linee.values()) for (Rete.Direzione v : r.direzioni(l.id)) for (int i = 0; i < v.fermate.size(); i += 6) {
            Avviso.Tratta q = new Avviso.Tratta(); q.linea = l.id; q.dir = v.dir; q.fermata = v.fermate.get(i).id;
            Map<String, Arrivi.Arrivo> b = new HashMap<>();
            for (Arrivi.Arrivo a : Arrivi.per(r, q, soli, ora)) b.put(a.corsa, a);
            for (Arrivi.Arrivo a : Arrivi.per(r, q, tutto, ora)) if (a.fonte != Arrivi.ORARIO) {
                tot++; Arrivi.Arrivo c = b.get(a.corsa);
                if (c == null || c.fonte == Arrivi.ORARIO) { persi++; continue; }
                int fascia = a.minuti(ora) < 5 ? 0 : a.minuti(ora) < 10 ? 5 : a.minuti(ora) < 20 ? 10 : 20;
                d.computeIfAbsent(fascia, k -> new ArrayList<>()).add(c.quando - a.quando);
            }
        }
        System.out.println("CONFR arrivi " + tot + ", non visibili con le sole posizioni " + persi);
        for (Map.Entry<Integer, List<Long>> e : d.entrySet()) {
            List<Long> s = new ArrayList<>(e.getValue()), g = new ArrayList<>(); for (long k : s) g.add(Math.abs(k)); Collections.sort(s); Collections.sort(g);
            System.out.printf("CONFR da %d min: n %d, scarto mediano %d s, assoluto mediano %d s, 90%% entro %d s%n", e.getKey(), s.size(), s.get(s.size() / 2), g.get(g.size() / 2), g.get(g.size() * 9 / 10));
        }
    }
}
