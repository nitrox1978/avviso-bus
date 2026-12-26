'use strict';
const T = window.Telefono, $ = s => document.querySelector(s), vista = $('#vista');
const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c]));
const GG = ['L', 'M', 'M', 'G', 'V', 'S', 'D'], GIORNI = ['lunedì', 'martedì', 'mercoledì', 'giovedì', 'venerdì', 'sabato', 'domenica'];
const hm = m => String(m / 60 | 0).padStart(2, '0') + ':' + String(m % 60).padStart(2, '0');
const ora = s => new Date(s * 1000).toLocaleTimeString('it-IT', {hour: '2-digit', minute: '2-digit', timeZone: 'Europe/Rome'});
const BUS = '<svg class="bus" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 5h14v11H5zM5 11h14M8 16v3M16 16v3"/></svg>', X = '<svg viewBox="0 0 24 24"><path d="M6 6l12 12M18 6L6 18"/></svg>';
let stato = {avvisi: []}, live = null, pagina = 'casa', bozza = null, timer = 0, mappa = null, strati = null, idMappa = '', io = null, puntino = null, giroIo = 0;
const QUI = '*', segue = a => a.tratte.some(t => t.fermata === QUI), haPos = () => stato.posizione === 'uso' || stato.posizione === 'sempre';

function carica() { stato = JSON.parse(T.stato()); }
function avvisa(t) { const m = $('#messaggio'); m.textContent = t; m.hidden = false; clearTimeout(avvisa.t); avvisa.t = setTimeout(() => m.hidden = true, 4000); }
function vai(p, titolo) {
  pagina = p; $('#titolo').textContent = titolo; $('#torna').hidden = p === 'casa' || (p === 'linee' && !stato.dati); $('#imposta').hidden = $('#info').hidden = p !== 'casa';
  vista.hidden = p === 'mappa'; $('#mappa').hidden = $('#centrami').hidden = $('#traffico').hidden = p !== 'mappa'; vista.scrollTop = 0;
}
function giorniTesto(g) {
  if (g === 127) return 'tutti i giorni'; if (g === 31) return 'dal lunedì al venerdì'; if (g === 63) return 'dal lunedì al sabato'; if (g === 96) return 'sabato e domenica';
  return GIORNI.filter((_, i) => g >> i & 1).map(s => g & g - 1 ? s.slice(0, 3) : s).join(', ');
}
const tipoLinea = id => ((stato.dati && stato.dati.linee.find(l => l.id === id)) || {}).tipo;
const METRO = {A: '#c65a00', B: '#0b5cab', C: '#00793a'};
const colore = (id, nome) => tipoLinea(id) === 1 ? METRO[String(nome)[0]] || '#c65a00' : '';
const targa = (id, nome) => { const c = colore(id, nome); return `<span class="targa"${c ? ` style="background:${c}"` : ''}>${esc(nome)}</span>`; };

