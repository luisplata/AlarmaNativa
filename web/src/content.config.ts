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

// Releases are committed data. Missing or malformed releases.json breaks the build on purpose.
const releases = defineCollection({
  loader: file('./src/content/releases.json'),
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
