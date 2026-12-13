<script lang="ts">
  import { isLocale } from '../lib/i18n';
  import { i18n, setLocale, t } from '../lib/locale.svelte';

  function choose(event: Event & { currentTarget: HTMLSelectElement }): void {
    const value = event.currentTarget.value;
    if (isLocale(value)) setLocale(value);
  }
</script>

<label class="picker">
  <span class="hint">{t('language')}</span>
  <select value={i18n.locale} onchange={choose}>
    <option value="en" lang="en">English</option>
    <option value="he" lang="he">עברית</option>
  </select>
</label>

<style>
  .picker {
    flex-direction: row;
    align-items: center;
    gap: 0.5rem;
    font-weight: 400;
    margin-inline-start: auto;
  }

  select {
    font: inherit;
    padding: 0.25rem 0.5rem;
    border-radius: 8px;
    border: 1px solid var(--border);
    background: var(--surface);
    color: var(--text);
  }
</style>
