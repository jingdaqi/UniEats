import assert from 'node:assert/strict';

const gateway = process.env.UNIEATS_GATEWAY;
async function request(path, { session, method = 'GET', body, internal = false } = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (session) headers.Authorization = 'Bearer ' + session.token;
  if (internal) headers['X-Service-Key'] = process.env.SERVICE_KEY;
  const response = await fetch((internal ? process.env.MENU_URL : gateway) + path, {
    method, headers, body: JSON.stringify(body), signal: AbortSignal.timeout(15000),
  });
  if (!response.ok) throw new Error(method + ' ' + path + ' failed (' + response.status + ')');
  return response.json();
}

const login = username => request('/api/auth/login', {
  method: 'POST', body: { username, password: 'UniEats123!' },
});
const merchant = await login('merchant');
const report = days => request('/api/orders/reports?days=' + days, { session: merchant });
const today = await report(1);
assert.deepEqual(today.summary, {
  orders: 128, completed: 116, newCustomers: 32, revenueCents: 266800,
  averageCents: 2300, completionRate: 116 / 128,
});
assert.equal(today.statuses.CANCELLED, 5);
assert.equal(today.top.length, 10);
const month = await report(30);
assert.equal(month.days.length, 30);
assert.ok(month.days.every(day => day.orders > 0));

// Open orders use the normal reservation path so a cancellation restores bundle stock too.
for (const status of ['PAID', 'ACCEPTED', 'DELIVERING']) {
  const page = await request('/api/orders?status=' + status, { session: merchant });
  for (const { id } of page.items) {
    const order = await request('/api/orders/' + id, { session: merchant });
    const lines = order.lines.map(({ itemId, quantity, flavor, priceCents }) =>
      ({ itemId, quantity, flavor, expectedUnitPriceCents: priceCents }));
    await request('/internal/menu/reservations/' + id, {
      method: 'POST', internal: true,
      body: { shopId: order.shopId, lines, expectedTotalCents: order.merchandiseCents },
    });
  }
}

const student = await login('student');
await request('/api/user/addresses', {
  session: student, method: 'POST',
  body: { name: 'Lin', phone: '00000000000', detail: 'Maple Hall, Room 208',
    latitude: 31.2305, longitude: 121.471, isDefault: true },
});
for (const itemId of [2, 3, 13]) {
  await request('/api/orders/cart', {
    session: student, method: 'PUT',
    body: { itemId, quantity: 1, flavor: itemId === 2 ? '微辣' : '' },
  });
}
console.log('Sample data ready: %d orders over 30 days.', month.summary.orders);