// ---------- Schermata principale ----------
function casa() {
  carica();
  if (!stato.dati) return linee();
  vai('casa', 'Avviso Bus');
  disegnaCasa(); aggiorna();
}
function disegnaCasa() {
  if (pagina !== 'casa') return;
  const p = [];
  if (!stato.notifiche) p.push(['notifiche', 'Le notifiche sono bloccate: senza, non posso avvisarti.', 'Permetti le notifiche']);
  if (!stato.batteria) p.push(['batteria', 'Con il risparmio batteria gli avvisi possono fermarsi e l’app consuma di più, perché deve tenere sveglio il telefono.', 'Escludi l’app dal risparmio batteria']);
  if (!stato.sveglie) p.push(['sveglie', 'Senza il permesso per le sveglie il controllo può partire in ritardo.', 'Permetti le sveglie']);
  if (stato.avvisi.some(segue)) {
    if (!haPos()) p.push(['posizione', stato.posizione === 'approssimata' ? 'Per trovare la fermata più vicina serve la posizione precisa, non quella approssimativa.' : 'Per trovare la fermata più vicina devo sapere dove sei.', 'Permetti la posizione']);
    else if (stato.posizione === 'uso') p.push(['sempre', 'A schermo spento non posso leggere la posizione. Scegli “Consenti sempre” per ricevere gli avvisi con il telefono in tasca.', 'Consenti sempre la posizione']);
    if (!stato.gps) p.push(['gps', 'La posizione del telefono è spenta.', 'Accendi la posizione']);
  }
  let h = p.map(x => `<div class="fascia">${x[1]}<button data-permesso="${x[0]}">${x[2]}</button></div>`).join('');
  if (live && live.errore) h += `<div class="fascia">${esc(live.errore)}</div>`;
  const fine = stato.dati.finoA, d = new Date(Date.now() + 2 * 864e5), lim = '' + d.getFullYear() + String(d.getMonth() + 1).padStart(2, '0') + String(d.getDate()).padStart(2, '0');
  if (fine < lim || Date.now() - stato.dati.creato > 15 * 864e5) h += `<div class="fascia">Gli orari previsti sono vecchi. Aggiornali con il Wi-Fi.<button data-vai="linee">Aggiorna gli orari</button></div>`;
  h += stato.avvisi.map(scheda).join('') || '<h3>Nessun avviso</h3><p class="nota">Scegli linea, fermata e fascia oraria: in quella fascia il telefono controlla i bus e ti avvisa quando il tuo sta per arrivare.</p>';
  vista.innerHTML = h + '<div class="fondo"><button class="pieno" data-nuovo>Nuovo avviso</button></div>';
}
function scheda(a) {
  const v = live && live.avvisi[a.id], n = a.nome || a.tratte.map(t => t.nomeLinea).join(' o ') + (a.tratte[0].fermata === QUI ? ' vicino a te' : ' da ' + a.tratte[0].nomeFermata);
  const seg = segue(a), attesa = seg && haPos() && stato.gps && live && !live.io && !cercata;
  const note = !v || !seg ? '' : attesa ? '<p class="nota">Cerco dove sei…</p>' : (live.veloce ? '<p class="nota">Sei in viaggio: gli avvisi sulla posizione sono in pausa.</p>' : '') + v.note.map(n => `<p class="nota">${esc(n.nome)} verso ${esc(n.verso)}: ${esc(n.testo)}</p>`).join('');
  const l = !v ? '<li><span class="nota" style="grid-column:1/-1">Cerco i prossimi arrivi…</span></li>' : v.arrivi.filter(r => r.quando > Date.now() / 1000 - 45).slice(0, 6).map(riga).join('') || (seg && v.note.length ? '' : '<li><span class="nota" style="grid-column:1/-1">Nessun passaggio nelle prossime 3 ore</span></li>');
  return `<section class="avviso${a.attivo ? '' : ' spento'}"><div class="testa"><div><h2>${esc(n)}</h2><p class="nota">${a.attivo ? 'Avvisa' : 'Avviso spento,'} ${giorniTesto(a.giorni)}, ${hm(a.inizio)}–${hm(a.fine)}</p></div>
  <button class="leva" role="switch" aria-checked="${a.attivo}" aria-label="Avviso attivo" data-leva="${esc(a.id)}"><i></i></button></div>
  ${note}<ul class="arrivi">${l}</ul><div class="azioni"><button data-mappa="${esc(a.id)}">Vedi sulla mappa</button><button data-modifica="${esc(a.id)}">Modifica</button></div></section>`;
}
function riga(r) {
  const m = Math.max(0, Math.floor((r.quando - Date.now() / 1000) / 60)), k = r.mancanti;
  const come = r.fonte === 0 ? 'da orario, non confermato' : r.fonte === 1 ? 'stima, posizione non trasmessa' : r.capolinea && k === 0 ? 'al capolinea' : k === 0 ? 'in arrivo alla fermata' : k > 0 ? `a ${k} fermat${k === 1 ? 'a' : 'e'}` : 'in viaggio';
  let s = '';
  if (r.fonte === 2 && k > 0) {
    const tot = Math.max(5, Math.min(k, 8)), prima = Math.max(0, tot - k);
    s = `<div class="strada" aria-hidden="true">${'<i></i>'.repeat(prima)}${BUS}${'<i class="dopo"></i>'.repeat(Math.min(k, 8))}<span class="tua"></span></div>`;
  }
  const min = m < 1 ? '<small>adesso</small>' : m > 59 ? ora(r.quando) : `${m}<small>min</small>`;
  return `<li class="${r.fonte === 0 ? 'orario' : ''}">${targa(r.linea, r.nomeLinea)}<div class="dove"><b>${esc(r.nomeFermata)}</b>${r.vicina ? `<span>verso ${esc(r.verso)}, a ${r.metri} m da te</span><br>` : ''}<span>${m > 59 ? '' : ora(r.quando) + ', '}${come}</span></div><div class="min">${min}</div>${s}</li>`;
}
let conta = 0, cercata = false;
function cercato() { cercata = true; ridisegna(); }
function ridisegna() { if (pagina !== 'casa') return; const y = vista.scrollTop; disegnaCasa(); vista.scrollTop = y; }
function aggiorna() {              // scarica una volta al minuto, i minuti scorrono da soli ogni 20 secondi
  inPausa(); if (pagina !== 'casa' && pagina !== 'mappa') return;
  if (stato.avvisi.length) T.arrivi();
  timer = setTimeout(aggiorna, 60000); conta = setInterval(ridisegna, 20000);
  if (pagina === 'mappa' && traffico && Date.now() - oraTraffico > 110000) { oraTraffico = Date.now(); traffico.redraw(); }
  if (pagina === 'mappa' && haPos()) { T.doveSono(); giroIo = setInterval(() => T.doveSono(), 10000); }
}
function inPausa() { clearTimeout(timer); clearInterval(conta); clearInterval(giroIo); }
function arrivati(o) { live = o; if (o.io) io = o.io; if (pagina === 'casa') ridisegna(); else if (pagina === 'mappa') disegnaMappa(); }

