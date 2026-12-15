// Node 22+. Run against a demo installation with DEMO_ACCOUNTS and DEMO_PAYMENT enabled.
// Usage: node scripts/smoke.mjs [http://127.0.0.1:8080]
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { setTimeout as sleep } from 'node:timers/promises';

const base = new URL(process.argv[2] ?? process.env.UNIEATS_URL ?? 'http://127.0.0.1:8080');
const runId = randomUUID().slice(0, 12);
const sockets = [];
const cleanup = [];
const timeoutMs = 25_000;
const pass = message => console.log('PASS  ' + message);

async function call(actor, method, path, body, options = {}) {
  const headers = {};
  if (actor) headers.Authorization = 'Bearer ' + actor.token;
  if (body !== undefined && !(body instanceof FormData)) headers['Content-Type'] = 'application/json';
  const response = await fetch(new URL(path, base), { method, headers,
    body: body === undefined || body instanceof FormData ? body : JSON.stringify(body),
    signal: AbortSignal.timeout(12_000) });
  if (options.expect !== undefined) {
    assert.equal(response.status, options.expect, method + ' ' + path + ' returned ' + response.status);
    await response.arrayBuffer();
    return;
  }
  if (!response.ok) throw new Error(method + ' ' + path + ' → ' + response.status + ' ' + (await response.text()).slice(0, 400));
  if (options.bytes) return { bytes: Buffer.from(await response.arrayBuffer()), headers: response.headers };
  if (response.status === 204) return;
  return response.json();
}

async function until(description, predicate) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const value = await predicate();
    if (value) return value;
    await sleep(120);
  }
  throw new Error('Timed out waiting for ' + description);
}

async function watch(actor) {
  const { ticket } = await call(actor, 'POST', '/api/notifications/ticket');
  const url = new URL('/ws', base);
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
  url.searchParams.set('ticket', ticket);
  const socket = new WebSocket(url);
  const events = [];
  sockets.push(socket);
  socket.addEventListener('message', event => { events.push(JSON.parse(event.data)); });
  await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('WebSocket handshake timed out')), 8_000);
    socket.addEventListener('open', () => { clearTimeout(timer); resolve(); }, { once: true });
    socket.addEventListener('error', () => { clearTimeout(timer); reject(new Error('WebSocket handshake failed')); }, { once: true });
  });
  return { socket, events };
}

function eventFor(stream, id, kind, status) {
  return until(kind + '/' + status + ' over WebSocket', () => {
    assert.equal(stream.socket.readyState, WebSocket.OPEN, 'notification connection closed');
    return stream.events.find(event => event.orderId === id && event.kind === kind && event.status === status);
  });
}

