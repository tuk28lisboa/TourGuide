'use strict';
/*
 * Tour Guide admin. Runs entirely in this browser tab: nothing is uploaded anywhere.
 * Your work is autosaved in this browser; "Export content.zip" produces the file for the tablet.
 */

// ------------------------------------------------------------------ helpers
const $ = (sel) => document.querySelector(sel);

function h(tag, attrs = {}, ...children) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === 'class') el.className = v;
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
    else if (v === true) el.setAttribute(k, '');
    else if (v !== false && v != null) el.setAttribute(k, v);
  }
  for (const c of children.flat()) {
    if (c == null || c === false) continue;
    el.append(c.nodeType ? c : document.createTextNode(String(c)));
  }
  return el;
}

const uid = (prefix) => prefix + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);

const urlCache = new WeakMap();
function urlFor(blob) {
  let u = urlCache.get(blob);
  if (!u) { u = URL.createObjectURL(blob); urlCache.set(blob, u); }
  return u;
}

function download(blob, filename) {
  const a = h('a', { href: URL.createObjectURL(blob), download: filename });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 10000);
}

// ------------------------------------------------------- publishing settings
// Items published earlier live on GitHub (the "content" branch of the repository) and are shown from there,
// so a phone never has to download 500 MB just to change a caption.
const store = {
  get(k, d) { try { return localStorage.getItem('tg-' + k) || d; } catch (e) { return d; } },
  set(k, v) { try { localStorage.setItem('tg-' + k, v); } catch (e) { /* private mode */ } }
};
const repoName = () => store.get('repo', 'tuk28lisboa/tourguide').trim();
const rawBase = () => `https://raw.githubusercontent.com/${repoName()}/content/`;
const remoteUrl = (path) => rawBase() + path;
// What to show for a photo / track / video: the local file, or the published copy.
const srcOf = (item) => (item.blob ? urlFor(item.blob) : remoteUrl(item.remote));
const hasMedia = (item) => !!(item.blob || item.remote);
async function blobOf(item, type) {
  if (item.blob) return item.blob;
  const r = await fetch(remoteUrl(item.remote));
  if (!r.ok) throw new Error('could not download ' + item.remote);
  return new Blob([await r.arrayBuffer()], { type });
}

// -------------------------------------------------------------------- state
// monument: { id, name, description, lat, lng, photos: [{ id, blob | remote, caption }] }   (remote = path of an already published file)
// audio:    { id, tracks: [{ id, name (original file name), blob }], lat, lng, radius }  (tracks play in order)
// video:    { id, name (original file name), blob, every (minutes) }  (a video ad that plays on a timer, wherever the tablet is)
const state = { monuments: [], audio: [], videos: [], sel: null, glossary: '' };

// The glossary for the live translator: one word or name per line, optionally "word = what it means".
function glossaryList() {
  return (state.glossary || '').split('\n').map((l) => l.trim().slice(0, 160)).filter(Boolean).slice(0, 300);
}
const meta = new Map(); // track id -> { title, artist, year, cover } read from the mp3's ID3 tags

const isSel = (type, id) => !!state.sel && state.sel.type === type && state.sel.id === id;

function current() {
  if (!state.sel) return null;
  const list = { monument: state.monuments, audio: state.audio, video: state.videos }[state.sel.type];
  return list.find((x) => x.id === state.sel.id) || null;
}

// A shape is a circle (lat, lng, radius) or a hand-drawn area: o.area = [[lat, lng], ...] with 3+ corners.
const hasArea = (o) => Array.isArray(o.area) && o.area.length >= 3;
const shapeText = (o) => (o.area ? `drawn area, ${o.area.length} corners` : `${radiusOf(o)} m radius`);
let drawing = false; // true while map clicks add corners to the selected item's area
function recenter(o) { // the spot of a drawn area is the middle of its corners (used for ordering and the map pin)
  if (!o.area || !o.area.length) return;
  o.lat = +(o.area.reduce((t, p) => t + p[0], 0) / o.area.length).toFixed(6);
  o.lng = +(o.area.reduce((t, p) => t + p[1], 0) / o.area.length).toFixed(6);
}
const radiusOf = (o) => (o.radius > 0 ? o.radius : 50); // older saved work has no radius on monuments

function trackTitle(t) {
  const m = meta.get(t.id);
  if (m && m.title) return m.title;
  return t.name ? t.name.replace(/\.[^.]+$/, '') : '(no file)';
}

// Name of an audio spot in the list and on the map: its first track, plus how many more follow.
function titleOf(a) {
  if (!a.tracks.length) return '(no mp3 chosen)';
  const first = trackTitle(a.tracks[0]);
  return a.tracks.length > 1 ? `${first} (+${a.tracks.length - 1} more)` : first;
}

// Name of a video ad in the list and on the map: its file name without the extension.
const videoTitle = (v) => (v.name ? v.name.replace(/\.[^.]+$/, '') : '(no video chosen)');
const normalizeVideo = (v) => { if (!(v.every > 0)) v.every = 10; return v; };
const videoExt = (v) => ((v.name || '').match(/\.(mp4|m4v|webm)$/i) || [, 'mp4'])[1].toLowerCase();
const videoMime = (ext) => (ext === 'webm' ? 'video/webm' : 'video/mp4');

async function loadMeta(t) {
  if (!t.blob) { // published earlier: only the title is known without downloading the file
    if (t.remote) meta.set(t.id, { title: t.title || null, artist: null, year: null, cover: null }); else meta.delete(t.id);
    return;
  }
  try { meta.set(t.id, await readId3(t.blob)); }
  catch (e) { meta.set(t.id, { title: null, artist: null, year: null, cover: null }); }
}

// Work saved by an older version had a single mp3 per audio spot: turn it into a one-track list.
function normalizeAudio(a) {
  if (!Array.isArray(a.tracks)) {
    a.tracks = a.blob ? [{ id: uid('t'), name: a.name || 'track.mp3', blob: a.blob }] : [];
    delete a.blob;
    delete a.name;
  }
  return a;
}

