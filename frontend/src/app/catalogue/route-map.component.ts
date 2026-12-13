import { Component, ElementRef, HostListener, computed, effect, inject, input, output, signal, viewChild } from '@angular/core';
import {
  LucideArrowRight,
  LucideBusFront,
  LucideCheck,
  LucideCompass,
  LucideLayers,
  LucideLocateFixed,
  LucideMapPin,
  LucideMapPinCheck,
  LucideMaximize,
  LucideZoomIn,
  LucideZoomOut,
} from '@lucide/angular';
import type { LucideIconData } from '@lucide/angular';
import type { GeoJSONSource, Map as TransitMap } from 'maplibre-gl';
import { MapRoute, MapStop, MapVehicle } from './catalogue.models';

@Component({
  selector: 'app-route-map',
  standalone: true,
  imports: [
    LucideCheck,
    LucideCompass,
    LucideLayers,
    LucideLocateFixed,
    LucideMapPin,
    LucideMapPinCheck,
    LucideArrowRight,
    LucideMaximize,
    LucideZoomIn,
    LucideZoomOut,
  ],
  template: `<figure #frame [class.full-height]="fullHeight()">
    <div class="map-surface">
      <div #canvas class="canvas" aria-label="Carte du réseau"></div>

      @if (calloutPos(); as badge) {
        <div
          class="bus-callout"
          [class.is-delayed]="(badge.vehicle.delayS ?? 0) > 120"
          [style.transform]="'translate(' + badge.x + 'px, ' + badge.y + 'px) translate(-50%, -100%)'"
        >
          <span class="callout-line tabular">{{ badge.vehicle.line }}</span>
          <span class="callout-bus">{{ badge.vehicle.physicalBus || badge.vehicle.displayId || badge.vehicle.id }}</span>
          @if (badge.vehicle.speedKmh != null) {
            <span class="callout-speed tabular">{{ Math.round(badge.vehicle.speedKmh) }} km/h</span>
          }
        </div>
      }

      <ng-content select="[map-overlay]" />

      <div class="map-mode-controls" (click)="$event.stopPropagation()">
        <div class="layer-control">
          <button
            type="button"
            class="layer-trigger"
            aria-label="Fonds et couches"
            [attr.aria-expanded]="layersOpen()"
            (click)="layersOpen.set(!layersOpen())"
          >
            <svg lucideLayers aria-hidden="true"></svg>
            <span>Couches</span>
          </button>

          @if (layersOpen()) {
            <div class="layer-popover" role="dialog" aria-label="Fonds et couches du réseau">
              <div class="popover-section">
                <span class="popover-heading">Fond de carte</span>
                <div class="basemap-cards" role="radiogroup" aria-label="Fonds de carte">
                  <button
                    type="button"
                    class="basemap-card"
                    role="radio"
                    [attr.aria-checked]="layer() === 'streets'"
                    (click)="changeLayer('streets')"
                  >
                    <span class="basemap-thumb thumb-streets" aria-hidden="true">
                      <i></i><i></i>
                      @if (layer() === 'streets') {
                        <svg lucideCheck></svg>
                      }
                    </span>
                    <span>Plan</span>
                  </button>
                  <button
                    type="button"
                    class="basemap-card"
                    role="radio"
                    [attr.aria-checked]="layer() === 'contrast'"
                    (click)="changeLayer('contrast')"
                  >
                    <span class="basemap-thumb thumb-contrast" aria-hidden="true">
                      <i></i><i></i>
                      @if (layer() === 'contrast') {
                        <svg lucideCheck></svg>
                      }
                    </span>
                    <span>Contraste</span>
                  </button>
                  <button
                    type="button"
                    class="basemap-card"
                    role="radio"
                    [disabled]="!satelliteStyleUrl()"
                    [attr.aria-checked]="layer() === 'satellite'"
                    [title]="satelliteStyleUrl() ? 'Imagerie satellite avec rues' : 'Configurez une clé MapTiler pour activer le satellite'"
                    (click)="changeLayer('satellite')"
                  >
                    <span class="basemap-thumb thumb-satellite" aria-hidden="true">
                      <i></i><i></i>
                      @if (layer() === 'satellite') {
                        <svg lucideCheck></svg>
                      }
                    </span>
                    <span>Satellite</span>
                  </button>
                </div>
              </div>

              <div class="popover-divider"></div>

              <div class="popover-section">
                <span class="popover-heading">Couches réseau</span>
                <div class="switch-list">
                  <button
                    type="button"
                    class="switch-row"
                    role="switch"
                    [attr.aria-checked]="showRoutes()"
                    (click)="toggleLayer('routes', !showRoutes())"
                  >
                    <span class="switch-label">Tracé sélectionné</span>
                    <span class="switch-track" [class.on]="showRoutes()" aria-hidden="true"><span></span></span>
                  </button>
                  <button
                    type="button"
                    class="switch-row"
                    role="switch"
                    [attr.aria-checked]="showComparisons()"
                    (click)="toggleLayer('comparisons', !showComparisons())"
                  >
                    <span class="switch-label">Autres lignes</span>
                    <span class="switch-track" [class.on]="showComparisons()" aria-hidden="true"><span></span></span>
                  </button>
                  <button
                    type="button"
                    class="switch-row"
                    role="switch"
                    [attr.aria-checked]="showStops()"
                    (click)="toggleLayer('stops', !showStops())"
                  >
                    <span class="switch-label">Arrêts</span>
                    <span class="switch-track" [class.on]="showStops()" aria-hidden="true"><span></span></span>
                  </button>
                  <button
                    type="button"
                    class="switch-row"
                    role="switch"
                    [attr.aria-checked]="showTerminals()"
                    (click)="toggleLayer('terminals', !showTerminals())"
                  >
                    <span class="switch-label">Terminus</span>
                    <span class="switch-track" [class.on]="showTerminals()" aria-hidden="true"><span></span></span>
                  </button>
                  <button
                    type="button"
                    class="switch-row"
                    role="switch"
                    [attr.aria-checked]="showDirection()"
                    (click)="toggleLayer('direction', !showDirection())"
                  >
                    <span class="switch-label">Sens du parcours</span>
                    <span class="switch-track" [class.on]="showDirection()" aria-hidden="true"><span></span></span>
                  </button>
                  <button
                    type="button"
                    class="switch-row"
                    role="switch"
                    [disabled]="!buildingsAvailable()"
                    [attr.aria-checked]="showBuildings()"
                    (click)="toggleLayer('buildings', !showBuildings())"
                  >
                    <span class="switch-label">
                      Bâtiments 3D
                      @if (!buildingsAvailable()) {
                        <small>Fond vectoriel requis</small>
                      }
                    </span>
                    <span class="switch-track" [class.on]="showBuildings() && buildingsAvailable()" aria-hidden="true"><span></span></span>
                  </button>
                </div>
              </div>
            </div>
          }
        </div>

        @if (terrainUrl()) {
          <button
            class="terrain-toggle"
            type="button"
            [attr.aria-pressed]="terrainEnabled()"
            title="Relief 3D"
            (click)="toggleTerrain()"
          >
            Relief 3D
          </button>
        }
      </div>

      <div class="map-actions" role="group" aria-label="Commandes de la carte">
        <button type="button" title="Zoom avant" aria-label="Zoom avant" (click)="zoom(1)">
          <svg lucideZoomIn aria-hidden="true"></svg>
        </button>
        <button type="button" title="Zoom arrière" aria-label="Zoom arrière" (click)="zoom(-1)">
          <svg lucideZoomOut aria-hidden="true"></svg>
        </button>
        <button type="button" title="Recentrer la vue" aria-label="Recentrer" (click)="fit()">
          <svg lucideLocateFixed aria-hidden="true"></svg>
        </button>
        <button type="button" title="Orienter vers le nord" aria-label="Orienter vers le nord" (click)="north()">
          <svg lucideCompass aria-hidden="true"></svg>
        </button>
        <button type="button" title="Plein écran" aria-label="Plein écran" (click)="toggleFullscreen(frame)">
          <svg lucideMaximize aria-hidden="true"></svg>
        </button>
      </div>

      @if (layer() === 'satellite') {
        <a class="imagery-logo" href="https://www.maptiler.com"><img src="https://api.maptiler.com/resources/logo.svg" alt="MapTiler" /></a>
      }
    </div>

    <figcaption>
      @if (routes().length) {
        <span class="marker-key">
          <i class="stop-key"></i> Arrêt
          <svg lucideMapPin aria-hidden="true"></svg> Départ
          <svg lucideMapPinCheck aria-hidden="true"></svg> Terminus
          <svg lucideArrowRight aria-hidden="true"></svg> Sens
        </span>
      }
      @if (vehicles().length) {
        <span class="bus-key">
          <i class="bus-dot normal"></i> À l’heure
          <i class="bus-dot warn"></i> Retard +2 min
          <i class="bus-dot selected"></i> Sélectionné
        </span>
      }
      @if (routes().some(hasMissingShape)) {
        <span>Tracé indisponible pour certaines lignes affichées</span>
      }
      @if (layer() === 'satellite') {
        <a href="https://www.maptiler.com/copyright/">© MapTiler</a>
      }
      <a href="https://www.openstreetmap.org/copyright">© OpenStreetMap contributors</a>
    </figcaption>
    @if (notice()) {
      <p role="status">{{ notice() }}</p>
    }
  </figure>`,
  styles: [`
    :host { min-width: 0; display: block; }
    figure { margin: 0; border: 1px solid var(--ct-border); border-radius: var(--ct-radius-lg); overflow: hidden; background: var(--ct-surface); }
    .full-height { height: 100%; display: flex; flex-direction: column; border: 0; border-radius: 0; }
    .full-height .map-surface { flex: 1; min-height: 0; height: auto; }
    .map-surface { position: relative; height: clamp(400px, 65vh, 960px); background: #eaece6; overflow: hidden; }
    .canvas { position: absolute; inset: 0; }

    /* Top-right controls */
    .map-mode-controls { position: absolute; z-index: 6; top: 12px; right: 12px; display: flex; align-items: center; gap: 6px; color: var(--ct-ink); }
    .layer-control { position: relative; }
    .layer-trigger, .terrain-toggle {
      display: inline-flex; align-items: center; gap: 7px; height: 38px; padding: 0 13px;
      background: #ffffffeb; backdrop-filter: blur(8px);
      border: 1px solid var(--ct-border-strong); border-radius: var(--ct-radius-md);
      color: var(--ct-ink); font-size: .76rem; font-weight: 750;
      box-shadow: 0 2px 10px #20262b18;
      transition: background-color 120ms ease, border-color 120ms ease;
    }
    .layer-trigger:hover, .terrain-toggle:hover:enabled { background: #ffffff; border-color: #9da6a2; }
    .layer-trigger[aria-expanded='true'], .terrain-toggle[aria-pressed='true'] {
      background: var(--ct-rail); border-color: var(--ct-rail); color: #ffffff;
    }
    .layer-trigger svg { width: 15px; height: 15px; }

    /* Redesigned Couches Popover */
    .layer-popover {
      position: absolute; right: 0; top: 44px; width: 280px;
      background: #fffffff7; backdrop-filter: blur(12px);
      border: 1px solid var(--ct-border-strong); border-radius: var(--ct-radius-lg);
      box-shadow: 0 14px 32px #20262b26; z-index: 15; padding: 12px;
      display: grid; gap: 10px;
    }
    .popover-section { display: grid; gap: 8px; }
    .popover-heading {
      font-size: .64rem; font-weight: 800; letter-spacing: .06em; text-transform: uppercase;
      color: var(--ct-ink-muted); padding: 0 2px;
    }
    .popover-divider { height: 1px; background: var(--ct-border); margin: 0 -2px; }

    .basemap-cards { display: grid; grid-template-columns: repeat(3, 1fr); gap: 6px; }
    .basemap-card {
      display: grid; justify-items: center; gap: 5px; padding: 5px 4px 6px;
      border: 1.5px solid var(--ct-border); border-radius: var(--ct-radius-md);
      background: var(--ct-surface-subtle); font-size: .71rem; font-weight: 700; color: var(--ct-ink-muted);
      transition: border-color 120ms ease, background-color 120ms ease, color 120ms ease;
    }
    .basemap-card:hover:enabled { border-color: #9aa39f; color: var(--ct-ink); background: #ffffff; }
    .basemap-card[aria-checked='true'] {
      border-color: var(--ct-yellow-hover); background: var(--ct-yellow-pale); color: var(--ct-ink); font-weight: 800;
    }
    .basemap-card:disabled { opacity: .45; }
    .basemap-thumb {
      position: relative; width: 100%; height: 34px; border-radius: 4px; overflow: hidden;
      border: 1px solid #00000014; display: grid; place-items: center;
    }
    .basemap-thumb i:first-child { position: absolute; inset: 0; }
    .basemap-thumb i:nth-child(2) {
      position: absolute; width: 140%; height: 3px; background: #ffffff90; transform: rotate(-18deg);
    }
    .thumb-streets { background: #e6eadf; }
    .thumb-streets i:first-child { background: linear-gradient(135deg, #dce5d4 45%, #cbd8e6 45%); }
    .thumb-contrast { background: #dcdfe2; }
    .thumb-contrast i:first-child { background: linear-gradient(135deg, #cfd4d8 50%, #bfc6cb 50%); }
    .thumb-contrast i:nth-child(2) { background: #20262b40; }
    .thumb-satellite { background: #28362e; }
    .thumb-satellite i:first-child { background: linear-gradient(135deg, #253b2f 40%, #1d2d3a 85%); }
    .thumb-satellite i:nth-child(2) { background: #f5c40090; }
    .basemap-thumb svg {
      position: relative; z-index: 1; width: 16px; height: 16px; padding: 2px;
      border-radius: 50%; background: var(--ct-yellow); color: var(--ct-ink); stroke-width: 2.6;
      box-shadow: 0 1px 4px #00000030;
    }

    .switch-list { display: grid; gap: 2px; }
    .switch-row {
      width: 100%; display: flex; align-items: center; justify-content: space-between; gap: 10px;
      min-height: 34px; padding: 4px 6px; border: 0; border-radius: var(--ct-radius-sm);
      background: transparent; text-align: left; font-size: .76rem; font-weight: 600; color: var(--ct-ink);
      transition: background-color 110ms ease;
    }
    .switch-row:hover:enabled { background: var(--ct-muted); }
    .switch-row:disabled { color: var(--ct-ink-muted); opacity: .65; }
    .switch-label { display: grid; gap: 1px; line-height: 1.25; }
    .switch-label small { font-size: .62rem; font-weight: 600; color: var(--ct-ink-muted); }
    .switch-track {
      position: relative; width: 32px; height: 18px; flex-shrink: 0;
      border-radius: 999px; background: #c5ccca; transition: background-color 140ms ease;
    }
    .switch-track span {
      position: absolute; top: 2px; left: 2px; width: 14px; height: 14px;
      border-radius: 50%; background: #ffffff; box-shadow: 0 1px 3px #00000030;
      transition: transform 140ms ease;
    }
    .switch-track.on { background: var(--ct-rail); }
    .switch-track.on span { transform: translateX(14px); background: var(--ct-yellow); }

    /* Bottom-right map zoom/fit toolbar */
    .map-actions {
      position: absolute; z-index: 5; right: 12px; bottom: 14px; display: grid; overflow: hidden;
      color: var(--ct-ink); background: #ffffffeb; backdrop-filter: blur(8px);
      border: 1px solid var(--ct-border-strong); border-radius: var(--ct-radius-md);
      box-shadow: 0 2px 10px #20262b18;
    }
    .map-actions button { display: grid; place-items: center; width: 36px; height: 36px; padding: 0; border: 0; background: transparent; color: inherit; }
    .map-actions button + button { border-top: 1px solid var(--ct-border); }
    .map-actions button:hover { background: var(--ct-muted); }
    .map-actions svg { width: 16px; height: 16px; }

    /* Projected callout badge above selected/followed vehicle */
    .bus-callout {
      position: absolute; top: -18px; left: 0; z-index: 4; pointer-events: none;
      display: inline-flex; align-items: center; gap: 6px; padding: 4px 8px 4px 5px;
      border-radius: var(--ct-radius-md); background: var(--ct-rail); color: #ffffff;
      border: 1.5px solid #ffffff; box-shadow: 0 6px 16px #20262b38;
      font-size: .71rem; font-weight: 700; white-space: nowrap;
      will-change: transform;
    }
    .bus-callout::after {
      content: ''; position: absolute; left: 50%; bottom: -6px; transform: translateX(-50%);
      border-left: 5px solid transparent; border-right: 5px solid transparent; border-top: 6px solid var(--ct-rail);
    }
    .bus-callout.is-delayed { border-color: #ffd37a; }
    .callout-line {
      padding: 1px 5px; border-radius: 3px; background: var(--ct-yellow); color: var(--ct-ink);
      font-size: .68rem; font-weight: 850;
    }
    .callout-bus { font-weight: 750; }
    .callout-speed { color: #d5dcdf; font-size: .68rem; border-left: 1px solid #404a52; padding-left: 6px; }

    figcaption, p { margin: 0; padding: 6px 12px; font-size: .7rem; color: var(--ct-ink-muted); }
    figcaption { display: flex; flex-wrap: wrap; align-items: center; gap: 5px 14px; background: var(--ct-surface); border-top: 1px solid var(--ct-border); }
    figure:fullscreen { display: flex; flex-direction: column; border: 0; border-radius: 0; }
    figure:fullscreen .map-surface { flex: 1; height: auto; }
    .marker-key, .bus-key { display: inline-flex; align-items: center; gap: 6px; }
    .marker-key i { width: 9px; height: 9px; border: 2px solid #26343b; border-radius: 50%; background: #fff; }
    .marker-key svg { width: 13px; height: 13px; margin-left: 5px; color: #26343b; stroke-width: 2; }
    .bus-dot { width: 9px; height: 9px; border-radius: 50%; display: inline-block; margin-left: 4px; }
    .bus-dot.normal { background: #20262b; }
    .bus-dot.warn { background: #c86414; }
    .bus-dot.selected { background: var(--ct-yellow); border: 1.5px solid #20262b; }
    :focus-visible { outline: 2px solid var(--ct-info); outline-offset: 2px; }
    .imagery-logo { position: absolute; left: 10px; bottom: 30px; z-index: 4; }
    .imagery-logo img { display: block; width: 84px; }
    a { color: inherit; margin-inline-start: auto; }
    @media (max-width: 720px) { .map-surface { height: clamp(300px, 50vh, 520px); } }
  `],
})
export class RouteMapComponent {
  protected readonly Math = Math;
  private readonly host = inject(ElementRef<HTMLElement>);

