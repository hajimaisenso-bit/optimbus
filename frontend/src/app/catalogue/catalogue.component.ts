import {
  Component,
  computed,
  ElementRef,
  effect,
  HostListener,
  input,
  linkedSignal,
  output,
  resource,
  signal,
  viewChild,
} from '@angular/core';
import { RouteMapComponent } from './route-map.component';
import { ChoicePickerComponent } from '../shared/choice-picker.component';
import {
  CatalogueLine,
  CataloguePattern,
  CataloguePreview,
  MapRoute,
  MapStop,
  ScheduledTrip,
} from './catalogue.models';
import {
  LucideArrowRight,
  LucideCheck,
  LucideClock3,
  LucideMapPin,
  LucidePlus,
  LucideRoute,
  LucideSearch,
  LucideX,
} from '@lucide/angular';

interface StopLine {
  sourceRouteId: string;
  publicCode: string;
  name: string;
}

const ROUTE_COLORS = ['#245797', '#a33b45', '#08756a', '#8042a2', '#935214', '#47711e'];

@Component({
  selector: 'app-catalogue',
  standalone: true,
  imports: [
    ChoicePickerComponent,
    RouteMapComponent,
    LucideArrowRight,
    LucideCheck,
    LucideClock3,
    LucideMapPin,
    LucidePlus,
    LucideRoute,
    LucideSearch,
    LucideX,
  ],
  templateUrl: './catalogue.component.html',
  styleUrl: './catalogue.component.css',
})
export class CatalogueComponent {
  readonly data = input.required<CataloguePreview>();
  readonly revision = input('');
  readonly satelliteStyleUrl = input<string>();
  readonly terrainUrl = input<string>();
  readonly preview = input(true);
  readonly versionLabels = input<string[]>([]);
  readonly selectedVersion = input(0);
  readonly versionChange = output<number>();

  readonly query = signal('');
  readonly selectedId = signal<string | null>(null);
  readonly stopIndex = signal(0);
  private readonly urlRevision = signal(0);
  private readonly stopLadder = viewChild<ElementRef<HTMLOListElement>>('stopLadder');
  private readonly detailHeading = viewChild<ElementRef<HTMLElement>>('detailHeading');
  readonly selectedLine = computed(
    () => this.data().lines.find(line => line.id === this.selectedId()) ?? (this.selectedId() ? undefined : this.data().lines.at(0)),
  );
  private readonly patternCache = new Map<string, Promise<CataloguePattern[]>>();
  private readonly scheduleCache = new Map<string, ScheduledTrip[]>();
  private readonly stopCache = new Map<string, StopLine[]>();
  readonly maxPinned = ROUTE_COLORS.length - 1;
  private readonly pinSlots = signal<Record<string, number>>({});
  readonly pinned = signal<CatalogueLine[]>([]);
  readonly pinPatterns = signal<Record<string, CataloguePattern[]>>({});
  readonly pinError = signal('');
  readonly hover = signal<MapStop | undefined>(undefined);
  readonly hoverStop = computed(() => {
    const hover = this.hover();
    return hover?.route.pattern.stops[hover.index];
  });
  readonly sharedLines = resource({
    params: () => this.hoverStop() && { revision: this.revision(), stop: this.hoverStop()!.id },
    loader: async ({ params, abortSignal }) => {
      const url =
        '/api/v1/staff/network-versions/' +
        params.revision +
        '/stop-lines?' +
        new URLSearchParams({ stop: params.stop });
      if (this.stopCache.has(url)) return this.stopCache.get(url)!;
      const response = await fetch(url, { signal: abortSignal });
      if (!response.ok) throw new Error('Correspondances indisponibles');
      const lines: StopLine[] = await response.json();
      this.stopCache.set(url, lines);
      return lines;
    },
  });
  private readonly otherTrip = resource({
    params: () => {
      const pattern = this.hover()?.route.pattern.id;
      const date = this.serviceDate();
      return pattern && date && pattern !== this.pattern()?.id ? { pattern, date, revision: this.revision() } : undefined;
    },
    loader: ({ params, abortSignal }) => this.loadTrips(params, abortSignal, false),
  });
  readonly hoverTrip = computed(() =>
    this.hover()?.route.pattern.id === this.pattern()?.id
      ? this.trip()
      : this.otherTrip.hasValue()
        ? this.otherTrip.value()[0]
        : undefined,
  );
  readonly hoverScheduleLoading = computed(() =>
    this.hover()?.route.pattern.id === this.pattern()?.id ? this.scheduleLoading() : this.otherTrip.isLoading(),
  );
  private readonly details = resource({
    params: () =>
      this.preview() || !this.selectedLine() ? undefined : { revision: this.revision(), route: this.selectedLine()!.id },
    loader: ({ params }) => this.loadPatterns(params.revision, params.route),
  });
  private loadPatterns(revision: string, route: string) {
    const url = '/api/v1/staff/network-versions/' + revision + '/patterns?' + new URLSearchParams({ route });
    const cached = this.patternCache.get(url);
    if (cached) return cached;
    const request = fetch(url)
      .then(response => {
        if (!response.ok) throw new Error('Parcours indisponible');
        return response.json() as Promise<CataloguePattern[]>;
      })
      .catch(error => {
        this.patternCache.delete(url);
        throw error;
      });
    this.patternCache.set(url, request);
    return request;
  }

