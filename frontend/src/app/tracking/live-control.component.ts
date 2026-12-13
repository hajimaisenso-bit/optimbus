import {
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  HostListener,
  inject,
  input,
  linkedSignal,
  resource,
  signal,
  viewChild,
} from '@angular/core';
import {
  LucideBusFront,
  LucideChevronLeft,
  LucideChevronRight,
  LucideCrosshair,
  LucideLayers,
  LucidePanelLeftClose,
  LucidePanelLeftOpen,
  LucidePanelRightClose,
  LucidePanelRightOpen,
  LucideSearch,
  LucideShuffle,
  LucideSun,
  LucideSunrise,
  LucideSunset,
  LucideX,
} from '@lucide/angular';
import { CatalogueLine, CataloguePattern, MapRoute, MapStop, MapVehicle } from '../catalogue/catalogue.models';
import { RouteMapComponent } from '../catalogue/route-map.component';
import { ChoicePickerComponent } from '../shared/choice-picker.component';
import { LiveFleetService, LiveVehicle, staffRead, VehicleDetail } from './live-fleet.service';

interface OverviewRoute {
  lineId: string;
  publicCode: string;
  name: string;
  patternId: string;
  direction: string | null;
  destination: string | null;
  coordinates: [number, number][];
}

const ROUTES_PALETTE = ['#245797', '#a62e59', '#0e7466', '#6d4aa4', '#995408', '#2d6c8e'];

@Component({
  selector: 'app-live-control',
  standalone: true,
  imports: [
    RouteMapComponent,
    ChoicePickerComponent,
    LucideBusFront,
    LucideChevronLeft,
    LucideChevronRight,
    LucideCrosshair,
    LucideLayers,
    LucidePanelLeftClose,
    LucidePanelLeftOpen,
    LucidePanelRightClose,
    LucidePanelRightOpen,
    LucideSearch,
    LucideShuffle,
    LucideSun,
    LucideSunrise,
    LucideSunset,
    LucideX,
  ],
  providers: [LiveFleetService],
  templateUrl: './live-control.component.html',
  styleUrl: './live-control.component.css',
})
export class LiveControlComponent {
  protected readonly Math = Math;
  readonly satelliteStyleUrl = input<string>();
  readonly terrainUrl = input<string>();
  readonly networkAllowed = input(true);
  readonly fleet = inject(LiveFleetService);

  readonly query = signal('');
  readonly vehicleQuery = signal('');
  readonly vehicleStatusFilter = signal<'all' | 'delayed' | 'ontime'>('all');
  readonly listMode = signal<'lines' | 'vehicles'>('lines');
  readonly listOpen = signal(true);
  readonly inspectorOpen = signal(true);
  readonly following = signal(false);
  readonly chosenLine = signal('');
  readonly chosenVehicle = signal(this.vehicleFromUrl());
  readonly fullVehicle = signal(Boolean(this.chosenVehicle()));
  readonly stopSelection = signal<MapStop | undefined>(undefined);

  private readonly inspectorHeading = viewChild<ElementRef<HTMLElement>>('inspectorHeading');

  private readonly versions = resource({
    params: () => (this.networkAllowed() && this.fleet.context() !== null ? true : undefined),
    loader: ({ abortSignal }) => staffRead<{ id: string }[]>('network-versions?limit=100&offset=0', abortSignal),
  });
  readonly networkId = computed(
    () => this.fleet.context()?.networkVersionId ?? (this.versions.hasValue() ? this.versions.value()[0]?.id : undefined),
  );

  private readonly directory = resource({
    params: () => (this.networkAllowed() ? this.networkId() : undefined),
    loader: async ({ params, abortSignal }) => {
      const lines: CatalogueLine[] = [];
      for (let offset = 0; ; offset += 100) {
        const page = await staffRead<{ sourceRouteId: string; publicCode: string; name: string }[]>(
          'network-versions/' + params + '/lines?limit=100&offset=' + offset,
          abortSignal,
        );
        lines.push(...page.map(line => ({ id: line.sourceRouteId, name: line.name, publicCode: line.publicCode, patterns: [] })));
        if (page.length < 100) {
          return lines.sort((a, b) => this.label(a).localeCompare(this.label(b), 'fr', { numeric: true }));
        }
      }
    },
  });

