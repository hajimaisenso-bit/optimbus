import { Component, HostListener, inject, resource, signal } from '@angular/core';
import {
  LucideHistory,
  LucideLogOut,
  LucidePanelLeftClose,
  LucidePanelLeftOpen,
  LucideRadio,
  LucideRoute,
} from '@lucide/angular';
import { NetworkCatalogueComponent } from './catalogue/network-catalogue.component';
import { PilotReplayComponent } from './tracking/pilot-replay.component';
import { LiveControlComponent } from './tracking/live-control.component';
import { LoginComponent } from './auth/login.component';
import { SessionService } from './auth/session.service';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [
    LoginComponent,
    NetworkCatalogueComponent,
    PilotReplayComponent,
    LiveControlComponent,
    LucideRoute,
    LucideRadio,
    LucideHistory,
    LucideLogOut,
    LucidePanelLeftClose,
    LucidePanelLeftOpen,
  ],
  styles: [`
    :host {
      display: block;
      min-height: 100dvh;
      background: var(--ct-canvas);
      color: var(--ct-ink);
    }

    .auth-shell {
      min-height: 100dvh;
      display: grid;
      place-items: center;
      padding: 24px 16px;
      background:
        radial-gradient(circle at 18% 12%, #f5c40014 0, transparent 42%),
        linear-gradient(180deg, #f6f7f5 0%, #eef0ed 100%);
    }

    .session-loading {
      display: inline-flex;
      align-items: center;
      gap: 10px;
      padding: 12px 18px;
      background: var(--ct-surface);
      border: 1px solid var(--ct-border);
      border-radius: var(--ct-radius-md);
      font-size: .86rem;
      font-weight: 600;
      color: var(--ct-ink-muted);
    }

    .app-shell {
      display: grid;
      grid-template-columns: 212px minmax(0, 1fr);
      height: 100dvh;
      overflow: hidden;
      background: var(--ct-canvas);
    }

    .app-shell.rail-collapsed {
      grid-template-columns: 64px minmax(0, 1fr);
    }

    .navigation-rail {
      position: relative;
      z-index: 20;
      display: flex;
      flex-direction: column;
      gap: 6px;
      padding: 14px 10px 12px;
      background: var(--ct-rail);
      color: #f3f5f4;
      border-right: 1px solid #161b1f;
      min-width: 0;
    }

    .rail-collapsed .navigation-rail {
      padding: 14px 8px 12px;
      align-items: center;
    }

    .rail-top {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      padding: 2px 4px 12px;
      margin-bottom: 4px;
      border-bottom: 1px solid var(--ct-rail-border);
    }

    .rail-collapsed .rail-top {
      flex-direction: column;
      padding: 2px 0 10px;
      gap: 8px;
    }

    .rail-brand {
      display: inline-flex;
      align-items: baseline;
      gap: 8px;
      color: #ffffff;
      text-decoration: none;
      min-width: 0;
    }

    .rail-mark {
      font-size: 1.38rem;
      font-weight: 800;
      letter-spacing: -.04em;
      line-height: 1;
    }

    .rail-mark span {
      color: var(--ct-yellow);
    }

    .rail-wordmark {
      font-size: .84rem;
      font-weight: 750;
      letter-spacing: -.01em;
      color: #e6eaeb;
    }

    .rail-toggle {
      display: grid;
      place-items: center;
      width: 30px;
      height: 30px;
      padding: 0;
      border: 1px solid var(--ct-rail-border);
      border-radius: var(--ct-radius-sm);
      background: transparent;
      color: #b4bec2;
      flex-shrink: 0;
      transition: background-color 140ms ease, color 140ms ease;
    }

    .rail-toggle:hover {
      background: var(--ct-rail-hover);
      color: #ffffff;
    }

    .rail-toggle svg {
      width: 16px;
      height: 16px;
      stroke-width: 1.8;
    }

    .rail-group-label {
      padding: 8px 8px 3px;
      font-size: .64rem;
      font-weight: 750;
      letter-spacing: .07em;
      text-transform: uppercase;
      color: #8c989c;
    }

    .rail-nav-list {
      display: grid;
      gap: 3px;
      width: 100%;
    }

    .rail-link {
      display: flex;
      align-items: center;
      gap: 10px;
      min-height: 40px;
      padding: 0 10px;
      border-radius: var(--ct-radius-md);
      color: #d6dde0;
      text-decoration: none;
      font-size: .82rem;
      font-weight: 600;
      white-space: nowrap;
      transition: background-color 140ms ease, color 140ms ease;
    }

    .rail-collapsed .rail-link {
      justify-content: center;
      padding: 0;
      width: 44px;
      height: 44px;
      margin-inline: auto;
    }

    .rail-link svg {
      width: 18px;
      height: 18px;
      flex-shrink: 0;
      stroke-width: 1.85;
    }

    .rail-link:hover {
      background: var(--ct-rail-hover);
      color: #ffffff;
    }

    .rail-link[aria-current=page] {
      background: var(--ct-yellow);
      color: var(--ct-ink);
      font-weight: 750;
    }

    .rail-link[aria-current=page]:hover {
      background: var(--ct-yellow-hover);
      color: var(--ct-ink);
    }

    .rail-footer {
      margin-top: auto;
      padding-top: 10px;
      border-top: 1px solid var(--ct-rail-border);
      width: 100%;
    }

    .rail-profile {
      position: relative;
      width: 100%;
    }

    .rail-profile summary {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 6px 8px;
      border-radius: var(--ct-radius-md);
      cursor: pointer;
      list-style: none;
      color: #eef2f3;
      transition: background-color 140ms ease;
    }

    .rail-collapsed .rail-profile summary {
      justify-content: center;
      padding: 4px;
    }

    .rail-profile summary::-webkit-details-marker {
      display: none;
    }

    .rail-profile[open] summary,
    .rail-profile summary:hover {
      background: var(--ct-rail-hover);
    }

    .avatar-badge {
      display: grid;
      place-items: center;
      width: 32px;
      height: 32px;
      border-radius: 50%;
      background: #333e45;
      border: 1px solid #526068;
      color: var(--ct-yellow);
      font-size: .8rem;
      font-weight: 800;
      flex-shrink: 0;
    }

    .profile-copy {
      display: grid;
      min-width: 0;
      line-height: 1.25;
    }

    .profile-copy strong {
      font-size: .78rem;
      font-weight: 700;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .profile-copy small {
      font-size: .67rem;
      color: #9ba6aa;
    }

    .rail-profile-menu {
      position: absolute;
      left: 0;
      bottom: calc(100% + 8px);
      width: 216px;
      padding: 10px;
      background: var(--ct-surface);
      color: var(--ct-ink);
      border: 1px solid var(--ct-border);
      border-radius: var(--ct-radius-lg);
      box-shadow: 0 12px 28px #20262b29;
    }

    .rail-collapsed .rail-profile-menu {
      left: 54px;
      bottom: 0;
    }

    .rail-profile-menu .menu-person {
      padding: 4px 6px 8px;
      margin-bottom: 6px;
      border-bottom: 1px solid var(--ct-border);
    }

    .rail-profile-menu strong {
      display: block;
      font-size: .82rem;
      font-weight: 750;
    }

    .rail-profile-menu small {
      display: block;
      margin-top: 2px;
      font-size: .7rem;
      color: var(--ct-ink-muted);
    }

    .rail-profile-menu button {
      display: flex;
      align-items: center;
      gap: 8px;
      width: 100%;
      min-height: 38px;
      padding: 0 10px;
      border: 1px solid var(--ct-border);
      border-radius: var(--ct-radius-md);
      background: var(--ct-surface);
      color: var(--ct-ink);
      font-size: .78rem;
      font-weight: 650;
      text-align: left;
    }

    .rail-profile-menu button:hover:enabled {
      background: var(--ct-muted);
    }

    .rail-profile-menu button svg {
      width: 15px;
      height: 15px;
      color: var(--ct-ink-muted);
    }

    .shell-stage {
      min-width: 0;
      min-height: 0;
      height: 100%;
      display: grid;
      grid-template-rows: minmax(0, 1fr);
      overflow: hidden;
    }

    .toast-feedback {
      position: fixed;
      z-index: 40;
      right: 16px;
      bottom: 16px;
      padding: 10px 14px;
      background: var(--ct-rail);
      color: #ffffff;
      border-radius: var(--ct-radius-md);
      font-size: .8rem;
      font-weight: 600;
      box-shadow: 0 10px 24px #20262b30;
    }

    .toast-feedback:empty {
      display: none;
    }

    @media (max-width: 720px) {
      .app-shell,
      .app-shell.rail-collapsed {
        grid-template-columns: minmax(0, 1fr);
        grid-template-rows: auto minmax(0, 1fr);
        height: auto;
        min-height: 100dvh;
        overflow: visible;
      }

      .navigation-rail {
        flex-direction: row;
        align-items: center;
        justify-content: space-between;
        padding: 8px 12px;
        border-right: 0;
        border-bottom: 1px solid #161b1f;
        gap: 8px;
      }

      .rail-top {
        padding: 0;
        margin: 0;
        border: 0;
      }

      .rail-wordmark,
      .rail-toggle,
      .rail-group-label,
      .profile-copy {
        display: none;
      }

      .rail-nav-list {
        display: flex;
        align-items: center;
        gap: 4px;
        width: auto;
        overflow-x: auto;
      }

      .rail-link,
      .rail-collapsed .rail-link {
        width: auto;
        height: 36px;
        min-height: 36px;
        padding: 0 10px;
        font-size: .76rem;
        gap: 6px;
      }

      .rail-link span {
        display: inline;
      }

      .rail-footer {
        margin-top: 0;
        padding-top: 0;
        border-top: 0;
        width: auto;
      }

      .rail-profile summary,
      .rail-collapsed .rail-profile summary {
        padding: 2px;
      }

      .rail-profile-menu,
      .rail-collapsed .rail-profile-menu {
        left: auto;
        right: 0;
        bottom: auto;
        top: calc(100% + 8px);
      }

      .shell-stage {
        height: auto;
        overflow: visible;
      }
    }
  `],
  template: `
    @if (loading()) {
      <main class="auth-shell">
        <p class="session-loading" role="status">Vérification de la session…</p>
      </main>
    } @else if (session.staff(); as person) {
      <div class="app-shell" [class.rail-collapsed]="railCollapsed()">
        <nav class="navigation-rail" aria-label="Navigation de CasaTransit">
          <div class="rail-top">
            <a class="rail-brand" href="#catalogue" aria-label="CasaTransit — Réseau">
              <span class="rail-mark">ct<span>.</span></span>
              @if (!railCollapsed()) {
                <span class="rail-wordmark">CasaTransit</span>
              }
            </a>
            <button
              class="rail-toggle"
              type="button"
              [attr.aria-label]="railCollapsed() ? 'Développer le menu latéral' : 'Réduire le menu latéral'"
              [attr.title]="railCollapsed() ? 'Développer le menu' : 'Réduire le menu'"
              (click)="toggleRail()"
            >
              @if (railCollapsed()) {
                <svg lucidePanelLeftOpen aria-hidden="true"></svg>
              } @else {
                <svg lucidePanelLeftClose aria-hidden="true"></svg>
              }
            </button>
          </div>

          @if (!railCollapsed()) {
            <span class="rail-group-label">Atlas réseau</span>
          }
          <div class="rail-nav-list">
            <a
              class="rail-link"
              href="#catalogue"
              [attr.aria-current]="archiveOpen() || controlOpen() ? null : 'page'"
              [title]="railCollapsed() ? 'Réseau' : ''"
            >
              <svg lucideRoute aria-hidden="true"></svg>
              @if (!railCollapsed()) {
                <span>Réseau</span>
              }
            </a>
          </div>

          @if (person.permissions.includes('RUN_READ')) {
            @if (!railCollapsed()) {
              <span class="rail-group-label">Exploitation</span>
            }
            <div class="rail-nav-list">
              <a
                class="rail-link"
                href="#controle"
                [attr.aria-current]="controlOpen() ? 'page' : null"
                [title]="railCollapsed() ? 'Poste de contrôle' : ''"
              >
                <svg lucideRadio aria-hidden="true"></svg>
                @if (!railCollapsed()) {
                  <span>Poste de contrôle</span>
                }
              </a>
              <a
                class="rail-link"
                href="#historique"
                [attr.aria-current]="archiveOpen() ? 'page' : null"
                [title]="railCollapsed() ? 'Historique et replay' : ''"
              >
                <svg lucideHistory aria-hidden="true"></svg>
                @if (!railCollapsed()) {
                  <span>Historique et replay</span>
                }
              </a>
            </div>
          }

          <div class="rail-footer">
            <details class="rail-profile">
              <summary [attr.aria-label]="'Profil de ' + person.displayName" [title]="person.displayName">
                <span class="avatar-badge">{{ person.displayName.slice(0, 1).toUpperCase() }}</span>
                @if (!railCollapsed()) {
                  <span class="profile-copy">
                    <strong>{{ person.displayName }}</strong>
                    <small>Exploitation · Casablanca</small>
                  </span>
                }
              </summary>
              <div class="rail-profile-menu">
                <div class="menu-person">
                  <strong>{{ person.displayName }}</strong>
                  <small>Session d’exploitation</small>
                </div>
                <button type="button" [disabled]="busy()" (click)="logout()">
                  <svg lucideLogOut aria-hidden="true"></svg>
                  <span>Se déconnecter</span>
                </button>
              </div>
            </details>
          </div>
        </nav>

        <div class="shell-stage">
          <app-network-catalogue
            [hidden]="(archiveOpen() || controlOpen()) && person.permissions.includes('RUN_READ')"
            [satelliteStyleUrl]="mapConfig.hasValue() ? mapConfig.value().satelliteStyleUrl : undefined"
            [terrainUrl]="mapConfig.hasValue() ? mapConfig.value().terrainUrl : undefined"
          />
          @if (controlOpen() && person.permissions.includes('RUN_READ')) {
            <app-live-control
              [networkAllowed]="person.permissions.includes('NETWORK_READ')"
              [satelliteStyleUrl]="mapConfig.hasValue() ? mapConfig.value().satelliteStyleUrl : undefined"
              [terrainUrl]="mapConfig.hasValue() ? mapConfig.value().terrainUrl : undefined"
            />
          } @else if (archiveOpen() && person.permissions.includes('RUN_READ')) {
            <app-pilot-replay
              [satelliteStyleUrl]="mapConfig.hasValue() ? mapConfig.value().satelliteStyleUrl : undefined"
              [terrainUrl]="mapConfig.hasValue() ? mapConfig.value().terrainUrl : undefined"
            />
          }
        </div>
      </div>
      <p id="feedback" class="toast-feedback" role="status" aria-live="polite">{{ message() }}</p>
    } @else {
      <main class="auth-shell">
        <app-login [notice]="message()" (loginStarted)="message.set('')" />
      </main>
    }
  `,
})
export class AppComponent {
  readonly session = inject(SessionService);
  readonly archiveOpen = signal(this.isArchiveLocation());
  readonly controlOpen = signal(this.isControlLocation());
  readonly railCollapsed = signal(typeof window !== 'undefined' && window.innerWidth < 1180);
  readonly mapConfig = resource({
    params: () => (this.session.staff() ? true : undefined),
    loader: async ({ abortSignal }) => {
      const response = await fetch('/api/v1/staff/map-config', { signal: abortSignal });
      if (!response.ok) return {};
      return (await response.json()) as { satelliteStyleUrl?: string; terrainUrl?: string };
    },
  });

