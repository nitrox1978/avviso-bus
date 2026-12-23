package it.app.avvisobus.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Linee, fermate e orari previsti (GTFS statico), ridotti alle sole linee scelte. */
public class Rete {
    private static final int VERSIONE = 1;
    public static final DateTimeFormatter GIORNO = DateTimeFormatter.BASIC_ISO_DATE;

    public static class Linea { public String id, nome, descrizione; public int tipo; }
    public static class Fermata { public String id, nome, codice; public double lat, lon; }
    public static class Percorso {
        public String linea, verso; public int dir; public String[] fermate; public int[] seq; public int corse;
        /** Posizione della fermata; il capolinea finale vale solo se la fermata non compare prima. */
        public int indice(String fermata) {
            for (int i = 0; i < fermate.length; i++) if (fermate[i].equals(fermata)) return i;
            return -1;
        }
        public int indiceSeq(int s) {
            for (int i = 0; i < seq.length; i++) if (seq[i] == s) return i;
            return -1;
        }
    }
    public static class Corsa { public String id, servizio; public Percorso percorso; public int[] orari; }
    public static class Direzione { public int dir; public String verso; public List<Fermata> fermate = new ArrayList<>(); }
    public interface Avanzamento { void passo(int percento, String testo); }

    public long creato;
    public final Map<String, Linea> linee = new LinkedHashMap<>();
    public final Map<String, Fermata> fermate = new HashMap<>();
    public final List<Percorso> percorsi = new ArrayList<>();
    public final Map<String, Corsa> corse = new HashMap<>();
    /** data (yyyymmdd) -> servizi attivi */
    public final Map<String, Set<String>> calendario = new TreeMap<>();
    public final List<String> nonTrovate = new ArrayList<>();

    // ---------- Costruzione dallo zip ----------

    static String norma(String s) {
        s = s.trim().toUpperCase(Locale.ROOT).replace("LINEA", "").replace("METRO", "ME").replaceAll("[^A-Z0-9]", "");
        return s;
    }

    static boolean corrisponde(String richiesta, String nome, String id, int tipo) {
        String r = norma(richiesta), n = norma(nome), i = norma(id);
        if (r.isEmpty()) return false;
        if (tipo == 1) {                       // metropolitana: A, Metro A, MEA
            String x = r.startsWith("ME") ? r.substring(2) : r;
            String y = n.startsWith("ME") ? n.substring(2) : n;
            String z = i.startsWith("ME") ? i.substring(2) : i;
            return x.equals(y) || x.equals(z);
        }
        return n.isEmpty() ? r.equals(i) : r.equals(n);
    }

