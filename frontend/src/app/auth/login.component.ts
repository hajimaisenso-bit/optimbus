import { Component, inject, input, output, signal } from '@angular/core';
import { SessionService } from './session.service';

@Component({
  selector: 'app-login',
  standalone: true,
  styles: [`
    :host {
      display: block;
      width: 100%;
      max-width: 400px;
    }

    .login-card {
      background: var(--ct-surface);
      border: 1px solid var(--ct-border);
      border-radius: var(--ct-radius-lg);
      box-shadow: 0 18px 40px #20262b14;
      overflow: hidden;
    }

    .login-brand {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 18px 24px;
      background: var(--ct-rail);
      color: #ffffff;
    }

    .brand-mark {
      font-size: 1.45rem;
      font-weight: 800;
      letter-spacing: -.04em;
    }

    .brand-mark span {
      color: var(--ct-yellow);
    }

    .brand-sub {
      font-size: .74rem;
      color: #b4bec2;
      font-weight: 600;
    }

    .login-body {
      padding: 24px;
    }

    h1 {
      font-size: 1.25rem;
      font-weight: 800;
      letter-spacing: -.025em;
      margin-bottom: 4px;
    }

    .login-lead {
      font-size: .82rem;
      color: var(--ct-ink-muted);
      margin-bottom: 18px;
      line-height: 1.45;
    }

    fieldset {
      display: grid;
      gap: 14px;
      border: 0;
      padding: 0;
      margin: 0;
    }

    .field {
      display: grid;
      gap: 6px;
    }

    label {
      font-size: .78rem;
      font-weight: 700;
      color: var(--ct-ink);
    }

    input {
      width: 100%;
      min-height: 44px;
      padding: 0 12px;
      border: 1px solid var(--ct-border-strong);
      border-radius: var(--ct-radius-md);
      background: var(--ct-surface);
      font-size: .88rem;
      transition: border-color 140ms ease, box-shadow 140ms ease;
    }

    input:focus {
      outline: none;
      border-color: var(--ct-info);
      box-shadow: 0 0 0 3px #28639522;
    }

    button.primary {
      width: 100%;
      min-height: 44px;
      margin-top: 4px;
      border: 1px solid #d5aa00;
      border-radius: var(--ct-radius-md);
      background: var(--ct-yellow);
      color: var(--ct-ink);
      font-size: .88rem;
      font-weight: 800;
      transition: background-color 140ms ease;
    }

    button.primary:hover:enabled {
      background: var(--ct-yellow-hover);
    }

    button.primary:disabled {
      opacity: .65;
    }

    .login-feedback {
      margin-top: 12px;
      min-height: 1.4em;
      font-size: .8rem;
      font-weight: 600;
      color: var(--ct-crit);
      text-align: center;
    }

    .login-feedback.is-info {
      color: var(--ct-ink-muted);
    }
  `],
  template: `
    <section class="login-card" aria-labelledby="login-title">
      <div class="login-brand">
        <div class="brand-mark">ct<span>.</span> CasaTransit</div>
        <span class="brand-sub">Casablanca</span>
      </div>
      <div class="login-body">
        <h1 id="login-title">Connexion exploitation</h1>
        <p class="login-lead">Accédez à l’atlas du réseau de bus, au poste de contrôle et aux archives de simulation.</p>
        <form (submit)="login($event, password)" aria-describedby="feedback">
          <fieldset [disabled]="busy()">
            <div class="field">
              <label for="username">Identifiant (défaut : operator)</label>
              <input id="username" name="username" autocomplete="username" value="operator" placeholder="operator" required maxlength="160">
            </div>
            <div class="field">
              <label for="password">Mot de passe (défaut : operator)</label>
              <input #password id="password" name="password" type="password" value="operator" autocomplete="current-password" required maxlength="512">
            </div>
            <button class="primary" type="submit">{{ busy() ? 'Connexion en cours…' : 'Se connecter' }}</button>
          </fieldset>
        </form>
      </div>
    </section>
    <p id="feedback" class="login-feedback" [class.is-info]="!message() && !!notice()" role="status" aria-live="polite">
      {{ message() ?? notice() }}
    </p>
  `,
})
export class LoginComponent {
  private readonly session = inject(SessionService);
  readonly notice = input('');
  readonly loginStarted = output<void>();
  readonly busy = signal(false);
  readonly message = signal<string | null>(null);

  async login(event: Event, password: HTMLInputElement) {
    event.preventDefault();
    const form = event.currentTarget as HTMLFormElement;
    if (this.busy() || !form.reportValidity()) return;
    const data = new FormData(form);
    this.busy.set(true);
    this.message.set('');
    this.loginStarted.emit();
    try {
      const accepted = await this.session.login(String(data.get('username')), String(data.get('password')));
      if (!accepted) this.message.set('Identifiant ou mot de passe incorrect.');
    } catch {
      this.message.set('Connexion indisponible. Réessayez.');
    } finally {
      data.delete('password');
      password.value = '';
      this.busy.set(false);
    }
  }
}