  @HostListener('window:hashchange')
  readPage() {
    this.archiveOpen.set(this.isArchiveLocation());
    this.controlOpen.set(this.isControlLocation());
  }

  private isControlLocation() {
    return location.hash === '#controle' || location.hash.startsWith('#controle/vehicule/');
  }

  private isArchiveLocation() {
    return ['#historique', '#suivi'].includes(location.hash);
  }

  readonly loading = signal(true);
  readonly busy = signal(false);
  readonly message = signal('');

  constructor() {
    void this.restore();
  }

  toggleRail() {
    this.railCollapsed.update(v => !v);
    requestAnimationFrame(() => window.dispatchEvent(new Event('resize')));
  }

  private async restore() {
    try {
      if (!(await this.session.restore())) this.message.set('Connexion indisponible. Réessayez.');
    } catch {
      this.message.set('Connexion indisponible. Vérifiez que le backend est démarré.');
    } finally {
      this.loading.set(false);
    }
  }

  async logout() {
    if (this.busy()) return;
    this.busy.set(true);
    this.message.set('');
    try {
      await this.session.logout();
      this.message.set('Session fermée.');
    } catch {
      this.message.set('Déconnexion non confirmée. Réessayez.');
    } finally {
      this.busy.set(false);
    }
  }
}
