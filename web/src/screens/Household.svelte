<script lang="ts">
  import QRCode from 'qrcode';
  import ConfirmDialog from '../components/ConfirmDialog.svelte';
  import { Invites, type WebHousehold, type WebMember } from '../lib/domain';
  import { errorMessage } from '../lib/errors';
  import {
    createInvite,
    leaveHousehold,
    makeTypable,
    regenerateRecoveryCode,
    removeMember,
    type Invite,
  } from '../lib/household';
  import type { MessageKey } from '../lib/i18n';
  import { joinLinkFor } from '../lib/joinLink';
  import { t } from '../lib/locale.svelte';

  interface Props {
    uid: string;
    household: WebHousehold;
  }

  const { uid, household }: Props = $props();

  type Confirm = { kind: 'remove'; member: WebMember } | { kind: 'regenerate' } | { kind: 'leave' };

  let invite = $state<Invite | null>(null);
  let inviteQr = $state<string | null>(null);
  let copied = $state(false);
  let confirming = $state<Confirm | null>(null);
  let busy = $state(false);
  let error = $state<MessageKey | null>(null);

  // The link carries the household key in its fragment, which browsers never send to a server.
  const inviteLink = $derived(
    invite
      ? joinLinkFor(invite.code, location.host, { version: invite.linkVersion, key: invite.linkKey })
      : null,
  );
  const canShare = typeof navigator.share === 'function';

  $effect(() => {
    const link = inviteLink;
    inviteQr = null;
    if (link == null) return;
    let current = true;
    QRCode.toDataURL(link, { margin: 1, width: 240 })
      .then((url) => {
        if (current) inviteQr = url;
      })
      .catch(() => {
        // The code and link below still work without the picture.
      });
    return () => {
      current = false;
    };
  });

  /** Runs [work] with the actions disabled; they're always re-enabled, whatever happens. */
  async function run(work: () => Promise<void>): Promise<void> {
    if (busy) return;
    busy = true;
    error = null;
    try {
      await work();
    } catch (failure) {
      error = errorMessage(failure);
    } finally {
      busy = false;
    }
  }

  function newInvite(): void {
    void run(async () => {
      invite = await createInvite(household.id);
      copied = false;
    });
  }

  async function copyLink(link: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(link);
      copied = true;
    } catch {
      copied = false; // clipboard refused: the link is on screen to copy by hand
    }
  }

  function showTypedCode(current: Invite): void {
    void run(async () => {
      invite = await makeTypable(current);
    });
  }

  async function share(link: string): Promise<void> {
    try {
      await navigator.share({ text: t('invite_share_text', link) });
    } catch {
      // Dismissed, or sharing isn't allowed here; nothing to undo.
    }
  }

  function confirmed(action: Confirm): void {
    confirming = null;
    void run(async () => {
      switch (action.kind) {
        case 'remove':
          await removeMember(household.id, action.member.uid);
          break;
        case 'regenerate':
          await regenerateRecoveryCode(household);
          break;
        case 'leave':
          await leaveHousehold(household.id);
          break;
      }
    });
  }
</script>

<main>
  <h1>{t('household_title')}: {household.name}</h1>

  {#if error}
    <p class="error" role="alert">{t(error)}</p>
  {/if}

  <section class="card" aria-labelledby="members-title">
    <h2 id="members-title">{t('household_members')}</h2>
    <ul class="members">
      {#each household.members as member (member.uid)}
        <li class="row">
          <span class="name">{member.uid === uid ? t('member_me', member.name) : member.name}</span>
          {#if member.uid !== uid}
            <button
              type="button"
              class="link danger"
              disabled={busy}
              aria-label={t('action_remove_member', member.name)}
              onclick={() => {
                confirming = { kind: 'remove', member };
              }}
            >
              {t('action_remove')}
            </button>
          {/if}
        </li>
      {/each}
    </ul>
  </section>

  <section class="card stack" aria-labelledby="invite-title">
    <h2 id="invite-title">{t('invite_title')}</h2>
    {#if invite && inviteLink}
      <p>{t('invite_body')}</p>
      {#if inviteQr}
        <img class="qr" src={inviteQr} alt={t('invite_qr_description')} width="240" height="240" />
      {/if}
      {#if invite.typable}
        <p>{t('invite_body_typed')}</p>
        <p class="code" data-testid="invite-code">{Invites.format(invite.code)}</p>
      {/if}
      <label>
        {t('invite_link_label')}
        <input class="link-field" readonly value={inviteLink} />
      </label>
      <div class="row">
        <button type="button" onclick={() => copyLink(inviteLink)}>{t('action_copy_link')}</button>
        {#if canShare}
          <button type="button" onclick={() => share(inviteLink)}>
            {t('action_share')}
          </button>
        {/if}
        {#if copied}
          <span class="hint" role="status">{t('link_copied')}</span>
        {/if}
      </div>
      {#if !invite.typable}
        {@const current = invite}
        <div class="row">
          <button
            type="button"
            class="link"
            disabled={busy}
            onclick={() => {
              showTypedCode(current);
            }}
          >
            {busy ? t('working') : t('action_show_typed_code')}
          </button>
        </div>
      {/if}
    {:else}
      <div class="row">
        <button type="button" class="primary" disabled={busy} onclick={newInvite}>
          {busy ? t('working') : t('action_create_invite')}
        </button>
      </div>
    {/if}
  </section>

  <section class="card stack" aria-labelledby="recovery-title">
    <h2 id="recovery-title">{t('recovery_title')}</h2>
    <p>{t('recovery_body')}</p>
    <p class="code" data-testid="recovery-code">{Invites.format(household.recoveryCode)}</p>
    <div class="row">
      <button
        type="button"
        disabled={busy}
        onclick={() => {
          confirming = { kind: 'regenerate' };
        }}
      >
        {t('action_regenerate')}
      </button>
    </div>
  </section>

  <section class="row">
    <button
      type="button"
      class="danger"
      disabled={busy}
      onclick={() => {
        confirming = { kind: 'leave' };
      }}
    >
      {t('action_leave')}
    </button>
  </section>
</main>

{#if confirming}
  {@const action = confirming}
  {#if action.kind === 'remove'}
    <ConfirmDialog
      title={t('remove_member_title', action.member.name)}
      body={t('remove_member_body')}
      confirmLabel={t('action_remove')}
      onConfirm={() => {
        confirmed(action);
      }}
      onCancel={() => (confirming = null)}
    />
  {:else if action.kind === 'regenerate'}
    <ConfirmDialog
      title={t('regenerate_title')}
      body={t('regenerate_body')}
      confirmLabel={t('action_regenerate')}
      onConfirm={() => {
        confirmed(action);
      }}
      onCancel={() => (confirming = null)}
    />
  {:else}
    <ConfirmDialog
      title={t('leave_title')}
      body={t('leave_body')}
      confirmLabel={t('action_leave_confirm')}
      onConfirm={() => {
        confirmed(action);
      }}
      onCancel={() => (confirming = null)}
    />
  {/if}
{/if}

<style>
  .members {
    list-style: none;
    padding: 0;
    margin: 0;
  }

  .members li {
    justify-content: space-between;
    padding-block: 0.4rem;
    border-block-end: 1px solid var(--border);
  }

  .members li:last-child {
    border-block-end: none;
  }

  .qr {
    align-self: center;
    background: #fff;
    border-radius: 8px;
  }

  .link-field {
    direction: ltr;
    font-weight: 400;
  }
</style>
