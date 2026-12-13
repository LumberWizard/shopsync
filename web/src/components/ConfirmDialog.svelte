<script lang="ts">
  import { t } from '../lib/locale.svelte';

  interface Props {
    title: string;
    body: string;
    confirmLabel: string;
    onConfirm: () => void;
    onCancel: () => void;
  }

  const { title, body, confirmLabel, onConfirm, onCancel }: Props = $props();

  let dialog = $state<HTMLDialogElement>();

  $effect(() => {
    dialog?.showModal();
  });
</script>

<dialog bind:this={dialog} aria-labelledby="confirm-title" oncancel={onCancel}>
  <h2 id="confirm-title">{title}</h2>
  <p>{body}</p>
  <div class="row actions">
    <button type="button" onclick={onCancel}>{t('action_cancel')}</button>
    <button type="button" class="primary" onclick={onConfirm}>{confirmLabel}</button>
  </div>
</dialog>

<style>
  .actions {
    justify-content: flex-end;
  }
</style>
