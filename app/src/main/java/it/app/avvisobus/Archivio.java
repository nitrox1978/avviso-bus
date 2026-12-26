package it.app.avvisobus;

import android.content.Context;
import android.content.SharedPreferences;
import it.app.avvisobus.core.*;
import org.json.JSONArray;
import java.io.File;
import java.util.*;

/** Tutto quello che l'app ricorda, solo sul telefono. */
class Archivio {
    private static Rete rete;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("avvisobus", Context.MODE_PRIVATE); }
    static File fileRete(Context c) { return new File(c.getFilesDir(), "rete.bin"); }

    static synchronized Rete rete(Context c) {
        if (rete == null && fileRete(c).exists()) try { rete = Rete.carica(fileRete(c)); } catch (Exception e) { rete = null; }
        return rete;
    }
    static synchronized void nuovaRete(Context c, Rete r) throws java.io.IOException { r.salva(fileRete(c)); rete = r; }

    static String linee(Context c) { return p(c).getString("linee", ""); }
    static void linee(Context c, String s) { p(c).edit().putString("linee", s).apply(); }

    /** Indirizzo delle immagini del traffico, chiave personale compresa: resta solo sul telefono. Vuoto se manca. */
    static String traffico(Context c) { return p(c).getString("traffico", ""); }
    static void traffico(Context c, String s) { p(c).edit().putString("traffico", s).apply(); }
    static boolean trafficoAcceso(Context c) { return p(c).getBoolean("trafficoAcceso", false); }
    static void trafficoAcceso(Context c, boolean si) { p(c).edit().putBoolean("trafficoAcceso", si).apply(); }

    static synchronized List<Avviso> avvisi(Context c) {
        List<Avviso> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("avvisi", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(Avviso.da(a.getJSONObject(i)));
        } catch (Exception ignorata) { }
        return l;
    }
    static synchronized void salva(Context c, List<Avviso> l) {
        try {
            JSONArray a = new JSONArray();
            for (Avviso x : l) a.put(x.json());
            p(c).edit().putString("avvisi", a.toString()).commit();
        } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }
    static synchronized void metti(Context c, Avviso n) {
        List<Avviso> l = avvisi(c); boolean fatto = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(n.id)) { l.set(i, n); fatto = true; }
        if (!fatto) l.add(n);
        salva(c, l);
    }
    static synchronized void togli(Context c, String id) { List<Avviso> l = avvisi(c); l.removeIf(a -> a.id.equals(id)); salva(c, l); }
    static Avviso avviso(Context c, String id) { for (Avviso a : avvisi(c)) if (a.id.equals(id)) return a; return null; }
}
