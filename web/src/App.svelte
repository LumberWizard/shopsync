<script lang="ts">
  import LanguagePicker from './components/LanguagePicker.svelte';
  import { direction } from './lib/i18n';
  import { joinCodeFromUrl, joinKeyFromUrl } from './lib/joinLink';
  import { Lists } from './lib/lists.svelte';
  import { i18n, t } from './lib/locale.svelte';
  import { follow, go, href, router } from './lib/router.svelte';
  import { watchSession, type Session } from './lib/session';
  import Household from './screens/Household.svelte';
  import AddItem from './screens/lists/AddItem.svelte';
  import Home from './screens/lists/Home.svelte';
  import Import from './screens/lists/Import.svelte';
  import ItemDetail from './screens/lists/ItemDetail.svelte';
  import StoreList from './screens/lists/StoreList.svelte';
  import Stores from './screens/lists/Stores.svelte';
  import Onboarding from './screens/Onboarding.svelte';
  import Unavailable from './screens/Unavailable.svelte';

  let session = $state<Session>({ kind: 'loading' });
  // A notice belongs to the page it was shown on (`at`), or to every page until dismissed (`at` null).
  let notice = $state<{ text: string; at: string | null } | null>(null);
  const noticeText = $derived(
    notice == null || (notice.at != null && notice.at !== href(router.route)) ? null : notice.text,
  );

  // An invite link opened this page: hand the code to onboarding, or explain why it's ignored.
  // The link's fragment carries the household key; it's read once and taken off the address at once.
  const linkCode = joinCodeFromUrl(new URL(location.href));
  const linkKey = joinKeyFromUrl(new URL(location.href));
  if (linkCode != null) go({ name: 'home' }, true);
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
        notice = { text: t('already_in_household'), at: null };
      }
    } else if (session.kind === 'noHousehold' && pendingCode != null) {
      onboardingCode = pendingCode;
      pendingCode = null;
    }
  });

  // One set of list listeners per household and user; a household rename doesn't restart them.
  const listsKey = $derived(session.kind === 'inHousehold' ? `${session.household.id}/${session.uid}` : null);
  let lists = $state<Lists | null>(null);

  $effect(() => {
    if (listsKey == null) {
      lists = null;
      return;
    }
    const [householdId = '', uid = ''] = listsKey.split('/');
    const next = new Lists(householdId, uid);
    lists = next;
    return next.start();
  });

  $effect(() => {
    const root = document.documentElement;
    root.lang = i18n.locale;
    root.dir = direction(i18n.locale);
    document.title = t('app_name');
  });

  const onHouseholdPage = $derived(router.route.name === 'household');
</script>

<header class="bar">
  <strong class="brand">{t('app_name')}</strong>
  {#if session.kind === 'inHousehold'}
    <nav class="row" aria-label={t('app_name')}>
      <a
        href={href({ name: 'home' })}
        aria-current={onHouseholdPage ? undefined : 'page'}
        onclick={(event) => {
          notice = null;
          follow({ name: 'home' })(event);
        }}
      >
        {t('nav_lists')}
      </a>
      <a
        href={href({ name: 'household' })}
        aria-current={onHouseholdPage ? 'page' : undefined}
        onclick={(event) => {
          notice = null;
          follow({ name: 'household' })(event);
        }}
      >
        {t('nav_household')}
      </a>
    </nav>
  {/if}
  <LanguagePicker />
</header>

{#if noticeText}
  <div class="notice banner" role="status">
    <span>{noticeText}</span>
    <button type="button" class="link" onclick={() => (notice = null)}>×</button>
  </div>
{/if}

{#if session.kind === 'unavailable'}
  <Unavailable onRetry={() => (attempt += 1)} />
{:else if session.kind === 'noHousehold' && pendingCode == null}
  <Onboarding
    displayName={session.displayName}
    removed={session.removed}
    initialCode={onboardingCode}
    fromLink={linkCode != null && linkKey != null ? { code: linkCode, key: linkKey } : null}
  />
{:else if session.kind === 'inHousehold' && lists}
  {@const route = router.route}
  {#if route.name === 'household'}
    <Household uid={session.uid} household={session.household} />
  {:else if route.name === 'stores'}
    <Stores {lists} />
  {:else if route.name === 'all'}
    <StoreList {lists} storeId={null} />
  {:else if route.name === 'store'}
    {#key route.id}<StoreList {lists} storeId={route.id} />{/key}
  {:else if route.name === 'add'}
    <AddItem {lists} storeId={route.store} />
  {:else if route.name === 'import'}
    <Import
      {lists}
      storeId={route.store}
      onAdded={(count) => (notice = { text: t('added_items', String(count)), at: href(router.route) })}
    />
  {:else if route.name === 'item'}
    {#key route.id}<ItemDetail {lists} itemId={route.id} />{/key}
  {:else}
    <Home householdName={session.household.name} locked={session.locked} {lists} />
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
