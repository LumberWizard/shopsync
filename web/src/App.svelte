<script lang="ts">
  import LanguagePicker from './components/LanguagePicker.svelte';
  import { direction, type MessageKey } from './lib/i18n';
  import { joinCodeFromUrl } from './lib/joinLink';
  import { i18n, t } from './lib/locale.svelte';
  import { watchSession, type Session } from './lib/session';
  import Home from './screens/Home.svelte';
  import Household from './screens/Household.svelte';
  import Onboarding from './screens/Onboarding.svelte';
  import Unavailable from './screens/Unavailable.svelte';

  type Page = 'lists' | 'household';
  const PATHS: Record<Page, string> = { lists: '/', household: '/household' };

  const pageFor = (path: string): Page =>
    path.replace(/\/$/, '') === PATHS.household ? 'household' : 'lists';

  let session = $state<Session>({ kind: 'loading' });
  let page = $state<Page>(pageFor(location.pathname));
  let notice = $state<MessageKey | null>(null);

  // An invite link opened this page: hand the code to onboarding, or explain why it's ignored.
  const linkCode = joinCodeFromUrl(new URL(location.href));
  if (linkCode != null) history.replaceState(null, '', PATHS.lists);
  let pendingCode = $state<string | null>(linkCode);
  let onboardingCode = $state<string | null>(null);

  // Bumped by "Try again" on the unavailable screen, which restarts the session from sign-in.
  let attempt = $state(0);

  $effect(() => {
    if (attempt > 0) session = { kind: 'loading' };
    return watchSession((next) => {
      session = next;
    });
  });

  $effect(() => {
    if (session.kind === 'inHousehold') {
      onboardingCode = null;
      if (pendingCode != null) {
        pendingCode = null;
        notice = 'already_in_household';
      }
    } else if (session.kind === 'noHousehold' && pendingCode != null) {
      onboardingCode = pendingCode;
      pendingCode = null;
    }
  });

  $effect(() => {
    const root = document.documentElement;
    root.lang = i18n.locale;
    root.dir = direction(i18n.locale);
    document.title = t('app_name');
  });

  $effect(() => {
    const onPop = (): void => {
      page = pageFor(location.pathname);
    };
    addEventListener('popstate', onPop);
    return () => {
      removeEventListener('popstate', onPop);
    };
  });

  function navigate(event: MouseEvent, to: Page): void {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) return;
    event.preventDefault();
    if (page !== to) history.pushState(null, '', PATHS[to]);
    page = to;
    notice = null;
  }
</script>

<header class="bar">
  <strong class="brand">{t('app_name')}</strong>
  {#if session.kind === 'inHousehold'}
    <nav class="row" aria-label={t('app_name')}>
      <a
        href={PATHS.lists}
        aria-current={page === 'lists' ? 'page' : undefined}
        onclick={(event) => {
          navigate(event, 'lists');
        }}
      >
        {t('nav_lists')}
      </a>
      <a
        href={PATHS.household}
        aria-current={page === 'household' ? 'page' : undefined}
        onclick={(event) => {
          navigate(event, 'household');
        }}
      >
        {t('nav_household')}
      </a>
    </nav>
  {/if}
  <LanguagePicker />
</header>

{#if notice}
  <div class="notice banner" role="status">
    <span>{t(notice)}</span>
    <button type="button" class="link" onclick={() => (notice = null)}>×</button>
  </div>
{/if}

{#if session.kind === 'unavailable'}
  <Unavailable onRetry={() => (attempt += 1)} />
{:else if session.kind === 'noHousehold' && pendingCode == null}
  <Onboarding displayName={session.displayName} removed={session.removed} initialCode={onboardingCode} />
{:else if session.kind === 'inHousehold'}
  {#if page === 'household'}
    <Household uid={session.uid} household={session.household} />
  {:else}
    <Home householdName={session.household.name} />
  {/if}
{:else}
  <main aria-busy="true">
    <p class="hint">{t('loading')}</p>
  </main>
{/if}

<style>
  .bar {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 1rem;
    padding: 0.75rem 1rem;
    background: var(--surface);
    border-block-end: 1px solid var(--border);
  }

  .brand {
    color: var(--accent);
    font-size: 1.15rem;
  }

  nav {
    flex: 1;
  }

  nav a {
    color: var(--text);
    text-decoration: none;
    padding: 0.3rem 0.75rem;
    border-radius: 999px;
  }

  nav a[aria-current='page'] {
    background: var(--accent);
    color: var(--accent-text);
  }

  .banner {
    display: flex;
    justify-content: space-between;
    align-items: center;
    max-inline-size: 40rem;
    margin: 1rem auto 0;
  }
</style>
