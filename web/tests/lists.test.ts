import { deleteField, increment, type FieldValue } from 'firebase/firestore';
import { describe, expect, it } from 'vitest';
import { WebLists } from '../src/lib/domain';
import { toFirestore } from '../src/lib/fieldOps';
import { parseRoute, routePath, type Route } from '../src/lib/routes';
import { parseQty } from '../src/lib/starters';

// The list facade as the web app drives it: snapshots in, view objects and write fields out.

type Fields = Record<string, unknown>;

/** Applies facade writes to plain documents, the way Firestore would. */
function apply(data: Fields, update: Fields): Fields {
  const result = { ...data };
  for (const [key, value] of Object.entries(update)) {
    if (typeof value === 'object' && value !== null && '__op' in value) {
      const op = value as { __op: string; by?: number };
      if (op.__op === 'delete') Reflect.deleteProperty(result, key);
      else result[key] = ((result[key] as number | undefined) ?? 0) + (op.by ?? 0);
    } else {
      result[key] = value;
    }
  }
  return result;
}

function household(): { lists: WebLists; stores: Map<string, Fields>; items: Map<string, Fields> } {
  const lists = new WebLists();
  const stores = new Map<string, Fields>();
  const items = new Map<string, Fields>();
  stores.set('sup', lists.newStore('Supermarket', 'CATEGORY', [], 0, 1, 'supermarket') as Fields);
  stores.set('ph', lists.newStore('Pharmacy', 'CATEGORY', [], 1, 1, null) as Fields);
  lists.setStores([...stores.keys()], [...stores.values()]);
  return { lists, stores, items };
}

describe('the list facade', () => {
  it('adds items, shows them per store and counts them on Home', () => {
    const { lists, items } = household();
    const milk = lists.addItem('חָלָב', ['sup'], 2, null, false, 'me', 10);
    expect(milk.itemId).toBeNull();
    items.set('m', milk.fields as Fields);
    items.set('a', lists.addItem('Aspirin', ['ph'], null, null, false, 'me', 10).fields as Fields);
    lists.setItems([...items.keys()], [...items.values()]);

    expect(lists.storeList('sup', 20).map((row) => row.item.name)).toEqual(['חָלָב']);
    expect(lists.tiles().map((tile) => [tile.store.name, tile.count])).toEqual([
      ['Supermarket', 1],
      ['Pharmacy', 1],
    ]);
    // Niqqud and case don't matter when matching the catalog.
    expect(lists.findExact('חלב')?.id).toBe('m');
    expect(lists.search('חל', 5).map((item) => item.id)).toEqual(['m']);
    expect(lists.missingStarters()).not.toContain('supermarket');
  });

  it('checks off and undoes exactly', () => {
    const { lists, items } = household();
    items.set('m', lists.addItem('Milk', ['sup'], null, null, false, 'me', 10).fields as Fields);
    lists.setItems([...items.keys()], [...items.values()]);
    const change = lists.checkOff('m', 'sup', 50);
    if (change == null) throw new Error('no change');
    const bought = apply(items.get('m') ?? {}, change.update as Fields);
    expect(bought.purchaseCount).toBe(1);
    expect(bought.need).toBeUndefined();
    const undone = apply(bought, change.undo as Fields);
    lists.setItems(['m'], [undone]);
    expect(lists.item('m')?.onList).toBe(true);
    expect(lists.item('m')?.purchaseCount).toBe(0);
  });

  it('puts a one-off at another store without changing the usual ones', () => {
    const { lists, items } = household();
    const fields = lists.addItem('Milk', ['sup'], null, null, false, 'me', 10).fields as Fields;
    Reflect.deleteProperty(fields, 'need');
    items.set('m', fields);
    lists.setItems([...items.keys()], [...items.values()]);
    const write = lists.addItem('milk', ['ph'], null, null, true, 'me', 20);
    expect(write.itemId).toBe('m');
    lists.setItems(['m'], [apply(fields, write.fields as Fields)]);
    expect([...(lists.item('m')?.storeIds ?? [])]).toEqual(['sup']);
    expect(lists.storeList('ph', 30).map((row) => row.item.id)).toEqual(['m']);
    expect(lists.storeList('sup', 30)).toEqual([]);
  });

  it('previews a pasted Hebrew list', () => {
    const { lists } = household();
    const rows = lists.importRows('חלב x2, לחם\n3 עגבניות', ['sup']);
    expect(rows.map((row) => [row.name, row.qty ?? null])).toEqual([
      ['חלב', 2],
      ['לחם', null],
      ['עגבניות', 3],
    ]);
  });
});

describe('field operations', () => {
  it('become Firestore sentinels', () => {
    const out = toFirestore({
      need: { __op: 'delete' },
      purchaseCount: { __op: 'increment', by: -1 },
      name: 'x',
    });
    expect((out.need as FieldValue).isEqual(deleteField())).toBe(true);
    expect((out.purchaseCount as FieldValue).isEqual(increment(-1))).toBe(true);
    expect(out.name).toBe('x');
  });
});

describe('routes', () => {
  const routes: Route[] = [
    { name: 'home' },
    { name: 'household' },
    { name: 'stores' },
    { name: 'all' },
    { name: 'store', id: 'abc' },
    { name: 'add', store: null },
    { name: 'add', store: 'abc' },
    { name: 'import', store: 'x_1' },
    { name: 'item', id: 'i-9' },
  ];

  it('round-trip through the address bar', () => {
    for (const route of routes) {
      expect(parseRoute(new URL(routePath(route), 'https://example.web.app'))).toEqual(route);
    }
  });

  it('send unknown or malformed addresses Home', () => {
    for (const path of ['/nope', '/store', '/store/a/b', '/item/%3Cx%3E', '/join?code=X']) {
      expect(parseRoute(new URL(path, 'https://example.web.app'))).toEqual({ name: 'home' });
    }
    expect(parseRoute(new URL('/add?store=<bad>', 'https://example.web.app'))).toEqual({
      name: 'add',
      store: null,
    });
  });
});

describe('quantities', () => {
  it('accept a decimal comma and ignore nonsense', () => {
    expect(parseQty('1,5')).toBe(1.5);
    expect(parseQty(' 2 ')).toBe(2);
    expect(parseQty('two')).toBeNull();
    expect(parseQty('0')).toBeNull();
    expect(parseQty('')).toBeNull();
  });
});