// -------------------------------------------------------------- persistence
let dbPromise;
function idb() {
  if (!dbPromise) {
    dbPromise = new Promise((resolve, reject) => {
      const req = indexedDB.open('tourguide-admin', 1);
      req.onupgradeneeded = () => req.result.createObjectStore('kv');
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error);
    });
  }
  return dbPromise;
}

let saveTimer;
function scheduleSave() {
  clearTimeout(saveTimer);
  saveTimer = setTimeout(saveLocal, 600);
}

async function saveLocal() {
  try {
    const db = await idb();
    db.transaction('kv', 'readwrite').objectStore('kv').put({ monuments: state.monuments, audio: state.audio, videos: state.videos, glossary: state.glossary }, 'state');
  } catch (e) { console.warn('Could not autosave in this browser', e); }
}

async function loadLocal() {
  try {
    const db = await idb();
    const data = await new Promise((resolve, reject) => {
      const r = db.transaction('kv').objectStore('kv').get('state');
      r.onsuccess = () => resolve(r.result);
      r.onerror = () => reject(r.error);
    });
    if (data) { state.glossary = data.glossary || ''; state.monuments = data.monuments || []; state.audio = (data.audio || []).map(normalizeAudio); state.videos = (data.videos || []).map(normalizeVideo); }
  } catch (e) { console.warn('No saved work found', e); }
  await Promise.all(state.audio.flatMap((a) => a.tracks.map(loadMeta)));
}

// ------------------------------------------------------------------- images
async function prepareImage(file) {
  const bmp = await createImageBitmap(file);
  const MAX = 1920; // plenty for a tablet, keeps the pack small
  const scale = Math.min(1, MAX / Math.max(bmp.width, bmp.height));
  if (scale === 1 && file.type === 'image/jpeg') {
    bmp.close();
    return new Blob([await file.arrayBuffer()], { type: 'image/jpeg' });
  }
  const canvas = document.createElement('canvas');
  canvas.width = Math.round(bmp.width * scale);
  canvas.height = Math.round(bmp.height * scale);
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#fff';
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(bmp, 0, 0, canvas.width, canvas.height);
  bmp.close();
  return new Promise((resolve, reject) =>
    canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('encode failed'))), 'image/jpeg', 0.87));
}

async function addPhotos(m, files) {
  const failed = [];
  for (const f of files) {
    try { m.photos.push({ id: uid('p'), blob: await prepareImage(f), caption: '' }); }
    catch (e) { failed.push(f.name); }
  }
  if (failed.length) alert('Could not read these images (use JPEG or PNG):\n' + failed.join('\n'));
  scheduleSave();
}

// --------------------------------------------------------------------- list
function touch() { renderList(); drawMap(); scheduleSave(); }

function renderList() {
  const item = (type, obj, title, sub) =>
    h('div', { class: 'item' + (isSel(type, obj.id) ? ' selected' : ''), onclick: () => select(type, obj.id) },
      h('strong', {}, title), h('small', {}, sub));

  $('#list').replaceChildren(
    h('h2', {}, 'Monuments'),
    ...state.monuments.map((m) => item('monument', m, m.name.trim() || '(unnamed monument)',
      shapeText(m) + (m.lat == null ? ' · no location yet' : ''))),
    h('button', { class: 'add', onclick: addMonument }, '+ Add monument'),
    h('h2', {}, 'Audio (plays at a place)'),
    ...state.audio.map((a) => item('audio', a, titleOf(a),
      shapeText(a) + (a.lat == null ? ' · no location yet' : ''))),
    h('button', { class: 'add', onclick: addAudio }, '+ Add audio'),
    h('h2', {}, 'Video ads (play on a timer)'),
    ...state.videos.map((v) => item('video', v, videoTitle(v),
      `every ${v.every} min`)),
    h('button', { class: 'add', onclick: addVideo }, '+ Add video ad')
  );
}

function select(type, id) {
  drawing = false;
  state.sel = { type, id };
  renderList();
  renderEditor();
  drawMap();
  const o = current();
  if (map && o && o.lat != null) map.setView([o.lat, o.lng], Math.max(map.getZoom(), 16));
}

function addMonument() {
  const m = { id: uid('m'), name: '', description: '', lat: null, lng: null, radius: 50, photos: [] };
  state.monuments.push(m);
  select('monument', m.id);
  scheduleSave();
}

function addAudio() {
  const a = { id: uid('a'), tracks: [], lat: null, lng: null, radius: 50 };
  state.audio.push(a);
  select('audio', a.id);
  scheduleSave();
}

function addVideo() {
  const v = { id: uid('v'), name: '', blob: null, every: 10 };
  state.videos.push(v);
  select('video', v.id);
  scheduleSave();
}

function removeCurrent() {
  const o = current();
  if (!o || !confirm('Delete this item? This cannot be undone.')) return;
  if (state.sel.type === 'monument') state.monuments = state.monuments.filter((x) => x !== o);
  else if (state.sel.type === 'video') state.videos = state.videos.filter((x) => x !== o);
  else { state.audio = state.audio.filter((x) => x !== o); o.tracks.forEach((t) => meta.delete(t.id)); }
  state.sel = null;
  renderList(); renderEditor(); drawMap(); scheduleSave();
}

// ------------------------------------------------------------------- editor
const field = (label, input) => h('label', { class: 'field' }, h('span', {}, label), input);

function move(arr, i, d) { const j = i + d; if (j < 0 || j >= arr.length) return; [arr[i], arr[j]] = [arr[j], arr[i]]; }

function locationFields(o) {
  const num = (id, key) => h('input', {
    id, type: 'number', step: 'any', value: o[key] ?? '',
    oninput: (e) => { const v = parseFloat(e.target.value); o[key] = Number.isFinite(v) ? v : null; touch(); }
  });
  return h('div', { class: 'row' },
    field('Latitude', num('f-lat', 'lat')),
    field('Longitude', num('f-lng', 'lng')),
    h('p', { class: 'hint' }, 'Tip: click the map to set the location of the selected item.'));
}

