package it.app.avvisobus;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;
import it.app.avvisobus.core.*;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Acceso solo durante le fasce orarie scelte: controlla i bus e avvisa. */
public class ServizioAvvisi extends Service {
    private static final String CANALE_ARRIVO = "arrivo", CANALE_CONTROLLO = "controllo", BASTA = "basta";
    private static final DateTimeFormatter ORA = DateTimeFormatter.ofPattern("HH:mm");
    private HandlerThread filo; private Handler h; private PowerManager.WakeLock sveglio;
    private final Notifiche notifiche = new Notifiche();
    private int errori = 0;
    private Notification ultima; private String ultimoTesto = "";
    private final Runnable giro = this::controlla;

    @Override public IBinder onBind(Intent i) { return null; }

    static String ora(long s) { return ORA.format(Instant.ofEpochSecond(s).atZone(Arrivi.ROMA)); }

    static void canali(Context c) {
        NotificationManager n = c.getSystemService(NotificationManager.class);
        NotificationChannel a = new NotificationChannel(CANALE_ARRIVO, "Bus in arrivo", NotificationManager.IMPORTANCE_HIGH);
        a.enableVibration(true); a.setVibrationPattern(new long[]{0, 400, 200, 400});
        a.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build());
        n.createNotificationChannel(a);
        n.createNotificationChannel(new NotificationChannel(CANALE_CONTROLLO, "Controllo in corso", NotificationManager.IMPORTANCE_LOW));
    }

    private static PendingIntent apri(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void suona(Context c, int id, String titolo, String testo) {
        canali(c);
        c.getSystemService(NotificationManager.class).notify(id, new Notification.Builder(c, CANALE_ARRIVO).setSmallIcon(R.drawable.ic_bus)
                .setColor(c.getColor(R.color.barra)).setContentTitle(titolo).setContentText(testo).setStyle(new Notification.BigTextStyle().bigText(testo))
                .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setAutoCancel(true).setContentIntent(apri(c)).build());
    }

    private Notification fissa(String titolo, String testo) {
        PendingIntent b = PendingIntent.getService(this, 2, new Intent(this, ServizioAvvisi.class).setAction(BASTA), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CANALE_CONTROLLO).setSmallIcon(R.drawable.ic_bus).setColor(getColor(R.color.barra)).setContentTitle(titolo)
                .setContentText(testo).setStyle(new Notification.BigTextStyle().bigText(testo)).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(true).setWhen(System.currentTimeMillis()).setContentIntent(apri(this))
                .addAction(new Notification.Action.Builder(null, "Basta per oggi", b).build()).build();
    }

    @Override public void onCreate() {
        super.onCreate(); canali(this);
        filo = new HandlerThread("controllo"); filo.start(); h = new Handler(filo.getLooper());
        sveglio = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "avvisobus:controllo");
        sveglio.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        sveglio.acquire(60000);
        Notification n = ultima != null ? ultima : fissa("Controllo i bus", "Cerco i prossimi arrivi…");
        mostra(n);
        boolean basta = i != null && BASTA.equals(i.getAction());
        h.post(() -> { if (basta) bastaPerOggi(); h.removeCallbacks(giro); giro.run(); });
        return START_STICKY;
    }

    private void mostra(Notification n) {
        int base = Build.VERSION.SDK_INT >= 34 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE : 0;
        if (Build.VERSION.SDK_INT < 29) { startForeground(1, n); return; }
        boolean luogo = Posizioni.permesso(this).equals("sempre") && Vicino.serve(Archivio.avvisi(this));
        try { startForeground(1, n, luogo ? base | ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION : base); }
        catch (SecurityException e) { startForeground(1, n, base); }
    }

    private void bastaPerOggi() {
        long ora = System.currentTimeMillis() / 1000;
        for (Avviso a : Archivio.avvisi(this)) if (a.inCorso(ora, Arrivi.ROMA) != null) { a.saltaData = a.giornoInCorso(ora, Arrivi.ROMA); Archivio.metti(this, a); }
    }

    private void controlla() {
        long ora = System.currentTimeMillis() / 1000;
        List<Avviso> attivi = new ArrayList<>();
        for (Avviso a : Archivio.avvisi(this)) if (a.inCorso(ora, Arrivi.ROMA) != null) attivi.add(a);
        Rete r = Archivio.rete(this);
        if (attivi.isEmpty() || r == null) { fermati(); return; }
        sveglio.acquire(100000);
        // "Posizione attuale": si rilegge ogni due minuti, più spesso mentre si è in viaggio per capire quando si scende
        boolean seguo = Vicino.serve(attivi), veloce = false;
        if (seguo) {
            Posizione io = Posizioni.leggi(this, Posizioni.veloce() ? 35 : 110);
            veloce = Posizioni.veloce();
            for (int i = 0; i < attivi.size(); i++) attivi.set(i, Posizioni.vicino.risolvi(r, attivi.get(i), io, ora));
        }
        TempoReale t = null; String problema = "";
        try { t = Internet.tempoReale(180); errori = 0; }
        catch (Exception e) { errori++; problema = "Dati in tempo reale non raggiungibili"; }
        ora = System.currentTimeMillis() / 1000;
        if (t != null && ora - t.ora > 600) { problema = "Dati in tempo reale fermi dalle " + ora(t.ora); t = null; }
        // se sta per scattare un avviso servono previsioni fresche
        if (t != null && Internet.stimeVecchie(75)) for (Avviso a : attivi) {
            long[] w = a.inCorso(ora, Arrivi.ROMA);
            if (w == null || Ritmo.alProssimoAvviso(a, Arrivi.per(r, a, t, ora), w, ora) > 100) continue;
            try { t = Internet.tempoReale(75); } catch (Exception ignorata) { }
            break;
        }

        int attesa = Ritmo.MASSIMO; List<Arrivi.Arrivo> tutti = new ArrayList<>();
        for (Avviso a : attivi) {
            long[] w = a.inCorso(ora, Arrivi.ROMA);
            if (w == null) { attesa = Ritmo.MINIMO; continue; }
            List<Arrivi.Arrivo> l = Arrivi.per(r, a, t, ora);
            List<Arrivi.Arrivo> utili = new ArrayList<>(l);
            if (veloce) utili.removeIf(v -> v.vicina);                                  // già su un mezzo
            for (Notifiche.Suono s : notifiche.da(a, utili, w, ora)) suona(this, 100 + Math.abs((s.arrivo.corsa + s.arrivo.fermata).hashCode() % 100000), titolo(s.arrivo, ora), dettaglio(s.arrivo));
            for (Arrivi.Arrivo v : l) if (v.quando <= w[1] + 60) tutti.add(v);
            attesa = Math.min(attesa, Ritmo.attesa(a, l, w, ora));
        }
        if (seguo) attesa = Math.min(attesa, veloce ? 45 : 150);
        if (t == null) attesa = Math.min(120, 30 * Math.max(1, errori));
        if (veloce) problema += (problema.isEmpty() ? "" : "\n") + "Sei in viaggio: avvisi sulla posizione in pausa";
        else for (Avviso a : attivi) for (Avviso.Tratta x : a.tratte) if (!x.nota.isEmpty()) {
            String n = x.nomeLinea + ": " + x.nota;
            if (!problema.contains(n)) problema += (problema.isEmpty() ? "" : "\n") + n;
        }

        // orari e non minuti: tra un controllo e l'altro i minuti sarebbero sbagliati
        tutti.sort(Comparator.comparingLong(v -> v.quando));
        StringBuilder b = new StringBuilder(problema);
        Set<String> visti = new HashSet<>(); int righe = 0;
        for (Arrivi.Arrivo v : tutti) {
            if (righe == 6 || !visti.add(v.corsa + v.fermata)) continue;
            if (b.length() > 0) b.append('\n');
            b.append(v.nomeLinea).append(" alle ").append(ora(v.quando));
            if (v.vicina) b.append(", ").append(v.nomeFermata);
            if (v.fonte == Arrivi.ORARIO) b.append(", solo da orario"); else if (v.fermateMancanti > 0) b.append(", a ").append(v.fermateMancanti).append(v.fermateMancanti == 1 ? " fermata" : " fermate");
            righe++;
        }
        if (righe == 0) { if (b.length() > 0) b.append('\n'); b.append("Nessun arrivo previsto in questa fascia"); }
        if (!b.toString().equals(ultimoTesto)) {
            ultimoTesto = b.toString(); ultima = fissa(righe == 0 ? "Controllo i bus" : "Prossimi arrivi", ultimoTesto);
            getSystemService(NotificationManager.class).notify(1, ultima);
        }
        aspetta(attesa);
    }

    /** Tra un controllo e l'altro il telefono può dormire; ci si affida alla sveglia solo se l'app è esclusa dal risparmio batteria. */
    private void aspetta(int secondi) {
        long quando = System.currentTimeMillis() / 1000 + secondi;
        if (getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()) && Sveglia.esatte(this)) {
            Sveglia.metti(this, quando);
            if (sveglio.isHeld()) sveglio.release();
        } else {
            Sveglia.metti(this, quando + 300);
            sveglio.acquire((secondi + 60) * 1000L);
            h.postDelayed(giro, secondi * 1000L);
        }
    }

    static String titolo(Arrivi.Arrivo v, long ora) {
        int m = v.minuti(ora);
        return v.nomeLinea + (v.capolinea ? " parte " : " arriva ") + (m < 1 ? "adesso" : "tra " + m + " min");
    }
    static String dettaglio(Arrivi.Arrivo v) {
        String s = v.vicina ? "Vai a " + v.nomeFermata + ", a " + v.metri + " m da te. Alle " + ora(v.quando) + " verso " + v.verso
                : v.nomeFermata + ", alle " + ora(v.quando) + " verso " + v.verso;
        if (v.fonte == Arrivi.VISTO) {
            if (v.capolinea && v.fermateMancanti == 0) s += ". È già al capolinea";
            else if (v.fermateMancanti > 0) s += ". Mancano " + v.fermateMancanti + (v.fermateMancanti == 1 ? " fermata" : " fermate");
        } else s += ". Stima: il mezzo non trasmette la posizione";
        return s.replace("Mancano 1 fermata", "Manca 1 fermata");
    }

    private void fermati() {
        if (sveglio.isHeld()) sveglio.release();
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
        Sveglia.programma(this);
    }

    @Override public void onDestroy() { h.removeCallbacksAndMessages(null); filo.quit(); if (sveglio.isHeld()) sveglio.release(); super.onDestroy(); }
}
