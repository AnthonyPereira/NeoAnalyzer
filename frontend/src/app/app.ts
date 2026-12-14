import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { ChatPanelComponent } from './chat/chat-panel';
import { ApiService } from './core/api.service';
import { ErrorService } from './core/errors';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, ChatPanelComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header>
      <a routerLink="/" class="logo" aria-label="POC Code Intelligence">
        <svg width="34" height="34" viewBox="0 0 34 34" aria-hidden="true"><rect width="34" height="34" rx="7" fill="#fff"/><text x="17" y="23" text-anchor="middle" font-size="17" font-weight="800" fill="#0b3d91" font-family="Arial">CI</text></svg>
        <span>POC Code Intelligence</span>
      </a>
      <nav aria-label="Navigation principale">
        <a routerLink="/" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">Tableau de bord</a>
        <a routerLink="/repos" routerLinkActive="active">Dépôts</a>
        <a routerLink="/catalog" routerLinkActive="active">Catalogue</a>
        <a routerLink="/map" routerLinkActive="active">Carte</a>
        <a routerLink="/settings" routerLinkActive="active">Paramètres</a>
      </nav>
      <span class="spacer"></span>
      @if (!llm()) { <span class="badge warn" title="Les analyses déterministes restent disponibles">IA : non configurée</span> }
      <button type="button" class="assistant" (click)="chatOpen.set(!chatOpen())" [attr.aria-pressed]="chatOpen()">Assistant</button>
    </header>
    @for (m of errors.messages(); track $index) {
      <div class="banner" role="alert"><span>{{ m }}</span><button type="button" (click)="errors.clear($index)" aria-label="Fermer">×</button></div>
    }
    <div class="layout">
      <main><router-outlet /></main>
      @if (chatOpen()) { <app-chat-panel [analysisId]="analysisId()" (closed)="chatOpen.set(false)" /> }
    </div>
  `,
  styles: `
    header { background: var(--primary); color: #fff; display: flex; align-items: center; gap: 1.2rem; padding: .5rem 1.2rem; position: sticky; top: 0; z-index: 10; }
    header a { color: #fff; text-decoration: none; }
    .logo { display: flex; align-items: center; gap: .6rem; font-weight: 700; font-size: 1.1rem; }
    nav { display: flex; gap: .3rem; }
    nav a { padding: .2rem .7rem; border-radius: 6px; }
    nav a.active, nav a:hover { background: rgba(255,255,255,.22); text-decoration: underline; }
    .spacer { flex: 1; }
    .assistant { background: #fff; color: var(--primary); border-color: #fff; font-weight: 700; }
    .banner { background: #b71c1c; color: #fff; padding: .4rem 1.2rem; display: flex; justify-content: space-between; align-items: center; gap: 1rem; }
    .banner button { background: transparent; border-color: #fff; }
    .layout { display: flex; align-items: flex-start; }
    main { flex: 1; min-width: 0; }
  `,
})
export class App {
  private api = inject(ApiService);
  private router = inject(Router);
  readonly errors = inject(ErrorService);
  readonly llm = signal(true);
  readonly chatOpen = signal(false);
  readonly analysisId = signal<number | null>(null);

  constructor() {
    this.api.health().subscribe({ next: (h) => this.llm.set(h.llmConfigured), error: () => this.llm.set(true) });
    this.router.events.pipe(filter((e) => e instanceof NavigationEnd)).subscribe((e) => {
      const m = /^\/analyses\/(\d+)/.exec(e.urlAfterRedirects);
      this.analysisId.set(m ? Number(m[1]) : null);
      this.api.health().subscribe({ next: (h) => this.llm.set(h.llmConfigured), error: () => this.llm.set(true) });
    });
  }
}