// Circle or hand-drawn area. "label" explains what the shape means.
function shapeFields(o, label) {
  const mode = o.area ? 'area' : 'circle';
  const pick = (m) => () => {
    if (m === 'circle') { o.area = null; drawing = false; }
    else { o.area = o.area || []; drawing = !hasArea(o); }
    renderEditor(); touch();
  };
  const choice = h('div', { class: 'shape-pick' },
    h('button', { type: 'button', 'aria-pressed': String(mode === 'circle'), onclick: pick('circle') }, 'Circle'),
    h('button', { type: 'button', 'aria-pressed': String(mode === 'area'), onclick: pick('area') }, 'Hand-drawn area'));
  if (mode === 'circle') return h('div', {}, choice, radiusField(o, label));
  const n = o.area.length;
  const redraw = () => { renderEditor(); touch(); };
  return h('div', {}, choice,
    h('p', { class: 'hint', style: 'margin:0 0 6px' }, label.replace(/ within this distance of the spot \(metres\)/, ' inside the drawn area') + '.'),
    h('div', { class: 'shape-actions' },
      h('button', { type: 'button', id: 'area-draw', class: drawing ? 'primary' : '',
        onclick: () => { drawing = !drawing; redraw(); } }, drawing ? 'Finish drawing' : 'Add corners'),
      h('button', { type: 'button', id: 'area-undo', disabled: n === 0, onclick: () => { o.area.pop(); recenter(o); redraw(); } }, 'Remove last corner'),
      h('button', { type: 'button', id: 'area-clear', disabled: n === 0, onclick: () => { o.area = []; drawing = true; redraw(); } }, 'Clear')),
    h('p', { class: 'hint', id: 'area-hint', style: 'margin:6px 0 12px' },
      drawing ? 'Click the map to place corners in order around the area. Drag a corner to move it; right-click a corner to delete it.'
        : n < 3 ? 'An area needs at least 3 corners.' : `${n} corners. Drag a corner to move it; right-click a corner to delete it; use "Add corners" to extend the outline.`));
}

function radiusField(o, label) {
  return field(label, h('input', {
    type: 'number', min: '5', step: '5', value: radiusOf(o),
    oninput: (e) => { const v = parseFloat(e.target.value); if (Number.isFinite(v) && v > 0) { o.radius = v; touch(); } }
  }));
}

function monumentEditor(m) {
  const photoList = h('div', { class: 'photos' });
  const drawPhotos = () => photoList.replaceChildren(...m.photos.map((p, i) =>
    h('div', { class: 'photo' },
      h('img', { src: srcOf(p), alt: '' }),
      h('input', {
        type: 'text', class: 'caption', placeholder: 'Caption, e.g. Interior', maxlength: '60',
        value: p.caption || '', 'aria-label': 'Caption shown on this photo',
        oninput: (e) => { p.caption = e.target.value; scheduleSave(); }
      }),
      h('div', { class: 'photo-actions' },
        h('button', { title: 'Move earlier', disabled: i === 0, onclick: () => { move(m.photos, i, -1); drawPhotos(); scheduleSave(); } }, '◀'),
        h('button', { title: 'Move later', disabled: i === m.photos.length - 1, onclick: () => { move(m.photos, i, 1); drawPhotos(); scheduleSave(); } }, '▶'),
        h('button', { title: 'Remove photo', onclick: () => { m.photos.splice(i, 1); drawPhotos(); scheduleSave(); } }, '✕')))));
  drawPhotos();

  // Characters left for the description (spaces included). Only informational: going over changes nothing.
  const DESCRIPTION_LIMIT = 330;
  const descriptionCount = h('div', { class: 'count' });
  const updateCount = () => { descriptionCount.textContent = `${DESCRIPTION_LIMIT - (m.description || '').length} / ${DESCRIPTION_LIMIT}`; };
  const descriptionBox = h('textarea', { rows: 8, oninput: (e) => { m.description = e.target.value; updateCount(); scheduleSave(); } }, m.description);
  updateCount();

  return h('div', {},
    h('h2', {}, 'Monument'),
    field('Name', h('input', { type: 'text', value: m.name, oninput: (e) => { m.name = e.target.value; touch(); } })),
    field('Description', h('div', {}, descriptionBox, descriptionCount)),
    locationFields(m),
    shapeFields(m, 'Shown on the tablet within this distance of the spot (metres)'),
    h('span', { class: 'hint', style: 'display:block;margin:0 0 4px' }, 'Photos (shown in this order, as a slideshow). The caption is shown over the lower left corner of the photo.'),
    photoList,
    h('input', {
      type: 'file', accept: 'image/*', multiple: true,
      onchange: async (e) => { const files = [...e.target.files]; e.target.value = ''; await addPhotos(m, files); drawPhotos(); }
    }),
    h('div', {}, h('button', { class: 'danger', onclick: removeCurrent }, 'Delete this monument')));
}

function audioEditor(a) {
  const list = h('div', { class: 'tracks' });
  const changed = () => { drawTracks(); touch(); };
  const drawTracks = () => list.replaceChildren(...(a.tracks.length ? a.tracks.map((t, i) => {
    const m = meta.get(t.id);
    const sub = [m && m.artist, m && m.year].filter(Boolean).join(' · ');
    return h('div', { class: 'track' },
      h('div', { class: 'track-num' }, String(i + 1)),
      m && m.cover ? h('img', { src: urlFor(m.cover), alt: 'Album cover' }) : h('div', { class: 'nocover' }, 'no cover'),
      h('div', { class: 'track-info' },
        h('strong', {}, m && m.title ? m.title : `${trackTitle(t)} (no title tag)`),
        sub ? h('div', { class: 'track-sub' }, sub) : null,
        h('audio', { controls: true, preload: 'none', src: srcOf(t) })),
      h('div', { class: 'track-actions' },
        h('button', { title: 'Play earlier', disabled: i === 0, onclick: () => { move(a.tracks, i, -1); changed(); } }, '▲'),
        h('button', { title: 'Play later', disabled: i === a.tracks.length - 1, onclick: () => { move(a.tracks, i, 1); changed(); } }, '▼'),
        h('button', { title: 'Remove this track', onclick: () => { meta.delete(t.id); a.tracks.splice(i, 1); changed(); } }, '✕')));
  }) : [h('p', { class: 'empty' }, 'No mp3 files yet. Add one or more below.')]));
  drawTracks();

  return h('div', {},
    h('h2', {}, 'Audio'),
    h('span', { class: 'hint', style: 'display:block;margin:0 0 4px' },
      'mp3 files: they play in this order, one after the other, as if they were one long song. Title, artist, year and cover art are read from each file\'s tags.'),
    list,
    h('input', {
      type: 'file', accept: 'audio/mpeg,.mp3', multiple: true,
      onchange: async (e) => {
        const files = [...e.target.files];
        e.target.value = '';
        for (const f of files) {
          const t = { id: uid('t'), name: f.name, blob: new Blob([await f.arrayBuffer()], { type: 'audio/mpeg' }) };
          a.tracks.push(t);
          await loadMeta(t);
        }
        changed();
      }
    }),
    shapeFields(a, 'The tracks play while the tablet is within this distance of the spot (metres)'),
    locationFields(a),
    h('div', {}, h('button', { class: 'danger', onclick: removeCurrent }, 'Delete this audio')));
}

