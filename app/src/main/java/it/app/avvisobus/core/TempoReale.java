package it.app.avvisobus.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Lettura dei file GTFS-Realtime (.pb) senza librerie esterne. */
public class TempoReale {
    public static final int STATO_ASSENTE = -1;

    public static class Passaggio { public int seq = -1, stato; public String fermata = ""; public Integer ritArr, ritPart; public long arr, part; }
    public static class Aggiornamento {
        public String corsa = "", linea = "", data = ""; public int dir = -1, stato; public Integer ritardo; public long ora;
        public List<Passaggio> passaggi = new ArrayList<>();
    }
    public static class Mezzo {
        public String corsa = "", linea = "", data = "", fermata = "", id = "", sigla = "";
        public int dir = -1, seq = -1, stato = 2; public double lat, lon; public long ora;
    }

    public long ora;
    public final List<Aggiornamento> aggiornamenti = new ArrayList<>();
    public final List<Mezzo> mezzi = new ArrayList<>();

    /** Aggiunge a questo oggetto il contenuto di un file. */
    public void leggi(byte[] b) throws IOException {
        long oraFile = 0;
        Pb p = new Pb(b, 0, b.length);
        while (p.avanti()) {
            if (p.campo == 1) { Pb h = p.dentro(); while (h.avanti()) if (h.campo == 3) oraFile = h.num; }
            else if (p.campo == 2) {
                Pb e = p.dentro();
                while (e.avanti()) {
                    if (e.campo == 3) aggiornamenti.add(aggiornamento(e.dentro()));
                    else if (e.campo == 4) mezzi.add(mezzo(e.dentro()));
                }
            }
        }
        if (oraFile == 0) throw new IOException("Risposta non valida dal servizio in tempo reale");
        ora = ora == 0 ? oraFile : Math.min(ora, oraFile);
    }

    private static Aggiornamento aggiornamento(Pb p) throws IOException {
        Aggiornamento a = new Aggiornamento();
        while (p.avanti()) switch (p.campo) {
            case 1: {
                Pb t = p.dentro();
                while (t.avanti()) switch (t.campo) {
                    case 1: a.corsa = t.testo(); break; case 3: a.data = t.testo(); break; case 4: a.stato = (int) t.num; break;
                    case 5: a.linea = t.testo(); break; case 6: a.dir = (int) t.num; break; default:
                }
                break;
            }
            case 2: {
                Pb s = p.dentro(); Passaggio x = new Passaggio();
                while (s.avanti()) switch (s.campo) {
                    case 1: x.seq = (int) s.num; break;
                    case 2: { Pb t = s.dentro(); while (t.avanti()) { if (t.campo == 1) x.ritArr = (int) t.num; else if (t.campo == 2) x.arr = t.num; } break; }
                    case 3: { Pb t = s.dentro(); while (t.avanti()) { if (t.campo == 1) x.ritPart = (int) t.num; else if (t.campo == 2) x.part = t.num; } break; }
                    case 4: x.fermata = s.testo(); break;
                    case 5: x.stato = (int) s.num; break; default:
                }
                a.passaggi.add(x);
                break;
            }
            case 4: a.ora = p.num; break;
            case 5: a.ritardo = (int) p.num; break;
            default:
        }
        return a;
    }

    private static Mezzo mezzo(Pb p) throws IOException {
        Mezzo m = new Mezzo();
        while (p.avanti()) switch (p.campo) {
            case 1: {
                Pb t = p.dentro();
                while (t.avanti()) switch (t.campo) {
                    case 1: m.corsa = t.testo(); break; case 3: m.data = t.testo(); break;
                    case 5: m.linea = t.testo(); break; case 6: m.dir = (int) t.num; break; default:
                }
                break;
            }
            case 2: {
                Pb t = p.dentro();
                while (t.avanti()) { if (t.campo == 1) m.lat = t.decimale(); else if (t.campo == 2) m.lon = t.decimale(); }
                break;
            }
            case 3: m.seq = (int) p.num; break;
            case 4: m.stato = (int) p.num; break;
            case 5: m.ora = p.num; break;
            case 7: m.fermata = p.testo(); break;
            case 8: { Pb t = p.dentro(); while (t.avanti()) { if (t.campo == 1) m.id = t.testo(); else if (t.campo == 2) m.sigla = t.testo(); } break; }
            default:
        }
        return m;
    }

    /** Lettore minimo del formato Protocol Buffers. */
    static class Pb {
        final byte[] b; int i; final int fine; int campo, tipo, da, a; long num;
        Pb(byte[] b, int da, int a) { this.b = b; this.i = da; this.fine = a; }
        boolean avanti() throws IOException {
            if (i >= fine) return false;
            long k = varint(); campo = (int) (k >>> 3); tipo = (int) (k & 7);
            switch (tipo) {
                case 0: num = varint(); break;
                case 1: num = fisso(8); break;
                case 5: num = fisso(4); break;
                case 2: { long n = varint(); if (n < 0 || n > fine - i) throw new IOException("Dati in tempo reale incompleti"); da = i; a = i += (int) n; break; }
                default: throw new IOException("Dati in tempo reale non leggibili");
            }
            return true;
        }
        long varint() throws IOException {
            long v = 0;
            for (int s = 0; s < 70; s += 7) {
                if (i >= fine) throw new IOException("Dati in tempo reale incompleti");
                byte x = b[i++]; v |= (long) (x & 0x7f) << s;
                if (x >= 0) return v;
            }
            throw new IOException("Dati in tempo reale non leggibili");
        }
        long fisso(int n) throws IOException {
            if (i + n > fine) throw new IOException("Dati in tempo reale incompleti");
            long v = 0; for (int k = 0; k < n; k++) v |= (long) (b[i++] & 0xff) << (8 * k); return v;
        }
        double decimale() { return tipo == 5 ? Float.intBitsToFloat((int) num) : Double.longBitsToDouble(num); }
        Pb dentro() throws IOException { if (tipo != 2) throw new IOException("Dati in tempo reale non leggibili"); return new Pb(b, da, a); }
        String testo() throws IOException { if (tipo != 2) throw new IOException("Dati in tempo reale non leggibili"); return new String(b, da, a - da, StandardCharsets.UTF_8); }
    }
}
