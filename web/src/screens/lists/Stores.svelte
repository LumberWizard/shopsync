<script lang="ts">
  import { ListLimits, type WebStore } from '../../lib/domain';
  import type { Lists } from '../../lib/lists.svelte';
  import { t } from '../../lib/locale.svelte';
  import { back } from '../../lib/router.svelte';
  import { STARTER_NAMES } from '../../lib/starters';

  interface Props {
    lists: Lists;
  }

  const { lists }: Props = $props();

  interface Editor {
    id: string | null;
    name: string;
    kind: 'CATEGORY' | 'STORE';
    includes: string[];
  }

  const stores = $derived(lists.view.stores());
  const archived = $derived(lists.view.archivedStores());
  const missingStarters = $derived(lists.view.missingStarters());
  const names = $derived(new Map(stores.map((store) => [store.id, store.name])));

  let editor = $state<Editor | null>(null);
  let dialog = $state<HTMLDialogElement>();

  $effect(() => {
    if (editor) dialog?.showModal();
  });

  const categories = $derived(stores.filter((store) => store.kind === 'CATEGORY' && store.id !== editor?.id));

  function edit(store: WebStore | null): void {
    editor =
      store == null
        ? { id: null, name: '', kind: 'CATEGORY', includes: [] }
        : {
            id: store.id,
            name: store.name,
            kind: store.kind === 'STORE' ? 'STORE' : 'CATEGORY',
            includes: [...store.includes],
          };
  }

  function close(): void {
    dialog?.close();
    editor = null;
  }

  function save(event: SubmitEvent): void {
    event.preventDefault();
    if (!editor || editor.name.trim() === '') return;
    if (editor.id == null) lists.newStore(editor.name, editor.kind, editor.includes);
    else lists.editStore(editor.id, editor.name, editor.kind, editor.includes);
    close();
  }

  function archive(id: string): void {
    lists.setArchived(id, true);
    close();
  }

  function starterName(key: string): string {
    const message = STARTER_NAMES[key];
    return message === undefined ? key : t(message);
  }

  function addStarters(): void {
    lists.addStarters(Object.fromEntries(missingStarters.map((key) => [key, starterName(key)])));
  }

  function toggleInclude(id: string): void {
    if (!editor) return;
    editor.includes = editor.includes.includes(id)
      ? editor.includes.filter((s) => s !== id)
      : [...editor.includes, id];
  }

  function describe(store: WebStore): string {
    if (store.kind === 'CATEGORY') return t('kind_category');
    const covered = store.includes.map((id) => names.get(id)).filter((name) => name !== undefined);
    return covered.length === 0 ? t('kind_store') : t('store_covers_list', covered.join(', '));
  }

  const starterList = $derived(missingStarters.map(starterName).join(', '));
</script>

<main>
  <div class="row heading">
    <button type="button" class="link" onclick={back} aria-label={t('action_back')}>←</button>
    <h1>{t('stores_title')}</h1>
    <button
      type="button"
      class="primary"
      onclick={() => {
        edit(null);
      }}
    >
      {t('action_new_store')}
    </button>
  </div>

  {#if !lists.loaded}
    <p class="hint" aria-busy="true">{t('loading')}</p>
  {:else}
    {#if stores.length === 0}
      {#if missingStarters.length > 0}
        <section class="card stack">
          <h2>{t('starter_title')}</h2>
          <p>{t('starter_body', starterList)}</p>
          <button type="button" class="primary" onclick={addStarters}>{t('action_add_starters')}</button>
        </section>
      {:else}
        <p class="hint">{t('stores_empty_body')}</p>
      {/if}
    {/if}

    <ul class="stores">
      {#each stores as store, index (store.id)}
        <li class="row">
          <button
            type="button"
            class="link name"
            onclick={() => {
              edit(store);
            }}
          >
            <strong>{store.name}</strong>
            <span class="hint">{describe(store)}</span>
          </button>
          <button
            type="button"
            class="link"
            disabled={index === 0}
            onclick={() => {
              lists.move(store.id, -1);
            }}
            aria-label={t('action_move_up_named', store.name)}
          >
            ↑
          </button>
          <button
            type="button"
            class="link"
            disabled={index === stores.length - 1}
            onclick={() => {
              lists.move(store.id, 1);
            }}
            aria-label={t('action_move_down_named', store.name)}
          >
            ↓
          </button>
        </li>
      {/each}
    </ul>

    {#if archived.length > 0}
      <h2>{t('archived_header')}</h2>
      <ul class="stores">
        {#each archived as store (store.id)}
          <li class="row">
            <span class="name">{store.name}</span>
            <button
              type="button"
              class="link"
              onclick={() => {
                lists.setArchived(store.id, false);
              }}
            >
              {t('action_restore')}
            </button>
          </li>
        {/each}
      </ul>
    {/if}
  {/if}
</main>

{#if editor}
  <dialog bind:this={dialog} aria-labelledby="store-editor-title" oncancel={close}>
    <form class="stack" onsubmit={save}>
      <h2 id="store-editor-title">{t(editor.id == null ? 'action_new_store' : 'edit_store_title')}</h2>
      <label>
        {t('store_name_label')}
        <input bind:value={editor.name} maxlength={ListLimits.STORE_NAME} />
      </label>
      <fieldset class="stack">
        <label class="inline">
          <input type="radio" bind:group={editor.kind} value="CATEGORY" />
          <span>{t('kind_category')} <span class="hint">{t('kind_category_hint')}</span></span>
        </label>
        <label class="inline">
          <input type="radio" bind:group={editor.kind} value="STORE" />
          <span>{t('kind_store')} <span class="hint">{t('kind_store_hint')}</span></span>
        </label>
      </fieldset>
      {#if editor.kind === 'STORE' && categories.length > 0}
        <fieldset class="stack">
          <legend>{t('store_covers')}</legend>
          {#each categories as category (category.id)}
            <label class="inline">
              <input
                type="checkbox"
                checked={editor.includes.includes(category.id)}
                onchange={() => {
                  toggleInclude(category.id);
                }}
              />
              <span>{category.name}</span>
            </label>
          {/each}
        </fieldset>
      {/if}
      <div class="row actions">
        {#if editor.id != null}
          {@const id = editor.id}
          <button
            type="button"
            class="danger"
            onclick={() => {
              archive(id);
            }}
          >
            {t('action_archive')}
          </button>
        {/if}
        <span class="spacer"></span>
        <button type="button" onclick={close}>{t('action_cancel')}</button>
        <button type="submit" class="primary" disabled={editor.name.trim() === ''}>{t('action_save')}</button>
      </div>
    </form>
  </dialog>
{/if}

<style>
  .heading h1 {
    flex: 1;
  }

  .stores {
    list-style: none;
    padding: 0;
  }

  .stores li {
    border-block-end: 1px solid var(--border);
    padding-block: 0.25rem;
  }

  .name {
    flex: 1;
    display: flex;
    flex-direction: column;
    align-items: flex-start;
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

  .spacer {
    flex: 1;
  }
</style>