function videoEditor(v) {
  const preview = h('div', { class: 'video-preview-box' });
  const drawPreview = () => preview.replaceChildren(hasMedia(v)
    ? h('div', {},
        h('video', { class: 'video-preview', controls: true, preload: 'metadata', src: srcOf(v) }),
        h('div', { class: 'track-sub' }, v.blob ? `${v.name} · ${(v.blob.size / 1048576).toFixed(1)} MB` : `${v.name} (already published)`))
    : h('p', { class: 'empty' }, 'No video chosen yet.'));
  drawPreview();

  return h('div', {},
    h('h2', {}, 'Video ad'),
    h('span', { class: 'hint', style: 'display:block;margin:0 0 4px' },
      'Plays with sound in a bordered window that takes up most of the tablet screen, at the interval below, wherever the tablet is. ' +
      'It only starts while no monument is on screen and no other screen is open (monument list, review screen, music player); ' +
      'if it falls due earlier it waits, then plays, and its timer restarts when it has ended. A song that is playing fades out first and fades back in afterwards. ' +
      'Use an MP4 (H.264) file for the best chance that every tablet can play it.'),
    preview,
    h('input', {
      type: 'file', accept: 'video/mp4,video/webm,.mp4,.m4v,.webm',
      onchange: (e) => {
        const f = e.target.files[0];
        e.target.value = '';
        if (!f) return;
        const ext = (f.name.match(/\.(mp4|m4v|webm)$/i) || [, 'mp4'])[1].toLowerCase();
        v.name = f.name;
        v.blob = new Blob([f], { type: videoMime(ext) }); // not read into memory, just referenced
        drawPreview();
        touch();
      }
    }),
    field('Play every (minutes)', h('input', {
      type: 'number', min: '1', step: '1', value: v.every,
      oninput: (e) => { const n = parseInt(e.target.value, 10); if (Number.isFinite(n) && n > 0) { v.every = n; touch(); } }
    })),
    h('div', {}, h('button', { class: 'danger', onclick: removeCurrent }, 'Delete this video ad')));
}

function renderEditor() {
  const o = current();
  const box = $('#editor');
  if (!o) {
    box.replaceChildren(h('p', { class: 'empty' }, 'Select an item on the left, or add a new monument, audio or video ad.'));
    return;
  }
  box.replaceChildren(({ monument: monumentEditor, audio: audioEditor, video: videoEditor })[state.sel.type](o));
}

// ---------------------------------------------------------------------- map
let map, layer;
let mapFilter = 'both'; // what the map shows: 'both', 'monuments' or 'songs'
const typeVisible = (type) => mapFilter === 'both' || (type === 'monument' ? mapFilter === 'monuments' : mapFilter === 'songs');

function showBanner(text) { const b = $('#banner'); b.textContent = text; b.hidden = false; }

function initMap() {
  if (!window.L) {
    $('#map').textContent = 'The map could not be loaded (no internet connection?). You can still type coordinates by hand.';
    return;
  }
  map = L.map('map').setView([20, 0], 2);
  // The default street map and the satellite map both come from Esri, which works when this page
  // is opened straight from a file. OpenStreetMap is offered as a third choice, but it refuses
  // pages opened from a file (it demands a "referrer"), so it is not the default.
  const street = L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}', {
    maxZoom: 19, attribution: 'Map &copy; Esri, HERE, Garmin, OpenStreetMap contributors'
  });
  const satellite = L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}', {
    maxZoom: 19, attribution: 'Imagery &copy; Esri, Maxar, Earthstar Geographics'
  });
  const osm = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19, attribution: '&copy; OpenStreetMap contributors'
  });
  street.addTo(map);
  L.control.layers({ 'Street map': street, 'Satellite': satellite, 'OpenStreetMap (needs a local server)': osm }).addTo(map);
  let warned = false;
  const onTileError = () => {
    if (warned) return;
    warned = true;
    showBanner('Some map tiles could not be loaded. Check your internet connection, or pick another map with the layer button at the top right of the map ("Street map" or "Satellite" work best).');
  };
  street.on('tileerror', onTileError);
  satellite.on('tileerror', onTileError);
  osm.on('tileerror', onTileError);
  layer = L.layerGroup().addTo(map);
  map.on('click', (e) => {
    const o = current();
    if (!o || state.sel.type === 'video' || !typeVisible(state.sel.type)) return; // a hidden item can't be moved by accident
    const ll = e.latlng.wrap();
    if (o.area) { // hand-drawn mode: clicks add corners (only while drawing)
      if (!drawing) return;
      o.area.push([+ll.lat.toFixed(6), +ll.lng.toFixed(6)]);
      recenter(o);
      renderEditor(); touch();
      return;
    }
    o.lat = +ll.lat.toFixed(6);
    o.lng = +ll.lng.toFixed(6);
    const la = $('#f-lat'), ln = $('#f-lng');
    if (la) la.value = o.lat;
    if (ln) ln.value = o.lng;
    touch();
  });
}

