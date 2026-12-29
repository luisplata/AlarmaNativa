// Links are either confirmed (`live`) or not yet available (`pending`).
// A pending link NEVER becomes an <a href>: components render it as plain text.
export type Link = { status: 'live'; href: string } | { status: 'pending' };

export const PENDING: Link = { status: 'pending' };

export const live = (href: string): Link => ({ status: 'live', href });

// BASE_URL follows trailingSlash ('always' makes it end with a slash); normalize anyway.
const BASE = import.meta.env.BASE_URL.endsWith('/')
  ? import.meta.env.BASE_URL
  : `${import.meta.env.BASE_URL}/`;

/** Prefix an internal path or public asset with the deploy base path. */
export const withBase = (path: string): string => BASE + path.replace(/^\//, '');

/** True only for absolute http(s) URLs; relative paths and bad input are internal. */
export const isExternal = (href: string): boolean => {
  try {
    const protocol = new URL(href).protocol;
    return protocol === 'http:' || protocol === 'https:';
  } catch {
    return false;
  }
};

/** Resolve a link to a usable href, or undefined when it is pending. */
export const resolveHref = (link: Link): string | undefined =>
  link.status === 'pending' ? undefined : isExternal(link.href) ? link.href : withBase(link.href);
