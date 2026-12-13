<script lang="ts">
  import StoreChips from '../../components/StoreChips.svelte';
  import { ListLimits } from '../../lib/domain';
  import type { Lists } from '../../lib/lists.svelte';
  import { t } from '../../lib/locale.svelte';
  import { back, follow, href } from '../../lib/router.svelte';
  import { parseQty } from '../../lib/starters';

  interface Props {
    lists: Lists;
    /** The store whose list this was opened from. */
    storeId: string | null;
  }

  const { lists, storeId }: Props = $props();

  let name = $state('');
  /** Null until the user picks stores themselves; then their choice wins. */
  let picked = $state<string[] | null>(null);
  let qty = $state('');
  let note = $state('');
  let onlyThisTime = $state(false);
  let added = $state<string | null>(null);

  const match = $derived(name.trim() === '' ? null : lists.view.findExact(name));
  const suggestions = $derived(lists.view.search(name, 6).filter((item) => item.id !== match?.id));
  const stores = $derived.by(() => {
    const suggested = lists.view.suggestedStores().map((store) => store.id);
    const rank = (id: string): number => {
      const index = suggested.indexOf(id);
      return index < 0 ? suggested.length : index;
    };
    return lists.view.stores().sort((a, b) => rank(a.id) - rank(b.id));
  });
  const fromList = $derived(storeId != null && stores.some((store) => store.id === storeId) ? [storeId] : []);
  const selected = $derived(picked ?? (match ? [...match.storeIds] : fromList));

  function onName(value: string): void {
    name = value;
    picked = null;
    onlyThisTime = false;
    added = null;
  }

  function toggle(id: string): void {
    picked = selected.includes(id) ? selected.filter((s) => s !== id) : [...selected, id];
  }

  function reset(addedName: string): void {
    name = '';
    picked = null;
    qty = '';
    note = '';
    onlyThisTime = false;
    added = addedName;
  }

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    const trimmed = name.trim();
    if (trimmed === '') return;
    lists.addItem(trimmed, selected, {
      qty: parseQty(qty),
      note,
      onlyThisTime: match != null && onlyThisTime,
    });
    reset(trimmed);
  }

  function addSuggestion(itemId: string): void {
    const item = lists.view.item(itemId);
    if (item == null) return;
    lists.addItem(item.name, [...item.storeIds]);
    reset(item.name);
  }
</script>

<main>
  <div class="row heading">
    <button type="button" class="link" onclick={back} aria-label={t('action_back')}>←</button>
    <h1>{t('action_add_item')}</h1>
    <a
      class="button"
      href={href({ name: 'import', store: storeId })}
      onclick={follow({ name: 'import', store: storeId })}
    >
      {t('action_paste_list')}
    </a>
  </div>

  {#if added}
    <p class="notice" role="status">{t('added_item', added)}</p>
  {/if}

  <form class="card stack" onsubmit={submit}>
    <label>
      {t('item_name_label')}
      <!-- svelte-ignore a11y_autofocus -->
      <input
        value={name}
        oninput={(event) => {
          onName(event.currentTarget.value);
        }}
        maxlength={ListLimits.ITEM_NAME}
        autocomplete="off"
        autofocus
      />
      {#if match}<span class="hint">{t('add_item_known')}</span>{/if}
    </label>

    {#if suggestions.length > 0}
      <ul class="suggestions" aria-label={t('suggestions')}>
        {#each suggestions as item (item.id)}
          <li class="row">
            <button
              type="button"
              class="link name"
              onclick={() => {
                onName(item.name);
              }}
            >
              {item.name}
            </button>
            <button
              type="button"
              onclick={() => {
                addSuggestion(item.id);
              }}
              aria-label={t('action_add_to_list', item.name)}
            >
              +
            </button>
          </li>
        {/each}
      </ul>
    {/if}

    {#if name.trim() !== ''}
      <fieldset class="stack">
        <legend>{t('stores_title')}</legend>
        {#if stores.length === 0}
          <p class="hint">{t('no_stores_hint')}</p>
        {:else}
          <StoreChips {stores} {selected} onToggle={toggle} label={t('stores_title')} />
        {/if}
        {#if match}
          <label class="inline">
            <input type="checkbox" bind:checked={onlyThisTime} />
            <span>{t('only_this_time')} <span class="hint">{t('only_this_time_hint')}</span></span>
          </label>
        {/if}
      </fieldset>
      <div class="row">
        <label class="grow">
          {t('qty_label')}
          <input bind:value={qty} inputmode="decimal" maxlength="8" />
        </label>
        <label class="grow wide-field">
          {t('note_label')}
          <input bind:value={note} maxlength={ListLimits.NOTE} />
        </label>
      </div>
    {/if}

    <button type="submit" class="primary" disabled={name.trim() === ''}>
      {t('action_add_to_list_button')}
    </button>
  </form>
</main>

<style>
  .heading h1 {
    flex: 1;
  }

  .suggestions {
    list-style: none;
    padding: 0;
    margin: 0;
  }

  .suggestions .name {
    flex: 1;
    text-align: start;
    color: var(--text);
  }

  fieldset {
    border: none;
    padding: 0;
    margin: 0;
  }

  legend {
    font-weight: 600;
    margin-block-end: 0.5rem;
  }

  .inline {
    flex-direction: row;
    align-items: flex-start;
    font-weight: 400;
  }

  .grow {
    flex: 1;
  }

  .wide-field {
    flex: 3;
  }
</style>