// Draws an item's circle or hand-drawn area; the selected area also gets draggable corner handles.
function drawShape(o, color, sel, fill) {
  const opts = { color, weight: sel ? 3 : 2, fillOpacity: fill, interactive: false };
  if (!o.area) { L.circle([o.lat, o.lng], { radius: radiusOf(o), ...opts }).addTo(layer); return; }
  if (o.area.length >= 3) L.polygon(o.area, opts).addTo(layer);
  else if (o.area.length === 2) L.polyline(o.area, opts).addTo(layer);
  if (!sel) return;
  o.area.forEach((p, i) => {
    const mk = L.marker(p, {
      draggable: true, keyboard: false,
      icon: L.divIcon({ className: 'corner', iconSize: [14, 14], iconAnchor: [7, 7] })
    });
    mk.on('dragend', (e) => {
      const ll = e.target.getLatLng();
      o.area[i] = [+ll.lat.toFixed(6), +ll.lng.toFixed(6)];
      recenter(o); renderEditor(); touch();
    });
    mk.on('contextmenu', () => { o.area.splice(i, 1); recenter(o); renderEditor(); touch(); });
    mk.addTo(layer);
  });
}

function drawMap() {
  if (!map) return;
  layer.clearLayers();
  for (const m of (typeVisible('monument') ? state.monuments : [])) {
    if (m.lat == null || m.lng == null) continue;
    const sel = isSel('monument', m.id);
    const mcolor = sel ? '#c62828' : '#1565c0';
    drawShape(m, mcolor, sel, 0.12);
    L.circleMarker([m.lat, m.lng], {
      radius: sel ? 11 : 8, color: mcolor, fillOpacity: 0.85, weight: 2, bubblingMouseEvents: false
    }).bindTooltip(m.name.trim() || '(unnamed monument)').on('click', () => select('monument', m.id)).addTo(layer);
  }
  for (const a of (typeVisible('audio') ? state.audio : [])) {
    if (a.lat == null || a.lng == null) continue;
    const sel = isSel('audio', a.id);
    const color = sel ? '#c62828' : '#ef6c00';
    drawShape(a, color, sel, 0.15);
    L.circleMarker([a.lat, a.lng], { radius: 5, color, fillOpacity: 1, bubblingMouseEvents: false })
      .bindTooltip('♪ ' + titleOf(a)).on('click', () => select('audio', a.id)).addTo(layer);
  }
}

function fitMap() {
  if (!map) return;
  const pts = [...state.monuments, ...state.audio].filter((x) => x.lat != null && x.lng != null).map((x) => [x.lat, x.lng]);
  if (pts.length) map.fitBounds(pts, { padding: [40, 40], maxZoom: 17 });
}

// ------------------------------------------------------------ export/import
function validate() {
  const problems = [];
  if (!state.monuments.length) problems.push('Add at least one monument.');
  state.monuments.forEach((m, i) => {
    const n = m.name.trim() || `Monument #${i + 1}`;
    if (!m.name.trim()) problems.push(`${n}: needs a name`);
    if (m.area && !hasArea(m)) problems.push(`${n}: the drawn area needs at least 3 corners (or switch to Circle)`);
    else if (m.lat == null || m.lng == null) problems.push(`${n}: needs a location (click the map)`);
  });
  state.audio.forEach((a, i) => {
    const n = a.tracks.length ? titleOf(a) : `Audio #${i + 1}`;
    if (!a.tracks.length) problems.push(`${n}: needs at least one mp3 file`);
    if (a.area && !hasArea(a)) problems.push(`${n}: the drawn area needs at least 3 corners (or switch to Circle)`);
    else if (a.lat == null || a.lng == null) problems.push(`${n}: needs a location (click the map)`);
    if (!hasArea(a) && !(a.radius > 0)) problems.push(`${n}: needs a radius above 0`);
  });
  state.videos.forEach((v, i) => {
    const n = hasMedia(v) ? videoTitle(v) : `Video ad #${i + 1}`;
    if (!hasMedia(v)) problems.push(`${n}: needs a video file`);
    if (!(v.every >= 1)) problems.push(`${n}: needs an interval of at least 1 minute`);
  });
  return problems;
}

async function exportPack() {
  if (!window.JSZip) { alert('The zip library could not be loaded (no internet connection?). Reload this page while online.'); return; }
  const problems = validate();
  if (problems.length) { alert('Please fix these first:\n\n- ' + problems.join('\n- ')); return; }

  const zip = new JSZip();
  try {
    for (const m of state.monuments) for (const p of m.photos) if (!p.blob) p.blob = await blobOf(p, 'image/jpeg');
    for (const a of state.audio) for (const t of a.tracks) if (!t.blob) t.blob = await blobOf(t, 'audio/mpeg');
    for (const v of state.videos) if (!v.blob) v.blob = await blobOf(v, videoMime(videoExt(v)));
  } catch (e) {
    alert('Some files are stored online and could not be downloaded here (' + e.message + '). Use "Publish to tablet" instead of a zip.');
    return;
  }
  const monuments = state.monuments.map((m) => ({
    id: m.id,
    name: m.name.trim(),
    description: m.description,
    latitude: m.lat,
    longitude: m.lng,
    radiusMeters: radiusOf(m),
    ...(hasArea(m) ? { area: m.area } : {}),
    photos: m.photos.map((p, i) => {
      const path = `media/${m.id}-${i + 1}.jpg`;
      zip.file(path, p.blob);
      return { file: path, caption: (p.caption || '').trim() };
    })
  }));
  const audioTriggers = state.audio.map((a) => ({
    id: a.id,
    // In play order. "title" is only a fallback for files without a title tag.
    tracks: a.tracks.map((t, i) => {
      const path = `media/${a.id}-${i + 1}.mp3`;
      zip.file(path, t.blob);
      return { file: path, title: t.name.replace(/\.[^.]+$/, '') };
    }),
    latitude: a.lat, longitude: a.lng, radiusMeters: a.radius > 0 ? a.radius : 50,
    ...(hasArea(a) ? { area: a.area } : {})
  }));
  const videoAds = state.videos.map((v) => {
    const path = `media/${v.id}.${videoExt(v)}`;
    zip.file(path, v.blob);
    return { id: v.id, file: path, everyMinutes: v.every };
  });
  zip.file('content.json', JSON.stringify({ version: 1, monuments, audioTriggers, videoAds, glossary: glossaryList() }, null, 2));

  // Photos, mp3s and videos are already compressed, so just store them.
  const blob = await zip.generateAsync({ type: 'blob', compression: 'STORE' });
  download(blob, 'content.zip');
}

