import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { SILENT } from './api.service';

@Injectable({ providedIn: 'root' })
export class ErrorService {
  readonly messages = signal<string[]>([]);
  push(m: string) { this.messages.update((l) => (l.includes(m) ? l : [...l, m])); }
  clear(i: number) { this.messages.update((l) => l.filter((_, k) => k !== i)); }
}

export function errorMessage(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const body = e.error as { error?: string } | string | null;
    if (body && typeof body === 'object' && body.error) return body.error;
    if (e.status === 0) return 'Le serveur est injoignable (backend arrêté ?).';
    return `Erreur ${e.status} sur ${e.url ?? 'la requête'}`;
  }
  return e instanceof Error ? e.message : String(e);
}

export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const errors = inject(ErrorService);
  return next(req).pipe(
    catchError((e) => {
      if (!req.context.get(SILENT)) errors.push(errorMessage(e));
      return throwError(() => e);
    }),
  );
};
