import { MonoTypeOperatorFunction, Subject, takeUntil } from 'rxjs';
export const SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'];
export const sevRank = (s?: string | null) => { const i = SEVERITIES.indexOf((s ?? '').toUpperCase()); return i < 0 ? 9 : i; };
export const sevClass = (s?: string | null) => 'sev sev-' + (s ?? 'none').toLowerCase();
export const shortSha = (s?: string | null) => (s ? s.slice(0, 7) : '—');
export function download(name: string, data: Blob | string, type = 'text/plain') {
  const blob = typeof data === 'string' ? new Blob([data], { type }) : data;
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}
export const objEntries = (o: Record<string, number> | null | undefined) =>
  Object.entries(o ?? {}).sort((a, b) => b[1] - a[1]);

/** Annule la requête en cours quand l'effet est relancé ou détruit (une réponse ancienne n'écrase jamais la nouvelle). */
export function until<T>(onCleanup: (fn: () => void) => void): MonoTypeOperatorFunction<T> {
  const stop = new Subject<void>();
  onCleanup(() => stop.next());
  return takeUntil(stop);
}
