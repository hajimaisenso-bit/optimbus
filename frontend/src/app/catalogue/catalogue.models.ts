export interface CatalogueStop {
  id: string;
  patternStopId?: string;
  sequence: number;
  lat?: number | null;
  lon?: number | null;
  name: string;
}

export interface CataloguePattern {
  direction: string | null;
  destination: string | null;
  sourceTripId?: string;
  id?: string;
  coordinates?: [number, number][] | null;
  stops: CatalogueStop[];
}

export interface CatalogueLine {
  publicCode?: string;
  id: string;
  name: string;
  patterns: CataloguePattern[];
}

// View data shared by the signed-in catalogue and the standalone design preview.
export interface CataloguePreview {
  sourceSha256: string;
  serviceStart?: string;
  serviceEnd?: string;
  lines: CatalogueLine[];
}

export interface MapRoute {
  key: string;
  line: CatalogueLine;
  pattern: CataloguePattern;
  color: string;
}

export interface MapStop {
  route: MapRoute;
  index: number;
}

export interface ScheduledTrip { id: string; times: [number | null, number | null][]; }

export interface MapVehicle {
  id: string;
  displayId?: string;
  physicalBus?: string;
  line: string;
  lon: number;
  lat: number;
  bearing?: number;
  speedKmh?: number;
  passengers?: number;
  occupancy?: number | null;
  capacity?: number;
  delayS?: number;
  nextStop?: string | null;
  nextStopMeters?: number;
  observedMs?: number;
  tripId?: string;
  stale?: boolean;
}
