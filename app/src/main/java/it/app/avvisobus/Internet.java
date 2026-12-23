package it.app.avvisobus;

import it.app.avvisobus.core.*;
import java.io.*;
import java.net.*;
import java.util.List;
import java.time.LocalDate;

/** Scarica i dati aperti di Roma Servizi per la Mobilità. */
class Internet {
    private static final String BASE = "https://romamobilita.it/sites/default/files/";
    static final String AGENTE = "AvvisoBus/1.0 (app Android personale)";

    private static byte[] ultimeStime, ultimiMezzi;
    private static long ultimoScarico;

    private static HttpURLConnection apri(String nome, int attesa) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + nome).openConnection();
        c.setConnectTimeout(attesa); c.setReadTimeout(attesa);
        c.setRequestProperty("User-Agent", AGENTE);
        int codice = c.getResponseCode();
        if (codice != 200) { c.disconnect(); throw new IOException("Roma Mobilità ha risposto con errore " + codice); }
        return c;
    }

    private static byte[] scarica(String nome) throws IOException {
        HttpURLConnection c = apri(nome, 15000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 18); byte[] b = new byte[1 << 15];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        } finally { c.disconnect(); }
    }

    /** Situazione attuale; i file cambiano ogni minuto circa, quindi non si riscaricano prima di 20 secondi. */
    static synchronized TempoReale tempoReale() throws IOException {
        long ora = System.currentTimeMillis();
        if (ultimeStime == null || ora - ultimoScarico > 20000 || ora < ultimoScarico) {
            byte[] a = scarica("rome_rtgtfs_trip_updates_feed.pb"), b = scarica("rome_rtgtfs_vehicle_positions_feed.pb");
            ultimeStime = a; ultimiMezzi = b; ultimoScarico = ora;
        }
        TempoReale t = new TempoReale();
        t.leggi(ultimeStime); t.leggi(ultimiMezzi);
        return t;
    }

    static Rete orari(File cartella, List<String> linee, Rete.Avanzamento av) throws IOException {
        File zip = new File(cartella, "orari.zip");
        try {
            HttpURLConnection c = apri("rome_static_gtfs.zip", 30000);
            long tot = c.getContentLengthLong(), n = 0; int prima = -1;
            try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(zip)) {
                byte[] b = new byte[1 << 16];
                for (int k; (k = in.read(b)) > 0; ) {
                    o.write(b, 0, k); n += k;
                    int mb = (int) (n >> 20);
                    if (mb != prima) { prima = mb; av.passo(tot > 0 ? (int) (n * 50 / tot) : 10, "Scarico gli orari (" + mb + " MB)"); }
                }
            } finally { c.disconnect(); }
            if (tot > 0 && n != tot) throw new IOException("Scarico interrotto, riprova");
            return Rete.daZip(zip, linee, LocalDate.now(Arrivi.ROMA), (p, t) -> av.passo(50 + p / 2, t));
        } finally { zip.delete(); }
    }
}