function importArea(o) {
  const pts = Array.isArray(o.area) ? o.area.filter((p) => Array.isArray(p) && Number.isFinite(p[0]) && Number.isFinite(p[1])).map((p) => [p[0], p[1]]) : [];
  return pts.length >= 3 ? pts : null;
}

async function importPack(file) {
  if (!window.JSZip) { alert('The zip library could not be loaded (no internet connection?).'); return; }
  if ((state.monuments.length || state.audio.length || state.videos.length) && !confirm('This replaces everything currently in the admin tool. Continue?')) return;
  try {
    const zip = await JSZip.loadAsync(file);
    const jsonEntry = zip.file('content.json');
    if (!jsonEntry) throw new Error('content.json not found in this zip');
    const data = JSON.parse(await jsonEntry.async('string'));
    state.glossary = (data.glossary || []).join('\n');

    const monuments = [];
    for (const m of data.monuments || []) {
      const photos = [];
      for (const item of m.photos || []) {
        // Entries are {file, caption}; plain path strings (older packs) are accepted too.
        const path = typeof item === 'string' ? item : item.file;
        const caption = typeof item === 'string' ? '' : (item.caption || '');
        const entry = zip.file(path);
        if (entry) photos.push({ id: uid('p'), blob: await entry.async('blob'), caption });
      }
      monuments.push({ id: m.id, name: m.name || '', description: m.description || '', lat: m.latitude, lng: m.longitude, radius: m.radiusMeters > 0 ? m.radiusMeters : 50, area: importArea(m), photos });
    }
    const audio = [];
    for (const t of data.audioTriggers || []) {
      // Packs from older versions have one "file" per spot instead of a "tracks" list.
      const items = Array.isArray(t.tracks) ? t.tracks : [{ file: t.file, title: t.title }];
      const tracks = [];
      for (const item of items) {
        const entry = item.file ? zip.file(item.file) : null;
        if (!entry) continue;
        tracks.push({
          id: uid('t'), name: (item.title || 'track') + '.mp3',
          blob: new Blob([await entry.async('arraybuffer')], { type: 'audio/mpeg' })
        });
      }
      if (!tracks.length) continue;
      audio.push({ id: t.id, tracks, lat: t.latitude, lng: t.longitude, radius: t.radiusMeters, area: importArea(t) });
    }
    const videos = [];
    for (const a of data.videoAds || []) {
      const entry = a.file ? zip.file(a.file) : null;
      if (!entry) continue;
      const ext = (a.file.match(/\.(mp4|m4v|webm)$/i) || [, 'mp4'])[1].toLowerCase();
      videos.push({
        id: a.id, name: a.file.split('/').pop(), every: a.everyMinutes >= 1 ? Math.round(a.everyMinutes) : 10,
        blob: new Blob([await entry.async('arraybuffer')], { type: videoMime(ext) })
      });
    }
    state.monuments = monuments;
    state.audio = audio;
    state.videos = videos;
    state.sel = null;
    meta.clear();
    await Promise.all(audio.flatMap((a) => a.tracks.map(loadMeta)));
    renderList(); renderEditor(); drawMap(); fitMap(); scheduleSave();
  } catch (e) {
    alert('Could not open that file: ' + e.message);
  }
}

// ------------------------------------------------------------- publishing
// "Publish to tablet" stores the content on a branch called "content" of the GitHub repository:
// content.json plus one file per photo/song/video, named after a fingerprint of the file. Only files
// the branch does not have yet are uploaded, so changing a caption or adding one photo from a phone
// is quick. The branch is rewritten as a single fresh commit every time, so old versions don't pile
// up. The tablet app downloads whatever it is missing (see ContentSync.kt).
const API = 'https://api.github.com';
const MAX_FILE_MB = 70; // GitHub accepts files up to 100 MB; base64 adds a third

function setStatus(text, busy = true) {
  const b = $('#banner');
  b.textContent = text;
  b.hidden = !text;
  document.body.classList.toggle('busy', !!text && busy);
}

async function gh(path, opts = {}) {
  const token = store.get('token', '');
  const headers = { Accept: 'application/vnd.github+json', ...(opts.headers || {}) };
  if (token) headers.Authorization = 'Bearer ' + token;
  const r = await fetch(API + path, { ...opts, headers });
  if (!r.ok && !(opts.okStatuses || []).includes(r.status)) {
    let msg = '';
    try { msg = (await r.json()).message || ''; } catch (e) { /* no body */ }
    const hint = r.status === 401 || r.status === 403 || r.status === 404
      ? ' (check the repository name and access token in ⚙ Settings)' : '';
    throw new Error(`GitHub said ${r.status} ${msg}${hint}`.trim());
  }
  return r;
}
const ghJson = async (path, opts) => (await gh(path, opts)).json();
const post = (path, body, opts = {}) => ghJson(path, { method: 'POST', body: JSON.stringify(body), ...opts });

async function fingerprint(blob) {
  if (blob._fp) return blob._fp;
  const digest = await crypto.subtle.digest('SHA-256', await blob.arrayBuffer());
  blob._fp = [...new Uint8Array(digest)].slice(0, 10).map((x) => x.toString(16).padStart(2, '0')).join('');
  return blob._fp;
}

function toBase64(blob) {
  return new Promise((resolve, reject) => {
    const fr = new FileReader();
    fr.onload = () => resolve(String(fr.result).split(',')[1] || '');
    fr.onerror = () => reject(fr.error);
    fr.readAsDataURL(blob);
  });
}

