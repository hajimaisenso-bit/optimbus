import { Component, DestroyRef, inject, output, signal } from '@angular/core';
import { SessionService } from '../auth/session.service';

interface ImportStatus {
  id: string;
  status: 'pending' | 'ready' | 'confirmed' | 'rejected';
  sourceSha256: string | null;
  lineCount: number;
  error: string | null;
  notices: { severity: string; code: string; count: number }[];
}

@Component({
  selector: 'app-network-import',
  standalone: true,
  template: `
    <details>
      <summary>Importer un réseau</summary>
      <form (submit)="submit($event, form)" #form>
        <fieldset [disabled]="busy() || !!job()">
          <label>Identifiant du réseau<input name="sourceKey" required maxlength="80" pattern="[a-z0-9][a-z0-9\\-]*" placeholder="casablanca-historical"></label>
          <label>Nom du réseau<input name="name" required maxlength="160"></label>
          <label>Fichier GTFS<input name="file" type="file" accept=".zip" required></label>
          <button>Vérifier le fichier</button>
        </fieldset>
      </form>
      @if (job(); as result) {
        @if (result.status === 'ready' || result.status === 'rejected') {
          <p>Compatibilité SUMO non évaluée.</p>
          @if (result.notices.length) {
            <details><summary>Rapport de validation</summary>
              <ul>@for (notice of result.notices; track notice.code) {
                <li>{{ notice.code }} · {{ notice.severity }} ({{ notice.count }})</li>
              }</ul>
            </details>
          }
        }
        @if (result.status === 'ready') {
          <p>{{ result.lineCount }} lignes de bus validées pour le catalogue.</p>
          <button type="button" [disabled]="busy()" (click)="confirm(result)">Confirmer l’import</button>
        }
        @if (result.status === 'pending' && !busy()) {
          <button type="button" (click)="check(result.id)">Reprendre la vérification</button>
        }
        <button type="button" [disabled]="busy()" (click)="reset(form)">Fermer cet aperçu</button>
      }
      <p role="status">{{ message() }}</p>
    </details>`,
  styles: [`
    details { max-width: 42rem; margin-block: .75rem; }
    summary { cursor: pointer; font-weight: 600; }
    fieldset { display: grid; gap: .7rem; border: 0; padding: 1rem 0; }
    label { display: grid; gap: .25rem; }
    input { padding: .5rem; }
    button { width: fit-content; margin-right: .5rem; }
    p:empty { display: none; }
  `],
})
export class NetworkImportComponent {
  private readonly session = inject(SessionService);
  private readonly destroy = inject(DestroyRef);
  private readonly path = '/api/v1/staff/network-imports';
  readonly confirmed = output<void>();
  readonly busy = signal(false);
  readonly message = signal('');
  readonly job = signal<ImportStatus | null>(null);

  async submit(event: Event, form: HTMLFormElement) {
    event.preventDefault();
    if (this.busy() || this.job()) return;
    const data = new FormData(form);
    this.busy.set(true);
    this.message.set('Envoi du fichier…');
    try {
      const response = await this.session.post(this.path, data);
      if (!response.ok) throw new Error();
      const result: ImportStatus = await response.json();
      this.job.set(result);
      await this.check(result.id);
    } catch {
      this.message.set('Envoi impossible. Vérifiez le fichier et la disponibilité du validateur.');
    } finally { this.busy.set(false); }
  }

  async check(id: string) {
    this.busy.set(true);
    this.message.set('Validation du fichier en cours…');
    try {
      while (!this.destroy.destroyed) {
        const response = await fetch(this.path + '/' + id, { cache: 'no-store' });
        if (!response.ok) throw new Error();
        const result: ImportStatus = await response.json();
        this.job.set(result);
        if (result.status !== 'pending') {
          this.message.set(result.error || '');
          return;
        }
        await new Promise(resolve => setTimeout(resolve, 2000));
      }
    } catch { this.message.set('Vérification interrompue. Vous pouvez la reprendre.'); }
    finally { this.busy.set(false); }
  }

  async confirm(result: ImportStatus) {
    if (this.busy()) return;
    this.busy.set(true);
    try {
      const response = await this.session.post(this.path + '/' + result.id + '/confirm', { sourceSha256: result.sourceSha256 });
      if (!response.ok) throw new Error();
      this.job.set(await response.json());
      this.message.set('Réseau importé.');
      this.confirmed.emit();
    } catch { this.message.set('Confirmation interrompue. Réessayez.'); }
    finally { this.busy.set(false); }
  }

  reset(form: HTMLFormElement) {
    form.reset();
    this.job.set(null);
    this.message.set('');
  }
}
