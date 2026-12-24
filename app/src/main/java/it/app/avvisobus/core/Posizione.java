package it.app.avvisobus.core;

/** Dove si trova il telefono. Resta in memoria, non viene salvata né inviata. */
public class Posizione {
    public final double lat, lon; public final float precisione, velocita; public final long quando;
    /** precisione in metri, velocità in m/s (negativa se sconosciuta), quando in secondi epoch */
    public Posizione(double lat, double lon, float precisione, float velocita, long quando) { this.lat = lat; this.lon = lon; this.precisione = precisione; this.velocita = velocita; this.quando = quando; }

    public static double metri(double a, double b, double c, double d) {
        double x = Math.toRadians(d - b) * Math.cos(Math.toRadians((a + c) / 2)), y = Math.toRadians(c - a);
        return Math.sqrt(x * x + y * y) * 6371000;
    }
    public double metri(Posizione p) { return metri(lat, lon, p.lat, p.lon); }
}
