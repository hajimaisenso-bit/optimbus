const source = JSON.parse(document.querySelector('#data').textContent);
const shell = document.querySelector('.shell');
const screen = document.querySelector('#screen');
const tabs = ['Vue générale', 'Parcours et arrêts', 'Horaires', 'Véhicules', 'Prévisions', 'Performances'];
const monitored = new Set(['L033', 'L082', 'L139']);
const line = source.catalogue.find(([code]) => code === 'L033');
let activeTab = 0;
let catalogueMode = 'table';
let selected = source.frame.vehicles.find(vehicle => vehicle.line === 'L033');
let layout;

const html = value => String(value ?? '—').replace(/[&<>"']/g, character => (
  {'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[character]
));
const time = new Intl.DateTimeFormat('fr-FR', {timeZone:'UTC', hour:'2-digit', minute:'2-digit', second:'2-digit'})
  .format(new Date((25200 + source.frame.seconds) * 1000));
const code = value => '<span class="code">' + html(value) + '</span>';
const map = () => '<div class="map"><canvas aria-label="Carte de Casablanca et géométrie importée"></canvas>' +
  '<span class="map-key">Casablanca</span><small>© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a></small></div>';
const stops = () => '<ol class="ladder">' + source.stops.map(([name, arrival]) =>
  '<li><span>' + html(name) + '</span><time>' + html(arrival.slice(0,5)) + '</time></li>').join('') + '</ol>';
const service = '<span class="pill archive">Service historique · 11 mai 2026</span>';

function landing() {
  screen.innerHTML = '<div class="page"><div class="heading"><div><h1>Espace opérateur</h1>' +
    '<p>Casablanca · Réseau de bus</p></div></div>' +
    '<div class="split"><section class="panel"><div class="metric"><h2>Catalogue du réseau</h2>' +
    '<strong>62 lignes importées</strong><p>Destinations, parcours et horaires planifiés.</p>' +
    '<p><a class="button primary" href="#lines">Ouvrir les lignes ↗</a></p></div>' +
    '<div class="metric"><h2>Poste de contrôle</h2><p>Explorer les courses et les véhicules de la simulation.</p>' +
    '<p><a class="button" href="#control">Voir le poste de contrôle ↗</a></p></div></section>' +
    '<section class="panel"><div class="metric"><h2>Contexte de service</h2><p>Historique du réseau · Casablanca</p>' +
    '<p>L033, L082 et L139 disposent d’une couverture de simulation.</p></div>' +
    '<div class="metric"><h2>Dernière observation disponible</h2><strong>' + time + '</strong>' +
    '<p>Horloge de la simulation · 11 mai 2026</p></div></section></div></div>';
}
function catalogue() {
  screen.innerHTML = '<div class="page"><div class="heading"><div><h1>Lignes</h1><p>62 lignes du réseau importé</p></div>' +
    service + '</div><section class="panel"><div class="controls"><input id="search" type="search" ' +
    'aria-label="Rechercher une ligne" placeholder="Rechercher un numéro ou une destination">' +
    '<div class="seg" aria-label="Vues du réseau"><button data-mode="table">Tableau</button><button data-mode="map">Carte</button></div></div>' +
    '<div id="catalogue-view"></div></section></div>';
  const query = screen.querySelector('#search');
  query.addEventListener('input', update);
  screen.querySelectorAll('[data-mode]').forEach(button => button.addEventListener('click', () => {
    catalogueMode = button.dataset.mode;
    update();
  }));
  function update() {
    const filtered = source.catalogue.filter(([route, ends]) =>
      [route, ...ends].join(' ').toLocaleLowerCase('fr').includes(query.value.trim().toLocaleLowerCase('fr')));
    screen.querySelectorAll('[data-mode]').forEach(button => button.setAttribute('aria-pressed', button.dataset.mode === catalogueMode));
    screen.querySelector('#catalogue-view').innerHTML = catalogueMode === 'map'
      ? map() + '<p class="notice">Parcours historique L033 · exemple de sélection</p>'
      : '<div class="table-wrap"><table><thead><tr><th>Ligne</th><th>Terminus</th><th>Parcours</th><th>Arrêts¹</th><th>Durée prévue¹</th><th>Couverture</th></tr></thead><tbody>' +
      filtered.map(([route, ends, variants, summary]) => '<tr><td>' + code(route) + '</td><td class="route-name">' +
        (route === 'L033' ? '<a href="#detail">' + html(ends.join(' → ')) + ' ↗</a>' : html(ends.join(' → '))) +
        '</td><td>' + html(variants) + '</td><td>' + html(summary?.[0]) + '</td><td class="short">' + (summary?.[1] == null ? '—' : summary[1] + ' min') + '</td><td class="short">' + (monitored.has(route) ? 'Simulation' : 'Catalogue') + '</td></tr>').join('') +
      '</tbody></table></div><p class="notice">¹ Course représentative du plan importé pour le 11 mai.</p>' + (!filtered.length ? '<p class="notice">Aucune ligne pour cette recherche.</p>' : '');
    drawMap(false);
  }
  update();
}
function detail() {
  screen.innerHTML = '<div class="page"><div class="heading"><div><p><a href="#lines">← Toutes les lignes</a></p>' +
    '<div class="line-title">' + code('L033') + '<h1>' + html(line[1].join(' → ')) + '</h1></div></div>' + service +
    '</div><div class="tabs panel" role="tablist" aria-label="Fiche de ligne">' + tabs.map((tab, index) =>
      '<button id="line-tab-' + index + '" role="tab" aria-controls="details" data-index="' + index +
      '" aria-selected="' + (activeTab === index) + '" tabindex="' + (activeTab === index ? '0' : '-1') +
      '">' + tab + '</button>').join('') +
    '</div><section id="details" role="tabpanel" aria-labelledby="line-tab-' + activeTab + '"></section></div>';
  screen.querySelectorAll('[role=tab]').forEach(button => {
    const choose = index => {
      activeTab = index;
      detail();
      screen.querySelector('[data-index="' + index + '"]').focus();
    };
    button.addEventListener('click', () => choose(Number(button.dataset.index)));
    button.addEventListener('keydown', event => {
      if (['ArrowLeft','ArrowRight'].includes(event.key)) {
        event.preventDefault();
        choose((activeTab + (event.key === 'ArrowRight' ? 1 : -1) + tabs.length) % tabs.length);
      }
    });
  });
  const details = screen.querySelector('#details');
  if (activeTab <= 1) {
    details.innerHTML = '<div class="split"><div class="panel">' + map() + '</div><div class="panel">' +
      '<div class="metric"><h2>Parcours sélectionné</h2><p>' + html(source.stops[0][0]) + ' → ' +
      html(source.stops.at(-1)[0]) + '</p><p>' + source.stops.length + ' arrêts · Horaires GTFS</p></div>' +
      (activeTab === 1 ? stops() : '<div class="metric"><h2>Couverture</h2><p>Incluse dans la simulation.</p></div>' +
      '<div class="metric"><h2>Temps observé</h2><p>Moyenne historique indisponible.</p></div>') + '</div></div>';
  } else if (activeTab === 2) {
    details.innerHTML = '<section class="panel"><div class="metric"><h2>Course du plan de service importé</h2></div>' + stops() + '</section>';
  } else if (activeTab === 3) {
    details.innerHTML = '<section class="panel"><div class="metric"><h2>Véhicules sur cette ligne</h2>' +
      '<a class="button" href="#control">Ouvrir le poste de contrôle ↗</a></div></section>';
  } else {
    details.innerHTML = '<section class="panel"><div class="metric"><h2>' + tabs[activeTab] +
      '</h2><p>' + (activeTab === 4 ? 'Estimation indisponible.' : 'Indicateurs historiques non qualifiés.') + '</p></div></section>';
  }
  drawMap(false);
}
function control() {
  screen.innerHTML = '<div class="page"><div class="heading"><div><h1>Poste de contrôle</h1><p>Casablanca · 11 mai 2026</p></div>' +
    '<span class="pill archive">Instantané enregistré · ' + time + '</span></div>' +
    '<section class="panel" id="ops"><div class="controls"><strong class="clock">' + time +
    '</strong><span class="subtle">Horloge simulée</span><button data-panel="directory">Explorateur</button>' +
    '<button data-panel="inspector">Inspecteur</button><a class="button" href="#detail">Parcours L033</a>' +
    '<details class="sizing"><summary>Largeur des panneaux</summary>' +
    '<label>Explorateur <input type="range" id="explorer-width" min="170" max="330" value="218"></label>' +
    '<label>Inspecteur <input type="range" id="inspector-width" min="220" max="355" value="265"></label></details></div>' +
    '<div class="ops"><aside class="explorer"><div class="ops-head"><input type="search" aria-label="Rechercher un véhicule" ' +
    'placeholder="Ligne ou véhicule"></div><ul class="vehicles"></ul></aside>' + map() +
    '<aside class="inspector" aria-label="Véhicule sélectionné"></aside></div></section></div>';
  const panel = screen.querySelector('#ops');
  panel.querySelectorAll('.sizing input').forEach(input => input.addEventListener('input', () => {
    panel.style.setProperty('--' + input.id, input.valueAsNumber + 'px');
    drawMap(true);
  }));
  screen.querySelectorAll('[data-panel]').forEach(button => {
    button.setAttribute('aria-expanded', 'true');
    button.addEventListener('click', () => {
      const hidden = panel.classList.toggle(button.dataset.panel + '-hidden');
      button.setAttribute('aria-expanded', String(!hidden));
      drawMap(true);
    });
  });
  screen.querySelector('.ops-head input').addEventListener('input', vehicleList);
  function vehicleList() {
    const q = screen.querySelector('.ops-head input').value.trim().toLowerCase();
    const items = source.frame.vehicles.filter(v => (v.line + ' ' + v.id).toLowerCase().includes(q));
    screen.querySelector('.vehicles').innerHTML = items.map(v => '<li><button aria-pressed="' +
      (selected.id === v.id) + '" data-id="' + html(v.id) + '">' + code(v.line) + '<span>' + html(v.id) + '</span></button></li>').join('');
    screen.querySelectorAll('[data-id]').forEach(button => button.addEventListener('click', () => {
      selected = items.find(v => v.id === button.dataset.id);
      vehicleList();
      screen.querySelector('[data-id="' + selected.id + '"]')?.focus();
      inspector();
      drawMap(true);
    }));
  }
  function inspector() {
    screen.querySelector('.inspector').innerHTML = '<div class="metric"><h2>Véhicule sélectionné</h2><div>' +
      code(selected.line) + ' <strong>' + html(selected.id.replace('FLEET_', '')) + '</strong></div></div>' +
      '<div class="metric"><h3>Télémétrie</h3><div class="stat-row"><div class="stat"><span>Vitesse</span><strong>' +
      html(selected.speedKmh) + '</strong><span>km/h</span></div><div class="stat"><span>À bord, simulés</span><strong>' +
      html(selected.passengers) + '</strong></div></div></div><div class="metric"><h3>Prochain arrêt</h3><p>' +
      html(selected.stopName) + '</p><p class="subtle">Estimation indisponible</p></div>' +
      '<div class="metric"><h3>Dernière observation</h3><p>' + time + '</p><p class="subtle">Service simulé enregistré</p></div>';
  }
  vehicleList();
  inspector();
  drawMap(true);
}

const tiles = new Map();
function drawMap(showVehicles) {
  const canvas = screen.querySelector('canvas');
  if (!canvas) return;
  const width = canvas.clientWidth;
  const height = canvas.clientHeight;
  if (!width || !height) return;
  const ratio = Math.min(devicePixelRatio || 1, 2);
  canvas.width = Math.round(width * ratio);
  canvas.height = Math.round(height * ratio);
  const ctx = canvas.getContext('2d');
  ctx.scale(ratio, ratio);
  const zoom = 12;
  const scale = 256 * 2 ** zoom;
  const coordinates = (lon, lat) => {
    const s = Math.sin(lat * Math.PI / 180);
    return [(lon + 180) / 360 * scale, (.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * scale];
  };
  const [cx,cy] = coordinates(showVehicles ? -7.579 : -7.572, 33.587);
  const left = cx - width / 2;
  const top = cy - height / 2;
  ctx.fillStyle = '#e1e7df';
  ctx.fillRect(0,0,width,height);
  for (let x = Math.floor(left / 256); x * 256 < left + width; x++) {
    for (let y = Math.floor(top / 256); y * 256 < top + height; y++) {
      const path = zoom + '/' + x + '/' + y;
      let tile = tiles.get(path);
      if (!tile) {
        tile = new Image();
        tile.onload = () => requestAnimationFrame(() => drawMap(location.hash === '#control'));
        tile.src = 'https://tile.openstreetmap.org/' + path + '.png';
        tiles.set(path,tile);
      }
      if (tile.complete && tile.naturalWidth) {
        ctx.filter = 'saturate(.22) contrast(.90) brightness(1.10)';
        ctx.drawImage(tile,x * 256-left,y * 256-top);
        ctx.filter = 'none';
      }
    }
  }
  ctx.beginPath();
  source.shape.forEach(([lon,lat], index) => {
    const [x,y] = coordinates(lon,lat);
    if (index) ctx.lineTo(x-left,y-top); else ctx.moveTo(x-left,y-top);
  });
  ctx.lineJoin = 'round';
  ctx.lineCap = 'round';
  ctx.lineWidth = 8;
  ctx.strokeStyle = '#fff';
  ctx.stroke();
  ctx.lineWidth = 4;
  ctx.strokeStyle = '#2864a3';
  ctx.stroke();
  if (!showVehicles) return;
  for (const vehicle of source.frame.vehicles) {
    const [x,y] = coordinates(vehicle.lon,vehicle.lat);
    ctx.beginPath();
    ctx.arc(x-left,y-top,vehicle.id === selected.id ? 8 : 5,0,Math.PI * 2);
    ctx.fillStyle = vehicle.id === selected.id ? '#f6cf43' : '#263e3a';
    ctx.fill();
    ctx.strokeStyle = '#fff';
    ctx.lineWidth = 2;
    ctx.stroke();
  }
}

function render() {
  const page = location.hash.slice(1) || 'shell';
  const titles = {shell:'Espace opérateur', lines:'Lignes', detail:'Fiche de ligne', control:'Poste de contrôle'};
  document.querySelector('#breadcrumb').textContent = titles[page] ?? titles.shell;
  document.querySelectorAll('nav a').forEach(link => {
    if (link.dataset.page === page) link.setAttribute('aria-current','page');
    else link.removeAttribute('aria-current');
  });
  ({shell:landing, lines:catalogue, detail, control}[page] ?? landing)();
}
document.querySelector('#collapse').addEventListener('click', event => {
  const reduced = shell.classList.toggle('compact');
  event.currentTarget.setAttribute('aria-expanded', String(!reduced));
  event.currentTarget.setAttribute('aria-label', reduced ? 'Développer la navigation' : 'Réduire la navigation');
  drawMap(location.hash === '#control');
});
window.addEventListener('hashchange', render);
window.addEventListener('resize', () => {
  clearTimeout(layout);
  layout = setTimeout(() => drawMap(location.hash === '#control'), 80);
});
render();
