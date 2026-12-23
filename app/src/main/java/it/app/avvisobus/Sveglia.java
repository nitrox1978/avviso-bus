package it.app.avvisobus;

import android.app.*;
import android.content.*;
import android.os.*;
import it.app.avvisobus.core.*;

/** Mette la sveglia per il prossimo controllo e lo fa partire. */
public class Sveglia extends BroadcastReceiver {
    static final String SCATTA = "it.app.avvisobus.SCATTA";

    @Override public void onReceive(Context c, Intent i) {
        // tiene acceso il processore giusto il tempo di passare la mano al servizio
        c.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "avvisobus:sveglia").acquire(10000);
        programma(c);
    }

    static boolean esatte(Context c) { return Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager.class).canScheduleExactAlarms(); }

    static void programma(Context c) {
        long ora = System.currentTimeMillis() / 1000, prossimo = 0; boolean adesso = false;
        if (Archivio.fileRete(c).exists()) for (Avviso a : Archivio.avvisi(c)) {
            if (a.inCorso(ora, Arrivi.ROMA) != null) { adesso = true; continue; }
            long q = a.prossimoControllo(ora, Arrivi.ROMA);
            if (q > 0 && (prossimo == 0 || q < prossimo)) prossimo = q;
        }
        if (!adesso) { metti(c, prossimo); return; }
        // sveglia di scorta: se il telefono chiude il servizio, lo riaccende. Il servizio poi la sposta al controllo successivo
        metti(c, prossimo == 0 ? ora + 600 : Math.min(prossimo, ora + 600));
        try { c.startForegroundService(new Intent(c, ServizioAvvisi.class)); } catch (RuntimeException e) { metti(c, ora + 60); }
    }

    /** Unica sveglia dell'app, in secondi epoch; 0 la toglie. */
    static void metti(Context c, long quando) {
        AlarmManager m = c.getSystemService(AlarmManager.class);
        PendingIntent p = PendingIntent.getBroadcast(c, 1, new Intent(c, Sveglia.class).setAction(SCATTA), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (quando == 0) m.cancel(p);
        else if (esatte(c)) m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando * 1000, p);
        else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando * 1000, p);
    }
}
