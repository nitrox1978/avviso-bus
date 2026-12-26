# Avviso Bus

App Android che avvisa quando il bus sta per arrivare alla fermata, nei giorni e nella fascia oraria scelti.

- Usa i dati aperti di Roma Servizi per la Mobilità (orari, previsioni, posizione dei mezzi).
- Linee, fermate, avvisi e posizione restano solo sul telefono.
- L'APK viene compilato da GitHub Actions e pubblicato tra le release.
- `prove/` contiene le prove della logica su una rete inventata e il controllo sui dati veri.

La chiave in `app/prova.keystore` è una chiave di prova pubblica: serve solo a installare gli aggiornamenti sopra la versione precedente.

Il traffico sulla mappa usa TomTom con una chiave personale, che si inserisce nell'app e non è contenuta in questo repository.

Mappa: © collaboratori di OpenStreetMap. Libreria Leaflet (licenza BSD-2).