    public static Rete daZip(File zip, List<String> richieste, LocalDate oggi, Avanzamento av) throws IOException {
        Rete r = new Rete();
        r.creato = System.currentTimeMillis();
        try (ZipFile z = new ZipFile(zip)) {
            av.passo(0, "Leggo le linee");
            Set<String> trovate = new HashSet<>();
            try (Csv c = new Csv(z, "routes.txt")) {
                while (c.avanti()) {
                    String id = c.get("route_id"), nome = c.get("route_short_name");
                    int tipo = intero(c.get("route_type"), 3);
                    for (String q : richieste) if (q.equals("*") || corrisponde(q, nome, id, tipo)) {
                        trovate.add(q);
                        Linea l = new Linea();
                        l.id = id; l.nome = nome.isEmpty() ? id : nome; l.tipo = tipo;
                        if (tipo == 1 && l.nome.matches("ME[A-Z0-9]+")) l.nome = l.nome.substring(2);   // MEA diventa A
                        l.descrizione = c.get("route_long_name");
                        r.linee.put(id, l);
                        break;
                    }
                }
            }
            for (String q : richieste) if (!trovate.contains(q)) r.nonTrovate.add(q);
            if (r.linee.isEmpty()) throw new IOException("Nessuna delle linee indicate esiste nei dati di Roma Mobilità");

            leggiCalendario(z, r, oggi);
            Set<String> attivi = new HashSet<>();
            for (Set<String> s : r.calendario.values()) attivi.addAll(s);

            av.passo(5, "Leggo le corse");
            Map<String, String[]> info = new HashMap<>();
            try (Csv c = new Csv(z, "trips.txt")) {
                while (c.avanti()) {
                    String linea = c.get("route_id");
                    if (!r.linee.containsKey(linea) || !attivi.contains(c.get("service_id"))) continue;
                    info.put(c.get("trip_id"), new String[]{linea, c.get("service_id"), c.get("trip_headsign"), c.get("direction_id")});
                }
            }

            ZipEntry e = z.getEntry("stop_times.txt");
            long totale = e == null ? 1 : Math.max(1, e.getSize()), letti = 0;
            int ultimo = -1;
            Map<String, List<Object[]>> passaggi = new HashMap<>();
            try (Csv c = new Csv(z, "stop_times.txt")) {
                int iTrip = c.colonna("trip_id"), iStop = c.colonna("stop_id"), iSeq = c.colonna("stop_sequence"),
                    iArr = c.colonna("arrival_time"), iDep = c.colonna("departure_time");
                String riga, prima = null; List<Object[]> lista = null;
                while ((riga = c.riga()) != null) {
                    letti += riga.length() + 1;
                    int pc = (int) (letti * 90 / totale);
                    if (pc != ultimo) { ultimo = pc; av.passo(5 + Math.min(pc, 90), "Leggo gli orari"); }
                    String trip = Csv.campo(riga, iTrip);
                    if (!trip.equals(prima)) {
                        prima = trip;
                        lista = null;
                        if (info.containsKey(trip)) {
                            lista = passaggi.get(trip);
                            if (lista == null) passaggi.put(trip, lista = new ArrayList<>());
                        }
                    }
                    if (lista == null) continue;
                    List<String> v = Csv.dividi(riga);
                    int t = secondi(iDep >= 0 ? v.get(iDep) : "");
                    if (t < 0) t = secondi(iArr >= 0 ? v.get(iArr) : "");
                    lista.add(new Object[]{intero(v.get(iSeq), 0), v.get(iStop).intern(), t});
                }
            }

            av.passo(96, "Preparo le fermate");
            Map<String, Percorso> unici = new HashMap<>();
            Set<String> usate = new HashSet<>();
            for (Map.Entry<String, List<Object[]>> p : passaggi.entrySet()) {
                List<Object[]> l = p.getValue();
                if (l.size() < 2) continue;
                l.sort(Comparator.comparingInt(o -> (Integer) o[0]));
                String[] in = info.get(p.getKey());
                String[] f = new String[l.size()]; int[] seq = new int[l.size()], or = new int[l.size()];
                for (int i = 0; i < f.length; i++) { seq[i] = (Integer) l.get(i)[0]; f[i] = (String) l.get(i)[1]; or[i] = (Integer) l.get(i)[2]; }
                interpola(or);
                String chiave = in[0] + "|" + in[3] + "|" + in[2] + "|" + String.join(",", f) + "|" + Arrays.hashCode(seq);
                Percorso pe = unici.get(chiave);
                if (pe == null) {
                    pe = new Percorso(); pe.linea = in[0]; pe.verso = in[2]; pe.dir = intero(in[3], 0); pe.fermate = f; pe.seq = seq;
                    unici.put(chiave, pe); r.percorsi.add(pe); usate.addAll(Arrays.asList(f));
                }
                pe.corse++;
                Corsa co = new Corsa(); co.id = p.getKey(); co.servizio = in[1]; co.percorso = pe; co.orari = or;
                r.corse.put(co.id, co);
            }
            r.percorsi.sort((a, b) -> b.corse - a.corse);
            try (Csv c = new Csv(z, "stops.txt")) {
                while (c.avanti()) {
                    String id = c.get("stop_id");
                    if (!usate.contains(id)) continue;
                    Fermata f = new Fermata();
                    f.id = id; f.nome = c.get("stop_name"); f.codice = c.get("stop_code");
                    f.lat = decimale(c.get("stop_lat")); f.lon = decimale(c.get("stop_lon"));
                    r.fermate.put(id, f);
                }
            }
            for (Percorso p : r.percorsi) if (p.verso.isEmpty()) p.verso = r.nomeFermata(p.fermate[p.fermate.length - 1]);
        }
        if (r.corse.isEmpty()) throw new IOException("Per queste linee non ci sono corse nei prossimi giorni");
        av.passo(100, "Fatto");
        return r;
    }

    private static void leggiCalendario(ZipFile z, Rete r, LocalDate oggi) throws IOException {
        LocalDate da = oggi.minusDays(1), a = oggi.plusDays(45);
        if (z.getEntry("calendar.txt") != null) try (Csv c = new Csv(z, "calendar.txt")) {
            String[] g = {"monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"};
            while (c.avanti()) {
                if (c.get("start_date").length() != 8 || c.get("end_date").length() != 8) continue;
                LocalDate i = LocalDate.parse(c.get("start_date"), GIORNO), f = LocalDate.parse(c.get("end_date"), GIORNO);
                for (LocalDate d = da; !d.isAfter(a); d = d.plusDays(1))
                    if (!d.isBefore(i) && !d.isAfter(f) && "1".equals(c.get(g[d.getDayOfWeek().getValue() - 1])))
                        r.servizi(d.format(GIORNO)).add(c.get("service_id"));
            }
        }
        if (z.getEntry("calendar_dates.txt") != null) try (Csv c = new Csv(z, "calendar_dates.txt")) {
            String min = da.format(GIORNO), max = a.format(GIORNO);
            while (c.avanti()) {
                String d = c.get("date");
                if (d.compareTo(min) < 0 || d.compareTo(max) > 0) continue;
                if ("2".equals(c.get("exception_type"))) r.servizi(d).remove(c.get("service_id"));
                else r.servizi(d).add(c.get("service_id"));
            }
        }
    }

