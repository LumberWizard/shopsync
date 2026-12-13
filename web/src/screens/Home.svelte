<script lang="ts">
  import { t } from '../lib/locale.svelte';

  interface Props {
    householdName: string;
  }

  const { householdName }: Props = $props();
</script>

<main>
  <h1>{householdName}</h1>
  <section class="card">
    <p>{t('home_lists_coming')}</p>
  </section>
</main>