// Resolves every photo/track/video to a published path (fingerprinted file name) and the blob to upload, if any.
async function buildPublishPlan() {
  const uploads = new Map(); // path -> blob
  const put = async (item, ext, type) => {
    if (!item.blob) return item.remote; // already published: keep its path
    const path = `media/${await fingerprint(item.blob)}.${ext}`;
    uploads.set(path, item.blob);
    return path;
  };
  const monuments = [];
  for (const m of state.monuments) {
    const photos = [];
    for (const p of m.photos) photos.push({ file: await put(p, 'jpg'), caption: (p.caption || '').trim() });
    monuments.push({
      id: m.id, name: m.name.trim(), description: m.description, latitude: m.lat, longitude: m.lng,
      radiusMeters: radiusOf(m), ...(hasArea(m) ? { area: m.area } : {}), photos
    });
  }
  const audioTriggers = [];
  for (const a of state.audio) {
    const tracks = [];
    for (const t of a.tracks) tracks.push({ file: await put(t, 'mp3'), title: (t.title || t.name || '').replace(/\.[^.]+$/, '') });
    audioTriggers.push({
      id: a.id, tracks, latitude: a.lat, longitude: a.lng, radiusMeters: a.radius > 0 ? a.radius : 50,
      ...(hasArea(a) ? { area: a.area } : {})
    });
  }
  const videoAds = [];
  for (const v of state.videos) {
    videoAds.push({ id: v.id, file: await put(v, videoExt(v)), everyMinutes: v.every, name: v.name });
  }
  return { manifest: { version: 2, monuments, audioTriggers, videoAds, glossary: glossaryList() }, uploads };
}

let publishing = false;
async function publish() {
  if (publishing) return;
  if (!store.get('token', '')) { alert('First open ⚙ Settings and paste your GitHub access token.'); openSettings(); return; }
  const problems = validate();
  if (problems.length) { alert('Please fix these first:\n\n- ' + problems.join('\n- ')); return; }
  publishing = true;
  let step = 'preparing';
  try {
    setStatus('Preparing…');
    const { manifest, uploads } = await buildPublishPlan();
    const tooBig = [...uploads].filter(([, b]) => b.size > MAX_FILE_MB * 1048576);
    if (tooBig.length) throw new Error(`a file is larger than ${MAX_FILE_MB} MB (${(tooBig[0][1].size / 1048576).toFixed(0)} MB); shrink or shorten it first`);
    const repo = repoName();

    step = 'looking at what is already published';
    const ref = await gh(`/repos/${repo}/git/ref/heads/content`, { okStatuses: [404] });
    const branchExists = ref.ok;
    const have = new Map(); // path -> blob sha
    let baseTree = null;
    if (branchExists) {
      const head = await ref.json();
      const commit = await ghJson(`/repos/${repo}/git/commits/${head.object.sha}`);
      baseTree = commit.tree.sha;
      const tree = await ghJson(`/repos/${repo}/git/trees/${baseTree}?recursive=1`);
      for (const e of tree.tree) if (e.type === 'blob') have.set(e.path, { sha: e.sha, size: e.size });
    }

    const todo = [...uploads].filter(([path, blob]) => !have.has(path) || have.get(path).size !== blob.size);
    const entries = [];
    let n = 0;
    for (const [path, blob] of todo) {
      step = `uploading file ${++n} of ${todo.length} (${(blob.size / 1048576).toFixed(1)} MB)`;
      setStatus(`Uploading ${n} of ${todo.length}: ${(blob.size / 1048576).toFixed(1)} MB… keep this page open`);
      const created = await post(`/repos/${repo}/git/blobs`, { content: await toBase64(blob), encoding: 'base64' });
      entries.push({ path, mode: '100644', type: 'blob', sha: created.sha });
    }

    step = 'publishing the content list';
    setStatus('Publishing the content list…');
    const text = JSON.stringify(manifest, null, 2);
    const listBlob = await post(`/repos/${repo}/git/blobs`, { content: text, encoding: 'utf-8' });
    entries.push({ path: 'content.json', mode: '100644', type: 'blob', sha: listBlob.sha });
    // Files nothing uses any more are removed from the branch.
    const used = new Set([...uploads.keys(), ...[...text.matchAll(/"(media\/[0-9a-f]+\.\w+)"/g)].map((x) => x[1])]);
    for (const path of have.keys()) if (path !== 'content.json' && !used.has(path)) entries.push({ path, mode: '100644', type: 'blob', sha: null });

    const tree = await post(`/repos/${repo}/git/trees`, { ...(baseTree ? { base_tree: baseTree } : {}), tree: entries });
    // A fresh commit with no parent every time: the branch never grows a history.
    const commit = await post(`/repos/${repo}/git/commits`, { message: 'Publish tour content', tree: tree.sha, parents: [] });
    if (branchExists) await ghJson(`/repos/${repo}/git/refs/heads/content`, { method: 'PATCH', body: JSON.stringify({ sha: commit.sha, force: true }) });
    else await post(`/repos/${repo}/git/refs`, { ref: 'refs/heads/content', sha: commit.sha });

    markPublished(manifest);
    setStatus(`Published. The tablet picks it up within about 10 minutes (or when the app is reopened). ${todo.length} file(s) uploaded.`, false);
    setTimeout(() => setStatus(''), 15000);
  } catch (e) {
    setStatus('');
    alert(`Publishing failed while ${step}: ${e.message}\n\nThe tablet keeps using what it has; just try again.`);
  } finally { publishing = false; }
}

// After publishing, remember where each file now lives (keeps previews working and avoids re-uploading).
function markPublished(manifest) {
  state.monuments.forEach((m, i) => m.photos.forEach((p, j) => { p.remote = manifest.monuments[i].photos[j].file; }));
  state.audio.forEach((a, i) => a.tracks.forEach((t, j) => { t.remote = manifest.audioTriggers[i].tracks[j].file; }));
  state.videos.forEach((v, i) => { v.remote = manifest.videoAds[i].file; });
  scheduleSave();
}