// ---------- Mappa ----------
function iosono(p) { if (p) { io = p; segnaIo(); if (vaiDaMe) { vaiDaMe = false; mappa.setView([p.lat, p.lon], 16); } } else if (vaiDaMe) { vaiDaMe = false; avvisa('Posizione non trovata'); } }
let vaiDaMe = false;
function segnaIo() {
  if (!mappa || !io) return;
  if (!puntino) puntino = {alone: L.circle([io.lat, io.lon], {radius: 1, stroke: false, fillColor: '#1e9bff', fillOpacity: .18, interactive: false}).addTo(mappa),
    punto: L.marker([io.lat, io.lon], {zIndexOffset: 1000, icon: L.divIcon({className: 'io', iconSize: [20, 20]})}).addTo(mappa)};
  puntino.alone.setLatLng([io.lat, io.lon]).setRadius(io.precisione);
  puntino.punto.setLatLng([io.lat, io.lon]).bindPopup('Sei qui<br>Posizione delle ' + ora(io.quando));
}
$('#centrami').onclick = () => {
  if (!haPos()) return T.permesso('posizione');
  if (!stato.gps) return T.permesso('gps');
  vaiDaMe = true; if (io) mappa.setView([io.lat, io.lon], 16); T.doveSono();
};
let traffico = null, oraTraffico = 0;
function mostraTraffico() {        // solo con la mappa aperta: le immagini stanno sopra le strade e sotto bus e fermate
  const si = !!(stato.chiave && stato.traffico);
  $('#traffico').setAttribute('aria-pressed', si);
  if (si === !!traffico) return;
  if (!si) { traffico.remove(); traffico = null; return; }
  let detto = false; oraTraffico = Date.now();
  traffico = L.tileLayer('traffico/{z}/{x}/{y}.png?t={t}', {t: () => Math.floor(oraTraffico / 1000), maxZoom: 19, zIndex: 5, opacity: .85, attribution: 'Traffico © TomTom'}).addTo(mappa);
  traffico.on('tileerror', () => { if (!detto && pagina === 'mappa') { detto = true; avvisa('Traffico non disponibile. Controlla internet e la chiave nelle impostazioni.'); } });
}
$('#traffico').onclick = () => {
  if (!stato.chiave) { linee(); $('#chiave').scrollIntoView({block: 'center'}); $('#chiave').focus(); return avvisa('Prima incolla qui la tua chiave TomTom'); }
  T.trafficoAcceso(!stato.traffico); carica(); mostraTraffico(); disegnaMappa();
};
function apriMappa(id) {
  idMappa = id; vai('mappa', 'Dove sono i bus');
  if (!mappa) {
    mappa = L.map('mappa', {zoomControl: false}).setView([41.89, 12.49], 12);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {maxZoom: 19, attribution: '© OpenStreetMap'}).addTo(mappa);
    strati = L.layerGroup().addTo(mappa);
  }
  mappa.invalidateSize(); mostraTraffico(); segnaIo(); disegnaMappa(true); aggiorna();
}
function disegnaMappa(centra) {
  const v = live && live.avvisi[idMappa]; if (!v) return;
  segnaIo(); strati.clearLayers(); const punti = [];
  v.tratte.forEach((t, i) => {
    const p = t.percorso.map(x => [x[0], x[1]]), c = colore(t.linea, t.nome) || (i % 2 ? '#c65a00' : '#7a1522');
    L.polyline(p, {color: c, weight: traffico ? 2 : 5, opacity: .7}).addTo(strati);
    t.percorso.forEach(x => L.circleMarker([x[0], x[1]], {radius: 4, color: '#7a1522', weight: 2, fillColor: '#fff', fillOpacity: 1}).bindPopup(esc(x[2])).addTo(strati));
    if (t.lat) { L.circleMarker([t.lat, t.lon], {radius: 10, color: '#fff', weight: 3, fillColor: '#7a1522', fillOpacity: 1}).bindPopup(`<b>${esc(t.nome)}</b> ${esc(t.fermata)}`).addTo(strati); punti.push([t.lat, t.lon]); }
  });
  v.mezzi.forEach(m => { L.marker([m.lat, m.lon], {zIndexOffset: 500, icon: L.divIcon({className: 'sulbus', html: esc(m.nome), iconSize: [44, 28]})}).bindPopup(`Linea ${esc(m.nome)}, vettura ${esc(m.sigla)}<br>Vista alle ${ora(m.ora)}`).addTo(strati); punti.push([m.lat, m.lon]); });
  if (io && v.tratte.some(t => t.lat && L.latLng(t.lat, t.lon).distanceTo([io.lat, io.lon]) < 3000)) punti.push([io.lat, io.lon]);
  if (centra === true && punti.length) mappa.fitBounds(punti, {padding: [40, 40], maxZoom: 15});
  if (!v.mezzi.length && centra === true) avvisa('Nessun mezzo sta trasmettendo la posizione su questa linea');
}

