package it.app.avvisobus;

import android.app.*;
import android.content.*;
import android.os.Build;
import it.app.avvisobus.core.*;

/** Mette la sveglia per il prossimo controllo e lo fa partire. */
public class Sveglia extends BroadcastReceiver {
    static final String SCATTA = "it.app.avvisobus.SCATTA";

    @Override public void onReceive(Context c, Intent i) { programma(c); }

    static boolean esatte(Context c) { return Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms(); }

    static void programma(Context c) {
        long ora = System.currentTimeMillis() / 1000, prossimo = 0; boolean adesso = false;
        if (Archivio.fileRete(c).exists()) for (Avviso a : Archivio.avvisi(c)) {
            if (a.inCorso(ora, Arrivi.ROMA) != null) { adesso = true; continue; }
            long q = a.prossimoControllo(ora, Arrivi.ROMA);
            if (q > 0 && (prossimo == 0 || q < prossimo)) prossimo = q;
        }
        AlarmManager m = c.getSystemService(AlarmManager.class);
        PendingIntent p = PendingIntent.getBroadcast(c, 1, new Intent(c, Sveglia.class).setAction(SCATTA), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        m.cancel(p);
        boolean avviato = false;
        if (adesso) try { c.startForegroundService(new Intent(c, ServizioAvvisi.class)); avviato = true; } catch (RuntimeException e) { prossimo = ora + 60; }
        // con il servizio acceso una sveglia di scorta lo riaccende se il telefono lo chiude
        if (avviato && (prossimo == 0 || prossimo > ora + 600)) prossimo = ora + 600;
        if (prossimo == 0) return;
        if (esatte(c)) m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prossimo * 1000, p);
        else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prossimo * 1000, p);
    }
}
