import { Component, computed, effect, input, resource, signal } from '@angular/core';
import { LucideCrosshair, LucidePause, LucidePlay, LucideRotateCcw } from '@lucide/angular';
import { ChoicePickerComponent } from '../shared/choice-picker.component';
import { MapVehicle } from '../catalogue/catalogue.models';
import { RouteMapComponent } from '../catalogue/route-map.component';

interface ReplayFrame {
  seconds: number;
  vehicles: MapVehicle[];
}

interface PilotReplay {
  run: string;
  serviceDate?: string;
  serviceOriginSeconds?: number;
  stopNames?: Record<string, string>;
  frames: ReplayFrame[];
}

@Component({
  selector: 'app-pilot-replay',
  standalone: true,
  imports: [RouteMapComponent, ChoicePickerComponent, LucidePlay, LucidePause, LucideRotateCcw, LucideCrosshair],
  template: `
    <section class="replay-workspace" aria-labelledby="replay-title">
      <header class="replay-header">
        <div class="header-copy">
          <h1 id="replay-title">Historique et replay</h1>
          <p>
            Historique SUMO enregistré en base · Casablanca
            @if (replay.hasValue() && replay.value().serviceDate) {
              · {{ replay.value().serviceDate }}
            }
          </p>
        </div>

        @if (replayData(); as data) {
          <div class="replay-summary" aria-label="Repères de lecture">
            <span><b>Bus observés</b> <span class="tabular">{{ visibleVehicles().length }}</span></span>
            <span><b>Instant</b> <span class="tabular">{{ index() + 1 }} / {{ data.frames.length }}</span></span>
            <span class="clock-readout tabular">{{ time() }}</span>
          </div>
        }
      </header>

      @if (replayData(); as data) {
        <div class="replay-grid">
          <div class="replay-stage">
            <div class="replay-map">
              <app-route-map
                [fullHeight]="true"
                [vehicles]="visibleVehicles()"
                [satelliteStyleUrl]="satelliteStyleUrl()"
                [terrainUrl]="terrainUrl()"
                [selectedVehicleId]="vehicleId()"
                [followVehicle]="following() ? selectedVehicle() : undefined"
                (selectVehicle)="selectVehicle($event)"
              />
            </div>

            <div class="timeline-bar" role="region" aria-label="Contrôles de lecture temporelle">
              <div class="transport-actions">
                <button
                  type="button"
                  class="play-btn"
                  [attr.aria-pressed]="playing()"
                  [attr.aria-label]="playing() ? 'Mettre en pause' : 'Lire la relecture'"
                  (click)="togglePlayback()"
                >
                  @if (playing()) {
                    <svg lucidePause aria-hidden="true"></svg>
                    <span>Pause</span>
                  } @else {
                    <svg lucidePlay aria-hidden="true"></svg>
                    <span>Lire</span>
                  }
                </button>
                <button
                  type="button"
                  class="reset-btn"
                  aria-label="Revenir au début"
                  title="Revenir au début"
                  (click)="resetPlayback()"
                >
                  <svg lucideRotateCcw aria-hidden="true"></svg>
                </button>
              </div>

              <label class="scrubber-wrap">
                <span class="scrubber-label">Temps simulé</span>
                <input
                  #cursor
                  type="range"
                  min="0"
                  [max]="data.frames.length - 1"
                  [value]="index()"
                  [style.--progress]="progressPercent() + '%'"
                  (input)="playing.set(false); index.set(cursor.valueAsNumber)"
                />
                <output class="scrubber-time tabular">{{ time() }}</output>
              </label>

              <div class="speed-group" role="group" aria-label="Vitesse de relecture">
                @for (factor of speeds; track factor) {
                  <button
                    type="button"
                    [attr.aria-pressed]="speed() === factor"
                    (click)="speed.set(factor)"
                  >
                    {{ factor }}×
                  </button>
                }
              </div>
            </div>
          </div>

          <aside class="replay-sidebar" aria-label="Flotte et détails de l’archive">
            <div class="sidebar-filter">
              <app-choice-picker
                label="Ligne observée"
                [choices]="lines()"
                [selected]="lineIndex()"
                (change)="lineIndex.set($event); selectVehicle('')"
              />
            </div>

            <section class="vehicles" aria-label="Bus observés">
              <div class="vehicles-head">
                <h2>Bus observés</h2>
                <span class="tabular">{{ visibleVehicles().length }}</span>
              </div>
              <ul>
                @for (vehicle of visibleVehicles(); track vehicle.id) {
                  <li>
                    <button
                      type="button"
                      [attr.aria-pressed]="vehicle.id === vehicleId()"
                      (click)="selectVehicle(vehicle.id)"
                    >
                      <span class="line-token tabular">{{ vehicle.line }}</span>
                      <span class="bus-meta">
                        <strong>{{ vehicle.displayId ?? vehicle.id }}</strong>
                        <small class="tabular">
                          {{ vehicle.speedKmh == null ? 'Vitesse —' : vehicle.speedKmh + ' km/h' }}
                          @if (vehicle.passengers != null) {
                            · {{ vehicle.passengers }} pax
                          }
                        </small>
                      </span>
                    </button>
                  </li>
                } @empty {
                  <li class="empty-row">Aucun bus à cet instant.</li>
                }
              </ul>
            </section>

            @if (selectedVehicle(); as vehicle) {
              <section class="vehicle-details" aria-label="Détails du bus">
                <div class="details-head">
                  <div>
                    <span class="details-eyebrow">Archive véhicule</span>
                    <h2>{{ vehicle.displayId ?? vehicle.id }}</h2>
                  </div>
                  <button
                    type="button"
                    class="follow-btn"
                    [attr.aria-pressed]="following()"
                    (click)="following.update(value => !value)"
                  >
                    <svg lucideCrosshair aria-hidden="true"></svg>
                    <span>{{ following() ? 'Suivi' : 'Suivre' }}</span>
                  </button>
                </div>
                <dl class="details-grid">
                  <div>
                    <dt>Vitesse observée</dt>
                    <dd class="tabular">{{ vehicle.speedKmh == null ? '—' : vehicle.speedKmh + ' km/h' }}</dd>
                  </div>
                  <div>
                    <dt>À bord</dt>
                    <dd class="tabular">{{ vehicle.passengers ?? '—' }}</dd>
                  </div>
                  <div>
                    <dt>Prochain arrêt</dt>
                    <dd>{{ vehicle.nextStop ? data.stopNames?.[vehicle.nextStop] ?? vehicle.nextStop : '—' }}</dd>
                  </div>
                  <div>
                    <dt>Distance à l’arrêt</dt>
                    <dd class="tabular">{{ vehicle.nextStopMeters == null ? '—' : vehicle.nextStopMeters + ' m' }}</dd>
                  </div>
                </dl>
              </section>
            } @else if (vehicleId()) {
              <p class="absent-note">Ce bus est absent à cet instant de l’archive.</p>
            }
          </aside>
        </div>
      } @else if (replay.isLoading()) {
        <div class="replay-state">
          <p role="status">Chargement de la relecture…</p>
        </div>
      } @else {
        <div class="replay-state">
          <p role="status">Archive SUMO indisponible.</p>
        </div>
      }
    </section>
  `,
  styles: [`
    :host {
      display: grid;
      grid-template-rows: minmax(0, 1fr);
      height: 100%;
      min-width: 0;
      min-height: 0;
      background: var(--ct-canvas);
      color: var(--ct-ink);
    }

    :host([hidden]) {
      display: none !important;
    }

    .replay-workspace {
      display: grid;
      grid-template-rows: auto minmax(0, 1fr);
      height: 100%;
      min-width: 0;
      min-height: 0;
    }

    .replay-header {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 12px 20px;
      padding: 10px 20px;
      background: var(--ct-surface);
      border-bottom: 1px solid var(--ct-border);
      flex-wrap: wrap;
    }

    .header-copy h1 {
      font-size: 1.25rem;
      font-weight: 800;
      letter-spacing: -.03em;
      line-height: 1.15;
    }

    .header-copy p {
      margin-top: 2px;
      font-size: .74rem;
      color: var(--ct-ink-muted);
    }

    .replay-summary {
      display: flex;
      align-items: center;
      gap: 18px;
      font-size: .75rem;
      color: var(--ct-ink-muted);
    }

    .replay-summary b {
      color: var(--ct-ink);
      font-weight: 750;
    }

    .clock-readout {
      padding: 4px 10px;
      background: var(--ct-muted);
      border-radius: var(--ct-radius-sm);
      color: var(--ct-ink);
      font-size: .82rem;
      font-weight: 800;
    }

    .replay-grid {
      display: grid;
      grid-template-columns: minmax(0, 1fr) 336px;
      min-height: 0;
      height: 100%;
      overflow: hidden;
    }

    .replay-stage {
      display: grid;
      grid-template-rows: minmax(0, 1fr) auto;
      min-width: 0;
      min-height: 0;
      background: #edf0ea;
    }

    .replay-map {
      min-width: 0;
      min-height: 0;
    }

    .replay-map app-route-map {
      height: 100%;
    }

    .timeline-bar {
      display: flex;
      align-items: center;
      gap: 14px;
      padding: 10px 16px;
      background: var(--ct-surface);
      border-top: 1px solid var(--ct-border);
    }

    .transport-actions {
      display: flex;
      align-items: center;
      gap: 6px;
      flex-shrink: 0;
    }

    .play-btn {
      display: inline-flex;
      align-items: center;
      gap: 7px;
      height: 38px;
      padding: 0 14px;
      border: 1px solid #d5aa00;
      border-radius: var(--ct-radius-md);
      background: var(--ct-yellow);
      color: var(--ct-ink);
      font-size: .78rem;
      font-weight: 800;
    }

    .play-btn:hover {
      background: var(--ct-yellow-hover);
    }

    .play-btn svg,
    .reset-btn svg {
      width: 15px;
      height: 15px;
    }

    .reset-btn {
      display: grid;
      place-items: center;
      width: 38px;
      height: 38px;
      padding: 0;
      border: 1px solid var(--ct-border-strong);
      border-radius: var(--ct-radius-md);
      background: var(--ct-surface);
      color: var(--ct-ink-muted);
    }

    .reset-btn:hover {
      background: var(--ct-muted);
      color: var(--ct-ink);
    }

    .scrubber-wrap {
      flex: 1 1 auto;
      display: flex;
      align-items: center;
      gap: 12px;
      min-width: 0;
    }

    .scrubber-label {
      font-size: .72rem;
      font-weight: 700;
      color: var(--ct-ink-muted);
      white-space: nowrap;
    }

    .scrubber-wrap input[type='range'] {
      flex: 1 1 auto;
      min-width: 80px;
      height: 6px;
      margin: 0;
      padding: 0;
      border: 0;
      border-radius: 999px;
      appearance: none;
      background: linear-gradient(
        to right,
        var(--ct-yellow-hover) 0%,
        var(--ct-yellow-hover) var(--progress, 0%),
        #dde1de var(--progress, 0%),
        #dde1de 100%
      );
      cursor: pointer;
    }

    .scrubber-wrap input[type='range']::-webkit-slider-thumb {
      appearance: none;
      width: 16px;
      height: 16px;
      border-radius: 50%;
      background: var(--ct-rail);
      border: 2px solid var(--ct-yellow);
      box-shadow: 0 1px 4px #20262b40;
    }

    .scrubber-wrap input[type='range']::-moz-range-thumb {
      width: 16px;
      height: 16px;
      border-radius: 50%;
      background: var(--ct-rail);
      border: 2px solid var(--ct-yellow);
      box-shadow: 0 1px 4px #20262b40;
    }

    .scrubber-time {
      min-width: 4.6rem;
      text-align: right;
      font-size: .82rem;
      font-weight: 800;
      color: var(--ct-ink);
    }

    .speed-group {
      display: inline-flex;
      border: 1px solid var(--ct-border-strong);
      border-radius: var(--ct-radius-md);
      overflow: hidden;
      flex-shrink: 0;
    }

    .speed-group button {
      min-width: 38px;
      height: 36px;
      padding: 0 8px;
      border: 0;
      background: var(--ct-surface);
      color: var(--ct-ink-muted);
      font-size: .74rem;
      font-weight: 750;
      font-variant-numeric: tabular-nums;
    }

    .speed-group button + button {
      border-left: 1px solid var(--ct-border);
    }

    .speed-group button:hover {
      background: var(--ct-muted);
      color: var(--ct-ink);
    }

    .speed-group button[aria-pressed='true'] {
      background: var(--ct-rail);
      color: #ffffff;
    }

    .replay-sidebar {
      display: flex;
      flex-direction: column;
      min-width: 0;
      min-height: 0;
      background: var(--ct-surface);
      border-left: 1px solid var(--ct-border);
    }

    .sidebar-filter {
      padding: 12px;
      border-bottom: 1px solid var(--ct-border);
      flex-shrink: 0;
    }

    .vehicles {
      display: flex;
      flex-direction: column;
      flex: 1 1 auto;
      min-height: 0;
    }

    .vehicles-head {
      display: flex;
      align-items: baseline;
      justify-content: space-between;
      padding: 10px 14px 8px;
      border-bottom: 1px solid #edf0ee;
      flex-shrink: 0;
    }

    .vehicles-head h2 {
      font-size: .84rem;
      font-weight: 800;
    }

    .vehicles-head span {
      font-size: .73rem;
      color: var(--ct-ink-muted);
      font-weight: 700;
    }

    .vehicles ul {
      flex: 1 1 auto;
      min-height: 0;
      margin: 0;
      padding: 0;
      list-style: none;
      overflow-y: auto;
    }

    .vehicles li {
      border-bottom: 1px solid #edf0ee;
    }

    .vehicles button {
      width: 100%;
      min-height: 48px;
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 6px 14px;
      border: 0;
      background: var(--ct-surface);
      text-align: left;
      transition: background-color 120ms ease;
    }

    .vehicles button:hover {
      background: #f5f5f1;
    }

    .vehicles button[aria-pressed='true'] {
      background: var(--ct-yellow-pale);
      box-shadow: inset 3px 0 var(--ct-yellow-hover);
    }

    .line-token {
      display: inline-grid;
      place-items: center;
      min-width: 3rem;
      height: 26px;
      padding: 0 6px;
      border-radius: var(--ct-radius-sm);
      background: var(--ct-muted);
      color: var(--ct-ink);
      font-size: .72rem;
      font-weight: 800;
      flex-shrink: 0;
    }

    .vehicles button[aria-pressed='true'] .line-token {
      background: var(--ct-yellow);
    }

    .bus-meta {
      display: grid;
      min-width: 0;
      gap: 2px;
    }

    .bus-meta strong {
      font-size: .77rem;
      font-weight: 700;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .bus-meta small {
      font-size: .68rem;
      color: var(--ct-ink-muted);
    }

    .empty-row {
      padding: 14px;
      font-size: .78rem;
      color: var(--ct-ink-muted);
    }

    .vehicle-details {
      padding: 12px 14px 14px;
      background: var(--ct-surface-subtle);
      border-top: 2px solid var(--ct-yellow-hover);
      flex-shrink: 0;
    }

    .details-head {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      margin-bottom: 10px;
    }

    .details-eyebrow {
      display: block;
      font-size: .62rem;
      font-weight: 800;
      letter-spacing: .06em;
      text-transform: uppercase;
      color: var(--ct-ink-muted);
    }

    .details-head h2 {
      font-size: .95rem;
      font-weight: 800;
    }

    .follow-btn {
      display: inline-flex;
      align-items: center;
      gap: 5px;
      height: 32px;
      padding: 0 10px;
      border: 1px solid var(--ct-border-strong);
      border-radius: var(--ct-radius-md);
      background: var(--ct-surface);
      font-size: .73rem;
      font-weight: 750;
    }

    .follow-btn svg {
      width: 14px;
      height: 14px;
    }

    .follow-btn[aria-pressed='true'] {
      background: var(--ct-yellow-pale);
      border-color: var(--ct-yellow-hover);
    }

    .details-grid {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 8px 12px;
    }

    .details-grid dt {
      font-size: .66rem;
      color: var(--ct-ink-muted);
    }

    .details-grid dd {
      margin-top: 2px;
      font-size: .82rem;
      font-weight: 800;
      overflow-wrap: anywhere;
    }

    .absent-note {
      padding: 12px 14px;
      border-top: 1px solid var(--ct-border);
      font-size: .76rem;
      color: var(--ct-ink-muted);
    }

    .replay-state {
      display: grid;
      place-items: center;
      padding: 24px;
      color: var(--ct-ink-muted);
      font-size: .86rem;
    }

    @media (max-width: 960px) {
      :host,
      .replay-workspace {
        height: auto;
      }

      .replay-header {
        padding: 12px 14px;
      }

      .replay-grid {
        display: flex;
        flex-direction: column;
        height: auto;
        overflow: visible;
      }

      .replay-map {
        height: 50dvh;
        min-height: 320px;
      }

      .timeline-bar {
        flex-wrap: wrap;
        gap: 10px;
      }

      .scrubber-label {
        display: none;
      }

      .replay-sidebar {
        border-left: 0;
        border-top: 1px solid var(--ct-border);
        max-height: 480px;
      }
    }
  `],
})
export class PilotReplayComponent {
  readonly satelliteStyleUrl = input<string>();
  readonly terrainUrl = input<string>();
  readonly speeds = [1, 2, 4] as const;
  readonly replay = resource({
    loader: async ({ abortSignal }) => {
      const response = await fetch('/api/v1/staff/replay/pilot', { signal: abortSignal });
      if (!response.ok) throw new Error('Archive unavailable');
      return (await response.json()) as PilotReplay;
    },
  });
  readonly replayData = computed(() => (this.replay.hasValue() ? this.replay.value() : undefined));
  readonly index = signal(0);
  readonly lineIndex = signal(0);
  readonly playing = signal(false);
  readonly speed = signal<1 | 2 | 4>(1);
  readonly vehicleId = signal('');
  readonly following = signal(false);

