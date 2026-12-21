'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const WebSocket = require('ws');

process.env.PORT = '0';
const { server } = require('../server');

function listen() {
  return new Promise(resolve => {
    if (server.listening) return resolve(server.address().port);
    server.once('listening', () => resolve(server.address().port));
  });
}
function request(base, path, options = {}) {
  return fetch(base + path, options).then(async response => ({ status: response.status, body: await response.json() }));
}
function waitMessage(socket, predicate, timeout = 4000) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('Timed out waiting for WebSocket frame.')), timeout);
    const onMessage = (data, binary) => {
      let value = data;
      if (!binary) {
        try { value = JSON.parse(data.toString()); } catch { value = data.toString(); }
      }
      if (predicate(value, binary)) {
        clearTimeout(timer);
        socket.off('message', onMessage);
        resolve(value);
      }
    };
    socket.on('message', onMessage);
  });
}
function tcpFrame(type, streamId, payload = Buffer.alloc(0)) {
  const header = Buffer.alloc(5);
  header.writeUInt8(type, 0);
  header.writeUInt32BE(streamId, 1);
  return Buffer.concat([header, payload]);
}

test('room API validates ports, issues invite code and protects host heartbeat', async () => {
  const port = await listen();
  const base = `http://127.0.0.1:${port}`;
  const bad = await request(base, '/v1/rooms', {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ targetPort: 0 })
  });
  assert.equal(bad.status, 400);

  const created = await request(base, '/v1/rooms', {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ targetPort: 25565 })
  });
  assert.equal(created.status, 201);
  assert.match(created.body.code, /^[A-HJ-NP-Z2-9]{8}$/);
  assert.equal(created.body.targetPort, 25565);

  const denied = await request(base, `/v1/rooms/${created.body.roomId}/heartbeat`, { method: 'POST' });
  assert.equal(denied.status, 401);
  const heartbeat = await request(base, `/v1/rooms/${created.body.roomId}/heartbeat`, {
    method: 'POST', headers: { authorization: `Bearer ${created.body.hostToken}` }
  });
  assert.equal(heartbeat.status, 200);

  const joined = await request(base, `/v1/rooms/${created.body.code}/join`, {
    method: 'POST', headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ playerName: 'AxisGuest' })
  });
  assert.equal(joined.status, 200);
  assert.equal(joined.body.targetPort, 25565);
  assert.ok(joined.body.guestToken.length >= 32);
});

