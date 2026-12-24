import it.app.avvisobus.core.*;
import java.io.File;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Prove della logica su dati inventati. Uso: ProvaLogica cartella */
public class ProvaLogica {
    static int errori = 0, fatte = 0;
    static void ok(String cosa, Object atteso, Object avuto) {
        fatte++;
        if (!Objects.equals(String.valueOf(atteso), String.valueOf(avuto))) { errori++; System.out.println("ERRORE " + cosa + ": atteso " + atteso + ", avuto " + avuto); }
    }
    static Avviso.Tratta tratta(String linea, int dir, String f) { Avviso.Tratta t = new Avviso.Tratta(); t.linea = linea; t.dir = dir; t.fermata = f; return t; }
    static long alle(int g, int h, int m) { return LocalDateTime.of(2026, 12, g, h, m).atZone(Arrivi.ROMA).toEpochSecond(); }
    static Arrivi.Arrivo trova(List<Arrivi.Arrivo> l, String id) { for (Arrivi.Arrivo a : l) if (a.corsa.equals(id)) return a; return null; }

    static Posizione qui(double fermata, long quando) { return new Posizione(41.85 + fermata * .004, 12.56 + fermata * .003, 15, -1, quando); }
    static String scelta(Vicino v, Rete r, Avviso a, Posizione p, long ora) {
        StringBuilder b = new StringBuilder();
        for (Avviso.Tratta x : v.risolvi(r, a, p, ora).tratte) b.append(x.dir).append(':').append(x.fermata.isEmpty() ? x.nota : x.fermata).append(' ');
        return b.toString().trim();
    }

    /** Fermate S1..S8 in fila, distanti circa 500 m. */
    static void posizione(Rete r, TempoReale t, long ora) {
        Vicino v = new Vicino(); Avviso a = new Avviso(); a.id = "p"; a.tratte.add(tratta("R1", 0, "*"));
        ok("più vicina", "0:S5", scelta(v, r, a, qui(5.1, ora), ora));
        ok("poco più vicina l'altra: resta", "0:S5", scelta(v, r, a, qui(5.54, ora), ora));
        ok("nettamente più vicina: cambia", "0:S6", scelta(v, r, a, qui(5.7, ora), ora));
        ok("a fine corsa non si sale", "0:S7", scelta(v, r, a, qui(8, ora), ora));
        ok("lontano", "0:nessuna fermata entro 1 km", scelta(v, r, a, qui(20, ora), ora));
        ok("senza posizione", "0:posizione non disponibile", scelta(v, r, a, null, ora));
        ok("posizione scaduta", "0:posizione non disponibile", scelta(v, r, a, qui(5, ora - 3600), ora));
        Avviso.Tratta x = v.risolvi(r, a, qui(5, ora - 600), ora).tratte.get(0);
        ok("posizione vecchia ma usata", "S5 posizione delle 06:50", x.fermata + " " + x.nota);
        a.tratte.clear(); a.tratte.add(tratta("R1", -1, "*"));
        ok("entrambe le direzioni", "0:S1 1:S2", scelta(v, r, a, qui(1, ora), ora));
        a.tratte.add(tratta("R1", 0, "S5"));
        Avviso k = v.risolvi(r, a, qui(5, ora), ora);
        List<Arrivi.Arrivo> l = Arrivi.per(r, k, t, ora); int n = 0; for (Arrivi.Arrivo q : l) if (q.corsa.equals("A410")) n++;
        ok("stessa fermata scelta due volte: un solo arrivo", 1, n);
        ok("l'avviso originale non cambia", "*", a.tratte.get(0).fermata);

        Movimento m = new Movimento();
        for (int s = 0; s <= 180; s += 60) m.aggiungi(qui(5 + s * 1.4 / 510, ora + s));
        ok("a piedi: non sospende", false, m.veloce(ora + 180));
        for (int s = 60; s <= 240; s += 60) m.aggiungi(qui(5.5 + s * 7 / 510.0, ora + 180 + s));
        ok("sul bus: sospende", true, m.veloce(ora + 420));
        m.aggiungi(qui(8.9, ora + 450)); ok("semaforo breve: resta sospeso", true, m.veloce(ora + 450));
        m.aggiungi(qui(8.9, ora + 495)); m.aggiungi(qui(8.92, ora + 540));
        ok("sceso: riprende", false, m.veloce(ora + 540));
        m.aggiungi(qui(20, ora + 1140)); ok("uscito dalla metro dopo un buco: avvisa subito", false, m.veloce(ora + 1140));
        m = new Movimento(); m.aggiungi(new Posizione(41.9, 12.5, 15, 9, ora)); ok("velocità del GPS", true, m.veloce(ora));
    }

