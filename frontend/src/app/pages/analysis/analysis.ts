import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { AnalysisDetail, LlmTotals, Profile } from '../../core/models';
import { shortSha, until } from '../../core/util';
import { ArchitectureTab } from './architecture-tab';
import { CallsTab } from './calls-tab';
import { CodeTab } from './code-tab';
import { OverviewTab } from './overview-tab';
import { QualityTab } from './quality-tab';
import { SecurityTab } from './security-tab';

const TABS = [
  ['overview', "Vue d'ensemble"], ['architecture', 'Architecture & UML'], ['quality', 'Qualité'],
  ['security', 'Sécurité'], ['code', 'Code'], ['calls', 'Appels IA'],
] as const;

@Component({
  selector: 'app-analysis',
  imports: [DatePipe, RouterLink, OverviewTab, ArchitectureTab, QualityTab, SecurityTab, CodeTab, CallsTab],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="page">
      @if (a(); as a) {
        <h1>{{ a.repoName }}</h1>
        <div class="row-flex meta">
          @if (profile(); as p) { <span>Domaine : <strong>{{ p.domain }}</strong> <span class="badge ai">Déduit par l'IA</span></span> }
          <span>Branche : <code>{{ a.branch ?? '—' }}</code></span>
          <span>Commit : <code>{{ sha(a.commitSha) }}</code></span>
          <span>Analyse du {{ a.finishedAt ?? a.startedAt | date: 'dd/MM/yyyy HH:mm' }}</span>
          <span class="badge" [class.ok]="a.status === 'DONE'" [class.ko]="a.status === 'FAILED'">{{ a.status }}</span>
          @if (totals(); as t) { <span title="Coût IA de cette analyse">Coût IA : {{ t.count }} appels · {{ t.promptTokens + t.completionTokens }} tokens · {{ (t.durationMs / 1000).toFixed(1) }} s</span> }
        </div>
        @if (a.error) { <div class="alert">{{ a.error }}</div> }
      } @else { <h1>Analyse {{ id() }}</h1> }
      <nav class="tabs" aria-label="Onglets de la fiche">
        @for (t of tabs; track t[0]) {
          <a [routerLink]="[]" [queryParams]="{ tab: t[0] }" [class.active]="tab() === t[0]" [attr.aria-current]="tab() === t[0] ? 'page' : null">{{ t[1] }}</a>
        }
      </nav>
      @switch (tab()) {
        @case ('overview') { <app-overview-tab [analysisId]="id()" [steps]="a()?.steps ?? []" /> }
        @case ('architecture') { <app-architecture-tab [analysisId]="id()" /> }
        @case ('quality') { <app-quality-tab [analysisId]="id()" /> }
        @case ('security') { <app-security-tab [analysisId]="id()" /> }
        @case ('code') { <app-code-tab [analysisId]="id()" [path]="path()" [line]="line()" /> }
        @case ('calls') { <app-calls-tab [analysisId]="id()" /> }
      }
    </div>
  `,
  styles: `
    .meta { font-size: .9rem; margin-bottom: .6rem; }
    .tabs { display: flex; gap: .2rem; border-bottom: 3px solid var(--primary); margin: .8rem 0; flex-wrap: wrap; }
    .tabs a { padding: .3rem .9rem; text-decoration: none; border: 2px solid var(--border); border-bottom: 0; border-radius: 6px 6px 0 0; color: var(--primary); background: #f1f4f9; }
    .tabs a.active { background: var(--primary); color: #fff; border-color: var(--primary); font-weight: 700; }
  `,
})
export class AnalysisPage {
  private api = inject(ApiService);
  private route = inject(ActivatedRoute);
  readonly tabs = TABS;
  private params = toSignal(this.route.paramMap, { requireSync: true });
  private query = toSignal(this.route.queryParamMap, { requireSync: true });
  readonly id = computed(() => Number(this.params().get('id')));
  readonly tab = computed(() => this.query().get('tab') ?? 'overview');
  readonly path = computed(() => this.query().get('path'));
  readonly line = computed(() => { const l = Number(this.query().get('line')); return l > 0 ? l : null; });
  readonly a = signal<AnalysisDetail | null>(null);
  readonly profile = signal<Profile | null>(null);
  readonly totals = signal<LlmTotals | null>(null);
  sha = shortSha;

  constructor() {
    effect((oc) => {
      const id = this.id();
      this.a.set(null); this.profile.set(null); this.totals.set(null);
      this.api.analysis(id).pipe(until(oc)).subscribe({ next: (a) => this.a.set(a), error: () => undefined });
      this.api.inventory(id).pipe(until(oc)).subscribe({ next: (i) => this.profile.set(i.profile), error: () => undefined });
      this.api.llmCalls(id).pipe(until(oc)).subscribe({ next: (c) => this.totals.set(c.totals), error: () => undefined });
    });
  }
}