    private Set<String> servizi(String data) {
        Set<String> s = calendario.get(data);
        if (s == null) calendario.put(data, s = new HashSet<>());
        return s;
    }

    private static void interpola(int[] o) {
        for (int i = 0; i < o.length; i++) if (o[i] < 0) {
            int j = i; while (j < o.length && o[j] < 0) j++;
            int prima = i > 0 ? o[i - 1] : (j < o.length ? o[j] : 0), dopo = j < o.length ? o[j] : prima;
            for (int k = i; k < j; k++) o[k] = prima + (dopo - prima) * (k - i + 1) / (j - i + 1);
        }
    }

    // ---------- Consultazione ----------

    public String nomeFermata(String id) { Fermata f = fermate.get(id); return f == null ? id : f.nome; }
    public String nomeLinea(String id) { Linea l = linee.get(id); return l == null ? id : l.nome; }

    public boolean attiva(Corsa c, LocalDate d) {
        Set<String> s = calendario.get(d.format(GIORNO));
        return s != null && s.contains(c.servizio);
    }

    public String ultimoGiorno() {
        String u = "";
        for (Map.Entry<String, Set<String>> e : calendario.entrySet()) if (!e.getValue().isEmpty()) u = e.getKey();
        return u;
    }

    /** Direzioni di una linea, con tutte le fermate di tutte le varianti nell'ordine di marcia. */
    public List<Direzione> direzioni(String linea) {
        Map<Integer, Direzione> m = new TreeMap<>();
        Map<Integer, List<String>> ordine = new HashMap<>();
        Map<Integer, Set<String>> versi = new HashMap<>();
        for (Percorso p : percorsi) {          // dal più frequente
            if (!p.linea.equals(linea)) continue;
            if (!m.containsKey(p.dir)) {
                Direzione d = new Direzione(); d.dir = p.dir; m.put(p.dir, d);
                ordine.put(p.dir, new ArrayList<>()); versi.put(p.dir, new LinkedHashSet<>());
            }
            versi.get(p.dir).add(p.verso);
            List<String> o = ordine.get(p.dir);
            int pos = 0;
            for (String f : p.fermate) {
                int k = o.indexOf(f);
                if (k >= 0) pos = k + 1; else o.add(pos++, f);
            }
        }
        for (Direzione d : m.values()) {
            List<String> v = new ArrayList<>(versi.get(d.dir));
            d.verso = String.join(" / ", v.subList(0, Math.min(2, v.size())));
            for (String f : ordine.get(d.dir)) if (fermate.containsKey(f)) d.fermate.add(fermate.get(f));
        }
        return new ArrayList<>(m.values());
    }

    // ---------- Salvataggio ----------

