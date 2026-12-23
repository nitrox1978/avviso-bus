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
                .setContentText(testo).setStyle(new Notification.BigTextStyle().bigText(testo)).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(apri(this))
                .addAction(new Notification.Action.Builder(null, "Basta per oggi", b).build()).build();
    }

    @Override public void onCreate() {
        super.onCreate(); canali(this);
        filo = new HandlerThread("controllo"); filo.start(); h = new Handler(filo.getLooper());
        sveglio = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "avvisobus:controllo");
        sveglio.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        Notification n = fissa("Controllo i bus", "Cerco i prossimi arrivi…");
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); else startForeground(1, n);
        boolean basta = i != null && BASTA.equals(i.getAction());
        h.post(() -> { if (basta) bastaPerOggi(); h.removeCallbacks(giro); giro.run(); });
        return START_STICKY;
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
        sveglio.acquire(180000);
        TempoReale t = null; String problema = "";
        try { t = Internet.tempoReale(); errori = 0; }
        catch (Exception e) { errori++; problema = "Dati in tempo reale non raggiungibili"; }
        ora = System.currentTimeMillis() / 1000;
        if (t != null && ora - t.ora > 600) { problema = "Dati in tempo reale fermi dalle " + ora(t.ora); t = null; }

        long vicino = Long.MAX_VALUE; List<Arrivi.Arrivo> tutti = new ArrayList<>();
        for (Avviso a : attivi) {
            long[] w = a.inCorso(ora, Arrivi.ROMA);
            if (w == null) continue;
            List<Arrivi.Arrivo> l = Arrivi.per(r, a, t, ora);
            for (Notifiche.Suono s : notifiche.da(a, l, w, ora)) suona(this, 100 + Math.abs((s.arrivo.corsa + s.arrivo.fermata).hashCode() % 100000), titolo(s.arrivo, ora), dettaglio(s.arrivo));
            for (Arrivi.Arrivo v : l) if (v.quando <= w[1] + 60) { tutti.add(v); vicino = Math.min(vicino, v.quando - ora); }
        }
        tutti.sort(Comparator.comparingLong(v -> v.quando));
        StringBuilder b = new StringBuilder(problema);
        Set<String> visti = new HashSet<>(); int righe = 0;
        for (Arrivi.Arrivo v : tutti) {
            if (righe == 6 || !visti.add(v.corsa + v.fermata)) continue;
            if (b.length() > 0) b.append('\n');
            b.append(v.nomeLinea).append(" · ").append(v.minuti(ora)).append(" min · ").append(v.fonte == Arrivi.ORARIO ? "solo da orario" : ora(v.quando)); righe++;
        }
        if (righe == 0) { if (b.length() > 0) b.append('\n'); b.append("Nessun arrivo previsto in questa fascia"); }
        getSystemService(NotificationManager.class).notify(1, fissa(righe == 0 ? "Controllo i bus" : "Prossimi arrivi", b.toString()));
        h.postDelayed(giro, t == null ? Math.min(60, 20 * Math.max(1, errori)) * 1000L : vicino < 15 * 60 ? 40000 : 60000);
    }

    static String titolo(Arrivi.Arrivo v, long ora) {
        int m = v.minuti(ora);
        return v.nomeLinea + (v.capolinea ? " parte " : " arriva ") + (m < 1 ? "adesso" : "tra " + m + " min");
    }
    static String dettaglio(Arrivi.Arrivo v) {
        String s = v.nomeFermata + ", alle " + ora(v.quando) + " verso " + v.verso;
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