// ---------- Linee e orari ----------
function linee() {
  vai('linee', stato.dati ? 'Linee e orari' : 'Le tue linee');
  const d = stato.dati;
  vista.innerHTML = `<h3>Quali linee usi?</h3><p class="nota">Scrivile separate da una virgola. Per la metropolitana basta la lettera.</p>
  <label for="q">Linee</label><input id="q" autocomplete="off" placeholder="64, 85, A" value="${esc(stato.linee || '')}">
  <button class="pieno" id="scarica">Scarica gli orari</button><p class="nota">Scarica l’archivio di tutta Roma, alcune decine di MB: ${stato.wifi ? 'sei in Wi-Fi, va bene.' : '<b>non sei in Wi-Fi</b>, userà i dati del telefono.'} Tieni l’app aperta finché finisce.</p><div id="stato"></div>`
    + (d ? `<h3>Orari sul telefono</h3><p>${d.linee.map(l => targa(l.id, l.nome)).join(' ')}</p><p class="nota">Scaricati il ${new Date(d.creato).toLocaleDateString('it-IT')}.</p><h3>Traffico sulla mappa</h3><div id="boxchiave"></div><h3>Notifiche</h3><button class="vuoto" id="prova">Prova una notifica</button>` : '');
  $('#scarica').onclick = () => { const q = $('#q').value.trim(); if (!q) return avvisa('Scrivi almeno una linea'); $('#scarica').disabled = true; avanzamento(0, 'Mi collego'); T.scarica(q); };
  if (d) boxChiave();
  if (d) $('#prova').onclick = () => { if (!stato.notifiche) T.permesso('notifiche'); else T.prova(); };
  if (stato.scarico) { $('#scarica').disabled = true; avanzamento(0, 'Scarico in corso'); }
}
function boxChiave() {
  const b = $('#boxchiave');
  if (stato.chiave) {
    b.innerHTML = '<p class="nota">La chiave TomTom è salvata su questo telefono. Accendi il traffico dal pulsante con le due auto sulla mappa.</p><button class="vuoto" id="toglichiave">Togli la chiave</button>';
    $('#toglichiave').onclick = () => { T.togliChiave(); carica(); boxChiave(); avvisa('Chiave tolta'); };
  } else {
    b.innerHTML = '<p class="nota">Serve una chiave gratuita di TomTom (API key), dal sito developer.tomtom.com. Resta solo su questo telefono.</p><label for="chiave">Chiave TomTom</label><input id="chiave" autocomplete="off" autocapitalize="off" autocorrect="off" spellcheck="false"><p class="nota errore" id="esito" role="alert"></p><button class="vuoto" id="provachiave">Prova e salva la chiave</button>';
    $('#provachiave').onclick = () => { const k = $('#chiave').value.trim(); if (!k) return avvisa('Incolla prima la chiave'); $('#esito').textContent = ''; $('#provachiave').disabled = true; $('#provachiave').textContent = 'Provo la chiave…'; T.provaChiave(k); };
  }
}
function chiaveProvata(errore) {
  carica();
  if (!errore) avvisa('La chiave funziona: traffico acceso');
  if (pagina !== 'linee' || !$('#provachiave')) return;
  if (!errore) return boxChiave();
  $('#esito').textContent = errore + '.'; $('#provachiave').disabled = false; $('#provachiave').textContent = 'Prova e salva la chiave';
}
function avanzamento(p, t) { const s = $('#stato'); if (s) s.innerHTML = `<progress max="100" value="${+p}"></progress><p class="nota">${esc(t)}</p>`; }
function scaricato(errore) {
  carica();
  if (errore) { if (pagina === 'linee') { $('#scarica').disabled = false; $('#stato').innerHTML = `<div class="fascia" style="margin:16px 0 0">${esc(errore)}. Gli orari non sono cambiati.</div>`; } return; }
  const no = stato.dati.nonTrovate || [];
  avvisa(no.length ? 'Linee non trovate: ' + no.join(', ') : 'Orari aggiornati');
  if (pagina === 'linee') casa();
}