  private readonly overviewRoutes = resource({
    params: () => (this.networkAllowed() ? this.networkId() : undefined),
    loader: ({ params, abortSignal }) => staffRead<OverviewRoute[]>('network-versions/' + params + '/overview-routes', abortSignal),
  });

  readonly directoryState = computed(() =>
    this.directory.error() || this.versions.error()
      ? 'error'
      : this.directory.isLoading() || this.versions.isLoading()
        ? 'loading'
        : 'ready',
  );

  readonly coverage = computed(() => this.fleet.context()?.coverage ?? []);
  readonly coveredLines = computed(() => new Set(this.coverage().map(item => item.line)));
  readonly coveredLineEntries = computed(() => {
    if (!this.directory.hasValue()) return [];
    const covered = this.coveredLines();
    if (!covered.size) return this.directory.value();
    return this.directory.value().filter(line => covered.has(line.id));
  });
  readonly selectedLine = computed(() => this.coveredLineEntries().find(line => line.id === this.chosenLine()));
  readonly visibleLines = computed(() => {
    const query = this.query().trim().toLocaleLowerCase('fr');
    return this.coveredLineEntries().filter(line => (this.label(line) + ' ' + line.name).toLocaleLowerCase('fr').includes(query));
  });

  readonly vehicles = computed(() => this.fleet.snapshot()?.vehicles ?? []);
  readonly selectedVehicle = computed(() => this.vehicles().find(vehicle => vehicle.vehicleInstanceId === this.chosenVehicle()));

  readonly vehiclesByLine = computed(() => {
    const map = new Map<string, LiveVehicle[]>();
    for (const v of this.vehicles()) {
      let arr = map.get(v.line);
      if (!arr) {
        arr = [];
        map.set(v.line, arr);
      }
      arr.push(v);
    }
    return map;
  });

  readonly lineActiveVehicles = computed(() => {
    const line = this.chosenLine();
    if (!line) return [];
    return (this.vehiclesByLine().get(line) ?? []).slice().sort((a, b) => a.physicalBus.localeCompare(b.physicalBus));
  });

  readonly visibleVehicles = computed(() => {
    const query = this.vehicleQuery().trim().toLocaleLowerCase('fr');
    const selected = this.chosenLine();
    const pattern = this.selectedPattern();
    const status = this.vehicleStatusFilter();
    return this.vehicles()
      .filter(vehicle => {
        if (selected && vehicle.line !== selected) return false;
        if (pattern?.id && vehicle.patternId !== pattern.id) return false;
        if (status === 'delayed' && (vehicle.delayS ?? 0) <= 120) return false;
        if (status === 'ontime' && (vehicle.delayS ?? 0) > 120) return false;
        return (vehicle.line + ' ' + vehicle.physicalBus).toLocaleLowerCase('fr').includes(query);
      })
      .sort((a, b) => a.physicalBus.localeCompare(b.physicalBus));
  });

  readonly delayedFleetCount = computed(() => this.vehicles().filter(v => (v.delayS ?? 0) > 120).length);
  readonly avgFleetSpeedKmh = computed(() => {
    const all = this.vehicles();
    if (!all.length) return 0;
    const sum = all.reduce((acc, v) => acc + v.speedMps * 3.6, 0);
    return Math.round(sum / all.length);
  });
  readonly busiestLines = computed(() => {
    const counts = [...this.vehiclesByLine().entries()].map(([lineId, list]) => {
      const avgLoad = Math.round(list.reduce((a, v) => a + (v.occupancy ?? 0), 0) / Math.max(1, list.length));
      const delayed = list.filter(v => (v.delayS ?? 0) > 120).length;
      const meta = this.coveredLineEntries().find(l => l.id === lineId);
      return { lineId, name: meta?.name ?? lineId, count: list.length, avgLoad, delayed };
    });
    return counts.sort((a, b) => b.avgLoad - a.avgLoad || b.delayed - a.delayed).slice(0, 6);
  });

