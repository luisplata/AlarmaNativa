import { live, PENDING, type Link } from '../lib/links';

export type LinkKey =
  | 'repo'
  | 'issues'
  | 'actions'
  | 'releases'
  | 'playStore'
  | 'privacy'
  | 'terms'
  | 'funciones'
  | 'descargas';

export interface SiteConfig {
  name: string;
  lang: 'es';
  tagline: string;
  description: string;
  androidPackage: string;
  minSdk: number;
  links: Record<LinkKey, Link>;
}

// Single source of truth for every external URL in the site.
// Internal links are stored as routes without the base path (e.g. '/privacidad/').
// Destinations that do not exist yet stay PENDING until confirmed:
//   playStore -> https://play.google.com/store/apps/details?id=com.bellseboss.alarma
// Releases points at /releases/latest, which redirects to the newest tag (v1.0 today:
// an .aab-only release, not installable on a phone).
export const site: SiteConfig = {
  name: 'AlarmaNativa',
  lang: 'es',
  tagline: 'La hora que llega',
  description:
    'Alarmas y temporalizador sin internet, sin cuentas y sin que tengas que abrir la app.',
  androidPackage: 'com.bellseboss.alarma',
  minSdk: 26,
  links: {
    repo: live('https://github.com/luisplata/AlarmaNativa'),
    issues: live('https://github.com/luisplata/AlarmaNativa/issues'),
    actions: live('https://github.com/luisplata/AlarmaNativa/actions'),
    releases: live('https://github.com/luisplata/AlarmaNativa/releases/latest'),
    playStore: PENDING,
    privacy: live('/privacidad/'),
    terms: live('/terminos/'),
    funciones: live('/funciones/'),
    descargas: live('/descargas/'),
  },
};
