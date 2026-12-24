package it.app.avvisobus.core;

import java.util.*;

/** Decide quando suonare: una volta sola per ogni mezzo e per ogni anticipo scelto. */
public class Notifiche {
    private final Set<String> date = new HashSet<>();

    public static class Suono { public Arrivi.Arrivo arrivo; public int soglia; }

    /** Restituisce gli avvisi da dare adesso; quelli già dati non tornano. */
    public List<Suono> da(Avviso a, List<Arrivi.Arrivo> arrivi, long[] finestra, long ora) {
        List<Suono> l = new ArrayList<>();
        List<Integer> s = new ArrayList<>(a.soglie);
        Collections.sort(s);
        for (Arrivi.Arrivo v : arrivi) {
            if (v.fonte == Arrivi.ORARIO || v.quando < finestra[0] - 60 || v.quando > finestra[1] + 60) continue;
            long manca = v.quando - ora;
            for (int i = 0; i < s.size(); i++) {
                if (manca > s.get(i) * 60L + 20) continue;
                String k = a.id + "|" + finestra[0] + "|" + v.corsa + "|" + (v.vicina ? Vicino.QUI : v.fermata) + "|";
                if (!date.contains(k + s.get(i))) { Suono x = new Suono(); x.arrivo = v; x.soglia = s.get(i); l.add(x); }
                for (int j = i; j < s.size(); j++) date.add(k + s.get(j));
                break;
            }
        }
        return l;
    }
}