    /** Fascia 7:00-8:00 con un bus ogni tot minuti: tutti gli avvisi devono arrivare puntuali con meno controlli. */
    static void simula(int ogni) {
        Avviso a = new Avviso(); a.id = "s"; a.tratte.add(tratta("R1", 0, "S5")); a.inizio = 420; a.fine = 480;
        long inizio = a.prossimoControllo(alle(23, 5, 0), Arrivi.ROMA), fine = alle(23, 8, 0), stime = 0; int controlli = 0, pesanti = 0, suoni = 0, peggiore = 0, bus = 0;
        for (long q = alle(23, 7, 3); q < fine; q += ogni * 60) bus++;
        Notifiche n = new Notifiche();
        for (long ora = inizio; ora < fine; ) {
            long[] w = a.inCorso(ora, Arrivi.ROMA); List<Arrivi.Arrivo> l = new ArrayList<>();
            for (long q = alle(23, 7, 3); q < fine; q += ogni * 60) if (q >= ora) { Arrivi.Arrivo v = new Arrivi.Arrivo(); v.corsa = "B" + q; v.fermata = "S5"; v.quando = q; v.fonte = Arrivi.VISTO; l.add(v); }
            controlli++;
            if (ora - stime > (Ritmo.alProssimoAvviso(a, l, w, ora) <= 100 ? 75 : 180)) { pesanti++; stime = ora; }
            for (Notifiche.Suono s : n.da(a, l, w, ora)) { suoni++; peggiore = Math.max(peggiore, (int) Math.abs(s.arrivo.quando - ora - s.soglia * 60)); }
            ora += Ritmo.attesa(a, l, w, ora);
        }
        int prima = (int) ((fine - inizio) / 40);
        System.out.printf("SIMULA bus ogni %d min, 71 min accesi: controlli %d (prima %d), scaricati %.0f MB (prima %.0f), scarto massimo avviso %d s%n", ogni, controlli, prima, controlli * .128 + pesanti * .85, prima * .978, peggiore);
        ok("tutti gli avvisi dati, ogni " + ogni, bus * 2, suoni);
        ok("avvisi puntuali, ogni " + ogni, true, peggiore <= 30);
    }

