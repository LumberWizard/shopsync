<script lang="ts">
  import ConfirmDialog from '../../components/ConfirmDialog.svelte';
  import StoreChips from '../../components/StoreChips.svelte';
  import { ListLimits } from '../../lib/domain';
  import type { Lists } from '../../lib/lists.svelte';
  import { t } from '../../lib/locale.svelte';
  import { back } from '../../lib/router.svelte';
  import { formatQty, parseQty } from '../../lib/starters';

  interface Props {
    lists: Lists;
    itemId: string;
  }

  const { lists, itemId }: Props = $props();

  interface Form {
    name: string;
    unit: string;
    defaultQty: string;
    note: string;
    storeIds: string[];
  }

  const item = $derived(lists.view.item(itemId));
  /** Null until edited: until then the form follows the item, including others' changes. */
  let edited = $state<Form | null>(null);
  let confirmDelete = $state(false);

  const form = $derived<Form | null>(
    edited ??
      (item
        ? {
            name: item.name,
            unit: item.unit ?? '',
            defaultQty: item.defaultQty == null ? '' : formatQty(item.defaultQty),
            note: item.note ?? '',
            storeIds: [...item.storeIds],
          }
        : null),
  );
  // Active stores, then archived ones the item still uses, so they can be taken off.
  const stores = $derived([
    ...lists.view.stores(),
    ...lists.view.archivedStores().filter((store) => form?.storeIds.includes(store.id)),
  ]);

  function change(update: Partial<Form>): void {
    if (form) edited = { ...form, ...update };
  }

  function toggle(id: string): void {
    if (!form) return;
    change({
      storeIds: form.storeIds.includes(id) ? form.storeIds.filter((s) => s !== id) : [...form.storeIds, id],
    });
  }

  function save(event: SubmitEvent): void {
    event.preventDefault();
    if (!form || form.name.trim() === '') return;
    lists.editItem(itemId, {
      name: form.name,
      storeIds: form.storeIds,
      unit: form.unit,
      defaultQty: parseQty(form.defaultQty),
      note: form.note,
    });
    back();
  }

  function remove(): void {
    confirmDelete = false;
    lists.deleteItem(itemId);
    back();
  }
</script>

<main>
  <div class="row heading">
    <button type="button" class="link" onclick={back} aria-label={t('action_back')}>←</button>
    <h1>{item?.name ?? t('item_name_label')}</h1>
    {#if item}
      <button type="button" class="danger" onclick={() => (confirmDelete = true)}>
        {t('action_delete')}
      </button>
    {/if}
  </div>

  {#if !lists.loaded}
    <p class="hint" aria-busy="true">{t('loading')}</p>
  {:else if !item || !form}
    <p class="card">{t('item_missing')}</p>
  {:else}
    <form class="card stack" onsubmit={save}>
      <label>
        {t('item_name_label')}
        <input
          value={form.name}
          oninput={(event) => {
            change({ name: event.currentTarget.value });
          }}
          maxlength={ListLimits.ITEM_NAME}
        />
      </label>
      <div class="row">
        <label class="grow">
          {t('default_qty_label')}
          <input
            value={form.defaultQty}
            oninput={(event) => {
              change({ defaultQty: event.currentTarget.value });
            }}
            inputmode="decimal"
            maxlength="8"
          />
        </label>
        <label class="grow">
          {t('unit_label')}
          <input
            value={form.unit}
            oninput={(event) => {
              change({ unit: event.currentTarget.value });
            }}
            maxlength={ListLimits.UNIT}
          />
        </label>
      </div>
      <label>
        {t('note_label')}
        <input
          value={form.note}
          oninput={(event) => {
            change({ note: event.currentTarget.value });
          }}
          maxlength={ListLimits.NOTE}
        />
      </label>
      <fieldset>
        <legend>{t('stores_title')}</legend>
        <StoreChips {stores} selected={form.storeIds} onToggle={toggle} label={t('stores_title')} />
      </fieldset>
      {#if item.onList}
        <div class="row">
          <span class="grow">{t('item_on_list')}</span>
          <button
            type="button"
            onclick={() => {
              lists.removeFromList(itemId);
            }}
          >
            {t('action_remove_from_list')}
          </button>
        </div>
      {/if}
      <button type="submit" class="primary" disabled={form.name.trim() === ''}>{t('action_save')}</button>
    </form>
  {/if}
</main>

{#if confirmDelete && item}
  <ConfirmDialog
    title={t('delete_item_title', item.name)}
    body={t('delete_item_body')}
    confirmLabel={t('action_delete')}
    onConfirm={remove}
    onCancel={() => (confirmDelete = false)}
  />
{/if}

<style>
  .heading h1 {
    flex: 1;
  }

  .grow {
    flex: 1;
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
</style>
