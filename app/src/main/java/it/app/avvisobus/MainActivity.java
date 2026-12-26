package it.app.avvisobus;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.webkit.*;
import it.app.avvisobus.core.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.net.UnknownHostException;

/** Le schermate sono in assets/index.html; qui c'è il ponte con il telefono. */
public class MainActivity extends Activity {
    private static final String CASA = "https://appassets.androidplatform.net/";
    private WebView web;
    static volatile boolean visibile = false;
    private final ExecutorService lavori = Executors.newSingleThreadExecutor(), luogo = Executors.newSingleThreadExecutor();
    private static volatile boolean scaricoInCorso = false;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ServizioAvvisi.canali(this);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.getSettings().setUserAgentString(Internet.AGENTE);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest q) {
                String u = q.getUrl().toString();
                if (!u.startsWith(CASA)) return null;
                List<String> parti = q.getUrl().getPathSegments();
                if (parti.size() == 4 && parti.get(0).equals("traffico")) return immagineTraffico(parti);
                String nome = q.getUrl().getLastPathSegment();
                String tipo = nome == null ? "" : nome.endsWith(".html") ? "text/html" : nome.endsWith(".js") ? "text/javascript" : nome.endsWith(".css") ? "text/css" : "";
                try { return new WebResourceResponse(tipo, "UTF-8", getAssets().open(String.valueOf(nome))); }
                catch (IOException e) { return new WebResourceResponse("text/plain", "UTF-8", 404, "Assente", null, new ByteArrayInputStream(new byte[0])); }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest q) {
                if (q.getUrl().toString().startsWith(CASA)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, q.getUrl())); } catch (ActivityNotFoundException ignorata) { }
                return true;
            }
        });
        web.addJavascriptInterface(new Ponte(), "Telefono");
        setContentView(web);
        web.loadUrl(CASA + "index.html");
    }

    @Override protected void onResume() { super.onResume(); visibile = true; web.onResume(); web.resumeTimers(); js("tornato()"); lavori.execute(() -> Sveglia.programma(this)); }
    @Override protected void onPause() { visibile = false; web.evaluateJavascript("typeof inPausa==='function'&&inPausa()", null); web.onPause(); web.pauseTimers(); super.onPause(); }
    @Override protected void onDestroy() { lavori.shutdown(); luogo.shutdown(); web.destroy(); super.onDestroy(); }
    @Override public void onRequestPermissionsResult(int c, String[] p, int[] g) { js("tornato()"); }
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { web.evaluateJavascript("indietro()", r -> { if (!"true".equals(r)) finish(); }); }

    private void js(String s) { runOnUiThread(() -> { if (!isDestroyed()) web.evaluateJavascript("typeof tornato==='function'&&" + s, null); }); }

    /** Le immagini del traffico passano da qui: la chiave non arriva mai alla pagina. */
    private WebResourceResponse immagineTraffico(List<String> p) {
        try {
            String u = Archivio.traffico(this), y = p.get(3).replace(".png", "");
            if (!u.isEmpty() && (p.get(1) + p.get(2) + y).matches("[0-9]+")) {
                java.net.HttpURLConnection c = Internet.traffico(u, p.get(1), p.get(2), y);
                if (c.getResponseCode() == 200) return new WebResourceResponse("image/png", null, c.getInputStream());
                c.disconnect();
            }
        } catch (IOException ignorata) { }
        return new WebResourceResponse("text/plain", "UTF-8", 502, "Traffico non disponibile", null, new ByteArrayInputStream(new byte[0]));
    }

    private String versione() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (PackageManager.NameNotFoundException e) { return ""; } }
    private boolean notificheOk() { return getSystemService(NotificationManager.class).areNotificationsEnabled(); }
    private boolean batteriaOk() { return getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()); }

    private void vai(Intent i) { runOnUiThread(() -> { try { startActivity(i); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } }); }

    /** Dopo un rifiuto definitivo Android non mostra più la domanda: si aprono le impostazioni dell'app. */
    private void chiediPosizione(String... p) {
        runOnUiThread(() -> {
            SharedPreferences s = getPreferences(MODE_PRIVATE);
            if (s.getBoolean(p[0], false) && !shouldShowRequestPermissionRationale(p[0])) { vai(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); return; }
            s.edit().putBoolean(p[0], true).apply();
            requestPermissions(p, 2);
        });
    }

    /** Metodi chiamati dalla pagina. */
    private class Ponte {
        @JavascriptInterface public String stato() {
            try {
                JSONObject o = new JSONObject();
                Rete r = Archivio.rete(MainActivity.this);
                if (r != null) {
                    JSONArray l = new JSONArray();
                    for (Rete.Linea x : r.linee.values()) l.put(new JSONObject().put("id", x.id).put("nome", x.nome).put("tipo", x.tipo));
                    o.put("dati", new JSONObject().put("creato", r.creato).put("finoA", r.ultimoGiorno()).put("linee", l).put("nonTrovate", new JSONArray(r.nonTrovate)));
                }
                JSONArray a = new JSONArray();
                for (Avviso x : Archivio.avvisi(MainActivity.this)) a.put(x.json());
                ConnectivityManager cm = getSystemService(ConnectivityManager.class);
                return o.put("chiave", !Archivio.traffico(MainActivity.this).isEmpty()).put("traffico", Archivio.trafficoAcceso(MainActivity.this)).put("versione", versione()).put("avvisi", a).put("linee", Archivio.linee(MainActivity.this)).put("notifiche", notificheOk()).put("batteria", batteriaOk())
                        .put("sveglie", Sveglia.esatte(MainActivity.this)).put("posizione", Posizioni.permesso(MainActivity.this)).put("gps", Posizioni.accesa(MainActivity.this)).put("scarico", scaricoInCorso).put("wifi", cm.getActiveNetwork() != null && !cm.isActiveNetworkMetered()).toString();
            } catch (JSONException e) { return "{\"avvisi\":[]}"; }
        }

        @JavascriptInterface public String direzioni(String linea) {
            try {
                JSONArray o = new JSONArray(); Rete r = Archivio.rete(MainActivity.this);
                if (r != null) for (Rete.Direzione d : r.direzioni(linea)) {
                    JSONArray f = new JSONArray();
                    for (Rete.Fermata x : d.fermate) f.put(new JSONObject().put("id", x.id).put("nome", x.nome).put("codice", x.codice));
                    o.put(new JSONObject().put("dir", d.dir).put("verso", d.verso).put("fermate", f));
                }
                return o.toString();
            } catch (JSONException e) { return "[]"; }
        }

        @JavascriptInterface public void salva(String j) {
            try {
                Avviso a = Avviso.da(new JSONObject(j));
                if (a.id.isEmpty()) a.id = UUID.randomUUID().toString();
                Archivio.metti(MainActivity.this, a);
                Sveglia.programma(MainActivity.this);
            } catch (JSONException e) { js("avvisa('Avviso non salvato')"); }
        }
        @JavascriptInterface public void elimina(String id) { Archivio.togli(MainActivity.this, id); Sveglia.programma(MainActivity.this); }
        @JavascriptInterface public void accendi(String id, boolean si) {
            Avviso a = Archivio.avviso(MainActivity.this, id);
            if (a == null) return;
            a.attivo = si; a.saltaData = ""; Archivio.metti(MainActivity.this, a); Sveglia.programma(MainActivity.this);
        }

        @JavascriptInterface public void scarica(String testo) {
            List<String> l = new ArrayList<>();
            for (String s : testo.split("[,;\\n]+")) if (!s.trim().isEmpty() && !l.contains(s.trim())) l.add(s.trim());
            if (l.isEmpty() || scaricoInCorso) return;
            scaricoInCorso = true;
            lavori.execute(() -> {
                String esito = "null";
                try {
                    Rete r = Internet.orari(getCacheDir(), l, (p, t) -> js("avanzamento(" + p + "," + JSONObject.quote(t) + ")"));
                    Archivio.nuovaRete(MainActivity.this, r);
                    Archivio.linee(MainActivity.this, String.join(", ", l));
                } catch (Exception | OutOfMemoryError e) { esito = JSONObject.quote(e instanceof UnknownHostException ? "Internet non disponibile" : String.valueOf(e.getMessage())); }
                scaricoInCorso = false;
                js("scaricato(" + esito + ")");
            });
        }

        /** Arrivi per tutti gli avvisi, più i dati per la mappa. */
        @JavascriptInterface public void arrivi() {
            calcola();
            // la posizione può richiedere qualche secondo: intanto si mostra il risultato con l'ultima conosciuta
            if (Vicino.serve(Archivio.avvisi(MainActivity.this)) && Posizioni.vecchia(50)) luogo.execute(() -> {
                Posizione prima = Posizioni.ultima();
                if (Posizioni.leggi(MainActivity.this, 50) != prima) calcola();
                else js("cercato()");
            });
        }

        @JavascriptInterface public void trafficoAcceso(boolean si) { Archivio.trafficoAcceso(MainActivity.this, si); }
        @JavascriptInterface public void togliChiave() { Archivio.traffico(MainActivity.this, ""); Archivio.trafficoAcceso(MainActivity.this, false); }
        @JavascriptInterface public void provaChiave(String chiave) {
            if (!chiave.matches("[A-Za-z0-9_-]{10,200}")) { js("chiaveProvata(" + JSONObject.quote("Non sembra una chiave: deve avere solo lettere e numeri, senza spazi") + ")"); return; }
            lavori.execute(() -> {
                String esito = "null";
                try {
                    Archivio.traffico(MainActivity.this, Internet.provaChiave(chiave));
                    Archivio.trafficoAcceso(MainActivity.this, true);
                } catch (UnknownHostException | java.net.SocketTimeoutException e) { esito = JSONObject.quote("Internet non disponibile"); }
                catch (Exception e) { esito = JSONObject.quote(String.valueOf(e.getMessage())); }
                js("chiaveProvata(" + esito + ")");
            });
        }

        /** Solo il puntino azzurro sulla mappa. */
        @JavascriptInterface public void doveSono() {
            luogo.execute(() -> {
                Posizione p = Posizioni.leggi(MainActivity.this, 8);
                try { js("iosono(" + (p == null || System.currentTimeMillis() / 1000 - p.quando > Vicino.SCADUTA ? "null" : Vista.io(p)) + ")"); } catch (JSONException ignorata) { }
            });
        }

        private void calcola() {
            if (!lavori.isShutdown()) lavori.execute(() -> {
                try {
                    Rete r = Archivio.rete(MainActivity.this);
                    if (r == null) return;
                    TempoReale t = null; String errore = "";
                    try { t = Internet.tempoReale(90); } catch (Exception e) { errore = "Tempo reale non raggiungibile: vedi solo gli orari previsti"; }
                    long ora = System.currentTimeMillis() / 1000;
                    if (t != null && ora - t.ora > 600) { errore = "Dati in tempo reale fermi dalle " + ServizioAvvisi.ora(t.ora); t = null; }
                    Posizione io = Posizioni.ultima();
                    List<Avviso> risolti = new ArrayList<>();
                    for (Avviso a : Archivio.avvisi(MainActivity.this)) risolti.add(Posizioni.vicino.risolvi(r, a, io, ora));
                    js("arrivati(" + Vista.tutto(r, risolti, t, ora, errore, io, Posizioni.veloce()) + ")");
                } catch (Exception e) { js("avvisa(" + JSONObject.quote("Errore: " + e) + ")"); }
            });
        }

        @JavascriptInterface public void prova() {
            ServizioAvvisi.suona(MainActivity.this, 99, "Prova: 64 arriva tra 5 min", "Se vedi e senti questo avviso, le notifiche funzionano");
        }
        @JavascriptInterface public void permesso(String quale) {
            if (quale.equals("notifiche")) {
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !getPreferences(MODE_PRIVATE).getBoolean("chiesto", false)) {
                    getPreferences(MODE_PRIVATE).edit().putBoolean("chiesto", true).apply();
                    runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1));
                } else vai(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            } else if (quale.equals("gps")) vai(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            else if (quale.equals("posizione")) chiediPosizione(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
            else if (quale.equals("sempre") && Build.VERSION.SDK_INT >= 29) chiediPosizione(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
            else if (quale.equals("sveglie") && Build.VERSION.SDK_INT >= 31) vai(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName())));
            else vai(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
        }
    }
}
