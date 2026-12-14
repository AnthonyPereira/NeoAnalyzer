import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', pathMatch: 'full', loadComponent: () => import('./pages/dashboard').then((m) => m.DashboardPage), title: 'Tableau de bord' },
  { path: 'repos', loadComponent: () => import('./pages/repos').then((m) => m.ReposPage), title: 'Dépôts' },
  { path: 'settings', loadComponent: () => import('./pages/settings').then((m) => m.SettingsPage), title: 'Paramètres' },
  { path: 'catalog', loadComponent: () => import('./pages/catalog').then((m) => m.CatalogPage), title: 'Catalogue' },
  { path: 'map', loadComponent: () => import('./pages/map').then((m) => m.MapPage), title: 'Carte' },
  { path: 'analyses/:id', loadComponent: () => import('./pages/analysis/analysis').then((m) => m.AnalysisPage), title: 'Fiche application' },
  { path: '**', redirectTo: '' },
];