  private readonly variants = resource({
    params: () => (this.networkId() && this.chosenLine() && this.networkAllowed() ? { network: this.networkId(), route: this.chosenLine() } : undefined),
    loader: ({ params, abortSignal }) =>
      staffRead<CataloguePattern[]>('network-versions/' + params.network + '/patterns?' + new URLSearchParams({ route: params.route }), abortSignal),
  });
  readonly patterns = computed(() => (this.variants.hasValue() ? this.variants.value() : []));
  readonly patternLabels = computed(() => [
    'Tous les sens',
    ...this.patterns().map(pattern => {
      const destination = pattern.destination || pattern.stops.at(-1)?.name || 'Terminus';
      return destination + ' · ' + pattern.stops.length + ' arrêts';
    }),
  ]);
  readonly variantIndex = linkedSignal(() => {
    this.chosenLine();
    return 0;
  });
  readonly selectedPattern = computed(() => (this.variantIndex() === 0 ? undefined : this.patterns()[this.variantIndex() - 1]));

  readonly displayRoutes = computed<MapRoute[]>(() => {
    const line = this.selectedLine();
    if (line) {
      const chosen = this.selectedPattern();
      const patterns = this.patterns();
      const shown = chosen ? [chosen] : [patterns.find(p => p.coordinates?.length) ?? patterns[0]];
      return shown.flatMap((pattern, index) =>
        pattern
          ? [
              {
                key: pattern.id || line.id,
                line,
                pattern,
                color: ROUTES_PALETTE[index % ROUTES_PALETTE.length],
              },
            ]
          : [],
      );
    }

    // Network overview: render all 62 CasaBus lines subtly on the map
    if (!this.overviewRoutes.hasValue()) return [];
    return this.overviewRoutes.value().map((r, index) => ({
      key: r.patternId,
      line: { id: r.lineId, publicCode: r.publicCode, name: r.name, patterns: [] },
      pattern: {
        id: r.patternId,
        direction: r.direction,
        destination: r.destination,
        coordinates: r.coordinates,
        stops: [],
      },
      color: ROUTES_PALETTE[index % ROUTES_PALETTE.length],
    }));
  });

  readonly markers = computed<MapVehicle[]>(() => {
    const stale = !this.isLive();
    return this.visibleVehicles().map(vehicle => ({
      id: vehicle.vehicleInstanceId,
      physicalBus: vehicle.physicalBus,
      line: vehicle.line,
      lon: vehicle.position.longitude,
      lat: vehicle.position.latitude,
      bearing: vehicle.bearing,
      speedKmh: Math.round(vehicle.speedMps * 3.6),
      occupancy: vehicle.occupancy,
      capacity: vehicle.capacity,
      delayS: vehicle.delayS,
      stale: stale || vehicle.stale,
      observedMs: vehicle.observedSimTimeMs,
      tripId: vehicle.tripExecutionId,
    }));
  });

  readonly followingMarker = computed(() =>
    this.following() && this.isLive() ? this.markers().find(vehicle => vehicle.id === this.chosenVehicle() && !vehicle.stale) : undefined,
  );

  private readonly inspectedVehicle = computed(() => this.selectedVehicle()?.vehicleInstanceId);
  readonly detail = resource({
    params: () => {
      const run = this.fleet.context()?.runId;
      const vehicle = this.inspectedVehicle();
      return run && vehicle ? { run, id: vehicle } : undefined;
    },
    loader: ({ params, abortSignal }) => staffRead<VehicleDetail>('runs/' + params.run + '/vehicles/' + params.id, abortSignal),
  });
  readonly detailData = computed(() => (this.detail.hasValue() ? this.detail.value() : undefined));
  readonly nextStop = computed(() => this.detailData()?.stops.find(stop => stop.patternStopId === this.selectedVehicle()?.nextPatternStopId));

