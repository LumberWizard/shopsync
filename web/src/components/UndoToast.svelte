<script lang="ts">
  import { t } from '../lib/locale.svelte';

  interface Props {
    message: string;
    onUndo: () => void;
    onClose: () => void;
  }

  const { message, onUndo, onClose }: Props = $props();

  const SHOW_MILLIS = 6000;

  $effect(() => {
    // The parent wraps each offer in {#key}, so a second check-off gets a fresh toast and its own few seconds.
    const timer = setTimeout(onClose, SHOW_MILLIS);
    return () => {
      clearTimeout(timer);
    };
  });
</script>

<div class="toast" role="status">
  <span>{message}</span>
  <button type="button" class="link" onclick={onUndo}>{t('action_undo')}</button>
</div>

<style>
  .toast {
    position: fixed;
    inset-block-end: 1rem;
    inset-inline: 1rem;
    max-inline-size: 30rem;
    margin-inline: auto;
    display: flex;
    justify-content: space-between;
    align-items: center;
    gap: 1rem;
    padding: 0.75rem 1rem;
    border-radius: var(--radius);
    background: var(--text);
    color: var(--surface);
    box-shadow: 0 4px 16px rgb(0 0 0 / 25%);
  }

  .toast button {
    color: inherit;
    font-weight: 700;
  }
</style>
