<script lang="ts">
  import type { WebStore } from '../lib/domain';

  interface Props {
    stores: WebStore[];
    selected: string[];
    onToggle: (id: string) => void;
    label: string;
  }

  const { stores, selected, onToggle, label }: Props = $props();
</script>

<div class="chips" role="group" aria-label={label}>
  {#each stores as store (store.id)}
    <label class="chip">
      <input
        type="checkbox"
        checked={selected.includes(store.id)}
        onchange={() => {
          onToggle(store.id);
        }}
      />
      <span>{store.name}</span>
    </label>
  {/each}
</div>

<style>
  .chips {
    display: flex;
    flex-wrap: wrap;
    gap: 0.5rem;
  }

  .chip {
    flex-direction: row;
    align-items: center;
    gap: 0.35rem;
    font-weight: 400;
    padding: 0.3rem 0.8rem;
    border: 1px solid var(--border);
    border-radius: 999px;
    cursor: pointer;
  }

  .chip:has(input:checked) {
    border-color: var(--accent);
    background: color-mix(in srgb, var(--accent) 15%, transparent);
  }

  .chip input {
    margin: 0;
  }
</style>
