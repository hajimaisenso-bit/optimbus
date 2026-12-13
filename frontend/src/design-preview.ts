import { Component, signal } from '@angular/core';
import { bootstrapApplication } from '@angular/platform-browser';
import { CatalogueComponent } from './app/catalogue/catalogue.component';
import { CataloguePreview } from './app/catalogue/catalogue.models';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [CatalogueComponent],
  template: `
    @if (data(); as catalogue) {<app-catalogue [data]="catalogue" />}
    @else {<main><h1>CasaTransit · Aperçu Lignes</h1><p role="status">{{ error() || 'Chargement du catalogue historique…' }}</p>@if (error()) {<button type="button" (click)="load()">Réessayer</button>}</main>}
  `,
})
class DesignPreviewComponent {
  readonly data = signal<CataloguePreview | null>(null);
  readonly error = signal('');
  constructor() { void this.load(); }
  async load() {
    this.error.set('');
    try {
      const response = await fetch('/design-data/catalogue.json');
      if (!response.ok) throw new Error('Missing local fixture');
      this.data.set(await response.json());
    } catch { this.error.set('Aperçu indisponible. Les données locales n’ont pas pu être chargées.'); }
  }
}
bootstrapApplication(DesignPreviewComponent).catch(console.error);