// ---------- Nuovo avviso / modifica ----------
function modifica(id) {
  const a = stato.avvisi.find(x => x.id === id);
  bozza = a ? JSON.parse(JSON.stringify(a)) : {id: '', nome: '', tratte: [], giorni: 31, inizio: 420, fine: 450, soglie: [10, 5], attivo: true, saltaData: ''};
  bozza.aggiungi = !bozza.tratte.length;
  vai('modifica', a ? 'Modifica avviso' : 'Nuovo avviso'); disegnaBozza();
}
function disegnaBozza() {
  const b = bozza, y = vista.scrollTop;
  vista.innerHTML = `<h3>Quale mezzo aspetti?</h3>${b.tratte.map((t, i) => `<div class="tratta">${targa(t.linea, t.nomeLinea)}<div class="dove"><b>${esc(t.nomeFermata)}</b><span>${t.dir < 0 ? '' : 'verso '}${esc(t.verso)}</span></div><button aria-label="Togli" data-togli="${i}">${X}</button></div>`).join('')}
  ${b.aggiungi ? `<div class="riquadro"><label for="l">Linea</label><select id="l"><option value="">Scegli</option>${stato.dati.linee.map(l => `<option value="${esc(l.id)}">${l.tipo === 1 ? 'Metro ' : ''}${esc(l.nome)}</option>`).join('')}</select><div id="resto"></div></div>` : '<button class="vuoto" id="altra">Aggiungi un’altra linea</button><p class="nota">Con più linee ti avviso per la prima che arriva e per le successive.</p>'}
  <h3>In quali giorni?</h3><div class="scelte">${GG.map((g, i) => `<button data-giorno="${i}" aria-label="${GIORNI[i]}" aria-pressed="${!!(b.giorni >> i & 1)}">${g}</button>`).join('')}</div>
  <h3>A che ora passa di solito?</h3><div class="due"><div><label for="da">Dalle</label><input type="time" id="da" value="${hm(b.inizio)}"></div><div><label for="a">Alle</label><input type="time" id="a" value="${hm(b.fine)}"></div></div>
  <h3>Quanti minuti prima ti avviso?</h3><div class="scelte">${[2, 5, 7, 10, 15, 20].map(m => `<button data-soglia="${m}" aria-pressed="${b.soglie.includes(m)}">${m}</button>`).join('')}</div>
  <label for="nome" style="margin-top:24px">Nome, se vuoi</label><input id="nome" maxlength="40" placeholder="Andata al lavoro" value="${esc(b.nome)}">
  <button class="pieno" id="salva">Salva avviso</button>${b.id ? '<button class="vuoto pericolo" id="elimina">Elimina avviso</button>' : ''}`;
  vista.scrollTop = y;
  const min = v => { const [h, m] = v.split(':'); return h * 60 + +m; };
  $('#da').onchange = e => { if (e.target.value) b.inizio = min(e.target.value); }; $('#a').onchange = e => { if (e.target.value) b.fine = min(e.target.value); };
  $('#nome').oninput = e => b.nome = e.target.value.trim();
  if ($('#altra')) $('#altra').onclick = () => { b.aggiungi = true; disegnaBozza(); };
  if ($('#l')) $('#l').onchange = e => direzione(e.target.value);
  $('#salva').onclick = salva;
  if ($('#elimina')) $('#elimina').onclick = e => { if (e.target.dataset.sicuro) { T.elimina(b.id); casa(); avvisa('Avviso eliminato'); } else { e.target.dataset.sicuro = 1; e.target.textContent = 'Tocca ancora per eliminare'; } };
}
function direzione(id) {
  const r = $('#resto'); if (!id) return r.innerHTML = '';
  const l = stato.dati.linee.find(x => x.id === id), d = JSON.parse(T.direzioni(id));
  r.innerHTML = `<label for="v">Direzione</label><select id="v"><option value="">Scegli</option>${d.map((x, i) => `<option value="${i}">verso ${esc(x.verso)}</option>`).join('')}${d.length > 1 ? '<option value="tutte">Entrambe le direzioni</option>' : ''}</select><div id="ferm"></div>`;
  $('#v').onchange = e => {
    const x = e.target.value === 'tutte' ? {dir: -1, verso: 'entrambe le direzioni', fermate: []} : d[e.target.value]; if (!x) return $('#ferm').innerHTML = '';
    $('#ferm').innerHTML = `<label for="f">Fermata dove sali</label><select id="f"><option value="">Scegli</option><option value="qui">Posizione attuale (la più vicina)</option>${x.fermate.slice(0, -1).map((f, i) => `<option value="${i}">${esc(f.nome)}${f.codice ? ' (' + esc(f.codice) + ')' : ''}</option>`).join('')}</select>`;
    $('#f').onchange = k => {
      const f = k.target.value === 'qui' ? {id: QUI, nome: 'Posizione attuale'} : x.fermate[k.target.value]; if (!f) return;
      if (!bozza.tratte.some(t => t.linea === id && t.dir === x.dir && t.fermata === f.id)) bozza.tratte.push({linea: id, nomeLinea: l.nome, dir: x.dir, verso: x.verso, fermata: f.id, nomeFermata: f.nome});
      bozza.aggiungi = false; disegnaBozza();
    };
  };
  if (d.length === 1) { $('#v').value = '0'; $('#v').onchange({target: $('#v')}); }
}
function salva() {
  const b = bozza;
  if (!b.tratte.length) return avvisa('Scegli linea, direzione e fermata');
  if (!b.giorni) return avvisa('Scegli almeno un giorno');
  if (!b.soglie.length) return avvisa('Scegli quanti minuti prima avvisarti');
  if (b.inizio === b.fine) return avvisa('L’ora di fine deve essere diversa da quella di inizio');
  const o = Object.assign({}, b, {saltaData: ''}); delete o.aggiungi;
  T.salva(JSON.stringify(o)); casa(); avvisa('Avviso salvato');
  if (!stato.notifiche) T.permesso('notifiche'); else if (o.tratte.some(t => t.fermata === QUI) && !haPos()) T.permesso('posizione');
}

