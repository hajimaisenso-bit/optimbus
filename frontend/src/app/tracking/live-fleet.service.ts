import { Injectable, OnDestroy, signal } from '@angular/core';
import { Client } from '@stomp/stompjs';

export interface ScenarioOption {
  id: string;
  label: string;
  description: string;
}

export interface LiveContext {
  runId: string | null;
  mode: 'SIMULATION_DEMO' | 'NO_ACTIVE_RUN';
  networkVersionId: string | null;
  planVersionId: string | null;
  serviceDate: string | null;
  serviceOriginSeconds: number;
  scenarioId?: string;
  scenarioLabel?: string;
  seed?: number;
  sumoActive?: boolean;
  engineLabel?: string;
  storageLabel?: string;
  availableScenarios?: ScenarioOption[];
  coverage: { line: string; direction: string; patternId: string }[];
}

export interface LiveVehicle {
  vehicleInstanceId: string;
  tripExecutionId: string;
  patternId: string;
  physicalBus: string;
  line: string;
  direction: string;
  position: { longitude: number; latitude: number };
  bearing?: number;
  speedMps: number;
  occupancy: number | null;
  capacity: number;
  delayS?: number;
  observedSimTimeMs: number;
  capturedAtUtc: string;
  stale: boolean;
  nextPatternStopId: string | null;
}

interface Projection {
  schemaVersion: 1;
  runId: string;
  streamEpoch: string;
  revision: number;
  simTimeMs: number;
  status: string;
  availability: 'STARTING' | 'READY' | 'STALE' | 'UNAVAILABLE' | 'ENDED';
}

export interface FleetSnapshot extends Projection {
  vehicles: LiveVehicle[];
}

interface Delta extends Projection {
  previousRevision: number;
  upserts: LiveVehicle[];
  removedVehicleIds: string[];
  resyncRequired: boolean;
}

export interface VehicleStop {
  patternStopId: string;
  sourceStopId: string;
  name: string;
  index: number;
  scheduledArrivalS: number | null;
  scheduledDepartureS: number | null;
  observedArrivalSimTimeMs: number | null;
  observedDepartureSimTimeMs: number | null;
  arrivalDeviationS: number | null;
  departureDeviationS: number | null;
}

export interface VehicleDetail {
  originDepartureSimTimeMs: number | null;
  lastDepartureSimTimeMs: number | null;
  lastDepartedPatternStopId: string | null;
  progressIndex: number | null;
  remainingStopCount: number;
  stops: VehicleStop[];
}

export async function staffRead<T>(path: string, signal = AbortSignal.timeout(8000)): Promise<T> {
  const response = await fetch('/api/v1/staff/' + path, { signal, cache: 'no-store' });
  if (!response.ok) throw new Error('Staff request failed');
  return response.json();
}

@Injectable()
export class LiveFleetService implements OnDestroy {
  readonly context = signal<LiveContext | null>(null);
  readonly snapshot = signal<FleetSnapshot | null>(null);
  readonly connection = signal<'checking' | 'connected' | 'reconnecting' | 'unavailable'>('checking');
  readonly switchingScenario = signal(false);

  private client?: Client;
  private stopped = false;
  private pending = false;
  private activeFeed?: AbortController;
  private readonly timer = window.setInterval(() => void this.refreshContext(), 4000);

  constructor() {
    void this.refreshContext();
  }

  ngOnDestroy() {
    this.stopped = true;
    this.activeFeed?.abort();
    clearInterval(this.timer);
    void this.client?.deactivate();
  }

  async refreshContext() {
    if (this.pending || this.stopped) return;
    this.pending = true;
    try {
      const current = await staffRead<LiveContext>('operations/active-context');
      if (this.stopped) return;
      const prev = this.context();
      const runChanged = current.runId !== prev?.runId;
      const metaChanged =
        current.scenarioId !== prev?.scenarioId ||
        current.seed !== prev?.seed ||
        current.sumoActive !== prev?.sumoActive ||
        current.engineLabel !== prev?.engineLabel;

      if (runChanged) {
        this.context.set(current);
        this.snapshot.set(null);
        this.activeFeed?.abort();
        void this.client?.deactivate();
        this.client = undefined;
        this.connection.set(current.runId ? 'checking' : 'connected');
        if (current.runId) this.connect(current.runId);
      } else if (metaChanged) {
        this.context.set(current);
      } else if (!current.runId) {
        this.connection.set('connected');
      }
    } catch {
      if (!this.stopped) this.connection.set('unavailable');
    } finally {
      this.pending = false;
    }
  }

