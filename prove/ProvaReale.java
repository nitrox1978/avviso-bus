import it.app.avvisobus.core.*;
import java.io.File;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Controlla che i dati veri di Roma Mobilità abbiano la forma attesa. Uso: ProvaReale cartella "linee" */
public class ProvaReale {
    public static void main(String[] x) throws Exception {
        long ora = System.currentTimeMillis() / 1000, inizio = System.nanoTime();
        Rete r = Rete.daZip(new File(x[0], "rete.zip"), Arrays.asList(x[1].split("\\s*,\\s*")), LocalDate.now(Arrivi.ROMA), (p, t) -> { });
        File f = new File(x[0], "rete.bin"); r.salva(f); r = Rete.carica(f);
        System.out.printf("Orari letti in %.1f s, %d corse, %d KB, fino al %s, non trovate %s%n", (System.nanoTime() - inizio) / 1e9, r.corse.size(), f.length() / 1024, r.ultimoGiorno(), r.nonTrovate);
        TempoReale t = new TempoReale();
        t.leggi(Files.readAllBytes(Paths.get(x[0], "previsioni.pb"))); t.leggi(Files.readAllBytes(Paths.get(x[0], "mezzi.pb")));
        System.out.printf("Tempo reale di %d s fa: %d previsioni, %d mezzi%n", ora - t.ora, t.aggiornamenti.size(), t.mezzi.size());
        if (x[1].equals("*")) {                    // elenco di tutta la rete
            for (Rete.Linea l : r.linee.values()) {
                int note = 0, mezzi = 0;
                for (TempoReale.Aggiornamento a : t.aggiornamenti) if (r.corse.containsKey(a.corsa) && r.corse.get(a.corsa).percorso.linea.equals(l.id)) note++;
                for (TempoReale.Mezzo m : t.mezzi) if (r.corse.containsKey(m.corsa) && r.corse.get(m.corsa).percorso.linea.equals(l.id)) mezzi++;
                for (Rete.Direzione d : r.direzioni(l.id)) {
                    StringBuilder b = new StringBuilder();
                    for (Rete.Fermata q : d.fermate) b.append(q.nome).append(" (").append(q.codice).append("); ");
                    System.out.println("RETE|" + l.nome + "|" + note + "|" + mezzi + "|" + d.dir + "|" + d.verso + "|" + b);
                }
            }
            return;
        }
        int vistiTot = 0;
        for (Rete.Linea l : r.linee.values()) {
            int note = 0, ignote = 0, mezzi = 0;
            for (TempoReale.Aggiornamento a : t.aggiornamenti) if (r.corse.containsKey(a.corsa) && r.corse.get(a.corsa).percorso.linea.equals(l.id)) note++; else if (a.linea.equals(l.id)) ignote++;
            for (TempoReale.Mezzo m : t.mezzi) if (m.linea.equals(l.id) || r.corse.containsKey(m.corsa) && r.corse.get(m.corsa).percorso.linea.equals(l.id)) mezzi++;
            System.out.printf("%nLinea %s (id %s, tipo %d): previsioni %d riconosciute e %d no, mezzi visti %d%n", l.nome, l.id, l.tipo, note, ignote, mezzi);
            for (Rete.Direzione d : r.direzioni(l.id)) {
                System.out.println("  verso " + d.verso + ": " + d.fermate.size() + " fermate");
                Avviso.Tratta q = new Avviso.Tratta(); q.linea = l.id; q.dir = d.dir; q.fermata = d.fermate.get(d.fermate.size() / 2).id;
                List<Arrivi.Arrivo> a = Arrivi.per(r, q, t, ora);
                for (Arrivi.Arrivo v : a.subList(0, Math.min(4, a.size()))) {
                    if (v.fonte == Arrivi.VISTO) vistiTot++;
                    System.out.println("    " + v.nomeFermata + ": " + v.minuti(ora) + " min, fonte " + new String[]{"orario", "stima", "mezzo visto"}[v.fonte] + ", fermate mancanti " + v.fermateMancanti);
                }
            }
        }
        if (r.corse.isEmpty() || t.aggiornamenti.isEmpty()) { System.out.println("ERRORE: dati vuoti"); System.exit(1); }
        if (vistiTot == 0) System.out.println("::warning::Nessun mezzo collegato agli orari in questo momento");
    }
}