async function main() {
  const password = process.env.SMOKE_MERCHANT_PASSWORD ?? 'UniEats123!';
  const [merchant, other] = await Promise.all(['merchant', 'merchant2'].map(username =>
    call(null, 'POST', '/api/auth/login', { username, password })));
  const students = await Promise.all(['a', 'b'].map(label => call(null, 'POST', '/api/auth/register', {
    username: 'smoke_' + runId + '_' + label, password: randomUUID(), name: '测试学生 ' + label
  })));
  assert.notEqual(merchant.user.shopId, other.user.shopId);
  const shop = merchant.user.shopId;
  const catalog = () => call(students[0], 'GET', '/api/menu/shops/' + shop + '/catalog');
  const admin = '/api/menu/manage';
  const initial = await catalog();
  assert.ok(initial.shop.open, 'demo shop must be open');
  const addressResults = await Promise.allSettled(students.map(async (student, i) => {
    const address = await call(student, 'POST', '/api/user/addresses', {
    name: student.user.name, phone: '13000000000', detail: '测试校区 ' + (i + 1) + ' 号楼',
    latitude: Number(process.env.CAMPUS_LATITUDE ?? 31.23),
    longitude: Number(process.env.CAMPUS_LONGITUDE ?? 121.47), isDefault: true
    });
    cleanup.push(() => call(student, 'DELETE', '/api/user/addresses/' + address.id));
    assert.ok(address.isDefault);
    return address;
  }));
  const addresses = addressResults.map(result => {
    if (result.status === 'rejected') throw result.reason;
    return result.value;
  });
  pass('两个学生注册、两个档口登录、创建默认地址');

  const photo = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=', 'base64');
  const form = new FormData();
  form.set('file', new Blob([photo], {type:'image/png'}), 'smoke.png');
  const upload = await call(merchant, 'POST', '/api/user/images', form);
  assert.match(upload.url, /^\/media\/[a-f0-9-]+\.png$/);
  const picture = await call(null, 'GET', upload.url, undefined, {bytes:true});
  assert.equal(picture.headers.get('content-type'), 'image/png');
  assert.ok(picture.bytes.subarray(0, 8).equals(photo.subarray(0, 8)));
  pass('档口上传菜品图片，客户端可读取 PNG');

  const category = await call(merchant, 'POST', admin + '/categories', {name:'联调 ' + runId, sortOrder:90, enabled:true});
  cleanup.push(() => call(merchant, 'DELETE', admin + '/categories/' + category.id));
  const dish = { name:'联调饭 ' + runId, type:'DISH', categoryId:category.id, stock:1, priceCents:1300,
    onSale:false, imageUrl:upload.url, description:'端到端验收', flavors:[], components:[] };
  const created = await call(merchant, 'POST', admin + '/items', dish);
  const itemPath = admin + '/items/' + created.id;
  cleanup.push(async () => {
    await call(merchant, 'PATCH', itemPath + '/availability', {onSale:false});
    await call(merchant, 'DELETE', itemPath);
  });
  assert.ok(!(await catalog()).items.some(i => i.id === created.id));
  await call(other, 'PUT', itemPath, {...dish, name:'跨档口修改'}, {expect:404});
  await call(merchant, 'PUT', itemPath, {...dish, name:dish.name + '（热）', priceCents:1400, onSale:true});
  const visible = (await catalog()).items.find(i => i.id === created.id);
  assert.equal(visible.name, dish.name + '（热）');
  assert.equal(visible.priceCents, 1400);
  assert.equal(visible.stock, 1);
  assert.equal(visible.imageUrl, upload.url);
  const stock = async () => (await catalog()).items.find(i => i.id === created.id).stock;
  pass('上架、停售可见性、改价及商家数据隔离');

  const [merchantStream, otherStream, aStream, bStream] = await Promise.all([merchant, other, ...students].map(watch));
  const studentStreams = [aStream, bStream];
  const cart = {itemId:created.id, quantity:1, flavor:''};
  await Promise.all(students.map(s => call(s, 'PUT', '/api/orders/cart', cart)));
  const checkout = students.map((s, i) => ({addressId:addresses[i].id, requestId:randomUUID(), note:'并发 ' + runId}));
  let result = await Promise.all(students.map((s, i) => call(s, 'POST', '/api/orders/checkout', checkout[i])));
  result = await Promise.all(result.map((order, i) => until('order reservation result', async () => {
    const current = await call(students[i], 'GET', '/api/orders/' + order.id);
    return current.status !== 'PROCESSING' && current;
  })));
  assert.deepEqual(result.map(o => o.status).sort(), ['CANCELLED', 'PENDING_PAYMENT']);
  const win = result.findIndex(o => o.status === 'PENDING_PAYMENT');
  const student = students[win], id = result[win].id;
  const retry = await call(student, 'POST', '/api/orders/checkout', checkout[win]);
  assert.equal(retry.id,id);
  assert.equal(retry.totalCents,1400);
  assert.equal(await stock(),0);
  await call(other, 'GET', '/api/orders/' + id, undefined, {expect:404});
  await call(students[1-win], 'GET', '/api/orders/' + id, undefined, {expect:404});
  const action = (who, order, op) => call(who, 'POST', '/api/orders/' + order + '/actions/' + op, {});
  pass('两人并发只成交一份，结算重试返回同一订单，库存归零');

  assert.equal((await action(student,id,'pay')).status,'PAID');
  await Promise.all([eventFor(merchantStream,id,'NEW_ORDER','PAID'),eventFor(studentStreams[win],id,'NEW_ORDER','PAID')]);
  await action(student,id,'remind');
  await eventFor(merchantStream,id,'REMINDER','PAID');
  for (const [op,state] of [['accept','ACCEPTED'],['dispatch','DELIVERING'],['complete','COMPLETED']]) {
    assert.equal((await action(merchant,id,op)).status,state);
    await eventFor(studentStreams[win],id,'STATUS',state);
  }
  for (const [actor,stream] of [[other,otherStream],[students[1-win],studentStreams[1-win]]]) {
    assert.equal(stream.socket.readyState, WebSocket.OPEN);
    assert.ok(!stream.events.some(event => event.orderId === id));
    const inbox = await call(actor,'GET','/api/notifications/inbox');
    assert.ok(!inbox.some(event => event.orderId === id));
  }
  pass('体验支付、来单、催单、接单、派送与完成，WebSocket 定向推送');

  await call(merchant, 'PATCH', itemPath + '/stock', {delta:1});
  const before = await call(student,'GET','/api/orders?page=1&size=1');
  const basket = await action(student,id,'reorder');
  assert.ok(basket.some(line => line.itemId === created.id && line.quantity === 1));
  assert.equal((await call(student,'GET','/api/orders?page=1&size=1')).total,before.total);
  const again = await call(student,'POST','/api/orders/checkout',{...checkout[win],requestId:randomUUID(),note:'取消回补'});
  assert.equal(again.status,'PENDING_PAYMENT');
  assert.equal(await stock(),0);
  await action(student,again.id,'cancel');
  await until('cancelled stock release', async () => (await stock()) === 1);
  assert.equal((await action(student,again.id,'cancel')).status,'CANCELLED');
  // Watch across two default outbox polling intervals so a delayed second release would be visible.
  const stableUntil = Date.now() + 3200;
  do {
    assert.equal(await stock(),1,'Repeated cancellation over-credited stock');
    await sleep(200);
  } while (Date.now() < stableUntil);
  pass('再来一单只回填购物车，取消后回补一份，重复取消保持幂等');

  const report = await call(merchant,'GET','/api/orders/reports/export?days=30',undefined,{bytes:true});
  assert.match(report.headers.get('content-type'),/spreadsheetml/);
  assert.equal(report.bytes.subarray(0,2).toString(),'PK');
  for (const entry of ['xl/workbook.xml','xl/worksheets/sheet1.xml']) assert.ok(report.bytes.includes(Buffer.from(entry)));
  pass('近 30 天报表导出为 XLSX');
}

let failed = false;
try {
  await main();
} catch (error) {
  console.error(error);
  failed = true;
} finally {
  for (const socket of sockets) socket.close();
  for (const cleanupStep of cleanup.reverse()) {
    try { await cleanupStep(); } catch (error) { failed=true; console.error('Cleanup failed:', error.message); }
  }
}
process.exitCode = failed ? 1 : 0;