  async setScenario(scenarioId: string, seed: number): Promise<void> {
    if (this.switchingScenario() || this.stopped) return;
    this.switchingScenario.set(true);
    try {
      const csrf = await fetch('/api/v1/auth/csrf', { cache: 'no-store' });
      if (!csrf.ok) throw new Error('CSRF unavailable');
      const token: { headerName: string; token: string } = await csrf.json();
      const response = await fetch('/api/v1/staff/operations/scenario', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          [token.headerName]: token.token,
        },
        body: JSON.stringify({ scenarioId, seed }),
      });
      if (!response.ok) throw new Error('Scenario switch failed');
      const updated = (await response.json()) as LiveContext;
      if (this.stopped) return;
      this.context.set(updated);
      if (updated.runId) {
        const snap = await staffRead<FleetSnapshot>('runs/' + updated.runId + '/snapshot');
        if (!this.stopped) {
          this.snapshot.set(snap);
          this.connection.set('connected');
        }
      }
    } finally {
      if (!this.stopped) this.switchingScenario.set(false);
    }
  }

  private connect(run: string) {
    const scheme = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const client = new Client({
      brokerURL: scheme + '//' + location.host + '/ws',
      connectionTimeout: 6000,
      reconnectDelay: 2000,
      heartbeatIncoming: 0,
      heartbeatOutgoing: 0,
    });
    this.client = client;
    client.beforeConnect = async () => {
      try {
        const response = await fetch('/api/v1/auth/csrf', { cache: 'no-store', signal: AbortSignal.timeout(6000) });
        if (!response.ok) throw new Error('Session unavailable');
        const csrf: { headerName: string; token: string } = await response.json();
        client.connectHeaders = { [csrf.headerName]: csrf.token };
      } catch {
        client.connectHeaders = {};
      }
    };
    client.onConnect = () => this.subscribe(client, run);
    client.onStompError = () => {
      if (this.client === client) this.connection.set('reconnecting');
    };
    client.onWebSocketClose = () => {
      if (this.client !== client) return;
      this.activeFeed?.abort();
      this.connection.set('reconnecting');
      void this.refreshContext();
    };
    client.activate();
  }

  private subscribe(client: Client, run: string) {
    if (this.client !== client) return;
    this.activeFeed?.abort();
    const feed = new AbortController();
    this.activeFeed = feed;
    let buffered: Delta[] = [];
    let syncing = true;
    const synchronize = async () => {
      syncing = true;
      this.connection.set('checking');
      try {
        let snapshot = await staffRead<FleetSnapshot>(
          'runs/' + run + '/snapshot',
          AbortSignal.any([feed.signal, AbortSignal.timeout(6000)]),
        );
        if (feed.signal.aborted) return;
        const messages = buffered;
        buffered = [];
        for (const delta of messages) {
          const next = this.apply(snapshot, delta);
          if (!next) {
            void synchronize();
            return;
          }
          snapshot = next;
        }
        this.snapshot.set(snapshot);
        syncing = false;
        this.connection.set('connected');
      } catch {
        if (!feed.signal.aborted) client.forceDisconnect();
      }
    };
    client.subscribe('/topic/staff/runs/' + run + '/projection', message => {
      if (feed.signal.aborted) return;
      try {
        const delta = JSON.parse(message.body) as Delta;
        if (syncing) {
          if (buffered.length >= 128) {
            client.forceDisconnect();
            return;
          }
          buffered.push(delta);
        } else {
          const current = this.snapshot();
          const next = current && this.apply(current, delta);
          if (next) this.snapshot.set(next);
          else {
            buffered = [delta];
            void synchronize();
          }
        }
      } catch {
        client.forceDisconnect();
      }
    });
    void synchronize();
  }

  private apply(current: FleetSnapshot, update: Delta): FleetSnapshot | null {
    if (update.schemaVersion !== 1 || update.runId !== current.runId || update.resyncRequired || update.streamEpoch !== current.streamEpoch) {
      return null;
    }
    if (update.revision <= current.revision) return current;
    if (update.previousRevision !== current.revision) return null;
    const vehicles = new Map(current.vehicles.map(vehicle => [vehicle.vehicleInstanceId, vehicle]));
    for (const id of update.removedVehicleIds) vehicles.delete(id);
    for (const vehicle of update.upserts) vehicles.set(vehicle.vehicleInstanceId, vehicle);
    return {
      schemaVersion: 1,
      runId: update.runId,
      streamEpoch: update.streamEpoch,
      revision: update.revision,
      simTimeMs: update.simTimeMs,
      status: update.status,
      availability: update.availability,
      vehicles: Array.from(vehicles.values()),
    };
  }
}
