'use strict';

const http = require('node:http');
const crypto = require('node:crypto');
const { URL } = require('node:url');
const WebSocket = require('ws');

const PORT = Number(process.env.PORT || 10000);
const PUBLIC_BASE_URL = (process.env.AXIS_PUBLIC_BASE_URL || '').replace(/\/$/, '');
const ROOM_TTL_MS = Math.max(60_000, Number(process.env.AXIS_ROOM_TTL_MS || 2 * 60 * 60 * 1000));
const HEARTBEAT_GRACE_MS = 45_000;
const MAX_GUESTS = 12;
const MAX_FRAME_BYTES = 64 * 1024;
const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const roomsByCode = new Map();
const roomsById = new Map();

function randomToken(bytes = 32) { return crypto.randomBytes(bytes).toString('base64url'); }
function hashToken(token) { return crypto.createHash('sha256').update(token).digest('hex'); }
function makeCode() {
  let code = '';
  for (let i = 0; i < 8; i++) code += CODE_ALPHABET[crypto.randomInt(CODE_ALPHABET.length)];
  return code;
}
function cleanCode(value) {
  return String(value || '').toUpperCase().replace(/[^A-Z2-9]/g, '').slice(0, 8);
}
function safeText(value, max = 24) {
  return String(value || '').replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, max);
}
function json(res, status, data) {
  const body = Buffer.from(JSON.stringify(data));
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': body.length,
    'cache-control': 'no-store',
    'x-content-type-options': 'nosniff'
  });
  res.end(body);
}
async function readJson(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > 16 * 1024) throw new Error('Request body too large.');
    chunks.push(chunk);
  }
  if (!size) return {};
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
}
function getBearer(req) {
  const match = /^Bearer\s+([A-Za-z0-9_-]{32,128})$/i.exec(req.headers.authorization || '');
  return match ? match[1] : '';
}
function websocketBase(req) {
  const base = PUBLIC_BASE_URL || `${req.headers['x-forwarded-proto'] || 'https'}://${req.headers.host}`;
  return base.replace(/^http:/, 'ws:').replace(/^https:/, 'wss:').replace(/\/$/, '');
}
function publicRoom(room) {
  return {
    code: room.code,
    roomId: room.id,
    protocol: 'minecraft-java-tcp',
    targetPort: room.targetPort,
    guestCount: room.guestTokens.size,
    expiresAt: new Date(room.expiresAt).toISOString()
  };
}
function removeRoom(room) {
  if (!room) return;
  if (room.hostSocket && room.hostSocket.readyState === WebSocket.OPEN) room.hostSocket.close(1001, 'Room closed');
  for (const socket of room.guestSockets) {
    if (socket.readyState === WebSocket.OPEN) socket.close(1001, 'Room closed');
  }
  roomsByCode.delete(room.code);
  roomsById.delete(room.id);
}
function findRoomByCode(code) {
  const room = roomsByCode.get(cleanCode(code));
  if (!room || room.expiresAt < Date.now() || room.lastHeartbeat < Date.now() - HEARTBEAT_GRACE_MS) {
    if (room) removeRoom(room);
    return null;
  }
  return room;
}
function allocateStreamId(room) {
  for (let attempt = 0; attempt < 1024; attempt++) {
    const candidate = room.nextStreamId >>> 0;
    room.nextStreamId = candidate >= 0x7fffffff ? 1 : candidate + 1;
    if (candidate !== 0 && !room.streams.has(candidate)) return candidate;
  }
  throw new Error('No free relay stream IDs.');
}
function remapFrame(frame, streamId) {
  const routed = Buffer.from(frame.buffer);
  routed.writeUInt32BE(streamId >>> 0, 1);
  return routed;
}
function findGuestStream(room, socket, streamId) {
  for (const [relayId, stream] of room.streams.entries()) {
    if (stream.guestSocket === socket && stream.guestStreamId === streamId) return [relayId, stream];
  }
  return null;
}
function decodeFrame(data) {
  const b = Buffer.from(data);
  if (b.length < 5 || b.length > MAX_FRAME_BYTES) return null;
  const type = b.readUInt8(0);
  const streamId = b.readUInt32BE(1);
  if (streamId === 0 || ![1, 2, 3, 4, 5].includes(type)) return null;
  return { type, streamId, buffer: b };
}
function sendError(socket, message) {
  if (socket.readyState === WebSocket.OPEN) socket.send(JSON.stringify({ type: 'ERROR', message }));
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, `http://${req.headers.host || 'localhost'}`);
  if (req.method === 'GET' && url.pathname === '/health') {
    return json(res, 200, { ok: true, service: 'axis-invite-relay', protocol: 1, rooms: roomsById.size });
  }
  try {
    if (req.method === 'POST' && url.pathname === '/v1/rooms') {
      const body = await readJson(req);
      const targetPort = Number(body.targetPort);
      if (!Number.isInteger(targetPort) || targetPort < 1 || targetPort > 65535) {
        return json(res, 400, { ok: false, error: 'targetPort must be a TCP port from 1 to 65535.' });
      }
      let code;
      do { code = makeCode(); } while (roomsByCode.has(code));
      const id = crypto.randomUUID();
      const hostToken = randomToken();
      const now = Date.now();
      const room = {
        id, code, targetPort,
        hostTokenHash: hashToken(hostToken),
        guestTokens: new Set(),
        guestSockets: new Set(),
        streams: new Map(),
        nextStreamId: crypto.randomInt(1, 0x7fffffff),
        hostSocket: null,
        createdAt: now,
        lastHeartbeat: now,
        expiresAt: now + ROOM_TTL_MS
      };
      roomsByCode.set(code, room);
      roomsById.set(id, room);
      return json(res, 201, {
        ok: true, ...publicRoom(room), hostToken,
        relayUrl: websocketBase(req) + '/v1/relay'
      });
    }

    const joinMatch = /^\/v1\/rooms\/([A-Z2-9-]+)\/join$/.exec(url.pathname);
    if (req.method === 'POST' && joinMatch) {
      const code = cleanCode(joinMatch[1]);
      const room = findRoomByCode(code);
      if (!room) return json(res, 404, { ok: false, error: 'Invite code is invalid, expired, or host is offline.' });
      if (room.guestTokens.size >= MAX_GUESTS) return json(res, 409, { ok: false, error: 'Room is full.' });
      const body = await readJson(req);
      const playerName = safeText(body.playerName, 16);
      if (!/^[A-Za-z0-9_]{3,16}$/.test(playerName)) {
        return json(res, 400, { ok: false, error: 'Player name must be 3-16 letters, digits or underscores.' });
      }
      const guestToken = randomToken();
      room.guestTokens.add(hashToken(guestToken));
      return json(res, 200, {
        ok: true, ...publicRoom(room), guestToken,
        relayUrl: websocketBase(req) + '/v1/relay'
      });
    }

    const heartbeatMatch = /^\/v1\/rooms\/([0-9a-f-]+)\/heartbeat$/i.exec(url.pathname);
    if (req.method === 'POST' && heartbeatMatch) {
      const room = roomsById.get(heartbeatMatch[1]);
      const token = getBearer(req);
      if (!room || !token || hashToken(token) !== room.hostTokenHash) return json(res, 401, { ok: false, error: 'Unauthorized host.' });
      room.lastHeartbeat = Date.now();
      room.expiresAt = Date.now() + ROOM_TTL_MS;
      return json(res, 200, { ok: true, ...publicRoom(room) });
    }

    const deleteMatch = /^\/v1\/rooms\/([0-9a-f-]+)$/i.exec(url.pathname);
    if (req.method === 'DELETE' && deleteMatch) {
      const room = roomsById.get(deleteMatch[1]);
      const token = getBearer(req);
      if (!room || !token || hashToken(token) !== room.hostTokenHash) return json(res, 401, { ok: false, error: 'Unauthorized host.' });
      removeRoom(room);
      return json(res, 200, { ok: true });
    }

    return json(res, 404, { ok: false, error: 'Not found.' });
  } catch (error) {
    return json(res, 400, { ok: false, error: error instanceof SyntaxError ? 'Invalid JSON.' : 'Request failed.' });
  }
});