  readonly routes = input<MapRoute[]>([]);
  readonly fullHeight = input(false);
  readonly overviewMode = input(false);
  readonly animateVehicles = input(false);
  readonly manualPan = output<void>();
  readonly vehicles = input<MapVehicle[]>([]);
  readonly selectVehicle = output<string>();
  readonly selectedVehicleId = input('');
  readonly followVehicle = input<MapVehicle>();
  readonly activeKey = input<string>();
  readonly selected = input(0);
  readonly selectStop = output<MapStop>();
  readonly focusedStop = input<MapStop>();
  readonly satelliteStyleUrl = input<string>();
  readonly terrainUrl = input<string>();

  readonly layersOpen = signal(false);
  readonly layer = signal<'streets' | 'contrast' | 'satellite'>('streets');
  readonly showRoutes = signal(true);
  readonly showStops = signal(true);
  readonly showTerminals = signal(true);
  readonly showDirection = signal(true);
  readonly showComparisons = signal(true);
  readonly showBuildings = signal(false);
  readonly buildingsAvailable = signal(false);
  readonly terrainEnabled = signal(false);
  readonly notice = signal('');
  readonly calloutPos = signal<{ x: number; y: number; vehicle: MapVehicle } | null>(null);

  private appliedLayer: 'streets' | 'contrast' | 'satellite' = 'streets';
  private bounds?: [number, number, number, number];
  private readonly canvas = viewChild<ElementRef<HTMLDivElement>>('canvas');
  private readonly ready = signal<TransitMap | null>(null);