  selectVehicle(id: string) {
    if (this.vehicleId() !== id) this.following.set(false);
    this.vehicleId.set(id);
  }

  readonly lines = computed(() => [
    'Toutes les lignes',
    ...new Set(
      this.replay.hasValue()
        ? this.replay.value().frames.flatMap(frame => frame.vehicles.map(vehicle => vehicle.line)).sort()
        : [],
    ),
  ]);

  private readonly frame = computed(() => (this.replay.hasValue() ? this.replay.value().frames[this.index()] : undefined));

  readonly visibleVehicles = computed(() => {
    const vehicles = this.frame()?.vehicles ?? [];
    return this.lineIndex() ? vehicles.filter(vehicle => vehicle.line === this.lines()[this.lineIndex()]) : vehicles;
  });

  readonly selectedVehicle = computed(() => this.visibleVehicles().find(vehicle => vehicle.id === this.vehicleId()));

  readonly progressPercent = computed(() => {
    if (!this.replay.hasValue()) return 0;
    const total = this.replay.value().frames.length - 1;
    return total > 0 ? Math.round((this.index() / total) * 100) : 0;
  });

  readonly time = computed(() => {
    const elapsed = Math.floor(this.frame()?.seconds ?? 0);
    const origin = this.replay.hasValue() ? this.replay.value().serviceOriginSeconds : undefined;
    const seconds = elapsed + (origin ?? 0);
    const pair = (value: number) => String(value).padStart(2, '0');
    if (origin == null) return Math.floor(seconds / 60) + ':' + pair(seconds % 60);
    return pair(Math.floor(seconds / 3600)) + ':' + pair(Math.floor(seconds / 60) % 60) + ':' + pair(seconds % 60);
  });

  constructor() {
    effect(onCleanup => {
      if (!this.playing() || !this.replay.hasValue()) return;
      const frames = this.replay.value().frames;
      const index = this.index();
      if (index >= frames.length - 1) {
        this.playing.set(false);
        return;
      }
      const delay = ((frames[index + 1].seconds - frames[index].seconds) * 125) / this.speed();
      const timer = setTimeout(() => this.index.set(index + 1), delay);
      onCleanup(() => clearTimeout(timer));
    });
  }

  togglePlayback() {
    if (this.replay.hasValue() && this.index() === this.replay.value().frames.length - 1) this.index.set(0);
    this.playing.update(value => !value);
  }

  resetPlayback() {
    this.playing.set(false);
    this.index.set(0);
  }
}
