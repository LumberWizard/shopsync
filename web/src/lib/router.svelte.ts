import { currentRoute, routePath, type Route } from './routes';

// The current page, kept in step with the address bar.

export const router = $state<{ route: Route }>({ route: currentRoute() });

addEventListener('popstate', () => {
  router.route = currentRoute();
});

export function go(route: Route, replace = false): void {
  const path = routePath(route);
  if (replace) history.replaceState(null, '', path);
  else if (location.pathname + location.search !== path) history.pushState(null, '', path);
  router.route = route;
}

/** Back where the user came from, or Home when this page was opened directly. */
export function back(): void {
  if (history.state === null && history.length <= 1) go({ name: 'home' });
  else history.back();
}

/** An `onclick` for a link: plain clicks navigate in the page, modified clicks keep the browser's behaviour. */
export function follow(route: Route): (event: MouseEvent) => void {
  return (event) => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) return;
    event.preventDefault();
    go(route);
  };
}

export { routePath as href };
