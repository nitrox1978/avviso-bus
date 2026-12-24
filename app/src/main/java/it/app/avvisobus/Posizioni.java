package it.app.avvisobus;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;
import it.app.avvisobus.core.*;
import java.util.*;
import java.util.concurrent.*;

/** Legge la posizione del telefono solo quando serve: prima con Wi-Fi e celle, col GPS solo se non basta. */
class Posizioni {
    static final Vicino vicino = new Vicino();
    static final Movimento movimento = new Movimento();
    private static volatile Posizione ultima;

    private static boolean ha(Context c, String p) { return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    /** no, approssimata, uso (solo con l'app aperta), sempre */
    static String permesso(Context c) {
        if (!ha(c, Manifest.permission.ACCESS_FINE_LOCATION)) return ha(c, Manifest.permission.ACCESS_COARSE_LOCATION) ? "approssimata" : "no";
        return Build.VERSION.SDK_INT < 29 || ha(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ? "sempre" : "uso";
    }

    static boolean accesa(Context c) {
        LocationManager m = c.getSystemService(LocationManager.class);
        if (Build.VERSION.SDK_INT >= 28) return m.isLocationEnabled();
        return m.isProviderEnabled(LocationManager.GPS_PROVIDER) || m.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    static Posizione ultima() { return ultima; }
    static boolean vecchia(int secondi) { Posizione p = ultima; return p == null || System.currentTimeMillis() / 1000 - p.quando > secondi; }
    static boolean veloce() { return movimento.veloce(System.currentTimeMillis() / 1000); }

    /** Posizione non più vecchia dei secondi indicati, se possibile; altrimenti l'ultima conosciuta. Può richiedere alcuni secondi. */
    static synchronized Posizione leggi(Context c, int etaMassima) {
        if (!vecchia(etaMassima)) return ultima;
        String permesso = permesso(c);
        if (!permesso.equals("sempre") && !(permesso.equals("uso") && MainActivity.visibile)) return ultima;
        try {
            LocationManager m = c.getSystemService(LocationManager.class);
            List<String> fonti = m.getProviders(true);
            Location buona = null;
            for (String f : fonti) {
                Location l = m.getLastKnownLocation(f);
                if (l != null && eta(l) <= etaMassima && precisione(l) <= 100 && (buona == null || eta(l) < eta(buona))) buona = l;
            }
            if (buona == null) {
                String rapida = fonti.contains("fused") ? "fused" : fonti.contains(LocationManager.NETWORK_PROVIDER) ? LocationManager.NETWORK_PROVIDER : null;
                if (rapida != null) buona = chiedi(m, rapida, 8);
                if ((buona == null || precisione(buona) > 100) && fonti.contains(LocationManager.GPS_PROVIDER)) {
                    Location g = chiedi(m, LocationManager.GPS_PROVIDER, 15);
                    if (g != null && (buona == null || precisione(g) < precisione(buona))) buona = g;
                }
            }
            // una posizione troppo vaga (celle, sottoterra) farebbe scegliere una fermata a caso
            if (buona != null && precisione(buona) <= 300) {
                Posizione p = new Posizione(buona.getLatitude(), buona.getLongitude(), precisione(buona), buona.hasSpeed() ? buona.getSpeed() : -1, System.currentTimeMillis() / 1000 - eta(buona));
                if (ultima == null || p.quando > ultima.quando) { ultima = p; movimento.aggiungi(p); }
            }
        } catch (SecurityException | IllegalArgumentException ignorata) { }
        return ultima;
    }

    private static float precisione(Location l) { return l.hasAccuracy() ? l.getAccuracy() : 1000; }
    private static long eta(Location l) { return Math.max(0, (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1000000000L); }

    @SuppressWarnings("deprecation")
    private static Location chiedi(LocationManager m, String fonte, int secondi) throws SecurityException {
        CountDownLatch pronto = new CountDownLatch(1); Location[] esito = new Location[1];
        CancellationSignal annulla = new CancellationSignal();
        LocationListener vecchio = null;
        if (Build.VERSION.SDK_INT >= 30) m.getCurrentLocation(fonte, annulla, Runnable::run, l -> { esito[0] = l; pronto.countDown(); });
        else {
            vecchio = new LocationListener() {
                @Override public void onLocationChanged(Location l) { esito[0] = l; pronto.countDown(); }
                @Override public void onStatusChanged(String p, int s, Bundle b) { }
                @Override public void onProviderEnabled(String p) { }
                @Override public void onProviderDisabled(String p) { pronto.countDown(); }
            };
            m.requestSingleUpdate(fonte, vecchio, Looper.getMainLooper());
        }
        try { pronto.await(secondi, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        if (vecchio != null) m.removeUpdates(vecchio); else annulla.cancel();
        return esito[0];
    }
}
