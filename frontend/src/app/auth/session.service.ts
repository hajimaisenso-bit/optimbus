import { Injectable, signal } from '@angular/core';

export interface Staff {
  id: string;
  displayName: string;
  roles: string[];
  permissions: string[];
  locale: 'fr' | 'ar';
}

@Injectable({ providedIn: 'root' })
export class SessionService {
  private readonly currentStaff = signal<Staff | null>(null);
  readonly staff = this.currentStaff.asReadonly();

  async restore(): Promise<boolean> {
    const response = await fetch('/api/v1/auth/me', { cache: 'no-store' });
    if (response.ok) this.currentStaff.set(await response.json());
    else if (response.status === 401) this.currentStaff.set(null);
    return response.ok || response.status === 401;
  }

  async login(username: string, password: string): Promise<boolean> {
    const response = await this.post('/api/v1/auth/login', { username, password });
    if (response.status === 401) return false;
    if (!response.ok) throw new Error('Login unavailable');
    this.currentStaff.set(await response.json());
    return true;
  }

  async logout(): Promise<void> {
    const response = await this.post('/api/v1/auth/logout');
    if (!response.ok && response.status !== 401) throw new Error('Logout not confirmed');
    this.currentStaff.set(null);
  }

  async post(path: string, body?: object | FormData): Promise<Response> {
    const csrf = await fetch('/api/v1/auth/csrf', { cache: 'no-store' });
    if (!csrf.ok) throw new Error('CSRF unavailable');
    const token: { headerName: string; token: string } = await csrf.json();
    return fetch(path, {
      method: 'POST',
      headers: body instanceof FormData ? { [token.headerName]: token.token } : { 'Content-Type': 'application/json', [token.headerName]: token.token },
      body: body instanceof FormData ? body : body ? JSON.stringify(body) : undefined,
    });
  }
}