  readonly scenarios = computed(() => this.fleet.context()?.availableScenarios ?? []);
  readonly activeScenarioId = computed(() => this.fleet.context()?.scenarioId ?? 'morning_peak');
  readonly activeScenarioMeta = computed(() => this.scenarios().find(s => s.id === this.activeScenarioId()));
  readonly activeSeed = computed(() => this.fleet.context()?.seed ?? 52011);

  readonly simulatorMessage = computed(() => {
    if (this.fleet.connection() === 'unavailable') return 'Télémétrie indisponible';
    if (this.fleet.connection() === 'reconnecting') return 'Reconnexion au flux';
    if (!this.fleet.context()) return 'Initialisation…';
    if (!this.fleet.context()?.runId) return 'Aucune simulation active';
    if (this.fleet.connection() === 'checking') return 'Synchronisation…';
    switch (this.fleet.snapshot()?.availability) {
      case 'READY':
        return 'Flux actif';
      case 'STALE':
        return 'Observations en retard';
      case 'UNAVAILABLE':
        return 'Télémétrie indisponible';
      case 'ENDED':
        return 'Simulation terminée';
      default:
        return 'Démarrage…';
    }
  });
  readonly isLive = computed(() => this.fleet.connection() === 'connected' && this.fleet.snapshot()?.availability === 'READY');

  constructor() {
    const refresh = window.setInterval(() => {
      if (this.selectedVehicle() && !this.detail.isLoading() && this.isLive()) this.detail.reload();
    }, 3000);
    inject(DestroyRef).onDestroy(() => clearInterval(refresh));

    effect(() => {
      const vehicle = this.selectedVehicle();
      if (this.fullVehicle() && vehicle && this.chosenLine() !== vehicle.line) this.chosenLine.set(vehicle.line);
    });
    effect(() => {
      if (!this.isLive() || this.selectedVehicle()?.stale) this.following.set(false);
    });
  }

  label(line: CatalogueLine) {
    return line.publicCode || line.id;
  }

  vehicleCountForLine(id: string) {
    return this.vehiclesByLine().get(id)?.length ?? 0;
  }

  lineHasDelay(id: string) {
    return (this.vehiclesByLine().get(id) ?? []).some(v => (v.delayS ?? 0) > 120);
  }

  vehicleState(vehicle: LiveVehicle) {
    if (!this.isLive() || vehicle.stale) return 'Télémétrie ancienne';
    return vehicle.speedMps > 0.5 ? 'En mouvement' : 'À l’arrêt';
  }

  selectLine(id: string) {
    this.chosenLine.set(id);
    this.variantIndex.set(0);
    this.stopSelection.set(undefined);
    this.following.set(false);
    if (this.selectedVehicle()?.line !== id) this.setVehicle('');
  }

  selectPattern(index: number) {
    this.variantIndex.set(index);
    this.stopSelection.set(undefined);
    if (this.selectedPattern()?.id && this.selectedVehicle()?.patternId !== this.selectedPattern()?.id) this.setVehicle('');
  }

  selectVehicle(id: string, lockFollow = false) {
    if (!id) {
      this.setVehicle('');
      return;
    }
    const vehicle = this.vehicles().find(item => item.vehicleInstanceId === id);
    if (!vehicle) return;
    if (this.chosenLine() !== vehicle.line) {
      this.chosenLine.set(vehicle.line);
      this.variantIndex.set(0);
    }
    this.setVehicle(id);
    if (lockFollow && this.isLive() && !vehicle.stale) this.following.set(true);
    this.stopSelection.set(undefined);
    this.inspectorOpen.set(true);
  }

