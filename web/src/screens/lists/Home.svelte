<script lang="ts">
  import type { Lists } from '../../lib/lists.svelte';
  import { t } from '../../lib/locale.svelte';
  import { follow, href } from '../../lib/router.svelte';

  interface Props {
    householdName: string;
    /** This browser hasn't received the household's current key yet. */
    locked: boolean;
    lists: Lists;
  }

  const { householdName, locked, lists }: Props = $props();

  const tiles = $derived(lists.view.tiles());
  const allCount = $derived(lists.view.allNeeded().length);
</script>

<main class="wide">
  <div class="row heading">
    <h1>{householdName}</h1>
    <a
      class="button primary"
      href={href({ name: 'add', store: null })}
      onclick={follow({ name: 'add', store: null })}
    >
      {t('action_add_item')}
    </a>
    <a class="button" href={href({ name: 'stores' })} onclick={follow({ name: 'stores' })}>
      {t('stores_title')}
    </a>
  </div>

  {#if locked}
    <p class="notice" role="status">{t('household_locked')}</p>
  {:else if lists.unreadable > 0}
    <p class="hint" role="status">{t('lists_unreadable')}</p>
  {/if}

  {#if !lists.loaded}
    <p class="hint" aria-busy="true">{t('loading')}</p>
  {:else if tiles.length === 0}
    <section class="card stack">
      <h2>{t('home_no_stores_title')}</h2>
      <p>{t('home_no_stores_body')}</p>
      <a class="button primary" href={href({ name: 'stores' })} onclick={follow({ name: 'stores' })}>
        {t('action_set_up_stores')}
      </a>
    </section>
  {:else}
    <ul class="tiles">
      <li>
        <a class="tile all" href={href({ name: 'all' })} onclick={follow({ name: 'all' })}>
          <strong>{t('home_all_items')}</strong>
          <span class="hint">{t('home_to_buy', String(allCount))}</span>
        </a>
      </li>
      {#each tiles as tile (tile.store.id)}
        <li>
          <a
            class="tile"
            href={href({ name: 'store', id: tile.store.id })}
            onclick={follow({ name: 'store', id: tile.store.id })}
          >
            <strong>{tile.store.name}</strong>
            <span class="hint">{t('home_to_buy', String(tile.count))}</span>
          </a>
        </li>
      {/each}
    </ul>
  {/if}
</main>

<style>
  .heading h1 {
    flex: 1;
  }

  .tiles {
    list-style: none;
    padding: 0;
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(10rem, 1fr));
    gap: 0.75rem;
  }

  .tile {
    display: flex;
    flex-direction: column;
    gap: 0.25rem;
    padding: 1rem;
    min-block-size: 4.5rem;
    border: 1px solid var(--border);
    border-radius: var(--radius);
    background: var(--surface);
    color: var(--text);
    text-decoration: none;
  }

  .tile:hover {
    border-color: var(--accent);
  }

  .tile.all {
    background: color-mix(in srgb, var(--accent) 15%, var(--surface));
  }
</style>
