"""Crea una rete inventata (GTFS) e dati in tempo reale coerenti, per provare l'app senza internet."""
import sys, zipfile, datetime as dt
from zoneinfo import ZoneInfo
from google.transit import gtfs_realtime_pb2 as g

cartella = sys.argv[1]
ORA = dt.datetime(2026, 12, 23, 7, 0, tzinfo=ZoneInfo("Europe/Rome"))
ora = int(ORA.timestamp())
mezzanotte = ora - 7 * 3600
hms = lambda s: "%02d:%02d:%02d" % (s // 3600, s % 3600 // 60, s % 60)

linee = {"R1": ("901", 3, "Porto - Faro"), "R2": ("902", 3, ""), "MEC": ("MEC", 1, "Metro C"), "R9": ("999", 3, "")}
fermate = {f"S{i}": (f'Fermata {i}' if i != 3 else 'Piazza "Nord", lato A', 41.85 + i * .004, 12.56 + i * .003) for i in range(1, 9)}
corse, tempi = [], []
def corsa(id, linea, servizio, verso, dir, ids, partenza):
    corse.append(f"{linea},{servizio},{id},{verso},{dir}")
    for k, f in enumerate(ids):
        t = hms(partenza + k * 180)
        tempi.append(f"{id},{t},{t},{f},{(k + 1) * 10}")
andata = [f"S{i}" for i in range(1, 9)]
for h in range(5 * 60, 25 * 60, 10):                       # ogni 10 minuti, anche oltre mezzanotte
    corsa(f"A{h}", "R1", "FER", "FARO", 0, andata, h * 60)
    corsa(f"B{h}", "R1", "FER", "PORTO", 1, andata[::-1], h * 60 + 120)
    corsa(f"C{h}", "R2", "FER", "FARO", 0, ["S2", "S3", "S4", "S5"], h * 60 + 300)
    corsa(f"F{h}", "R1", "FES", "FARO", 0, andata, h * 60 + 60)
corsa("M1", "MEC", "FER", "CENTRO", 0, ["S5", "S6"], 7 * 3600 + 600)
corsa("X1", "R9", "FER", "ALTROVE", 0, ["S1", "S2"], 7 * 3600)
date = []
for d in range(-1, 20):
    x = ORA.date() + dt.timedelta(d)
    date.append(f"{'FES' if x.weekday() == 6 or x.day == 25 else 'FER'},{x:%Y%m%d},1")
with zipfile.ZipFile(cartella + "/rete.zip", "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("routes.txt", "\ufeffroute_id,agency_id,route_short_name,route_long_name,route_type\r\n" + "\r\n".join(f"{k},ATAC,{v[0]},{v[2]},{v[1]}" for k, v in linee.items()))
    z.writestr("trips.txt", "route_id,service_id,trip_id,trip_headsign,direction_id\n" + "\n".join(corse))
    z.writestr("stop_times.txt", "trip_id,arrival_time,departure_time,stop_id,stop_sequence\n" + "\n".join(tempi) + "\n")
    q = lambda s: '"' + s.replace('"', '""') + '"'
    z.writestr("stops.txt", "stop_id,stop_code,stop_name,stop_lat,stop_lon\n" + "\n".join(f"{k},7{k[1:]},{q(v[0])},{v[1]},{v[2]}" for k, v in fermate.items()))
    z.writestr("calendar_dates.txt", "service_id,date,exception_type\n" + "\n".join(date))

tu, vp = g.FeedMessage(), g.FeedMessage()
for m in (tu, vp):
    m.header.gtfs_realtime_version = "2.0"; m.header.timestamp = ora - 20
def agg(id, linea, passi, stato=0, data="20261223", dir=0):
    e = tu.entity.add(id="T" + id); t = e.trip_update.trip
    t.trip_id, t.route_id, t.start_date, t.schedule_relationship, t.direction_id = id, linea, data, stato, dir
    for seq, fermata, campi in passi:
        s = e.trip_update.stop_time_update.add(stop_sequence=seq, stop_id=fermata)
        for k, v in campi.items(): setattr(s.arrival, k, v)
def mezzo(id, linea, seq, fermata, lat, lon, eta=30, stato=2):
    e = vp.entity.add(id="V" + id); v = e.vehicle
    v.trip.trip_id, v.trip.route_id = id, linea
    v.position.latitude, v.position.longitude = lat, lon
    v.current_stop_sequence, v.stop_id, v.current_status, v.timestamp = seq, fermata, stato, ora - eta
    v.vehicle.id = v.vehicle.label = "4" + id[1:]
# Fermata di prova S5 (seq 50): orario = partenza + 12 minuti
agg("A410", "R1", [(40, "S4", {"time": ora + 120}), (50, "S5", {"time": ora + 300})]); mezzo("A410", "R1", 40, "S4", 41.8655, 12.5715)
agg("A400", "R1", [(60, "S6", {"time": ora + 60})]); mezzo("A400", "R1", 60, "S6", 41.873, 12.577)          # già passato
agg("A420", "R1", [(10, "S1", {"delay": -60})])                                                              # solo ritardo, da propagare
agg("A430", "R1", [], stato=3)                                                                               # soppressa
mezzo("A440", "R1", 10, "S1", 41.854, 12.563, stato=1)                                                       # al capolinea, senza previsione
agg("NUOVA", "R1", [(1, "S5", {"time": ora + 900}), (2, "S6", {"time": ora + 1080})])                        # corsa non in tabella
mezzo("A450", "R1", 20, "S2", 41.858, 12.566, eta=1500)                                                      # posizione vecchia, da ignorare
open(cartella + "/previsioni.pb", "wb").write(tu.SerializeToString())
open(cartella + "/mezzi.pb", "wb").write(vp.SerializeToString())
