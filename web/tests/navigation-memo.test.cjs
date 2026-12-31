const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const test = require('node:test');
const vm = require('node:vm');

const source = readFileSync(join(__dirname, '../static/app.js'), 'utf8');

function start() {
  const app = { querySelectorAll: () => [] };
  const storage = new Map([['recentTabs:Julian', 'memos,chores,today']]);
  const handlers = {};
  const writes = [];
  const context = vm.createContext({
    document: {
      documentElement: { dataset: {} }, querySelector: () => null,
      getElementById: () => app,
      addEventListener(type, listener) { handlers[type] = listener; },
    },
    localStorage: {
      getItem: key => storage.get(key) ?? null,
      setItem: (key, value) => storage.set(key, value),
    },
    navigator: {}, window: { matchMedia: () => ({ matches: false }), scrollTo() {} },
    location: { search: '' }, URLSearchParams, history: { replaceState() {} }, setInterval() {},
  });
  vm.runInContext(source, context);
  context.refresh = context.loadLights = context.loadShopping = () => {};
  context.write = (path, payload) => writes.push([path, { ...payload }]);
  const { S, actions, render, navTabs } = vm.runInContext('({ S, actions, render, navTabs })', context);
  Object.assign(S, { token: 'test', me: 'Julian', tab: 'memos', today: '2026-12-31', loaded: true });
  render();

  function swipe(dx, dy = 0, overrides = {}, move = [dx, dy]) {
    const target = { closest: () => null, parentElement: null, scrollWidth: 320, clientWidth: 320, ...overrides };
    const point = (x, y) => ({ identifier: 1, clientX: 160 + x, clientY: 200 + y });
    handlers.touchstart({ target, touches: [point(0, 0)] });
    handlers.touchmove({ target, touches: [point(...move)] });
    handlers.touchend({ target, touches: [], changedTouches: [point(dx, dy)] });
  }
  return { S, actions, writes, app, navTabs, swipe, storage };
}

test('Everyone requires confirmation, cancel keeps the draft and confirm sends once', () => {
  const { S, actions, writes, app } = start();
  const draft = '  Dinner 🍜 <now>  ';
  S.memoBody = draft;
  actions['send-memo']();
  assert.equal(S.dialog.type, 'confirm-memo');
  assert.match(app.innerHTML, /role="dialog".*?confirm-memo/s);
  assert.ok(app.innerHTML.includes('This will send a notification to everyone in the family.'));
  assert.deepEqual(writes, []);
  actions['close-dialog']({ classList: { contains: () => false } });
  actions['confirm-memo']();
  assert.equal(S.dialog, null);
  assert.equal(S.memoBody, draft);
  assert.equal(S.memoTo, 'Everyone');
  assert.deepEqual(writes, []);
  actions['send-memo']();
  actions['confirm-memo']();
  actions['confirm-memo']();
  assert.equal(S.dialog, null);
  assert.equal(S.memoBody, '');
  assert.deepEqual(writes, [['/api/memos', { to: 'Everyone', from: 'Julian', body: draft.trim() }]]);
});

test('blank memos do nothing and one recipient receives a memo directly', () => {
  const { S, actions, writes } = start();
  for (const body of ['', '  \n ']) {
    S.memoBody = body;
    actions['send-memo']();
    assert.equal(S.dialog, null);
    assert.equal(S.memoBody, body);
    assert.deepEqual(writes, []);
  }
  actions['memo-to']({ dataset: { value: 'Sally' } });
  S.memoBody = ' Hello ';
  actions['send-memo']();
  assert.equal(S.dialog, null);
  assert.equal(S.memoBody, '');
  assert.equal(S.memoTo, 'Sally');
  assert.deepEqual(writes, [['/api/memos', { to: 'Sally', from: 'Julian', body: 'Hello' }]]);
});

test('swipes follow the visible recent order in both directions and stop at edges', () => {
  const { S, navTabs, swipe, storage, app } = start();
  S.memoBody = 'Unsent 🍜';
  const tabs = Array.from(navTabs(), tab => tab.id);
  assert.deepEqual(tabs.slice(0, 3), ['memos', 'chores', 'today']);
  for (const dx of [-64, 100]) {
    const path = dx < 0 ? tabs : [...tabs].reverse();
    for (const expected of [...path.slice(1), path.at(-1)]) {
      swipe(dx);
      assert.equal(S.tab, expected);
      assert.ok(app.innerHTML.includes(`data-tab="${expected}" aria-current="page"`));
      assert.equal(S.memoBody, 'Unsent 🍜');
      assert.equal(storage.get('recentTabs:Julian').split(',')[0], expected);
    }
  }
});

test('short, diagonal, vertical, slider, scroll area and dialog gestures keep the tab', () => {
  const { S, swipe, actions } = start();
  swipe(-63.5);
  swipe(-90, -60);
  swipe(-90, 160);
  swipe(-120, 10, {}, [2, 30]);
  swipe(-120, 0, { type: 'range', closest(selector) { return selector.includes('input') ? this : null; } });
  swipe(-120, 0, { parentElement: { clientWidth: 320, scrollWidth: 640 } });
  assert.equal(S.tab, 'memos');
  S.memoBody = 'hello';
  actions['send-memo']();
  swipe(-120);
  assert.equal(S.tab, 'memos');
  assert.equal(S.dialog.type, 'confirm-memo');
});
