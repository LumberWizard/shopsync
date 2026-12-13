<script lang="ts">
  import { untrack } from 'svelte';
  import { Limits } from '../lib/domain';
  import { errorMessage } from '../lib/errors';
  import type { WebLinkKey } from '../lib/domain';
  import { createHousehold, joinHousehold, type JoinResult } from '../lib/household';
  import type { MessageKey } from '../lib/i18n';
  import { t } from '../lib/locale.svelte';

  interface Props {
    displayName: string | null;
    removed: boolean;
    /** From an invite link the page was opened with: go straight to joining once the name is in. */
    initialCode: string | null;
    /** The household key from that link, for its code. */
    fromLink: { code: string; key: WebLinkKey } | null;
  }

  const { displayName, removed, initialCode, fromLink }: Props = $props();

  type Step = 'name' | 'choose' | 'create' | 'join';

  // Props seed the form once; after that it's the person's to edit.
  const seed = untrack(() => ({ name: displayName ?? '', code: initialCode ?? '' }));
  let step = $state<Step>('name');
  let name = $state(seed.name);
  let householdName = $state('');
  let code = $state(seed.code);
  let busy = $state(false);
  let error = $state<MessageKey | null>(null);

  const trimmedName = $derived(name.trim());
  const nameValid = $derived(trimmedName.length > 0 && trimmedName.length <= Limits.PERSON_NAME);
  const householdValid = $derived(
    householdName.trim().length > 0 && householdName.trim().length <= Limits.HOUSEHOLD_NAME,
  );

  const joinErrors: Record<Exclude<JoinResult, 'joined'>, MessageKey> = {
    invalidCode: 'error_invalid_code',
    notFound: 'error_code_not_found',
    expired: 'error_code_expired',
    refused: 'error_join_refused',
    needsLink: 'error_code_needs_link',
  };

  function go(next: Step): void {
    error = null;
    step = next;
  }

  function afterName(): void {
    if (nameValid) go(code === '' ? 'choose' : 'join');
  }

  function back(): void {
    go(step === 'choose' ? 'name' : 'choose');
  }

  /** Runs [work] with the form disabled; it's always re-enabled, whatever happens. */
  async function run(work: () => Promise<MessageKey | null>): Promise<void> {
    if (busy) return;
    busy = true;
    error = null;
    try {
      error = await work();
    } catch (failure) {
      error = errorMessage(failure);
    } finally {
      busy = false;
    }
  }

  function create(event: SubmitEvent): void {
    event.preventDefault();
    if (!householdValid) return;
    void run(async () => {
      await createHousehold(trimmedName, householdName.trim());
      return null;
    });
  }

  function join(event: SubmitEvent): void {
    event.preventDefault();
    void run(async () => {
      const result = await joinHousehold(trimmedName, code, fromLink);
      return result === 'joined' ? null : joinErrors[result];
    });
  }
</script>

<main>
  <h1>{t('onboarding_title')}</h1>

  {#if removed}
    <p class="notice" role="status">{t('removed_from_household')}</p>
  {/if}

  <section class="card">
    {#if step === 'name'}
      <form
        class="stack"
        onsubmit={(event) => {
          event.preventDefault();
          afterName();
        }}
      >
        <label>
          {t('onboarding_name_label')}
          <input bind:value={name} maxlength={Limits.PERSON_NAME} autocomplete="nickname" required />
          <span class="hint">{t('onboarding_name_hint')}</span>
        </label>
        <div class="row">
          <button type="submit" class="primary" disabled={!nameValid}>
            {t('action_continue')}
          </button>
        </div>
      </form>
    {:else if step === 'choose'}
      <div class="stack">
        <h2>{t('onboarding_choose_title')}</h2>
        <button
          type="button"
          class="primary"
          onclick={() => {
            go('create');
          }}
        >
          {t('action_create_household')}
        </button>
        <button
          type="button"
          onclick={() => {
            go('join');
          }}
        >
          {t('action_join_household')}
        </button>
        <div class="row">
          <button type="button" class="link" onclick={back}>{t('action_back')}</button>
        </div>
      </div>
    {:else if step === 'create'}
      <form class="stack" onsubmit={create}>
        <label>
          {t('household_name_label')}
          <input bind:value={householdName} maxlength={Limits.HOUSEHOLD_NAME} required disabled={busy} />
        </label>
        <div class="row">
          <button type="button" class="link" onclick={back} disabled={busy}>
            {t('action_back')}
          </button>
          <button type="submit" class="primary" disabled={busy || !householdValid}>
            {busy ? t('working') : t('action_create')}
          </button>
        </div>
      </form>
    {:else}
      <form class="stack" onsubmit={join}>
        <p>{t('onboarding_join_body')}</p>
        <label>
          {t('invite_code_label')}
          <input
            bind:value={code}
            class="code"
            autocomplete="off"
            autocapitalize="characters"
            spellcheck="false"
            required
            disabled={busy}
          />
        </label>
        <div class="row">
          <button type="button" class="link" onclick={back} disabled={busy}>
            {t('action_back')}
          </button>
          <button type="submit" class="primary" disabled={busy || code.trim() === ''}>
            {busy ? t('working') : t('action_join')}
          </button>
        </div>
      </form>
    {/if}

    {#if error}
      <p class="error" role="alert">{t(error)}</p>
    {/if}
  </section>
</main>