// Fills the admin page from what is currently published, without downloading the media itself.
async function loadPublished() {
  if ((state.monuments.length || state.audio.length || state.videos.length) && !confirm('This replaces everything currently in the admin tool with what is published. Continue?')) return;
  try {
    setStatus('Loading the published content…');
    const r = await fetch(rawBase() + 'content.json?t=' + Date.now());
    if (r.status === 404) throw new Error('nothing has been published yet');
    if (!r.ok) throw new Error('GitHub said ' + r.status);
    const data = JSON.parse(await r.text());
    state.glossary = (data.glossary || []).join('\n');
    state.monuments = (data.monuments || []).map((m) => ({
      id: m.id, name: m.name || '', description: m.description || '', lat: m.latitude, lng: m.longitude,
      radius: m.radiusMeters > 0 ? m.radiusMeters : 50, area: importArea(m),
      photos: (m.photos || []).map((p) => ({ id: uid('p'), remote: typeof p === 'string' ? p : p.file, caption: typeof p === 'string' ? '' : (p.caption || '') }))
    }));
    state.audio = (data.audioTriggers || []).map((t) => ({
      id: t.id, lat: t.latitude, lng: t.longitude, radius: t.radiusMeters, area: importArea(t),
      tracks: (t.tracks || []).map((x) => ({ id: uid('t'), name: (x.title || 'track') + '.mp3', title: x.title || '', remote: x.file }))
    }));
    state.videos = (data.videoAds || []).map((a) => ({
      id: a.id, name: a.name || a.file.split('/').pop(), remote: a.file, every: a.everyMinutes >= 1 ? Math.round(a.everyMinutes) : 10
    }));
    state.sel = null;
    meta.clear();
    await Promise.all(state.audio.flatMap((a) => a.tracks.map(loadMeta)));
    renderList(); renderEditor(); drawMap(); fitMap(); scheduleSave();
    setStatus('');
  } catch (e) {
    setStatus('');
    alert('Could not load the published content: ' + e.message);
  }
}

// A "setup link" carries the repository and token in the part of the address after '#', which browsers never
// send to any server. Opening it on a new device saves them there and removes them from the address bar.
function applySetupLink() {
  const m = location.hash.match(/^#setup=(.+)$/);
  if (!m) return;
  try {
    const cfg = JSON.parse(decodeURIComponent(escape(atob(m[1]))));
    if (cfg.repo) store.set('repo', cfg.repo);
    if (cfg.token) store.set('token', cfg.token);
    history.replaceState(null, '', location.pathname + location.search);
    setStatus('This device is set up for publishing.', false);
    setTimeout(() => setStatus(''), 8000);
  } catch (e) { console.warn('Bad setup link', e); }
}

async function copySetupLink() {
  const token = $('#set-token').value.trim() || store.get('token', '');
  if (!token) { alert('Paste the token first.'); return; }
  const cfg = btoa(unescape(encodeURIComponent(JSON.stringify({ repo: $('#set-repo').value.trim() || repoName(), token }))));
  const link = location.origin + location.pathname + '#setup=' + cfg;
  try { await navigator.clipboard.writeText(link); alert('Setup link copied. Send it to yourself (message, email) and open it on the new device. Anyone with this link can publish, so keep it private.'); }
  catch (e) { prompt('Copy this setup link:', link); }
}

// Checks that this device can reach GitHub and may write to the repository.
async function testConnection() {
  const out = [];
  const repo = $('#set-repo').value.trim() || repoName();
  store.set('repo', repo);
  const token = $('#set-token').value.trim();
  if (token) store.set('token', token);
  try {
    const j = await ghJson(`/repos/${repo}`);
    out.push(`1. api.github.com: OK (repository ${j.full_name}${j.permissions && j.permissions.push ? ', you may write to it' : ', but this token may NOT write to it'})`);
  } catch (e) { out.push('1. api.github.com: FAILED - ' + e.message); }
  try {
    const r = await fetch(`https://raw.githubusercontent.com/${repo}/content/content.json?t=${Date.now()}`);
    out.push(`2. raw.githubusercontent.com: reachable (${r.status === 404 ? 'nothing published yet' : 'content is published'})`);
  } catch (e) { out.push('2. raw.githubusercontent.com: BLOCKED (' + e.message + ')'); }
  alert(out.join('\n\n'));
}

function openSettings() {
  $('#set-repo').value = repoName();
  $('#set-token').value = store.get('token', '');
  $('#settings').showModal();
}

// --------------------------------------------------------------------- init
(async function init() {
  initMap();
  document.querySelectorAll('#mapfilter button').forEach((btn) => btn.addEventListener('click', () => {
    mapFilter = btn.dataset.filter;
    document.querySelectorAll('#mapfilter button').forEach((b) => b.setAttribute('aria-pressed', String(b === btn)));
    drawMap();
  }));
  $('#btn-export').addEventListener('click', exportPack);
  applySetupLink();
  $('#btn-publish').addEventListener('click', publish);
  $('#set-link').addEventListener('click', copySetupLink);
  $('#set-test').addEventListener('click', testConnection);
  $('#btn-load').addEventListener('click', loadPublished);
  $('#btn-settings').addEventListener('click', openSettings);
  $('#btn-glossary').addEventListener('click', () => {
    $('#glossary-text').value = state.glossary || '';
    $('#glossary').showModal();
  });
  $('#glossary-save').addEventListener('click', () => {
    state.glossary = $('#glossary-text').value;
    scheduleSave();
  });
  $('#set-save').addEventListener('click', () => {
    store.set('repo', $('#set-repo').value.trim() || 'tuk28lisboa/tourguide');
    store.set('token', $('#set-token').value.trim());
  });
  $('#btn-import').addEventListener('click', () => $('#file-import').click());
  $('#file-import').addEventListener('change', (e) => {
    const f = e.target.files[0];
    e.target.value = '';
    if (f) importPack(f);
  });
  await loadLocal();
  renderList(); renderEditor(); drawMap(); fitMap();
})();
