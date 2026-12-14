import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AnalysisDetail, Repo, StartResult, SyncStatus } from '../core/models';

const icon = (s: string) => ({ DONE: '✅', FAILED: '❌', ERROR: '❌', SKIPPED: '⏭', RUNNING: '⏳', PENDING: '⏳' } as Record<string, string>)[s] ?? '•';

@Component({
  selector: 'app-repos',
  imports: [FormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      <h1>Dépôts</h1>
      @if (sync(); as s) {
        @if (s.lastSyncAt) { <p class="muted">Dernière synchronisation : {{ s.lastSyncAt }}</p> }
        @for (e of s.errors; track $index) { <div class="alert">{{ e }}</div> }
      }
      <div class="row-flex">
        <button type="button" (click)="load(true)" [disabled]="loading()">Actualiser</button>
        <button type="button" (click)="analyzeSelection()" [disabled]="!selected().size">Analyser la sélection ({{ selected().size }})</button>
        <button type="button" class="secondary" (click)="showLocal.set(!showLocal())" [attr.aria-expanded]="showLocal()">Ajouter un dépôt local {{ showLocal() ? '▲' : '▼' }}</button>
        @if (loading()) { <span class="muted" role="status">Chargement…</span> }
      </div>
      @if (showLocal()) {
        <form class="card row-flex" (ngSubmit)="addLocal()">
          <label>Nom <input type="text" name="n" [(ngModel)]="local.name" required /></label>
          <label>Chemin <input type="text" name="p" size="40" [(ngModel)]="local.path" required /></label>
          <label>Branche <input type="text" name="b" [(ngModel)]="local.branch" required /></label>
          <button type="submit">Ajouter</button>
        </form>
      }
      @for (m of messages(); track $index) { <div class="notice" role="status">{{ m }}</div> }
      <div class="table-wrap"><table>
        <thead><tr><th></th><th>Nom</th><th>Langage</th><th>Taille</th><th>Mise à jour</th><th>Dernière analyse</th><th>Action</th></tr></thead>
        <tbody>
        @for (r of repos(); track r.id) {
          <tr>
            <td><input type="checkbox" [checked]="selected().has(r.id)" (change)="toggle(r.id)" [attr.aria-label]="'Sélectionner ' + r.name" /></td>
            <td><strong>{{ r.name }}</strong> @if (r.private) { <span class="badge">privé</span> } @if (r.source === 'GITLAB') { <span class="badge">GitLab</span> } @if (r.source === 'LOCAL') { <span class="badge">local</span> }</td>
            <td>{{ r.mainLanguage ?? '—' }}</td>
            <td>{{ size(r.sizeKb) }}</td>
            <td>{{ r.pushedAt ? r.pushedAt.slice(0, 10) : '—' }}</td>
            <td>
              @if (r.latestAnalysis; as a) {
                <span class="badge" [class.ok]="a.status === 'DONE'" [class.ko]="a.status === 'FAILED'">{{ a.status }}</span>
                @if (a.status === 'DONE') { <a [routerLink]="['/analyses', a.id]">Voir la fiche</a> }
              } @else { <span class="muted">jamais</span> }
              @if (progress()[r.id]; as p) {
                <ul class="steps">
                  @for (s of p.steps; track s.step) { <li>{{ icon(s.status) }} {{ s.step }} @if (s.message) { <span [class.err]="s.status === 'FAILED' || s.status === 'ERROR'">— {{ s.message }}</span> }</li> }
                </ul>
                @if (p.error) { <div class="alert">{{ p.error }}</div> }
                @if (p.status === 'DONE') { <a [routerLink]="['/analyses', p.id]">Ouvrir la fiche</a> }
              }
            </td>
            <td class="row-flex">
              <button type="button" class="small" (click)="analyze(r)">Analyser</button>
              <label class="muted"><input type="checkbox" [checked]="force().has(r.id)" (change)="toggleForce(r.id)" /> forcer</label>
            </td>
          </tr>
        } @empty { <tr><td colspan="7" class="muted">Aucun dépôt. Utilisez « Actualiser » pour recharger la liste ou ajoutez un dépôt local.</td></tr> }
        </tbody>
      </table></div>
    </div>
  `,
  styles: `.steps { list-style: none; margin: .3rem 0; padding: 0; font-size: .85rem; } .err { color: var(--danger); }`,
})
export class ReposPage {
  private api = inject(ApiService);
  readonly repos = signal<Repo[]>([]);
  readonly loading = signal(false);
  readonly selected = signal(new Set<number>());
  readonly force = signal(new Set<number>());
  readonly messages = signal<string[]>([]);
  readonly showLocal = signal(false);
  readonly progress = signal<Record<number, AnalysisDetail>>({});
  readonly sync = signal<SyncStatus | null>(null);
  local = { name: '', path: '', branch: 'main' };
  icon = icon;
  private watched = new Map<number, number>(); // analysisId -> repoId
  private timer: ReturnType<typeof setInterval> | null = null;
  private refreshTimer: ReturnType<typeof setInterval> | null = null;
  private handleFocus = () => this.load(false, true);

  constructor() {
    this.load(false);
    const destroyRef = inject(DestroyRef);
    // Rafraîchissement silencieux : toutes les 60 s et au retour de focus de la fenêtre.
    this.refreshTimer = setInterval(() => this.load(false, true), 60_000);
    window.addEventListener('focus', this.handleFocus);
    destroyRef.onDestroy(() => {
      this.timer && clearInterval(this.timer);
      this.refreshTimer && clearInterval(this.refreshTimer);
      window.removeEventListener('focus', this.handleFocus);
    });
  }

  load(refresh: boolean, quiet = false) {
    // Un rafraîchissement silencieux ne démarre pas si un chargement est déjà en cours.
    if (quiet && this.loading()) return;
    if (!quiet) this.loading.set(true);
    // Appels périodiques silencieux : pas de bannière d'erreur globale.
    this.api.repos(refresh, quiet).subscribe({
      next: (r) => {
        this.repos.set(r);
        if (!quiet) this.loading.set(false);
        const known = new Set(r.map((x) => x.id));
        this.selected.update((s) => { const n = new Set([...s].filter((id) => known.has(id))); return n.size === s.size ? s : n; });
        r.forEach((x) => x.latestAnalysis && ['PENDING', 'RUNNING'].includes(x.latestAnalysis.status) && this.watch(x.latestAnalysis.id, x.id));
        this.api.getSyncStatus().subscribe({ next: (s) => this.sync.set(s), error: () => undefined });
      },
      error: () => { if (!quiet) this.loading.set(false); },
    });
  }

  size(kb?: number) { return kb == null ? '—' : kb > 1024 ? (kb / 1024).toFixed(1) + ' Mo' : kb + ' Ko'; }
  toggle(id: number) { this.selected.update((s) => { const n = new Set(s); n.has(id) ? n.delete(id) : n.add(id); return n; }); }
  toggleForce(id: number) { this.force.update((s) => { const n = new Set(s); n.has(id) ? n.delete(id) : n.add(id); return n; }); }

  analyze(r: Repo) {
    this.api.startAnalysis(r.id, this.force().has(r.id)).subscribe({ next: (res) => this.started(r, res), error: () => undefined });
  }
  analyzeSelection() {
    const ids = [...this.selected()];
    this.api.batch(ids).subscribe({ next: (res) => res.forEach((x, i) => this.started(this.repos().find((r) => r.id === ids[i]), x)), error: () => undefined });
  }
  private started(r: Repo | undefined, res: StartResult) {
    const name = r?.name ?? 'dépôt';
    if (res.reused) this.messages.update((m) => [...m, `${name} : résultat réutilisé (même commit)`]);
    if (r) {
      this.repos.update((l) => l.map((x) => (x.id === r.id ? { ...x, latestAnalysis: { id: res.analysis.id, status: res.analysis.status, commitSha: res.analysis.commitSha, finishedAt: res.analysis.finishedAt } } : x)));
      this.watch(res.analysis.id, r.id);
    }
  }

  private watch(analysisId: number, repoId: number) {
    this.watched.set(analysisId, repoId);
    this.poll();
    this.timer ??= setInterval(() => this.poll(), 2000);
  }
  private inFlight = new Set<number>();
  private poll() {
    for (const [aid, rid] of [...this.watched]) {
      if (this.inFlight.has(aid)) continue; // pas de chevauchement
      this.inFlight.add(aid);
      this.api.analysis(aid, true).subscribe({
        next: (a) => {
          this.inFlight.delete(aid);
          this.progress.update((p) => ({ ...p, [rid]: a }));
          this.repos.update((l) => l.map((x) => (x.id === rid ? { ...x, latestAnalysis: { id: a.id, status: a.status, commitSha: a.commitSha, finishedAt: a.finishedAt } } : x)));
          if (!['PENDING', 'RUNNING'].includes(a.status)) { this.watched.delete(aid); this.stopIfIdle(); }
        },
        error: () => { this.inFlight.delete(aid); this.watched.delete(aid); this.stopIfIdle(); },
      });
    }
  }
  private stopIfIdle() {
    if (!this.watched.size && this.timer) { clearInterval(this.timer); this.timer = null; }
  }

  addLocal() {
    this.api.addLocal(this.local).subscribe({ next: (r) => { this.messages.update((m) => [...m, `Dépôt local « ${r.name} » ajouté`]); this.load(false); }, error: () => undefined });
  }
}