  async togglePin(line: CatalogueLine) {
    this.pinError.set('');
    if (this.pinned().some(item => item.id === line.id)) {
      this.unpin(line.id);
      if (this.hover()?.route.line.id === line.id && this.selectedLine()?.id !== line.id) this.closeStop();
      return;
    }
    if (this.pinned().length >= this.maxPinned) return;
    const revision = this.revision();
    const used = Object.values(this.pinSlots());
    const slot = ROUTE_COLORS.findIndex((_, index) => !used.includes(index));
    this.pinSlots.update(slots => ({ ...slots, [line.id]: slot }));
    this.pinned.update(lines => [...lines, line]);
    try {
      const patterns = await this.loadPatterns(revision, line.id);
      if (this.revision() === revision) this.pinPatterns.update(current => ({ ...current, [line.id]: patterns }));
    } catch {
      this.unpin(line.id);
      this.pinError.set('Impossible d’ajouter ' + (line.publicCode || line.id) + ' à la carte.');
    }
  }

  clearPins() {
    const active = this.selectedLine();
    if (this.hover() && this.hover()?.route.line.id !== active?.id) this.closeStop();
    this.pinned.set([]);
    this.pinSlots.set({});
    this.pinError.set('');
  }

  private unpin(id: string) {
    this.pinned.update(lines => lines.filter(item => item.id !== id));
    this.pinSlots.update(slots => Object.fromEntries(Object.entries(slots).filter(([key]) => key !== id)));
  }

