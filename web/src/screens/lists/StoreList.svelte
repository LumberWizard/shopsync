<script lang="ts">
  import UndoToast from '../../components/UndoToast.svelte';
  import { ListLimits } from '../../lib/domain';
  import type { Lists, Undo } from '../../lib/lists.svelte';
  import { t } from '../../lib/locale.svelte';
  import { back, follow, href } from '../../lib/router.svelte';
  import { formatQty } from '../../lib/starters';

  interface Props {
    lists: Lists;
    /** Null for everything on the household list. */
    storeId: string | null;
  }

  const { lists, storeId }: Props = $props();

  const store = $derived(storeId == null ? null : lists.view.store(storeId));
  const missing = $derived(storeId != null && lists.loaded && (store == null || store.archived));
  const rows = $derived(storeId == null ? lists.view.allNeeded() : lists.view.storeList(storeId, Date.now()));

  let quickAdd = $state('');
  let undo = $state<Undo | null>(null);

  function add(event: SubmitEvent): void {
    event.preventDefault();
    const name = quickAdd.trim();
    if (name === '') return;
    lists.addItem(name, storeId == null ? [] : [storeId]);
    quickAdd = '';
  }

  function checkOff(itemId: string): void {
    undo = lists.checkOff(itemId, storeId);
  }

  function remove(itemId: string): void {
    undo = lists.removeFromList(itemId);
  }

  const undoMessage = (offer: Undo): string =>
    t(offer.kind === 'bought' ? 'bought_item' : 'removed_item', offer.name);
</script>

<main class="wide">
  <div class="row heading">
    <button type="button" class="link" onclick={back} aria-label={t('action_back')}>←</button>
    <h1>{store?.name ?? t('home_all_items')}</h1>
    <a
      class="button"
      href={href({ name: 'add', store: storeId })}
      onclick={follow({ name: 'add', store: storeId })}
    >
      {t('action_add_item')}
    </a>
  </div>

  {#if lists.unreadable > 0}
    <p class="hint" role="status">{t('lists_unreadable')}</p>
  {/if}

  {#if !lists.loaded}
    <p class="hint" aria-busy="true">{t('loading')}</p>
  {:else if missing}
    <p class="card">{t('store_list_missing')}</p>
  {:else}
    <form class="row quick" onsubmit={add}>
      <input
        aria-label={t('quick_add_label')}
        placeholder={t('quick_add_label')}
        maxlength={ListLimits.ITEM_NAME}
        bind:value={quickAdd}
      />
      <button type="submit" class="primary" disabled={quickAdd.trim() === ''}>{t('action_add')}</button>
    </form>

    {#if rows.length === 0}
      <p class="hint">{t('store_list_empty')}</p>
    {:else}
      <ul class="rows" aria-label={t('to_buy')}>
        {#each rows as row (row.item.id)}
          <li>
            <button
              type="button"
              class="check"
              onclick={() => {
                checkOff(row.item.id);
              }}
              aria-label={t('action_check_off', row.item.name)}
            >
              <span class="box" aria-hidden="true"></span>
              <span class="name">{row.item.name}</span>
              {#if row.item.needQty != null}<span class="qty">× {formatQty(row.item.needQty)}</span>{/if}
              {#if row.item.note}<span class="hint note">{row.item.note}</span>{/if}
            </button>
            <a
              class="button link"
              href={href({ name: 'item', id: row.item.id })}
              onclick={follow({ name: 'item', id: row.item.id })}
              aria-label={t('action_edit_named', row.item.name)}
            >
              ✎
            </a>
            <button
              type="button"
              class="link"
              onclick={() => {
                remove(row.item.id);
              }}
              aria-label={t('action_remove_named', row.item.name)}
            >
              ✕
            </button>
          </li>
        {/each}
      </ul>
    {/if}
  {/if}
</main>

{#if undo}
  {#key undo}
    <UndoToast
      message={undoMessage(undo)}
      onUndo={() => {
        if (undo) lists.undo(undo);
        undo = null;
      }}
      onClose={() => (undo = null)}
    />
  {/key}
{/if}

<style>
  .heading h1 {
    flex: 1;
  }

  .quick input {
    flex: 1;
    min-inline-size: 10rem;
  }

  .rows {
    list-style: none;
    padding: 0;
    display: grid;
    gap: 0 2rem;
  }

  /* Wide screens: two columns, so a long list fits without scrolling. */
  @media (min-width: 52rem) {
    .rows {
      grid-template-columns: 1fr 1fr;
    }
  }

  .rows li {
    display: flex;
    align-items: center;
    border-block-end: 1px solid var(--border);
  }

  .check {
    flex: 1;
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.25rem 0.6rem;
    text-align: start;
    border: none;
    border-radius: 0;
    padding: 0.75rem 0.25rem;
    color: var(--text);
  }

  .box {
    inline-size: 1.1rem;
    block-size: 1.1rem;
    border: 2px solid var(--accent);
    border-radius: 4px;
  }

  .check:hover .box {
    background: color-mix(in srgb, var(--accent) 30%, transparent);
  }

  .qty {
    font-weight: 700;
  }

  .note {
    flex-basis: 100%;
    padding-inline-start: 1.7rem;
  }
</style>