    public static void main(String[] x) throws Exception {
        LocalDate oggi = LocalDate.of(2026, 12, 23);
        long ora = alle(23, 7, 0);
        Rete r0 = Rete.daZip(new File(x[0], "rete.zip"), Arrays.asList("901", "902", "Metro C", "777"), oggi, (p, t) -> { });
        ok("linea inesistente segnalata", "[777]", r0.nonTrovate);
        File f = new File(x[0], "rete.bin"); r0.salva(f);
        Rete r = Rete.carica(f);
        ok("linee", "[R1, R2, MEC]", r.linee.keySet());
        ok("corse uguali dopo il salvataggio", r0.corse.size(), r.corse.size());
        ok("nome con virgolette e virgola", "Piazza \"Nord\", lato A", r.nomeFermata("S3"));
        ok("direzioni", 2, r.direzioni("R1").size());
        ok("fermate in ordine", "S8", r.direzioni("R1").get(1).fermate.get(0).id);

        TempoReale t = new TempoReale();
        t.leggi(Files.readAllBytes(Paths.get(x[0], "previsioni.pb"))); t.leggi(Files.readAllBytes(Paths.get(x[0], "mezzi.pb")));
        List<Arrivi.Arrivo> l = Arrivi.per(r, tratta("R1", 0, "S5"), t, ora);
        ok("mezzo in marcia: minuti", 5, trova(l, "A410").minuti(ora));
        ok("mezzo in marcia: fermate", 1, trova(l, "A410").fermateMancanti);
        ok("mezzo in marcia: fonte", Arrivi.VISTO, trova(l, "A410").fonte);
        ok("primo della lista", "A410", l.get(0).corsa);
        ok("già passato", null, trova(l, "A400"));
        ok("ritardo negativo propagato", 11, trova(l, "A420").minuti(ora));
        ok("ritardo: fonte", Arrivi.STIMA, trova(l, "A420").fonte);
        ok("soppressa", null, trova(l, "A430"));
        ok("al capolinea senza previsione", 32, trova(l, "A440").minuti(ora));
        ok("al capolinea: fermate", 4, trova(l, "A440").fermateMancanti);
        ok("corsa non in tabella", 15, trova(l, "NUOVA").minuti(ora));
        ok("posizione vecchia ignorata", Arrivi.ORARIO, trova(l, "A450").fonte);
        ok("servizio festivo escluso", null, trova(l, "F420"));
        ok("ultima fermata: non si sale", 0, Arrivi.per(r, tratta("R1", 0, "S8"), t, ora).size());
        ok("metro solo orario", 10, Arrivi.per(r, tratta("MEC", 0, "S5"), t, ora).get(0).minuti(ora));
        ok("senza rete: solo orario", Arrivi.ORARIO, Arrivi.per(r, tratta("R1", 0, "S5"), null, ora).get(0).fonte);
        ok("dopo mezzanotte (24:xx del giorno prima)", true, trova(Arrivi.per(r, tratta("R1", 0, "S5"), null, alle(24, 0, 20)), "A1450") != null);
        ok("Natale usa il festivo", "F420", Arrivi.per(r, tratta("R1", 0, "S1"), null, alle(25, 7, 0)).get(0).corsa);

        Avviso a = new Avviso(); a.id = "a"; a.tratte.add(tratta("R1", 0, "S5")); a.inizio = 7 * 60; a.fine = 7 * 60 + 30;
        ok("controllo parte 11 minuti prima", alle(23, 6, 49), a.prossimoControllo(alle(23, 5, 0), Arrivi.ROMA));
        ok("in corso", true, a.inCorso(alle(23, 6, 50), Arrivi.ROMA) != null);
        ok("finito, passa a domani", alle(24, 6, 49), a.prossimoControllo(alle(23, 7, 30), Arrivi.ROMA));
        ok("venerdì sera passa a lunedì", alle(28, 6, 49), a.prossimoControllo(alle(25, 20, 0), Arrivi.ROMA));
        a.saltaData = "2026-12-23"; ok("basta per oggi", alle(24, 6, 49), a.prossimoControllo(alle(23, 7, 5), Arrivi.ROMA)); a.saltaData = "";
        a.inizio = 23 * 60 + 50; a.fine = 20; ok("a cavallo di mezzanotte", true, a.inCorso(alle(24, 0, 10), Arrivi.ROMA) != null);
        ok("a cavallo: giorno", "2026-12-23", a.giornoInCorso(alle(24, 0, 10), Arrivi.ROMA));
        a.inizio = 7 * 60; a.fine = 7 * 60 + 30;
        ok("salvataggio avviso", a.json().toString(), Avviso.da(new org.json.JSONObject(a.json().toString())).json().toString());

        Notifiche n = new Notifiche(); long[] w = a.inCorso(ora, Arrivi.ROMA); int suoni = 0; StringBuilder s = new StringBuilder();
        for (long q = ora - 600; q < ora + 1800; q += 40) for (Notifiche.Suono k : n.da(a, l, w, q)) { suoni++; s.append(k.arrivo.corsa).append('@').append(k.soglia).append(' '); }
        ok("due avvisi per mezzo", "A410@10 A410@5 A420@10 NUOVA@10 A420@5 NUOVA@5 ", s.toString());
        posizione(r, t, ora);
        for (int ogni : new int[]{8, 20}) simula(ogni);
        System.out.println((fatte - errori) + " prove riuscite su " + fatte);
        if (errori > 0) System.exit(1);
    }
}
