import { describe, expect, it } from 'vitest';

import { sortPostmanItems } from './PostmanViewer';

describe('Postman collection ordering', () => {
  it('sorts nested collections without mutating source arrays or replacing request identity', () => {
    const first = { name: 'address', request: { method: 'GET', url: '/address' } };
    const last = { name: 'Zebra', request: { method: 'GET', url: '/zebra' } };
    const folder = { name: 'Folder', item: [last, first] };
    const source = [last, folder, first];
    const sorted = sortPostmanItems(source);
    expect(sorted.map(item => item.name)).toEqual(['address', 'Folder', 'Zebra']);
    expect(sorted[1].item).toEqual([first, last]);
    expect(sorted[0]).toBe(first);
    expect(source).toEqual([last, folder, first]);
    expect(folder.item).toEqual([last, first]);
  });

  it('breaks equal-name ties by method and request URL', () => {
    const sorted = sortPostmanItems([
      { name: 'items', request: { method: 'POST', url: '/items' } },
      { name: 'items', request: { method: 'GET', url: '/z' } },
      { name: 'items', request: { method: 'GET', url: '/a' } },
    ]);
    expect(sorted.map(item => item.request?.url)).toEqual(['/a', '/z', '/items']);
  });
});