test('authenticated WSS relay isolates colliding guest stream IDs while forwarding TCP frames', async () => {
  const port = await listen();
  const base = `http://127.0.0.1:${port}`;
  const created = await request(base, '/v1/rooms', {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ targetPort: 25565 })
  });
  const joinedOne = await request(base, `/v1/rooms/${created.body.code}/join`, {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ playerName: 'AxisGuestOne' })
  });
  const joinedTwo = await request(base, `/v1/rooms/${created.body.code}/join`, {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ playerName: 'AxisGuestTwo' })
  });
  const wsBase = `ws://127.0.0.1:${port}/v1/relay`;
  const host = new WebSocket(`${wsBase}?room=${created.body.roomId}&role=host`, {
    headers: { authorization: `Bearer ${created.body.hostToken}` }
  });
  const guestOne = new WebSocket(`${wsBase}?room=${created.body.roomId}&role=guest`, {
    headers: { authorization: `Bearer ${joinedOne.body.guestToken}` }
  });
  const guestTwo = new WebSocket(`${wsBase}?room=${created.body.roomId}&role=guest`, {
    headers: { authorization: `Bearer ${joinedTwo.body.guestToken}` }
  });
  const sockets = [host, guestOne, guestTwo];
  try {
    const hostReady = waitMessage(host, value => !Buffer.isBuffer(value) && value.type === 'HOST_READY');
    const hostOpened = new Promise((resolve, reject) => { host.once('open', resolve); host.once('error', reject); });
    await Promise.all([hostOpened, hostReady]);

    const guestOneReady = waitMessage(guestOne, value => !Buffer.isBuffer(value) && value.type === 'GUEST_READY');
    const guestOneOpened = new Promise((resolve, reject) => { guestOne.once('open', resolve); guestOne.once('error', reject); });
    await Promise.all([guestOneOpened, guestOneReady]);
    const guestTwoReady = waitMessage(guestTwo, value => !Buffer.isBuffer(value) && value.type === 'GUEST_READY');
    const guestTwoOpened = new Promise((resolve, reject) => { guestTwo.once('open', resolve); guestTwo.once('error', reject); });
    await Promise.all([guestTwoOpened, guestTwoReady]);

    const openOnePromise = waitMessage(host, (value, binary) => binary && value.readUInt8(0) === 1);
    guestOne.send(tcpFrame(1, 711));
    const openOne = await openOnePromise;
    const relayStreamOne = openOne.readUInt32BE(1);

    const openTwoPromise = waitMessage(host, (value, binary) => binary && value.readUInt8(0) === 1);
    guestTwo.send(tcpFrame(1, 711));
    const openTwo = await openTwoPromise;
    const relayStreamTwo = openTwo.readUInt32BE(1);
    assert.notEqual(relayStreamOne, relayStreamTwo);

    const guestOneOpenOk = waitMessage(guestOne, (value, binary) => binary && value.readUInt8(0) === 4);
    const guestTwoOpenOk = waitMessage(guestTwo, (value, binary) => binary && value.readUInt8(0) === 4);
    host.send(tcpFrame(4, relayStreamOne));
    host.send(tcpFrame(4, relayStreamTwo));
    const [openOkOne, openOkTwo] = await Promise.all([guestOneOpenOk, guestTwoOpenOk]);
    assert.equal(openOkOne.readUInt32BE(1), 711);
    assert.equal(openOkTwo.readUInt32BE(1), 711);

    const fromOnePromise = waitMessage(host, (value, binary) => binary && value.readUInt8(0) === 2 && value.subarray(5).toString() === 'ping-from-guest-one');
    const fromTwoPromise = waitMessage(host, (value, binary) => binary && value.readUInt8(0) === 2 && value.subarray(5).toString() === 'ping-from-guest-two');
    guestOne.send(tcpFrame(2, 711, Buffer.from('ping-from-guest-one')));
    guestTwo.send(tcpFrame(2, 711, Buffer.from('ping-from-guest-two')));
    const [fromOne, fromTwo] = await Promise.all([fromOnePromise, fromTwoPromise]);
    assert.equal(fromOne.readUInt32BE(1), relayStreamOne);
    assert.equal(fromTwo.readUInt32BE(1), relayStreamTwo);

    const replyOnePromise = waitMessage(guestOne, (value, binary) => binary && value.readUInt8(0) === 2);
    const replyTwoPromise = waitMessage(guestTwo, (value, binary) => binary && value.readUInt8(0) === 2);
    host.send(tcpFrame(2, relayStreamOne, Buffer.from('pong-from-host-one')));
    host.send(tcpFrame(2, relayStreamTwo, Buffer.from('pong-from-host-two')));
    const [replyOne, replyTwo] = await Promise.all([replyOnePromise, replyTwoPromise]);
    assert.equal(replyOne.readUInt32BE(1), 711);
    assert.equal(replyOne.subarray(5).toString(), 'pong-from-host-one');
    assert.equal(replyTwo.readUInt32BE(1), 711);
    assert.equal(replyTwo.subarray(5).toString(), 'pong-from-host-two');
  } finally {
    const closed = sockets.map(socket => new Promise(resolve => {
      if (socket.readyState === WebSocket.CLOSED) return resolve();
      socket.once('close', resolve);
      socket.close();
      const timer = setTimeout(() => {
        if (socket.readyState !== WebSocket.CLOSED) socket.terminate();
        resolve();
      }, 1500);
      timer.unref();
    }));
    await Promise.all(closed);
  }
});

test.after(() => new Promise(resolve => {
  if (!server.listening) return resolve();
  server.close(() => resolve());
  server.closeAllConnections?.();
}));
