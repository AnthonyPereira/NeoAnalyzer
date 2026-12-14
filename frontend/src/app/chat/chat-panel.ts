import { ChangeDetectionStrategy, Component, ElementRef, afterRenderEffect, effect, inject, input, output, signal, viewChild } from '@angular/core';
import { until } from '../core/util';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { errorMessage } from '../core/errors';
import { ChatAnswer, ChatSource } from '../core/models';

interface Msg { role: 'user' | 'bot'; text: string; answer?: ChatAnswer; error?: boolean }

@Component({
  selector: 'app-chat-panel',
  imports: [FormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <aside aria-label="Assistant">
      <div class="head"><strong>Assistant</strong><button type="button" class="small secondary" (click)="closed.emit()" aria-label="Fermer l'assistant">×</button></div>
      <p class="muted ctx">Contexte : {{ analysisId() == null ? 'tout le patrimoine' : (repoName() ?? 'analyse ' + analysisId()) }}</p>
      <div class="chips">
        @for (s of suggestions(); track s) { <button type="button" class="chip" (click)="ask(s)" [disabled]="loading()">{{ s }}</button> }
      </div>
      <div class="msgs" role="log" aria-live="polite" #msgsEl>
        @for (m of messages(); track $index) {
          <div class="msg" [class.user]="m.role === 'user'">
            @if (m.answer; as a) {
              <span class="badge" [class.fact]="a.kind === 'FACT'" [class.ai]="a.kind === 'DEDUCTION'" [class.warn]="a.kind === 'NOT_FOUND'">{{ kindLabel(a.kind) }}</span>
            }
            <div class="text" [class.err]="m.error">{{ m.text }}</div>
            @if (m.answer; as a) {
              @for (s of a.sources; track $index) {
                @if (link(s); as l) { <a class="source" [routerLink]="l.route" [queryParams]="l.query">@if (s.excerptNumber != null) { [{{ s.excerptNumber }}] }{{ s.label }}</a> }
                @else { <span class="source">@if (s.excerptNumber != null) { [{{ s.excerptNumber }}] }{{ s.label }}</span> }
              }
              <div class="muted small">{{ a.durationMs }} ms@if (a.recorded) { <span class="badge ok">Réponse enregistrée</span> }</div>
            }
          </div>
        }
        @if (loading()) { <div class="muted" role="status">Réflexion en cours…</div> }
      </div>
      <form (ngSubmit)="ask(question())">
        <input type="text" name="q" [ngModel]="question()" (ngModelChange)="question.set($event)" placeholder="Poser une question…" aria-label="Question" />
        <button type="submit" [disabled]="loading() || !question().trim()">Envoyer</button>
      </form>
    </aside>
  `,
  styles: `
    aside { width: 400px; flex: none; position: sticky; top: 3.4rem; height: calc(100vh - 3.4rem); display: flex; flex-direction: column; border-left: 3px solid var(--primary); background: #fff; padding: .6rem; font-size: .9rem; }
    .head { display: flex; justify-content: space-between; align-items: center; }
    .ctx { margin: .2rem 0; }
    .chips { display: flex; flex-wrap: wrap; gap: .3rem; max-height: 9rem; overflow: auto; }
    .chip { background: #fff; color: var(--primary); border-radius: 14px; font-size: .8rem; padding: .05rem .6rem; text-align: left; }
    .msgs { flex: 1; overflow: auto; margin: .5rem 0; display: flex; flex-direction: column; gap: .5rem; }
    .msg { border: 1px solid var(--border); border-radius: 8px; padding: .4rem .6rem; background: #f6f8fc; }
    .msg.user { background: #e3ecfb; align-self: flex-end; max-width: 90%; }
    .text { white-space: pre-wrap; } .text.err { color: var(--danger); }
    .source { display: inline-block; margin: .2rem .4rem 0 0; font-size: .8rem; border: 1px solid var(--border); border-radius: 4px; padding: 0 .3rem; background: #fff; }
    .small { font-size: .75rem; }
    form { display: flex; gap: .4rem; } form input { flex: 1; min-width: 0; }
  `,
})
export class ChatPanelComponent {
  readonly analysisId = input<number | null>(null);
  readonly closed = output<void>();
  private api = inject(ApiService);
  readonly messages = signal<Msg[]>([]);
  readonly suggestions = signal<string[]>([]);
  readonly repoName = signal<string | null>(null);
  readonly question = signal('');
  readonly loading = signal(false);
  private msgs = viewChild<ElementRef<HTMLDivElement>>('msgsEl');

  constructor() {
    effect((oc) => {
      const id = this.analysisId();
      this.repoName.set(null);
      this.suggestions.set([]);
      this.api.suggestions(id).pipe(until(oc)).subscribe({ next: (s) => this.suggestions.set(s), error: () => undefined });
      if (id != null) this.api.analysis(id, true).pipe(until(oc)).subscribe({ next: (a) => this.repoName.set(a.repoName), error: () => undefined });
    });
    // Le défilement doit s'exécuter après le rendu de la nouvelle réponse (I31).
    afterRenderEffect(() => { this.messages(); this.scrollToLast(); });
  }

  scrollToLast() {
    const el = this.msgs()?.nativeElement;
    if (el) el.scrollTop = el.scrollHeight;
  }

  kindLabel(k: string) { return k === 'FACT' ? 'Fait' : k === 'DEDUCTION' ? "Déduction de l'IA" : 'Non trouvé'; }

  link(s: ChatSource) {
    // Source sans analyse (tableau de bord du patrimoine) : toujours vers « / », sans repli sur l'analyse courante (I31).
    if (s.analysisId == null) return { route: ['/'], query: {} };
    const id = s.analysisId;
    if (s.type === 'CODE') return { route: ['/analyses', id], query: { tab: 'code', path: s.filePath ?? undefined, line: s.line ?? undefined } };
    if (s.type === 'FINDING') {
      const quality = s.category != null ? s.category === 'QUALITY' : /qualit|design|conception/i.test(s.label);
      return { route: ['/analyses', id], query: { tab: quality ? 'quality' : 'security' } };
    }
    return { route: ['/analyses', id], query: {} };
  }

  ask(q: string) {
    q = q.trim();
    if (!q || this.loading()) return;
    this.messages.update((l) => [...l, { role: 'user', text: q }]);
    this.question.set('');
    this.loading.set(true);
    this.api.chat(q, this.analysisId()).subscribe({
      next: (a) => { this.messages.update((l) => [...l, { role: 'bot', text: a.answer, answer: a }]); this.loading.set(false); },
      error: (e) => { this.messages.update((l) => [...l, { role: 'bot', text: errorMessage(e), error: true }]); this.loading.set(false); },
    });
  }
}
