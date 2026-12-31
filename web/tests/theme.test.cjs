// Run with node --test tests/theme.test.cjs from web/.
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = readFileSync(join(__dirname, '../static/app.js'), 'utf8');
const themes = ['cinema', 'teal', 'ocean', 'berry', 'forest', 'night'];

function start(saved) {
  const root = { dataset: {} };
  const storage = new Map([['theme', saved]]);
  const app = { querySelectorAll: () => [] };
  const context = vm.createContext({
    document: {
      documentElement: root, querySelector: () => null,
      getElementById: () => app, addEventListener() {},
    },
    localStorage: {
      getItem: key => storage.get(key) ?? null,
      setItem: (key, value) => storage.set(key, value),
    },
    navigator: {}, window: { matchMedia: () => ({ matches: false }) },
    location: { search: '' }, URLSearchParams, setInterval() {},
  });
  vm.runInContext(source, context);
  const { S, THEMES, actions } = vm.runInContext('({ S, THEMES, actions })', context);
  return { S, THEMES, actions, root, storage };
}

test('Cinema is first and is used for missing or invalid preferences', () => {
  for (const saved of [null, '', 'obsolete', '0', 'constructor']) {
    const { S, THEMES, root } = start(saved);
    assert.deepEqual(Array.from(THEMES, t => t.id), themes);
    assert.equal(THEMES[0].label, 'Cinema');
    assert.equal(S.theme, 'cinema');
    assert.equal(root.dataset.theme, 'cinema');
  }
});

test('selecting each theme applies it and preserves it on restart', () => {
  const { actions, S, storage, root } = start(null);
  for (const id of themes) {
    actions.theme({ dataset: { value: id } });
    const expected = id === 'teal' ? undefined : id;
    assert.equal(S.theme, id);
    assert.equal(root.dataset.theme, expected);
    assert.equal(storage.get('theme'), id);
    const restarted = start(storage.get('theme'));
    assert.equal(restarted.S.theme, id);
    assert.equal(restarted.root.dataset.theme, expected);
  }
});
