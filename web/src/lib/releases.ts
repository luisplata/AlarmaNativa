import { getCollection, type CollectionEntry } from 'astro:content';

export type Release = CollectionEntry<'releases'>;

/** All releases, newest first. Collection order is not deterministic, so sort by date. */
export const getReleases = async (): Promise<Release[]> => {
  const releases = await getCollection('releases');
  return releases.sort((a, b) => b.data.date.getTime() - a.data.date.getTime());
};

/** Newest release that has an APK to download, or undefined while there is none. */
export const getLatestRelease = async (): Promise<Release | undefined> => {
  const releases = await getReleases();
  return releases.find((release) => release.data.apkUrl !== undefined);
};
