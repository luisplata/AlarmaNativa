import { defineConfig } from 'astro/config';

// Published at https://luisplata.github.io/AlarmaNativa/ (GitHub Pages, project site).
// Everything internal goes through withBase()/resolveHref() in src/lib/links.ts.
export default defineConfig({
  site: 'https://luisplata.github.io',
  base: '/AlarmaNativa',
  trailingSlash: 'always',
  output: 'static',
});