const wss = new WebSocket.Server({ noServer: true, maxPayload: MAX_FRAME_BYTES + 64 });
server.on('upgrade', (req, socket, head) => {
  const url = new URL(req.url, `http://${req.headers.host || 'localhost'}`);
  if (url.pathname !== '/v1/relay') return socket.destroy();
  wss.handleUpgrade(req, socket, head, ws => wss.emit('connection', ws, req, url));
});

wss.on('connection', (ws, req, url) => {
  const room = roomsById.get(url.searchParams.get('room') || '');
  const role = url.searchParams.get('role');
  const token = getBearer(req);
  if (!room || room.expiresAt < Date.now() || room.lastHeartbeat < Date.now() - HEARTBEAT_GRACE_MS) {
    sendError(ws, 'Room is unavailable.'); return ws.close(4004, 'Room unavailable');
  }
  if (role === 'host') {
    if (hashToken(token) !== room.hostTokenHash) {
      sendError(ws, 'Invalid host token.'); return ws.close(4001, 'Unauthorized');
    }
    if (room.hostSocket && room.hostSocket.readyState === WebSocket.OPEN) {
      sendError(ws, 'Host already connected.'); return ws.close(4009, 'Host already connected');
    }
    room.hostSocket = ws;
    ws.send(JSON.stringify({ type: 'HOST_READY', protocol: 1 }));
  } else if (role === 'guest') {
    if (!room.guestTokens.has(hashToken(token))) {
      sendError(ws, 'Invalid guest token.'); return ws.close(4001, 'Unauthorized');
    }
    room.guestSockets.add(ws);
    if (!room.hostSocket || room.hostSocket.readyState !== WebSocket.OPEN) {
      sendError(ws, 'Host tunnel is offline.'); return ws.close(4008, 'Host offline');
    }
    ws.send(JSON.stringify({ type: 'GUEST_READY', protocol: 1 }));
  } else {
    return ws.close(4002, 'Invalid role');
  }

  ws.on('message', (data, isBinary) => {
    if (!isBinary) {
      let message;
      try { message = JSON.parse(data.toString()); } catch { return sendError(ws, 'Invalid control message.'); }
      if (message.type === 'PING') {
        if (role === 'host') room.lastHeartbeat = Date.now();
        ws.send(JSON.stringify({ type: 'PONG', at: Date.now() }));
      }
      return;
    }
    const frame = decodeFrame(data);
    if (!frame) return ws.close(4003, 'Invalid data frame');
    if (role === 'guest') {
      if (frame.type === 1) {
        if (!room.hostSocket || room.hostSocket.readyState !== WebSocket.OPEN) return sendError(ws, 'Host tunnel disconnected.');
        if (findGuestStream(room, ws, frame.streamId)) return ws.close(4003, 'Duplicate guest stream ID');
        let relayId;
        try { relayId = allocateStreamId(room); }
        catch { return ws.close(4008, 'Relay stream capacity reached'); }
        room.streams.set(relayId, { guestSocket: ws, guestStreamId: frame.streamId });
        room.hostSocket.send(remapFrame(frame, relayId));
      } else {
        const entry = findGuestStream(room, ws, frame.streamId);
        if (!entry) return ws.close(4003, 'Unknown stream');
        if (room.hostSocket && room.hostSocket.readyState === WebSocket.OPEN) {
          room.hostSocket.send(remapFrame(frame, entry[0]));
        }
        if (frame.type === 3 || frame.type === 5) room.streams.delete(entry[0]);
      }
    } else {
      const stream = room.streams.get(frame.streamId);
      if (!stream || stream.guestSocket.readyState !== WebSocket.OPEN) return;
      stream.guestSocket.send(remapFrame(frame, stream.guestStreamId));
      if (frame.type === 3 || frame.type === 5) room.streams.delete(frame.streamId);
    }
  });

  ws.on('close', () => {
    if (role === 'host' && room.hostSocket === ws) {
      room.hostSocket = null;
      for (const guest of room.guestSockets) {
        if (guest.readyState === WebSocket.OPEN) sendError(guest, 'Host tunnel disconnected.');
      }
      room.streams.clear();
    } else if (role === 'guest') {
      room.guestSockets.delete(ws);
      for (const [relayId, stream] of room.streams.entries()) {
        if (stream.guestSocket === ws) {
          room.streams.delete(relayId);
          if (room.hostSocket && room.hostSocket.readyState === WebSocket.OPEN) {
            const closeFrame = Buffer.alloc(5); closeFrame[0] = 3; closeFrame.writeUInt32BE(relayId, 1); room.hostSocket.send(closeFrame);
          }
        }
      }
    }
  });
});

const cleanup = setInterval(() => {
  const now = Date.now();
  for (const room of roomsById.values()) {
    if (room.expiresAt < now || room.lastHeartbeat < now - HEARTBEAT_GRACE_MS) removeRoom(room);
  }
}, 15_000);
cleanup.unref();

server.listen(PORT, '0.0.0.0', () => {
  process.stdout.write(`AXIS invite relay listening on ${PORT}\n`);
});

module.exports = { server, roomsByCode, roomsById, removeRoom, cleanCode };