    public void salva(File f) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 1 << 16))) {
            o.writeInt(VERSIONE); o.writeLong(creato);
            o.writeInt(linee.size());
            for (Linea l : linee.values()) { o.writeUTF(l.id); o.writeUTF(l.nome); o.writeUTF(l.descrizione); o.writeInt(l.tipo); }
            o.writeInt(fermate.size());
            for (Fermata x : fermate.values()) { o.writeUTF(x.id); o.writeUTF(x.nome); o.writeUTF(x.codice); o.writeDouble(x.lat); o.writeDouble(x.lon); }
            o.writeInt(percorsi.size());
            Map<Percorso, Integer> num = new IdentityHashMap<>();
            for (Percorso p : percorsi) {
                num.put(p, num.size());
                o.writeUTF(p.linea); o.writeUTF(p.verso); o.writeInt(p.dir); o.writeInt(p.corse); o.writeInt(p.fermate.length);
                for (int i = 0; i < p.fermate.length; i++) { o.writeUTF(p.fermate[i]); o.writeInt(p.seq[i]); }
            }
            o.writeInt(corse.size());
            for (Corsa c : corse.values()) {
                o.writeUTF(c.id); o.writeUTF(c.servizio); o.writeInt(num.get(c.percorso));
                for (int t : c.orari) o.writeInt(t);
            }
            Set<String> usati = new HashSet<>();
            for (Corsa c : corse.values()) usati.add(c.servizio);
            o.writeInt(calendario.size());
            for (Map.Entry<String, Set<String>> e : calendario.entrySet()) {
                List<String> s = new ArrayList<>(e.getValue()); s.retainAll(usati);
                o.writeUTF(e.getKey()); o.writeInt(s.size());
                for (String x : s) o.writeUTF(x);
            }
        }
        if (f.exists() && !f.delete()) throw new IOException("Impossibile sostituire i dati");
        if (!tmp.renameTo(f)) throw new IOException("Impossibile salvare i dati");
    }

    public static Rete carica(File f) throws IOException {
        Rete r = new Rete();
        try (DataInputStream i = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 1 << 16))) {
            if (i.readInt() != VERSIONE) throw new IOException("Dati di una versione diversa");
            r.creato = i.readLong();
            for (int n = i.readInt(); n > 0; n--) { Linea l = new Linea(); l.id = i.readUTF(); l.nome = i.readUTF(); l.descrizione = i.readUTF(); l.tipo = i.readInt(); r.linee.put(l.id, l); }
            for (int n = i.readInt(); n > 0; n--) { Fermata x = new Fermata(); x.id = i.readUTF(); x.nome = i.readUTF(); x.codice = i.readUTF(); x.lat = i.readDouble(); x.lon = i.readDouble(); r.fermate.put(x.id, x); }
            for (int n = i.readInt(); n > 0; n--) {
                Percorso p = new Percorso(); p.linea = i.readUTF(); p.verso = i.readUTF(); p.dir = i.readInt(); p.corse = i.readInt();
                int k = i.readInt(); p.fermate = new String[k]; p.seq = new int[k];
                for (int j = 0; j < k; j++) { p.fermate[j] = i.readUTF(); p.seq[j] = i.readInt(); }
                r.percorsi.add(p);
            }
            for (int n = i.readInt(); n > 0; n--) {
                Corsa c = new Corsa(); c.id = i.readUTF(); c.servizio = i.readUTF().intern(); c.percorso = r.percorsi.get(i.readInt());
                c.orari = new int[c.percorso.fermate.length];
                for (int j = 0; j < c.orari.length; j++) c.orari[j] = i.readInt();
                r.corse.put(c.id, c);
            }
            for (int n = i.readInt(); n > 0; n--) {
                Set<String> s = r.servizi(i.readUTF());
                for (int k = i.readInt(); k > 0; k--) s.add(i.readUTF().intern());
            }
        }
        return r;
    }

    // ---------- Utilità ----------

    static int intero(String s, int d) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return d; } }
    static double decimale(String s) { try { return Double.parseDouble(s.trim()); } catch (Exception e) { return 0; } }
    static int secondi(String s) {
        try { String[] p = s.trim().split(":"); return Integer.parseInt(p[0].trim()) * 3600 + Integer.parseInt(p[1]) * 60 + Integer.parseInt(p[2]); }
        catch (Exception e) { return -1; }
    }

    /** Lettore CSV a flusso: i file di Roma sono grandi, non vanno mai caricati interi. */
    static class Csv implements Closeable {
        private final BufferedReader in; private final Map<String, Integer> col = new HashMap<>(); private List<String> v;
        Csv(ZipFile z, String nome) throws IOException {
            ZipEntry e = z.getEntry(nome);
            if (e == null) throw new IOException("Nei dati scaricati manca " + nome);
            in = new BufferedReader(new InputStreamReader(z.getInputStream(e), StandardCharsets.UTF_8), 1 << 17);
            String t = in.readLine();
            if (t == null) throw new IOException(nome + " è vuoto");
            if (t.startsWith("\uFEFF")) t = t.substring(1);
            List<String> n = dividi(t);
            for (int i = 0; i < n.size(); i++) col.put(n.get(i).trim(), i);
        }
        int colonna(String n) { Integer i = col.get(n); return i == null ? -1 : i; }
        String riga() throws IOException { String s; do s = in.readLine(); while (s != null && s.isEmpty()); return s; }
        boolean avanti() throws IOException { String s = riga(); if (s == null) return false; v = dividi(s); return true; }
        String get(String n) { int i = colonna(n); return i < 0 || i >= v.size() ? "" : v.get(i).trim(); }
        static String campo(String r, int n) {
            if (r.indexOf('"') >= 0) return dividi(r).get(n);
            int a = 0; for (int i = 0; i < n; i++) a = r.indexOf(',', a) + 1;
            int b = r.indexOf(',', a); return b < 0 ? r.substring(a) : r.substring(a, b);
        }
        static List<String> dividi(String r) {
            List<String> o = new ArrayList<>(12); StringBuilder b = new StringBuilder(); boolean q = false;
            for (int i = 0; i < r.length(); i++) {
                char c = r.charAt(i);
                if (q) { if (c == '"') { if (i + 1 < r.length() && r.charAt(i + 1) == '"') { b.append('"'); i++; } else q = false; } else b.append(c); }
                else if (c == '"') q = true;
                else if (c == ',') { o.add(b.toString()); b.setLength(0); }
                else b.append(c);
            }
            o.add(b.toString()); return o;
        }
        @Override public void close() throws IOException { in.close(); }
    }
}
