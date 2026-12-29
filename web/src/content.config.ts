import { existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { defineCollection } from 'astro:content';
import { glob, file } from 'astro/loaders';
import { z } from 'astro/zod';

// Features mirror what is live in main: each entry cites the app file that implements it.
const features = defineCollection({
  loader: glob({ pattern: '*.md', base: './src/content/features' }),
  schema: z.object({
    title: z.string().min(1),
    summary: z.string().min(1),
    order: z.number().int().nonnegative(),
    source: z.string().min(1),
  }),
});

// Releases are committed data. The file() loader only logs an error when its file is missing
// (verified on 7.5.3), so guard it here: a missing releases.json must fail check and build.
const releasesFile = './src/content/releases.json';
if (!existsSync(fileURLToPath(new URL('./content/releases.json', import.meta.url)))) {
  throw new Error(
    `Missing releases data file: ${releasesFile} — restore web/src/content/releases.json (use [] while there are no releases)`,
  );
}

const releases = defineCollection({
  loader: file(releasesFile),
  schema: z.object({
    id: z.string().min(1),
    version: z.string().min(1),
    date: z.coerce.date(),
    notes: z.string().min(1),
    apkUrl: z.url().optional(),
    aabUrl: z.url().optional(),
  }),
});

export const collections = { features, releases };
