// The site's addresses. Pure, so it's unit-tested; router.svelte.ts holds the current route.

export type Route =
  | { name: 'home' }
  | { name: 'household' }
  | { name: 'stores' }
  | { name: 'all' }
  | { name: 'store'; id: string }
  | { name: 'add'; store: string | null }
  | { name: 'import'; store: string | null }
  | { name: 'item'; id: string };

const ID = /^[A-Za-z0-9_-]{1,64}$/;

const validId = (value: string | null | undefined): string | null =>
  value != null && ID.test(value) ? value : null;

/** The route for an address on this site; anything unknown is Home. */
export function parseRoute(url: URL): Route {
  const parts = url.pathname.split('/').filter((part) => part !== '');
  const [first, second] = parts;
  const store = validId(url.searchParams.get('store'));
  const id = validId(second);
  if (parts.length === 1) {
    switch (first) {
      case 'household':
        return { name: 'household' };
      case 'stores':
        return { name: 'stores' };
      case 'all':
        return { name: 'all' };
      case 'add':
        return { name: 'add', store };
      case 'import':
        return { name: 'import', store };
    }
  }
  if (parts.length === 2 && id != null) {
    if (first === 'store') return { name: 'store', id };
    if (first === 'item') return { name: 'item', id };
  }
  return { name: 'home' };
}

export function routePath(route: Route): string {
  switch (route.name) {
    case 'home':
      return '/';
    case 'store':
    case 'item':
      return `/${route.name}/${route.id}`;
    case 'add':
    case 'import':
      return route.store == null ? `/${route.name}` : `/${route.name}?store=${route.store}`;
    default:
      return `/${route.name}`;
  }
}

export const currentRoute = (): Route => parseRoute(new URL(location.href));
