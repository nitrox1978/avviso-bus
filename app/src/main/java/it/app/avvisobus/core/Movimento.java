package it.app.avvisobus.core;

import java.util.ArrayDeque;
import java.util.Deque;

/** Capisce se si è già su un mezzo: in quel caso la "fermata più vicina" cambia di continuo e non deve suonare. */
public class Movimento {
    private static final int DIMENTICA = 240, CALMA = 75;
    private final Deque<Posizione> storia = new ArrayDeque<>();
    private boolean veloce = false;

    public synchronized void aggiungi(Posizione p) {
        Posizione u = storia.peekLast();
        if (u != null && p.quando <= u.quando) return;
        while (!storia.isEmpty() && p.quando - storia.peekFirst().quando > DIMENTICA) storia.pollFirst();
        // dopo un buco lungo (metro, galleria) si riparte da capo: chi esce dalla metro deve ricevere subito gli avvisi
        if (storia.isEmpty()) veloce = p.velocita > 5;
        else if (!veloce) {
            Posizione q = primaDi(p, 30);
            veloce = p.velocita > 5 || q != null && p.metri(q) > 150 + p.precisione + q.precisione && p.metri(q) / (p.quando - q.quando) > 3.5;
        } else if (p.velocita <= 2.5) {
            Posizione q = primaDi(p, CALMA);
            if (q != null && p.metri(q) / (p.quando - q.quando) < 2) { veloce = false; storia.clear(); }
        }
        storia.addLast(p);
    }
    /** La posizione più recente tra quelle prese almeno tot secondi prima. */
    private Posizione primaDi(Posizione p, int secondi) {
        Posizione q = null;
        for (Posizione x : storia) if (p.quando - x.quando >= secondi) q = x;
        return q;
    }
    public synchronized boolean veloce(long ora) { return veloce && !storia.isEmpty() && ora - storia.peekLast().quando <= DIMENTICA; }
}