  readonly mapRoutes = computed(() => {
    const active = this.selectedLine();
    const pins = this.pinned();
    const slots = this.pinSlots();
    const used = Object.values(slots);
    const lines = active && !pins.some(line => line.id === active.id) ? [...pins, active] : pins;
    return lines.flatMap((line): MapRoute[] => {
      const primary = line.id === active?.id;
      const patterns = primary && this.patterns().length ? this.patterns() : this.pinPatterns()[line.id] ?? [];
      const selected = primary ? this.pattern() : undefined;
      const pattern = selected ?? patterns.find(pattern => pattern.coordinates?.length) ?? patterns[0];
      if (!pattern) return [];
      const slot = slots[line.id] ?? ROUTE_COLORS.findIndex((_, index) => !used.includes(index));
      return [{ key: pattern.id ?? line.id, line, pattern, color: ROUTE_COLORS[slot] }];
    });
  });
  readonly detailLoading = this.details.isLoading;
  readonly detailError = this.details.error;
  readonly patterns = computed(() =>
    this.preview() ? this.selectedLine()?.patterns ?? [] : this.details.hasValue() ? this.details.value() : [],
  );
  readonly patternIndex = linkedSignal(() => Math.max(0, this.patterns().findIndex(pattern => !!pattern.coordinates?.length)));
  readonly dates = computed(() => {
    const start = Date.parse(this.data().serviceStart ?? '');
    const end = Date.parse(this.data().serviceEnd ?? '');
    const days = (end - start) / 86_400_000 + 1;
    if (!(days >= 1 && days <= 366)) return [];
    return Array.from({ length: days }, (_, index) => new Date(start + index * 86_400_000).toISOString().slice(0, 10));
  });
  readonly dateChoices = computed(() =>
    this.dates().map(date =>
      new Intl.DateTimeFormat('fr-FR', { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' }).format(
        new Date(date),
      ),
    ),
  );
  readonly serviceDate = linkedSignal(() => this.data().serviceStart || '');
  readonly dateIndex = computed(() => this.dates().indexOf(this.serviceDate()));
  private readonly timetable = resource({
    params: () => {
      const pattern = this.pattern()?.id;
      const date = this.serviceDate();
      return pattern && date ? { revision: this.revision(), pattern, date } : undefined;
    },
    loader: ({ params, abortSignal }) => this.loadTrips(params, abortSignal),
  });

  private async loadTrips(params: { revision: string; pattern: string; date: string }, signal: AbortSignal, all = true) {
    const path = '/api/v1/staff/network-versions/' + params.revision + '/patterns/' + params.pattern + '/trips?';
    const key = path + params.date;
    const cached = this.scheduleCache.get(key);
    if (cached) return cached;
    const trips: ScheduledTrip[] = [];
    for (let offset = 0; ; offset += 25) {
      const response = await fetch(path + new URLSearchParams({ date: params.date, offset: String(offset) }), { signal });
      if (!response.ok) throw new Error('Horaires indisponibles');
      const page: ScheduledTrip[] = await response.json();
      trips.push(...page);
      if (!all) return trips;
      if (page.length < 25) {
        this.scheduleCache.set(key, trips);
        return trips;
      }
    }
  }
  readonly trips = computed(() => (this.timetable.hasValue() ? this.timetable.value() : []));
  readonly scheduleLoading = this.timetable.isLoading;
  readonly scheduleError = this.timetable.error;
  readonly tripIndex = linkedSignal({ source: this.trips, computation: () => 0 });
  readonly tripLabels = computed(() => this.trips().map(trip => this.clock(trip.times[0]?.[1] ?? trip.times[0]?.[0])));
  readonly trip = computed(() => this.trips()[this.tripIndex()]);
  readonly plannedJourney = computed(() => {
    const times = this.trip()?.times;
    return this.duration(times?.at(0)?.[1], times?.at(-1)?.[0]);
  });
  readonly plannedRemaining = computed(() => {
    const times = this.trip()?.times;
    const stop = times?.[this.stopIndex()];
    return this.duration(stop?.[1] ?? stop?.[0], times?.at(-1)?.[0]);
  });

  clock(seconds?: number | null) {
    if (seconds == null) return '—';
    return [Math.floor(seconds / 3600), Math.floor(seconds / 60)]
      .map((value, index) => String(index ? value % 60 : value).padStart(2, '0'))
      .join(':');
  }

  hoverDuration(next: boolean) {
    const stop = this.hover();
    const times = this.hoverTrip()?.times;
    if (!stop || !times) return '—';
    const current = times[stop.index];
    return this.duration(current?.[1] ?? current?.[0], next ? times[stop.index + 1]?.[0] : times.at(-1)?.[0]);
  }

  closeStop() {
    this.hover.set(undefined);
    this.updateUrl({ arret: null });
  }

  inspectStop(stop: MapStop) {
    this.hover.set(stop);
    if (stop.route.pattern.id === this.pattern()?.id) this.selectMapStop(stop.index);
    else if (!this.preview() && stop.route.pattern.id) {
      this.selectedId.set(stop.route.line.id);
      this.updateUrl({
        ligne: stop.route.line.id,
        parcours: stop.route.pattern.id,
        arret: stop.route.pattern.stops[stop.index]?.patternStopId ?? null,
      });
    }
  }

  private duration(start?: number | null, end?: number | null) {
    if (start == null || end == null || end < start) return '—';
    const seconds = end - start;
    if (seconds > 0 && seconds < 60) return seconds + ' s';
    const minutes = Math.round(seconds / 60);
    return minutes < 60 ? minutes + ' min' : Math.floor(minutes / 60) + ' h ' + String(minutes % 60).padStart(2, '0');
  }

  setServiceDate(value: string) {
    const parsed = new Date(value);
    const valid = !Number.isNaN(parsed.getTime()) && parsed.toISOString().slice(0, 10) === value ? value : '';
    this.serviceDate.set(valid);
    this.updateUrl({ date: valid || null, course: null });
  }

  retryDetails() {
    this.details.reload();
  }
  retrySchedule() {
    this.timetable.reload();
  }

  readonly variantOptions = computed(
    () =>
      this.patterns().map((pattern, index) => {
        const destination = pattern.destination || pattern.stops.at(-1)?.name || 'Destination inconnue';
        return `Vers ${destination.replace(/^Terminus /i, '')} · variante ${index + 1}`;
      }) ?? [],
  );
  readonly feedPeriod = computed(() => {
    const { serviceStart, serviceEnd } = this.data();
    if (!serviceStart || !serviceEnd) return 'Dates de service indisponibles';
    return new Intl.DateTimeFormat('fr-FR', { dateStyle: 'long', timeZone: 'UTC' }).formatRange(
      new Date(serviceStart),
      new Date(serviceEnd),
    );
  });
  readonly historical = computed(() => {
    const end = this.data().serviceEnd;
    return !!end && end < new Intl.DateTimeFormat('sv-SE', { timeZone: 'Africa/Casablanca' }).format(new Date());
  });
  readonly pattern = computed(() => this.patterns().at(this.patternIndex()));
  readonly selectedStop = computed(() => this.pattern()?.stops[this.stopIndex()]);
  readonly filteredLines = computed(() => {
    const query = this.normalize(this.query().trim());
    return this.data()
      .lines.filter(line =>
        this.normalize([line.publicCode, line.id, line.name, ...line.patterns.flatMap(p => p.stops.map(stop => stop.name))].join(' ')).includes(
          query,
        ),
      )
      .sort((a, b) => (a.publicCode ?? a.id).localeCompare(b.publicCode ?? b.id, 'fr', { numeric: true }));
  });

  ngOnInit() {
    this.restoreLocation();
  }

  constructor() {
    effect(() => {
      this.urlRevision();
      if (this.preview()) return;
      const params = new URL(location.href).searchParams;
      this.query.set(params.get('q') ?? '');
      this.selectedId.set(params.get('ligne'));
      const patterns = this.patterns();
      const patternId = params.get('parcours');
      if (patterns.length && patternId) {
        const index = patterns.findIndex(pattern => pattern.id === patternId);
        if (index >= 0) this.patternIndex.set(index);
      }
      const date = params.get('date');
      if (date && this.dates().includes(date)) this.serviceDate.set(date);
      const trips = this.trips();
      const tripId = params.get('course');
      if (trips.length && tripId) {
        const index = trips.findIndex(trip => trip.id === tripId);
        if (index >= 0) this.tripIndex.set(index);
      }
      const occurrenceId = params.get('arret');
      if (occurrenceId) {
        const route = this.mapRoutes().find(item => item.pattern.stops.some(stop => stop.patternStopId === occurrenceId));
        const index = route?.pattern.stops.findIndex(stop => stop.patternStopId === occurrenceId) ?? -1;
        if (route && index >= 0) {
          this.stopIndex.set(index);
          this.hover.set({ route, index });
        }
      } else {
        this.hover.set(undefined);
        this.stopIndex.set(0);
      }
    });
  }

  @HostListener('window:popstate')
  restoreLocation() {
    if (this.preview()) return;
    this.urlRevision.update(value => value + 1);
  }

  setFilter(query: string) {
    this.query.set(query);
    if (this.preview()) return;
    this.updateUrl({ q: query || null, tri: null }, true);
  }

  lineUrl(line: CatalogueLine) {
    const url = new URL(location.href);
    url.hash = '';
    url.searchParams.set('reseau', this.revision());
    url.searchParams.set('ligne', line.id);
    return url.pathname + url.search;
  }

  selectLine(line: CatalogueLine, event: MouseEvent) {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    if (!this.preview()) this.updateUrl({ reseau: this.revision(), ligne: line.id, parcours: null, course: null, arret: null });
    this.selectedId.set(line.id);
    this.resetStop();
    if (window.matchMedia('(max-width: 960px)').matches) this.detailHeading()?.nativeElement.focus();
  }

  selectListStop(index: number) {
    this.stopIndex.set(index);
    const route = this.mapRoutes().find(route => route.key === this.pattern()?.id);
    if (route) this.inspectStop({ route, index });
  }

  selectMapStop(index: number) {
    this.stopIndex.set(index);
    this.updateUrl({ arret: this.pattern()?.stops[index]?.patternStopId ?? null });
    const ladder = this.stopLadder()?.nativeElement;
    const item = ladder?.children.item(index);
    if (!ladder || !item) return;
    const offset = item.getBoundingClientRect().top - ladder.getBoundingClientRect().top;
    if (offset < 0 || offset + item.getBoundingClientRect().height > ladder.clientHeight) {
      ladder.scrollTop += offset - ladder.clientHeight / 2 + item.getBoundingClientRect().height / 2;
    }
  }

  selectPattern(index: number) {
    this.patternIndex.set(index);
    this.resetStop();
    this.updateUrl({ parcours: this.pattern()?.id ?? null, course: null, arret: null });
  }

  selectTrip(index: number) {
    this.tripIndex.set(index);
    this.updateUrl({ course: this.trip()?.id ?? null });
  }

  private resetStop() {
    this.hover.set(undefined);
    this.stopIndex.set(0);
    this.stopLadder()?.nativeElement.scrollTo(0, 0);
  }

  private updateUrl(values: Record<string, string | null>, replace = false) {
    if (this.preview()) return;
    const url = new URL(location.href);
    for (const [key, value] of Object.entries(values)) {
      if (value) url.searchParams.set(key, value);
      else url.searchParams.delete(key);
    }
    history[replace ? 'replaceState' : 'pushState'](null, '', url);
    this.urlRevision.update(revision => revision + 1);
  }

  private normalize(value: string) {
    return value.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
  }
}
