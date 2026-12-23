// Where Sehati is served: "/" locally, a sub-path such as "/sehati/" on a shared host. The backend writes it into
// index.html as <base href> (SEHATI_BASE_PATH); the dev server has none, so it is "/" there.

/** The base path, always ending in "/". */
export const BASE_PATH: string = (() => {
  const href = document.querySelector('base')?.getAttribute('href') || '/'
  return href.endsWith('/') ? href : `${href}/`
})()

/** For React Router: "" at the root, "/sehati" under a sub-path. */
export const ROUTER_BASENAME = BASE_PATH.replace(/\/$/, '')

/** A server path ("api/me", "/api/me") under the base path. */
export const withBase = (path: string): string => BASE_PATH + path.replace(/^\//, '')

/** A full browser path ("/sehati/notices/1") as a router path ("/notices/1"). */
export const routerPath = (fullPath: string): string =>
  ROUTER_BASENAME && fullPath.startsWith(ROUTER_BASENAME) ? fullPath.slice(ROUTER_BASENAME.length) || '/' : fullPath
