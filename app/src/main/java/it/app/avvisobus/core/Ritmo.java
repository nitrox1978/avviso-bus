package it.app.avvisobus.core;

import java.util.List;

/** Ogni quanto controllare: raramente se il bus è lontano, al momento giusto se sta per scattare un avviso. */
public class Ritmo {
    public static final int MINIMO = 30, NORMALE = 60, VICINO = 90, MASSIMO = 300;

    /** Secondi che mancano al prossimo avviso da dare; Long.MAX_VALUE se non ce ne sono in vista. */
    public static long alProssimoAvviso(Avviso a, List<Arrivi.Arrivo> arrivi, long[] finestra, long ora) {
        long m = Long.MAX_VALUE;
        for (Arrivi.Arrivo v : arrivi) {
            if (v.quando < finestra[0] - 60 || v.quando > finestra[1] + 60) continue;
            for (int s : a.soglie) { long x = v.quando - ora - s * 60L; if (x > 20) m = Math.min(m, x); }
        }
        return m;
    }

    /** Secondi da aspettare prima del prossimo controllo. */
    public static int attesa(Avviso a, List<Arrivi.Arrivo> arrivi, long[] finestra, long ora) {
        long x = alProssimoAvviso(a, arrivi, finestra, ora), w;
        if (x == Long.MAX_VALUE) w = MASSIMO;
        else if (x <= 100) w = Math.max(MINIMO, x - 10);
        else w = Math.max(NORMALE, x / 2);
        int minima = a.soglie.stream().min(Integer::compare).orElse(5);
        for (Arrivi.Arrivo v : arrivi) if (v.fonte != Arrivi.ORARIO && v.quando >= ora && v.quando - ora <= minima * 60L + 20) w = Math.min(w, VICINO);
        w = Math.min(w, Math.max(MINIMO, finestra[1] - ora + 1));
        return (int) Math.max(MINIMO, Math.min(MASSIMO, w));
    }
}