// ---------- Tocchi e tasto indietro ----------
vista.addEventListener('click', e => {
  const b = e.target.closest('button'); if (!b) return; const d = b.dataset;
  if (d.permesso) T.permesso(d.permesso);
  else if (d.vai) linee();
  else if ('nuovo' in d) modifica('');
  else if (d.leva) { const a = stato.avvisi.find(x => x.id === d.leva); T.accendi(a.id, !a.attivo); carica(); disegnaCasa(); }
  else if (d.mappa) apriMappa(d.mappa);
  else if (d.modifica) modifica(d.modifica);
  else if (d.togli) { bozza.tratte.splice(+d.togli, 1); if (!bozza.tratte.length) bozza.aggiungi = true; disegnaBozza(); }
  else if (d.giorno) { bozza.giorni ^= 1 << d.giorno; b.setAttribute('aria-pressed', !!(bozza.giorni >> d.giorno & 1)); }
  else if (d.soglia) { const m = +d.soglia, i = bozza.soglie.indexOf(m); if (i < 0) bozza.soglie.push(m); else bozza.soglie.splice(i, 1); b.setAttribute('aria-pressed', i < 0); }
});
$('#torna').onclick = () => indietro(); $('#imposta').onclick = linee;
$('#info').onclick = () => { $('#versione').textContent = 'Versione ' + (stato.versione || ''); $('#scheda').showModal(); };
$('#chiudi').onclick = () => $('#scheda').close();
function indietro() { if ($('#scheda').open) { $('#scheda').close(); return true; } if (pagina === 'casa' || !stato.dati) return false; casa(); return true; }
function tornato() { carica(); if (pagina === 'casa') { if (stato.dati) { ridisegna(); aggiorna(); } } else if (pagina === 'mappa') aggiorna(); return true; }
casa();
