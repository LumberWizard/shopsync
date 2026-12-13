<script lang="ts">
  import { t } from '../lib/locale.svelte';

  interface Props {
    onRetry: () => void;
  }

  const { onRetry }: Props = $props();
</script>

<main>
  <section class="card stack">
    <h1>{t('unavailable_title')}</h1>
    <p>{t('unavailable_body')}</p>
    <div class="row">
      <button type="button" class="primary" onclick={onRetry}>{t('action_retry')}</button>
    </div>
  </section>
</main>