  readonly hasMissingShape = (route: MapRoute) => !route.pattern.coordinates?.length;

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: Event) {
    if (this.layersOpen() && !this.host.nativeElement.querySelector('.layer-control')?.contains(event.target as Node)) {
      this.layersOpen.set(false);
    }
  }

  @HostListener('document:keydown.escape')
  onEscape() {
    if (this.layersOpen()) this.layersOpen.set(false);
  }

  changeLayer(layer: 'streets' | 'contrast' | 'satellite') {
    this.layer.set(layer);
    this.layersOpen.set(false);
  }

  toggleTerrain() {
    this.terrainEnabled.update(enabled => !enabled);
  }

  toggleLayer(layer: 'routes' | 'stops' | 'terminals' | 'direction' | 'comparisons' | 'buildings', enabled: boolean) {
    const state = {
      routes: this.showRoutes,
      stops: this.showStops,
      terminals: this.showTerminals,
      direction: this.showDirection,
      comparisons: this.showComparisons,
      buildings: this.showBuildings,
    }[layer];
    state.set(enabled);
    this.applyLayerVisibility(this.ready());
  }

  async toggleFullscreen(frame: HTMLElement) {
    try {
      if (document.fullscreenElement === frame) await document.exitFullscreen();
      else await frame.requestFullscreen();
    } catch {
      this.notice.set('Plein écran indisponible.');
    }
  }

  private duration() {
    return matchMedia('(prefers-reduced-motion: reduce)').matches ? 0 : 420;
  }

  zoom(delta: number) {
    const map = this.ready();
    if (map) map.easeTo({ zoom: map.getZoom() + delta, duration: this.duration() });
  }

  north() {
    this.ready()?.easeTo({ bearing: 0, pitch: 0, duration: this.duration() });
  }

  fit() {
    if (this.bounds) this.ready()?.fitBounds(this.bounds, { padding: 48, maxZoom: 15.5, duration: this.duration() });
    else this.ready()?.easeTo({ center: [-7.59, 33.57], zoom: 11.4, duration: this.duration() });
  }

  constructor() {
    effect(onCleanup => {
      const element = this.canvas()?.nativeElement;
      if (!element) return;
      let disposed = false;
      let map: TransitMap | undefined;
      let stopResize: (() => void) | undefined;
      this.ready.set(null);
      this.notice.set('');
      onCleanup(() => {
        disposed = true;
        stopResize?.();
        map?.remove();
      });

      void import('maplibre-gl')
        .then(lib => {
          if (disposed) return;
          lib.setWorkerUrl(new URL('map-assets/maplibre-gl-worker.mjs', document.baseURI).href);
          const view = new lib.Map({
            container: element,
            center: [-7.59, 33.57],
            zoom: 11.4,
            attributionControl: false,
            scrollZoom: true,
            style: this.streetStyle(),
          });
          map = view;
          view.addControl(new lib.ScaleControl({ maxWidth: 75, unit: 'metric' }), 'bottom-left');
          const resize = new ResizeObserver(() => view.resize());
          resize.observe(element);
          stopResize = () => resize.disconnect();

          view.on('error', event => {
            const source = 'sourceId' in event ? event.sourceId : undefined;
            if (this.layer() === 'satellite') {
              this.layer.set('streets');
              this.terrainEnabled.set(false);
              this.notice.set('Imagerie satellite indisponible. Le plan reste affiché.');
            } else if (source === 'terrain') {
              this.terrainEnabled.set(false);
              this.notice.set('Relief 3D indisponible. La carte reste affichée en 2D.');
            } else {
              this.notice.set(source === 'streets' ? 'Fond de carte indisponible ou incomplet.' : 'Le tracé ne peut pas être affiché.');
            }
          });

          view.on('sourcedata', event => {
            if (
              event.sourceId === 'streets' &&
              event.tile &&
              event.sourceDataType === 'content' &&
              this.notice() === 'Fond de carte indisponible ou incomplet.'
            ) {
              this.notice.set('');
            }
          });

          view.on('style.load', () => {
            this.addTransportLayers(view);
            this.detectBuildingData(view);
            this.applyTerrain(view);
            void this.addMapIcons(view).then(() => {
              if (!disposed) {
                this.applyLayerVisibility(view);
                this.ready.set(view);
              }
            });
          });

          view.on('move', () => this.syncCallout(view));

          let lastClick = '';
          const hits = (x: number, y: number) => {
            if (!view.getLayer('stops')) return [];
            const queried = view.queryRenderedFeatures(
              [
                [x - 10, y - 10],
                [x + 10, y + 10],
              ],
              { layers: ['stop-hit-area', 'stops', 'terminals'] },
            );
            const stops = new Map<string, MapStop>();
            for (const feature of queried) {
              const { key, index } = feature.properties;
              const route = this.routes().find(r => r.key === key);
              if (route) stops.set(key + ':' + index, { route, index });
            }
            return [...stops.entries()];
          };

          const vehicleAt = (x: number, y: number) =>
            view.getLayer('vehicle-hit')
              ? view.queryRenderedFeatures(
                  [
                    [x - 8, y - 8],
                    [x + 8, y + 8],
                  ],
                  { layers: ['vehicle-hit', 'vehicle-pucks', 'vehicles'] },
                )[0]?.properties['id']
              : undefined;

          view.on('mousemove', event => {
            const candidates = hits(event.point.x, event.point.y);
            view.getCanvas().style.cursor = candidates.length || vehicleAt(event.point.x, event.point.y) ? 'pointer' : '';
          });

          view.on('dragstart', () => this.manualPan.emit());
          view.on('movestart', event => {
            if ('originalEvent' in event && event.originalEvent) this.manualPan.emit();
          });

          view.on('click', event => {
            const vehicle = vehicleAt(event.point.x, event.point.y);
            if (vehicle) {
              this.selectVehicle.emit(vehicle);
              return;
            }
            const matches = hits(event.point.x, event.point.y);
            if (!matches.length) return;
            const index = matches.findIndex(([key]) => key === lastClick);
            const [key, stop] = matches[(index + 1) % matches.length];
            lastClick = key;
            this.selectStop.emit(stop);
          });
        })
        .catch(() => {
          if (!disposed) this.notice.set('Carte indisponible sur cet appareil.');
        });
    });

    let fittedPatterns = '';
    effect(() => {
      const map = this.ready();
      const routes = this.routes();
      if (!map) return;
      const primaryKey = this.overviewMode() ? '' : this.activeKey() || routes[0]?.key || '';

      const stops = routes.flatMap(route =>
        route.pattern.stops.flatMap((stop, index) =>
          stop.lon == null || stop.lat == null
            ? []
            : [
                {
                  type: 'Feature' as const,
                  properties: {
                    key: route.key,
                    index,
                    color: route.color,
                    primary: route.key === primaryKey,
                    terminal: index === 0 ? 'start' : index === route.pattern.stops.length - 1 ? 'end' : false,
                  },
                  geometry: { type: 'Point' as const, coordinates: [stop.lon, stop.lat] },
                },
              ],
        ),
      );

      const endpoints = routes.flatMap(({ key, pattern, color }) => {
        const first = pattern.stops[0];
        const last = pattern.stops.at(-1);
        const start = pattern.coordinates?.[0] ?? (first?.lon != null && first.lat != null ? [first.lon, first.lat] : undefined);
        const end = pattern.coordinates?.at(-1) ?? (last?.lon != null && last.lat != null ? [last.lon, last.lat] : undefined);
        const primary = key === primaryKey;
        return [
          ...(start
            ? [{ type: 'Feature' as const, properties: { key, color, index: 0, primary, terminal: 'start' }, geometry: { type: 'Point' as const, coordinates: start } }]
            : []),
          ...(end
            ? [
                {
                  type: 'Feature' as const,
                  properties: { key, color, index: pattern.stops.length - 1, primary, terminal: 'end' },
                  geometry: { type: 'Point' as const, coordinates: end },
                },
              ]
            : []),
        ];
      });

      const paths = routes.flatMap(route => {
        const coordinates = route.pattern.coordinates;
        if (!coordinates || coordinates.length < 2) return [];
        return [
          {
            type: 'Feature' as const,
            properties: { color: route.color, primary: route.key === primaryKey },
            geometry: { type: 'LineString' as const, coordinates },
          },
        ];
      });

      map.getSource<GeoJSONSource>('stops')?.setData({ type: 'FeatureCollection', features: stops });
      map.getSource<GeoJSONSource>('endpoints')?.setData({ type: 'FeatureCollection', features: endpoints });
      map.getSource<GeoJSONSource>('route')?.setData({ type: 'FeatureCollection', features: paths });
      this.applyLayerVisibility(map);

      const nextPatterns = (this.overviewMode() ? 'OVERVIEW:' : '') + [...new Set(routes.map(route => route.key))].sort().join('|');
      if (!nextPatterns || fittedPatterns === nextPatterns) return;
      fittedPatterns = nextPatterns;
      const points = [...paths.flatMap(path => path.geometry.coordinates), ...stops.map(stop => stop.geometry.coordinates)];
      if (!points.length) return;
      const [lon, lat] = points[0];
      const bounds: [number, number, number, number] = [lon, lat, lon, lat];
      for (const [x, y] of points) {
        bounds[0] = Math.min(bounds[0], x);
        bounds[1] = Math.min(bounds[1], y);
        bounds[2] = Math.max(bounds[2], x);
        bounds[3] = Math.max(bounds[3], y);
      }
      this.bounds = bounds;
      if (!this.followVehicle()) this.fit();
    });

    let previous = new Map<string, MapVehicle>();
    effect(onCleanup => {
      const map = this.ready();
      const source = map?.getSource<GeoJSONSource>('vehicles');
      const vehicles = this.vehicles();
      const selectedId = this.selectedVehicleId();
      const animate = this.animateVehicles() && !matchMedia('(prefers-reduced-motion: reduce)').matches;
      if (!source) return;

      const starts = previous;
      previous = new Map(vehicles.map(vehicle => [vehicle.id, vehicle]));
      const frames = vehicles.map(vehicle => {
        const old = starts.get(vehicle.id);
        const gap = (vehicle.observedMs ?? 0) - (old?.observedMs ?? 0);
        const nearby = old && Math.hypot((vehicle.lon - old.lon) * 0.83, vehicle.lat - old.lat) < 0.002;
        const start = animate && nearby && old.tripId === vehicle.tripId && gap > 0 && gap <= 15000 && !old.stale && !vehicle.stale ? old : vehicle;
        return { vehicle, start };
      });

      let frame = 0;
      const started = performance.now();
      const draw = (time: number) => {
        const progress = Math.min(1, Math.max(0, (time - started) / 220));
        const easing = 1 - (1 - progress) ** 2;
        source.setData({
          type: 'FeatureCollection',
          features: frames.map(({ vehicle, start }) => ({
            type: 'Feature',
            properties: {
              id: vehicle.id,
              stale: Boolean(vehicle.stale),
              selected: vehicle.id === selectedId,
              delayS: vehicle.delayS ?? 0,
              bearing: vehicle.bearing ?? 0,
            },
            geometry: {
              type: 'Point',
              coordinates: [start.lon + (vehicle.lon - start.lon) * easing, start.lat + (vehicle.lat - start.lat) * easing],
            },
          })),
        });
        if (map) this.syncCallout(map);
        if (progress < 1) frame = requestAnimationFrame(draw);
      };
      draw(frames.some(({ vehicle, start }) => vehicle !== start) ? started : started + 220);
      onCleanup(() => cancelAnimationFrame(frame));
    });

    effect(() => {
      const id = this.selectedVehicleId();
      const map = this.ready();
      if (map?.getLayer('vehicle-selected-pulse')) {
        map.setFilter('vehicle-selected-pulse', ['==', ['get', 'id'], id]);
      }
      if (map) this.syncCallout(map);
    });

    effect(() => {
      const vehicle = this.followVehicle();
      const map = this.ready();
      if (vehicle && map) {
        map.easeTo({ center: [vehicle.lon, vehicle.lat], zoom: Math.max(14.5, map.getZoom()), duration: this.duration() });
      }
    });

    effect(() => {
      const map = this.ready();
      const layer = this.layer();
      if (!map) return;
      const satellite = layer === 'satellite';
      if (satellite !== (this.appliedLayer === 'satellite')) {
        this.appliedLayer = layer;
        this.ready.set(null);
        if (satellite) {
          const url = this.satelliteStyleUrl();
          if (!url) {
            this.layer.set('streets');
            return;
          }
          map.setStyle(url, { diff: false });
        } else {
          map.setStyle(this.streetStyle(), { diff: false });
        }
        return;
      }
      this.appliedLayer = layer;
      if (!satellite && map.getLayer('streets')) {
        const contrast = layer === 'contrast';
        map.setPaintProperty('streets', 'raster-saturation', contrast ? -1 : -0.25);
        map.setPaintProperty('streets', 'raster-opacity', contrast ? 0.79 : 0.91);
        map.setPaintProperty('streets', 'raster-brightness-min', contrast ? 0.13 : 0.04);
      }
    });

    effect(() => {
      const map = this.ready();
      const enabled = this.terrainEnabled();
      if (map) this.applyTerrain(map, enabled);
    });

    effect(() => {
      const map = this.ready();
      const stop = this.focusedStop();
      const position = stop?.route.pattern.stops[stop.index];
      if (map && position?.lon != null && position.lat != null) {
        map.easeTo({ center: [position.lon, position.lat], zoom: Math.max(15.5, map.getZoom()), duration: this.duration() });
      }
    });

    effect(() => {
      const map = this.ready();
      const stop = this.focusedStop();
      const index = stop?.index ?? this.selected();
      const key = stop?.route.key ?? this.activeKey() ?? '';
      if (map?.getLayer('chosen')) map.setFilter('chosen', ['all', ['==', ['get', 'key'], key], ['==', ['get', 'index'], index]]);
    });
  }

  private syncCallout(map: TransitMap) {
    const id = this.selectedVehicleId();
    const vehicle = id ? this.vehicles().find(v => v.id === id) : undefined;
    if (!vehicle) {
      if (this.calloutPos()) this.calloutPos.set(null);
      return;
    }
    const pt = map.project([vehicle.lon, vehicle.lat]);
    this.calloutPos.set({ x: Math.round(pt.x), y: Math.round(pt.y), vehicle });
  }

  private streetStyle() {
    return {
      version: 8 as const,
      sources: {
        streets: {
          type: 'raster' as const,
          tiles: ['https://tile.openstreetmap.org/{z}/{x}/{y}.png'],
          tileSize: 256,
          maxzoom: 19,
        },
      },
      layers: [
        { id: 'paper', type: 'background' as const, paint: { 'background-color': '#eef0ea' } },
        { id: 'streets', type: 'raster' as const, source: 'streets', paint: { 'raster-saturation': -0.8, 'raster-opacity': 0.72 } },
      ],
    };
  }

  private addTransportLayers(map: TransitMap) {
    if (!map.getSource('route')) map.addSource('route', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
    if (!map.getSource('stops')) map.addSource('stops', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
    if (!map.getSource('endpoints')) map.addSource('endpoints', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
    if (!map.getSource('vehicles')) map.addSource('vehicles', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });

    const firstLabel = map.getStyle().layers?.find(layer => layer.type === 'symbol')?.id;
    const add = (id: string, layer: Parameters<TransitMap['addLayer']>[0]) => {
      if (!map.getLayer(id)) map.addLayer(layer, firstLabel);
    };

    // Comparison / overview background routes
    add('route-secondary', {
      id: 'route-secondary',
      type: 'line',
      source: 'route',
      filter: ['==', ['get', 'primary'], false],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: {
        'line-color': ['get', 'color'],
        'line-width': ['interpolate', ['linear'], ['zoom'], 10, 1.8, 14, 3],
        'line-opacity': 0.36,
      },
    });

    // Primary selected route
    add('casing', {
      id: 'casing',
      type: 'line',
      source: 'route',
      filter: ['==', ['get', 'primary'], true],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': '#ffffff', 'line-width': ['interpolate', ['linear'], ['zoom'], 10, 5.5, 14, 8] },
    });
    add('route', {
      id: 'route',
      type: 'line',
      source: 'route',
      filter: ['==', ['get', 'primary'], true],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': ['get', 'color'], 'line-width': ['interpolate', ['linear'], ['zoom'], 10, 3.2, 14, 4.8] },
    });

    add('stops', {
      id: 'stops',
      type: 'circle',
      source: 'stops',
      filter: ['all', ['==', ['get', 'terminal'], false], ['==', ['get', 'primary'], true]],
      paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 10, 2.8, 15, 5.2],
        'circle-color': '#ffffff',
        'circle-stroke-width': 1.8,
        'circle-stroke-color': ['get', 'color'],
      },
    });

    add('terminals', {
      id: 'terminals',
      type: 'symbol',
      source: 'endpoints',
      filter: ['==', ['get', 'primary'], true],
      layout: {
        'icon-image': ['case', ['==', ['get', 'terminal'], 'start'], 'terminal-start', 'terminal-end'],
        'icon-size': ['interpolate', ['linear'], ['zoom'], 9, 0.98, 12, 1.12, 15, 1.3, 18, 1.48],
        'icon-anchor': 'bottom',
        'icon-allow-overlap': true,
        'icon-ignore-placement': true,
      },
      paint: { 'icon-color': ['get', 'color'], 'icon-halo-color': '#ffffff', 'icon-halo-width': 1.5 },
    });

    add('stop-hit-area', {
      id: 'stop-hit-area',
      type: 'circle',
      source: 'stops',
      filter: ['all', ['==', ['get', 'terminal'], false], ['==', ['get', 'primary'], true]],
      paint: { 'circle-radius': 8, 'circle-color': '#ffffff', 'circle-opacity': 0, 'circle-stroke-width': 0 },
    });

    add('direction-arrows', {
      id: 'direction-arrows',
      type: 'symbol',
      source: 'route',
      filter: ['==', ['get', 'primary'], true],
      layout: {
        'symbol-placement': 'line',
        'symbol-spacing': 165,
        'icon-image': 'direction-arrow',
        'icon-size': ['interpolate', ['linear'], ['zoom'], 9, 0.45, 12, 0.68, 15, 0.9, 18, 1.05],
        'icon-rotation-alignment': 'map',
        'icon-allow-overlap': true,
        'icon-ignore-placement': true,
      },
      paint: { 'icon-color': ['get', 'color'], 'icon-halo-color': '#ffffff', 'icon-halo-width': 1.6 },
    });

    add('chosen', {
      id: 'chosen',
      type: 'circle',
      source: 'stops',
      filter: ['==', ['get', 'index'], -1],
      paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 10, 5.5, 16, 7.5],
        'circle-color': '#f5c400',
        'circle-stroke-width': 2.2,
        'circle-stroke-color': '#20262b',
      },
    });

    // Vehicle markers: selection pulse -> status puck -> crisp bus glyph -> generous click target
    add('vehicle-selected-pulse', {
      id: 'vehicle-selected-pulse',
      type: 'circle',
      source: 'vehicles',
      filter: ['==', ['get', 'id'], ''],
      paint: {
        'circle-radius': ['interpolate', ['linear'], ['zoom'], 10, 14, 15, 21],
        'circle-color': '#f5c400',
        'circle-opacity': 0.34,
        'circle-stroke-width': 2,
        'circle-stroke-color': '#d5aa00',
      },
    });

    add('vehicle-pucks', {
      id: 'vehicle-pucks',
      type: 'circle',
      source: 'vehicles',
      paint: {
        'circle-radius': [
          'interpolate',
          ['linear'],
          ['zoom'],
          10,
          ['case', ['==', ['get', 'selected'], true], 9.5, 6.5],
          13,
          ['case', ['==', ['get', 'selected'], true], 12.5, 9.5],
          16,
          ['case', ['==', ['get', 'selected'], true], 14.5, 11.5],
        ],
        'circle-color': [
          'case',
          ['==', ['get', 'selected'], true],
          '#f5c400',
          ['==', ['get', 'stale'], true],
          '#7d878c',
          ['>', ['get', 'delayS'], 210],
          '#b52d3d',
          ['>', ['get', 'delayS'], 120],
          '#c86414',
          '#20262b',
        ],
        'circle-stroke-width': ['case', ['==', ['get', 'selected'], true], 2.4, 1.8],
        'circle-stroke-color': ['case', ['==', ['get', 'selected'], true], '#20262b', '#ffffff'],
        'circle-opacity': ['case', ['==', ['get', 'stale'], true], 0.65, 0.96],
      },
    });

    add('vehicles', {
      id: 'vehicles',
      type: 'symbol',
      source: 'vehicles',
      layout: {
        'icon-image': 'vehicle',
        'icon-size': ['interpolate', ['linear'], ['zoom'], 10, 0.34, 13, 0.5, 16, 0.62],
        'icon-allow-overlap': true,
        'icon-ignore-placement': true,
      },
      paint: {
        'icon-color': ['case', ['==', ['get', 'selected'], true], '#20262b', '#ffffff'],
        'icon-opacity': ['case', ['==', ['get', 'stale'], true], 0.7, 1],
      },
    });

    add('vehicle-hit', {
      id: 'vehicle-hit',
      type: 'circle',
      source: 'vehicles',
      paint: { 'circle-radius': 15, 'circle-color': '#ffffff', 'circle-opacity': 0 },
    });
  }

  private applyLayerVisibility(map: TransitMap | null) {
    if (!map?.isStyleLoaded()) return;
    const primary = ['==', ['get', 'primary'], true] as never;
    const comparison = ['==', ['get', 'primary'], false] as never;
    const overview = this.overviewMode();
    const set = (id: string, visible: boolean) => {
      if (map.getLayer(id)) map.setLayoutProperty(id, 'visibility', visible ? 'visible' : 'none');
    };

    // Primary line layers
    set('casing', !overview && this.showRoutes());
    set('route', !overview && this.showRoutes());
    set('route-secondary', this.showComparisons());
    if (map.getLayer('route-secondary')) {
      map.setPaintProperty('route-secondary', 'line-opacity', overview ? 0.48 : 0.28);
    }

    const activeOrAll = !overview && this.showRoutes() ? primary : comparison;
    for (const id of ['stops', 'stop-hit-area']) {
      if (!map.getLayer(id)) continue;
      map.setFilter(id, ['all', ['==', ['get', 'terminal'], false], primary] as never);
      set(id, !overview && this.showStops() && this.showRoutes());
    }
    if (map.getLayer('terminals')) map.setFilter('terminals', primary);
    set('terminals', !overview && this.showTerminals() && this.showRoutes());
    if (map.getLayer('direction-arrows')) map.setFilter('direction-arrows', activeOrAll);
    set('direction-arrows', !overview && this.showDirection() && this.showRoutes());
    set('building-3d', this.showBuildings() && this.buildingsAvailable());
  }

  private detectBuildingData(map: TransitMap) {
    this.buildingsAvailable.set(false);
    const style = map.getStyle();
    const source = style.sources?.['maptiler_planet'];
    const hasBuildings =
      !!source &&
      source.type === 'vector' &&
      style.layers?.some(
        layer =>
          (layer as { source?: string; 'source-layer'?: string }).source === 'maptiler_planet' &&
          (layer as { 'source-layer'?: string })['source-layer'] === 'building',
      );
    if (!hasBuildings) return;
    const before = style.layers?.find(layer => layer.type === 'symbol')?.id;
    if (!map.getLayer('building-3d')) {
      map.addLayer(
        {
          id: 'building-3d',
          type: 'fill-extrusion',
          source: 'maptiler_planet',
          'source-layer': 'building',
          minzoom: 15,
          filter: ['has', 'height'],
          paint: {
            'fill-extrusion-color': '#b7aa8f',
            'fill-extrusion-height': ['get', 'height'],
            'fill-extrusion-base': ['coalesce', ['get', 'render_min_height'], 0],
            'fill-extrusion-opacity': 0.62,
          },
        },
        before,
      );
    }
    this.buildingsAvailable.set(true);
    this.applyLayerVisibility(map);
  }

  private applyTerrain(map: TransitMap, enabled = this.terrainEnabled()) {
    if (!enabled) {
      map.setTerrain(null);
      if (map.getPitch() > 0) map.easeTo({ pitch: 0, duration: this.duration() });
      return;
    }
    const url = this.terrainUrl();
    if (!url) return;
    if (!map.getSource('terrain')) map.addSource('terrain', { type: 'raster-dem', url, tileSize: 512, maxzoom: 14 });
    map.setTerrain({ source: 'terrain', exaggeration: 1 });
    map.easeTo({ pitch: 55, duration: this.duration() });
  }

  private async addMapIcons(map: TransitMap) {
    const icons: [string, LucideIconData][] = [
      ['terminal-start', LucideMapPin.icon],
      ['terminal-end', LucideMapPinCheck.icon],
      ['direction-arrow', LucideArrowRight.icon],
      ['vehicle', LucideBusFront.icon],
    ];
    await Promise.all(
      icons.map(async ([name, icon]) => {
        const content = icon.node
          .map(
            ([tag, attributes]) =>
              `<${tag} ${Object.entries(attributes)
                .filter(([key]) => key !== 'key')
                .map(([key, value]) => `${key}="${value}"`)
                .join(' ')}/>`,
          )
          .join('');
        const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="48" height="48" viewBox="0 0 24 24" fill="none" stroke="#20262b" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">${content}</svg>`;
        const image = new Image();
        image.src = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
        await image.decode();
        if (!map.hasImage(name)) map.addImage(name, image, { pixelRatio: 2, sdf: true });
      }),
    );
  }
}