  stepVehicle(delta: -1 | 1) {
    const pool = this.visibleVehicles();
    if (!pool.length) return;
    const currentIdx = pool.findIndex(v => v.vehicleInstanceId === this.chosenVehicle());
    const nextIdx = currentIdx < 0 ? 0 : (currentIdx + delta + pool.length) % pool.length;
    const keepFollow = this.following();
    const target = pool[nextIdx];
    this.chosenVehicle.set(target.vehicleInstanceId);
    this.following.set(keepFollow && this.isLive() && !target.stale);
    this.stopSelection.set(undefined);
  }

  followFirstOnLine() {
    const first = this.lineActiveVehicles()[0];
    if (first) this.selectVehicle(first.vehicleInstanceId, true);
  }

  private setVehicle(id: string) {
    if (this.fullVehicle() && this.chosenVehicle() !== id) location.hash = '#controle';
    this.chosenVehicle.set(id);
    this.following.set(false);
  }

  setStop(stop: MapStop) {
    this.stopSelection.set(stop);
    this.inspectorOpen.set(true);
    this.following.set(false);
  }

  chooseScenario(id: string) {
    if (id === this.activeScenarioId()) return;
    void this.fleet.setScenario(id, this.activeSeed());
  }

  randomizeSeed() {
    const nextSeed = 10000 + Math.floor(Math.random() * 89999);
    void this.fleet.setScenario(this.activeScenarioId(), nextSeed);
  }

  shortScenarioLabel(id: string) {
    if (id === 'morning_peak') return 'Pointe matin';
    if (id === 'midday') return 'Journée';
    if (id === 'evening_peak') return 'Pointe soir';
    return id;
  }

  toggleList() {
    this.listOpen.update(open => !open);
  }
  toggleInspector() {
    this.inspectorOpen.update(open => !open);
  }

  @HostListener('window:hashchange')
  readVehicleLink() {
    const vehicle = this.vehicleFromUrl();
    this.fullVehicle.set(Boolean(vehicle));
    if (vehicle) {
      this.chosenVehicle.set(vehicle);
      this.inspectorOpen.set(true);
      if (matchMedia('(max-width: 720px)').matches) this.listOpen.set(false);
      requestAnimationFrame(() => this.inspectorHeading()?.nativeElement.focus());
    }
  }

  private vehicleFromUrl() {
    return /^#controle\/vehicule\/([0-9a-f-]{36})$/i.exec(location.hash)?.[1] ?? '';
  }

  clock(milliseconds: number | null | undefined) {
    if (milliseconds == null || !this.fleet.context()?.runId) return '—';
    const seconds = Math.floor(milliseconds / 1000) + (this.fleet.context()?.serviceOriginSeconds ?? 0);
    const two = (value: number) => value.toString().padStart(2, '0');
    return two(Math.floor(seconds / 3600) % 24) + ':' + two(Math.floor(seconds / 60) % 60) + ':' + two(seconds % 60);
  }

  speed(vehicle: LiveVehicle) {
    return Math.round(vehicle.speedMps * 3.6);
  }

  loadPercent(vehicle: LiveVehicle) {
    if (vehicle.occupancy == null || !vehicle.capacity) return 0;
    return Math.min(100, Math.max(0, Math.round((vehicle.occupancy / vehicle.capacity) * 100)));
  }

  deviationTone(seconds: number | null | undefined): 'ok' | 'warn' | 'crit' | 'muted' {
    if (seconds == null) return 'muted';
    if (seconds <= 60 && seconds >= -60) return 'ok';
    if (seconds <= 180 && seconds >= -180) return 'warn';
    return 'crit';
  }

  deviationLabel(seconds: number | null | undefined) {
    if (seconds == null) return 'écart indisponible';
    if (Math.abs(seconds) <= 60) return 'à l’heure';
    if (seconds < 0) return Math.abs(seconds) + ' s avance';
    return '+' + seconds + ' s retard';
  }
}
