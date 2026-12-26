package it.app.avvisobus;

import it.app.avvisobus.core.*;
import java.io.*;
import java.net.*;
import android.os.SystemClock;
import java.util.*;
import java.time.LocalDate;

/** Scarica i dati aperti di Roma Servizi per la Mobilità. */
class Internet {
    private static final String BASE = "https://romamobilita.it/sites/default/files/";
    static final String AGENTE = "AvvisoBus/1.0 (app Android personale)";

    private static final String STIME = "rome_rtgtfs_trip_updates_feed.pb", MEZZI = "rome_rtgtfs_vehicle_positions_feed.pb";
    private static byte[] stime, mezzi;
    private static long oraStime, oraMezzi;
    /** Indirizzi definitivi dopo i rimandi del sito: si evita di rifare il giro ogni volta. */
    private static final Map<String, URL> diretti = new HashMap<>();

    private static HttpURLConnection apri(String nome, int attesa) throws IOException {
        HttpURLConnection c = (HttpURLConnection) (diretti.containsKey(nome) ? diretti.get(nome) : new URL(BASE + nome)).openConnection();
        c.setConnectTimeout(attesa); c.setReadTimeout(attesa);
        c.setRequestProperty("User-Agent", AGENTE);
        int codice = c.getResponseCode();
        if (codice != 200) { c.disconnect(); diretti.remove(nome); throw new IOException("Roma Mobilità ha risposto con errore " + codice); }
        diretti.put(nome, c.getURL());
        return c;
    }

    private static byte[] scarica(String nome) throws IOException {
        HttpURLConnection c = apri(nome, 15000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 18); byte[] b = new byte[1 << 15];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }

    private static boolean vecchio(long quando, int secondi) { long e = SystemClock.elapsedRealtime() - quando; return quando == 0 || e > secondi * 1000L; }

    static synchronized boolean stimeVecchie(int secondi) { return stime == null || vecchio(oraStime, secondi); }

    /**
     * Situazione attuale. Il file delle posizioni è piccolo (130 KB) e si riscarica quasi sempre;
     * quello delle previsioni pesa 850 KB e si riusa finché non supera l'età indicata.
     */
    static synchronized TempoReale tempoReale(int etaStime) throws IOException {
        if (stimeVecchie(etaStime)) { stime = scarica(STIME); oraStime = SystemClock.elapsedRealtime(); }
        if (mezzi == null || vecchio(oraMezzi, 25)) { mezzi = scarica(MEZZI); oraMezzi = SystemClock.elapsedRealtime(); }
        TempoReale t = new TempoReale();
        t.leggi(stime); t.leggi(mezzi);
        return t;
    }

    /** Traffico TomTom: servizio stabile e, per le chiavi che valgono solo lì, quello nuovo (Orbis). */
    private static final String[] TRAFFICO = {
        "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/{z}/{x}/{y}.png?tileSize=256&key=",
        "https://api.tomtom.com/maps/orbis/traffic/tile/flow/{z}/{x}/{y}.png?apiVersion=1&style=light&key="
    };

    static HttpURLConnection traffico(String indirizzo, String z, String x, String y) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(indirizzo.replace("{z}", z).replace("{x}", x).replace("{y}", y)).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(12000); c.setRequestProperty("User-Agent", AGENTE);
        return c;
    }

    /** Prova la chiave su un'immagine del centro di Roma. Restituisce l'indirizzo da usare, oppure lancia un errore leggibile. */
    static String provaChiave(String chiave) throws IOException {
        int codice = 0;
        for (String base : TRAFFICO) {
            HttpURLConnection c = traffico(base + chiave, "12", "2190", "1521");
            try { codice = c.getResponseCode(); } finally { c.disconnect(); }
            if (codice == 200) return base + chiave;
        }
        if (codice == 401 || codice == 403) throw new IOException("TomTom non accetta questa chiave. Controlla di averla copiata tutta e che sia abilitata per Traffic API");
        if (codice == 429) throw new IOException("Troppe richieste con questa chiave. Riprova più tardi");
        throw new IOException("TomTom ha risposto con errore " + codice + ". Riprova più tardi");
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
