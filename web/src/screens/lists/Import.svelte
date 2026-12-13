<script lang="ts">
  import StoreChips from '../../components/StoreChips.svelte';
  import { ListLimits } from '../../lib/domain';
  import type { Lists } from '../../lib/lists.svelte';
  import { t } from '../../lib/locale.svelte';
  import { back, go } from '../../lib/router.svelte';
  import { formatQty } from '../../lib/starters';

  interface Props {
    lists: Lists;
    storeId: string | null;
    /** Called with how many items were added, after the page has gone back Home. */
    onAdded: (count: number) => void;
  }

  const { lists, storeId, onAdded }: Props = $props();

  interface Row {
    name: string;
    qty: number | null;
    storeIds: string[];
    included: boolean;
  }

  const MAX_TEXT = 10_000;

  let text = $state('');
  let rows = $state<Row[] | null>(null);

  const stores = $derived(lists.view.stores());
  const includedCount = $derived(rows?.filter((row) => row.included && row.name.trim() !== '').length ?? 0);

  function preview(): void {
    const defaults = storeId != null && stores.some((store) => store.id === storeId) ? [storeId] : [];
    rows = lists.view.importRows(text, defaults).map((row) => ({
      name: row.name,
      qty: row.qty ?? null,
      storeIds: [...row.storeIds],
      included: true,
    }));
  }

  function add(): void {
    const chosen = (rows ?? []).filter((row) => row.included && row.name.trim() !== '');
    if (chosen.length === 0) return;
    const now = Date.now();
    lists.addItems(
      chosen.map((row) =>
        lists.view.addItem(row.name.trim(), row.storeIds, row.qty, null, false, lists.uid, now),
      ),
    );
    go({ name: 'home' }, true);
    onAdded(chosen.length);
  }

  function toggleStore(row: Row, id: string): void {
    row.storeIds = row.storeIds.includes(id) ? row.storeIds.filter((s) => s !== id) : [...row.storeIds, id];
  }
</script>

<main>
  <div class="row heading">
    <button type="button" class="link" onclick={back} aria-label={t('action_back')}>←</button>
    <h1>{t('action_paste_list')}</h1>
  </div>

  {#if rows == null}
    <section class="card stack">
      <label>
        {t('import_text_label')}
        <textarea bind:value={text} rows="10" maxlength={MAX_TEXT}></textarea>
      </label>
      <button type="button" class="primary" disabled={text.trim() === ''} onclick={preview}>
        {t('action_preview')}
      </button>
    </section>
  {:else}
    {#if rows.length === 0}
      <p class="card">{t('import_nothing')}</p>
    {:else}
      <ul class="preview" aria-label={t('action_preview')}>
        {#each rows as row, index (index)}
          <li class="card stack">
            <div class="row">
              <input type="checkbox" bind:checked={row.included} aria-label={t('import_include', row.name)} />
              <input
                class="name"
                bind:value={row.name}
                disabled={!row.included}
                maxlength={ListLimits.ITEM_NAME}
                aria-label={t('item_name_label')}
              />
              {#if row.qty != null}<span class="qty">× {formatQty(row.qty)}</span>{/if}
              <span class="hint">
                {t(lists.view.findExact(row.name) == null ? 'import_new' : 'import_known')}
              </span>
            </div>
            {#if row.included && stores.length > 0}
              <StoreChips
                {stores}
                selected={row.storeIds}
                onToggle={(id: string) => {
                  toggleStore(row, id);
                }}
                label={t('stores_title')}
              />
            {/if}
          </li>
        {/each}
      </ul>
    {/if}
    <div class="row actions">
      <button type="button" onclick={() => (rows = null)}>{t('action_edit_text')}</button>
      <button type="button" class="primary" disabled={includedCount === 0} onclick={add}>
        {t('action_add_items', String(includedCount))}
      </button>
    </div>
  {/if}
</main>

<style>
  .heading h1 {
    flex: 1;
  }

  textarea {
    font: inherit;
    padding: 0.6rem 0.75rem;
    border: 1px solid var(--border);
    border-radius: 8px;
    background: var(--surface);
    color: var(--text);
    resize: vertical;
  }

  .preview {
    list-style: none;
    padding: 0;
  }

  .preview .card {
    margin-block: 0.5rem;
  }

  .name {
    flex: 1;
    min-inline-size: 8rem;
  }

  .qty {
    font-weight: 700;
  }

  .actions {
    justify-content: flex-end;
  }
</style>
