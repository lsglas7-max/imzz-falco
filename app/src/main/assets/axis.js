(function () {
  'use strict';
  const $ = (selector) => document.querySelector(selector);
  const $$ = (selector) => Array.from(document.querySelectorAll(selector));
  const state = {
    data: null,
    page: 'dashboard',
    versions: [],
    latestRelease: '',
    latestSnapshot: '',
    versionFilter: 'release',
    modResults: [],
    shaderResults: [],
    instanceAssets: null,
    gameProgress: null,
    toastTimer: null,
    microsoftDeviceCode: null,
    controls: { instanceId: '', layout: null, selectedId: '', editing: false, activePointers: new Map(), tapTimers: new Map(), toggled: new Set(), mouse: { enabled: true, x: 78, y: 62 } },
    world: { instanceId: '', worlds: [], selectedWorld: '', index: null, search: '', kind: 'all' },
    skin: { selectedName: '', model: 'classic', yaw: -22 }
  };

  function escapeHtml(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, (ch) => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch]));
  }
  function bridge() { return window.AxisNative || null; }
  function parseResult(raw) {
    try { return typeof raw === 'string' ? JSON.parse(raw) : raw; }
    catch (_) { return { ok: false, message: 'Respons aplikasi tidak dapat dibaca.' }; }
  }
  function toast(message) {
    const el = $('#toast');
    if (!el) return;
    el.textContent = message || 'Selesai.';
    el.classList.add('show');
    clearTimeout(state.toastTimer);
    state.toastTimer = setTimeout(() => el.classList.remove('show'), 3100);
  }
  function call(method, ...args) {
    const api = bridge();
    if (!api || typeof api[method] !== 'function') {
      toast('Fungsi native tidak tersedia. Jalankan dari APK Android.');
      return null;
    }
    try { return api[method](...args); }
    catch (e) { toast('Aksi gagal: ' + (e && e.message ? e.message : 'unknown error')); return null; }
  }
  function setPage(page) {
    state.page = page;
    $$('.page').forEach(el => el.classList.toggle('active', el.id === 'page-' + page));
    $$('.nav-item').forEach(el => el.classList.toggle('active', el.dataset.page === page));
    if (page === 'instances' || page === 'mods' || page === 'shaders' || page === 'controls' || page === 'worlds') renderInstances();
    if (page === 'instances') renderInstanceLaunchOptions();
    if (page === 'mods' || page === 'shaders' || page === 'controls') loadInstanceAssets(selectedAssetInstance());
    if (page === 'controls') loadControlLayout(selectedAssetInstance());
    if (page === 'worlds') loadWorldList();
    if (page === 'bedrock') renderBedrockStatus();
    if (page === 'versions') renderVersions();
    if (page === 'java') { renderRuntimes(); renderGameInstanceSelect(); }
    if (page === 'renderer') { renderRenderers(); renderLibrarySelectors(); }
    if (page === 'multiplayer') { renderServers(); renderInvite(); }
    if (page === 'skins') renderSkins();
    if (page === 'performance') renderDevice();
    if (page === 'settings') { $('#profile-name-input').value = (state.data && state.data.profileName) || 'Player'; renderMicrosoftAccount(); }
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }
  function currentInstance() {
    const list = (state.data && state.data.instances) || [];
    const active = state.data && state.data.activeInstanceId;
    return list.find(x => x.id === active) || list[0] || null;
  }
  function updateState(data) {
    if (!data) return;
    state.data = data;
    if (Array.isArray(data.versions) && data.versions.length) state.versions = data.versions;
    renderDashboard();
    renderInstances();
    renderSkins();
    renderDevice();
    renderModInstanceSelect();
    renderGameInstanceSelect();
    renderRuntimes();
    renderRenderers();
    renderLibrarySelectors();
    renderInstanceLaunchOptions();
    renderWorldInstanceSelect();
    renderServers();
    renderInvite();
    if (state.page === 'bedrock') renderBedrockStatus();
    loadInstanceAssets(currentInstance() && currentInstance().id);
    applyGuestGate();
    renderMicrosoftAccount();
  }
  function renderBedrockStatus() {
    const result = parseResult(call('getBedrockStatus')) || {};
    const appStatus = $('#bedrock-app-status');
    const version = $('#bedrock-version');
    const hz = $('#bedrock-display-hz');
    const fps = $('#bedrock-fps-status');
    if (appStatus) {
      appStatus.textContent = result.minecraftInstalled ? 'INSTALLED' : 'NOT FOUND';
      appStatus.style.color = result.minecraftInstalled ? '#8bd7bd' : '#d7ad83';
    }
    if (version) version.textContent = result.minecraftInstalled ? ((result.packageName || '') + ' · ' + (result.versionName || 'version unknown')) : 'Pasang Minecraft Bedrock resmi untuk import';
    if (hz) hz.textContent = Number(result.displayRefreshHz || 0) > 0 ? Number(result.displayRefreshHz).toFixed(0) + ' Hz' : '—';
    if (fps) fps.textContent = result.bedrockFpsAvailable ? 'AVAILABLE' : 'NOT EXPOSED';
    const history = $('#bedrock-import-history');
    const items = result.history || [];
    if (history) history.innerHTML = items.length ? items.map(item => {
      const date = item.time ? new Date(Number(item.time)).toLocaleString() : 'Unknown time';
      const size = Number(item.bytes || 0) > 0 ? (Number(item.bytes) / 1048576).toFixed(1) + ' MiB' : 'Size unknown';
      return `<div class="bedrock-history-row"><div><b>${escapeHtml(item.name || 'Bedrock content')}</b><small>${escapeHtml(item.kind || 'content')} · ${escapeHtml(size)} · ${escapeHtml(date)}</small></div><span class="bedrock-history-status">${escapeHtml(item.status || 'PENDING')}</span></div>`;
    }).join('') : '<div class="empty-state">Belum ada file yang dikirim ke Minecraft.</div>';
  }

  function renderMicrosoftAccount() {
    const data = state.data || {};
    const account = data.microsoftAccount || {};
    const signedIn = !!account.signedIn;
    const dot = $('#microsoft-service-dot');
    const status = $('#microsoft-account-status');
    const name = $('#microsoft-account-name');
    const hint = $('#microsoft-account-hint');
    const login = $('#microsoft-login-button');
    const logout = $('#microsoft-logout-button');
    if (dot) { dot.classList.toggle('connected', signedIn); dot.classList.toggle('disconnected', !signedIn); }
    if (status) status.textContent = signedIn ? 'Signed in' : (data.microsoftAuthConfigured ? 'Ready to sign in' : 'OAuth client ID required');
    if (name) name.textContent = signedIn ? (account.name || 'Minecraft account') : 'No Microsoft account';
    if (hint) hint.textContent = signedIn ? 'Minecraft profile verified. Tokens are stored encrypted on this device.' : 'Set AXIS_MICROSOFT_CLIENT_ID in the build environment to enable device-code sign-in.';
    if (login) login.disabled = !data.microsoftAuthConfigured || signedIn;
    if (logout) logout.disabled = !signedIn;
  }
  function applyGuestGate() {
    const loggedIn = !!(state.data && state.data.guestLoggedIn);
    const gate = $('#guest-gate');
    const shell = $('#app-shell');
    if (gate) gate.classList.toggle('hidden', loggedIn);
    if (shell) shell.classList.toggle('locked', !loggedIn);
    if (!loggedIn && $('#guest-username') && state.data && state.data.guestUsername) $('#guest-username').value = state.data.guestUsername;
  }
  function renderDashboard() {
    const d = state.data || {};
    const instances = d.instances || [];
    const skins = d.skins || [];
    const active = currentInstance();
    $('#profile-chip-name').textContent = d.profileName || 'Player';
    $('#profile-avatar').textContent = (d.profileName || 'P').charAt(0).toUpperCase();
    $('#heading-profile').textContent = d.profileName || 'Player';
    $('#heading-abi').textContent = d.device ? (d.device.abi + ' • Android ' + d.device.android) : 'Device info unavailable';
    $('#metric-instances').textContent = String(instances.length);
    $('#metric-versions').textContent = state.versions.length ? state.versions.length.toLocaleString('en-US') : '—';
    $('#metric-versions-note').textContent = state.versions.length ? 'Official entries cached' : 'Refresh official metadata';
    $('#metric-skins').textContent = String(skins.length);
    const runtimes = d.runtimes || [];
    $('#metric-runtime').textContent = runtimes.length ? 'IMPORTED' : 'NOT READY';
    $('#snapshot-updated').textContent = active ? ('ACTIVE: ' + active.version) : 'LOCAL DEVICE DATA';
    if (active && !$('#instance-version').value) $('#instance-version').value = active.version;
  }
  function renderInstances() {
    if (!state.data) return;
    const list = state.data.instances || [];
    $('#instances-count').textContent = String(list.length);
    $('#instance-pill').textContent = list.length + (list.length === 1 ? ' profile' : ' profiles');
    const activeId = state.data.activeInstanceId;
    $('#instance-list').innerHTML = list.length ? list.map(instance => `
      <div class="instance-item">
        <div class="instance-symbol">▦</div>
        <div class="instance-main"><b>${escapeHtml(instance.name)}</b><small>${escapeHtml(instance.version)} • ${escapeHtml(instance.loader || 'vanilla')} • ${instance.filesInstalled ? 'GAME FILES INSTALLED' : 'LOCAL PROFILE'} • ${instance.id === activeId ? 'ACTIVE' : 'LOCAL'}</small></div>
        <div class="instance-actions"><button class="icon-action" data-action="select-instance" data-id="${escapeHtml(instance.id)}" title="Set active">✓</button><button class="icon-action" data-action="rename-instance" data-id="${escapeHtml(instance.id)}" title="Rename">✎</button><button class="icon-action" data-action="clone-instance" data-id="${escapeHtml(instance.id)}" title="Clone">▧</button><button class="icon-action" data-action="export-instance" data-id="${escapeHtml(instance.id)}" title="Export backup">↓</button><button class="icon-action danger" data-action="delete-instance" data-id="${escapeHtml(instance.id)}" title="Delete">×</button></div>
      </div>`).join('') : '<div class="empty-state">Belum ada instance. Buat instance lokal pertama dari panel sebelah.</div>';
    renderModInstanceSelect();
    renderLibrarySelectors();
  }
  function renderLibrarySelectors() {
    if (!state.data) return;
    const list = state.data.instances || [];
    const active = state.data.activeInstanceId;
    ['#library-instance', '#renderer-instance'].forEach(selector => {
      const select = $(selector);
      if (!select) return;
      const previous = select.value;
      select.innerHTML = list.length ? list.map(i => `<option value="${escapeHtml(i.id)}" ${i.id === active ? 'selected' : ''}>${escapeHtml(i.name)} · ${escapeHtml(i.version)}</option>`).join('') : '<option value="">Create an instance first</option>';
      if (list.some(i => i.id === previous)) select.value = previous;
    });
    const rendererId = $('#renderer-instance') ? $('#renderer-instance').value : '';
    const rendererTarget = list.find(i => i.id === rendererId) || currentInstance();
    if (rendererTarget && $('#renderer-choice')) $('#renderer-choice').value = rendererTarget.rendererPreference || 'auto';
    const libraryId = $('#library-instance') ? $('#library-instance').value : '';
    const libraryTarget = list.find(i => i.id === libraryId) || currentInstance();
    if (libraryTarget && $('#library-source')) $('#library-source').value = libraryTarget.librarySource || libraryTarget.loader || 'vanilla';
    const optionsSelect = $('#instance-options-target');
    if (optionsSelect) {
      const previousOptions = optionsSelect.value;
      optionsSelect.innerHTML = list.length ? list.map(i => `<option value="${escapeHtml(i.id)}" ${i.id === active ? 'selected' : ''}>${escapeHtml(i.name)} · ${escapeHtml(i.version)}</option>`).join('') : '<option value="">Create an instance first</option>';
      if (list.some(i => i.id === previousOptions)) optionsSelect.value = previousOptions;
    }
    ['#shader-instance', '#control-instance'].forEach(selector => {
      const select = $(selector);
      if (!select) return;
      const previous = select.value;
      select.innerHTML = list.length ? list.map(i => `<option value="${escapeHtml(i.id)}" ${i.id === active ? 'selected' : ''}>${escapeHtml(i.name)} · ${escapeHtml(i.version)}</option>`).join('') : '<option value="">Create an instance first</option>';
      if (list.some(i => i.id === previous)) select.value = previous;
    });
  }
  function renderInstanceLaunchOptions() {
    if (!state.data) return;
    const select = $('#instance-options-target');
    if (!select) return;
    const list = state.data.instances || [];
    const target = list.find(item => item.id === select.value) || currentInstance();
    if (!target) return;
    $('#instance-min-ram').value = String(target.minRamMb || 512);
    $('#instance-max-ram').value = String(target.maxRamMb || 2048);
    $('#instance-jvm-args').value = target.jvmArgs || '';
    $('#instance-fps-limit').value = String(target.fpsLimit || 60);
    $('#instance-render-scale').value = Number(target.renderScale || 1).toFixed(2);
    $('#instance-vsync').value = target.vsync === false ? 'off' : 'on';
    $('#instance-auto-performance').checked = target.autoPerformanceEnabled !== false;
  }

  function renderModInstanceSelect() {
    const select = $('#mod-instance');
    if (!select || !state.data) return;
    const list = state.data.instances || [];
    const active = state.data.activeInstanceId;
    select.innerHTML = list.length ? list.map(i => `<option value="${escapeHtml(i.id)}" ${i.id === active ? 'selected' : ''}>${escapeHtml(i.name)} · ${escapeHtml(i.version)}</option>`).join('') : '<option value="">Create an instance first</option>';
    const current = currentInstance();
    if (current && current.loader && current.loader !== 'vanilla') $('#mod-loader').value = current.loader;
  }
  function renderVersions() {
    const query = ($('#version-filter') && $('#version-filter').value || '').toLowerCase().trim();
    const source = state.versions || [];
    let list = source.filter(v => {
      const type = (v.type || '').toLowerCase();
      if (state.versionFilter !== 'all' && type !== state.versionFilter) return false;
      return !query || String(v.id || '').toLowerCase().includes(query);
    }).slice(0, 120);
    $('#version-count-label').textContent = source.length ? (source.length + ' metadata entries available') : 'No metadata cached';
    $('#version-list').innerHTML = list.length ? list.map(v => `
      <div class="version-item"><div class="version-mark">⌘</div><div class="version-main"><b>${escapeHtml(v.id)}</b><small>${escapeHtml((v.releaseTime || '').slice(0,10))} • ${escapeHtml(v.type || 'unknown')}</small></div><span class="version-type">${escapeHtml(v.type || 'other')}</span><div class="version-actions"><button class="version-select" data-action="select-version" data-version="${escapeHtml(v.id)}">Use</button><button class="version-install" data-action="prepare-install" data-version="${escapeHtml(v.id)}">Install files</button></div></div>`).join('') : `<div class="empty-state wide-empty" style="grid-column:1/-1"><b>${source.length ? 'No matching versions' : 'Catalog belum disinkronkan'}</b><p>${source.length ? 'Coba kata pencarian atau filter lain.' : 'Tekan Sync catalog untuk mengambil manifest resmi Mojang.'}</p></div>`;
  }
  function renderGameInstanceSelect() {
    const select = $('#game-instance');
    if (!select || !state.data) return;
    const list = state.data.instances || [];
    const active = state.data.activeInstanceId;
    select.innerHTML = list.length ? list.map(i => `<option value="${escapeHtml(i.id)}" ${i.id === active ? 'selected' : ''}>${escapeHtml(i.name)} · ${escapeHtml(i.version)}</option>`).join('') : '<option value="">Create an instance first</option>';
    if (!$('#game-version').value) $('#game-version').value = state.latestRelease || (currentInstance() && currentInstance().version) || '';
  }
  function renderRuntimes() {
    const root = $('#runtime-list');
    if (!root || !state.data) return;
    const runtimes = state.data.runtimes || [];
    $('#runtime-count').textContent = runtimes.length + (runtimes.length === 1 ? ' package' : ' packages');
    root.innerHTML = runtimes.length ? runtimes.map(r => {
      const check = ((state.data.engine || {}).runtimeChecks || []).find(item => item.id === r.id);
      const candidate = !!(check && check.candidate);
      const major = Number(r.javaMajor || (check && check.javaMajor) || 0);
      const verified = !!(r.executionVerified || (check && check.executionVerified));
      const stateLabel = verified ? 'JVM VERIFIED' : (candidate ? 'BIONIC READY' : 'CHECK REQUIRED');
      return `<div class="runtime-item"><div class="runtime-symbol">J</div><div class="runtime-main"><b>Java ${escapeHtml(r.version || 'Unknown')}</b><small>${escapeHtml(r.architecture || 'unknown')} · ${((Number(r.size || 0)) / (1024 * 1024)).toFixed(1)} MB · Java ${major || 'unknown'}</small><small class="runtime-note">${escapeHtml(check ? check.note : (r.note || 'Native runtime inspection pending.'))}</small></div><div class="runtime-actions"><span class="runtime-state">${stateLabel}</span><button class="mini-action" data-action="test-jvm" data-id="${escapeHtml(r.id)}">Test JVM</button></div></div>`;
    }).join('') : '<div class="empty-state">Belum ada arsip JRE Android ARM64 yang diimpor. Android ART tidak dapat menggantikan JRE Minecraft.</div>';
    renderNativeBundles();
    const engine = state.data.engine || {};
    const bridge = engine.nativeBridge || {};
    const status = $('#engine-host-status');
    if (status) status.innerHTML = `<span class="notice-symbol">N</span><div><b>${bridge.loaded ? 'Native inspector active · ' + escapeHtml(bridge.abi || 'unknown') : 'Native inspector unavailable'}</b><p>${escapeHtml(engine.summary || bridge.message || 'Status engine belum tersedia.')} JNI VM candidates: ${Number(engine.jniVmCandidates || 0)}. JVM/LWJGL/EGL game execution is not marked ready until device integration tests pass.</p></div>`;
  }
  function renderNativeBundles() {
    const root = $('#native-bundle-list');
    if (!root || !state.data) return;
    const bundles = state.data.nativeBundles || [];
    root.innerHTML = bundles.length ? bundles.map(bundle => {
      const valid = !!(bundle.architectureVerified && bundle.sha256Verified && bundle.filesPresent);
      const modules = (bundle.modules || []).map(escapeHtml).join(' · ');
      const platformLibraries = (bundle.platformLibraries || []).map(item => escapeHtml(item.name || '')).filter(Boolean).join(' · ');
      const stateLabel = valid ? 'ELF + HASH VERIFIED' : 'FILES NEED REPAIR';
      return `<div class="runtime-item"><div class="runtime-symbol">L</div><div class="runtime-main"><b>LWJGL ${escapeHtml(bundle.lwjglMajor || '?')} · ${escapeHtml(bundle.lwjglVersion || 'unknown')}</b><small>${escapeHtml(bundle.abi || 'unknown')} · Android API ${Number(bundle.minAndroidApi || 0)}</small><small class="runtime-note">LWJGL modules: ${modules || 'none'}</small><small class="runtime-note">Platform dependencies: ${platformLibraries || 'none'}</small><small class="runtime-note">${escapeHtml(bundle.notes || 'Device loading is not yet verified.')}</small></div><div class="runtime-actions"><span class="runtime-state">${stateLabel}</span></div></div>`;
    }).join('') : '<div class="empty-state">Tidak ada bundle LWJGL Android/Bionic ARM64 yang diimpor. Mojang desktop native tidak kompatibel dengan Android/Bionic.</div>';
  }

  function renderRenderers() {
    const root = $('#renderer-list');
    if (!root || !state.data) return;
    const items = (state.data.renderers || []).filter(item => item && item.id);
    const device = state.data.device || {};
    $('#renderer-device-title').textContent = device.device || 'Android graphics capability';
    $('#renderer-device-summary').textContent = 'OpenGL ES ' + (device.glesVersion || 'unknown') + ' · Vulkan hardware feature: ' + (device.vulkanHardwareFeature ? 'detected' : 'not detected') + ' · ABI ' + (device.abi || 'unknown');
    root.innerHTML = items.map(item => `
      <article class="renderer-card"><div class="renderer-icon">${item.id === 'zink' || item.id === 'vulkan' ? 'VK' : item.id === 'virgl' ? 'VG' : item.id === 'gl4es' ? 'GL' : item.id === 'mobileglues' ? 'MG' : item.id === 'angle' ? 'AN' : 'ES'}</div><div class="renderer-main"><b>${escapeHtml(item.name)}</b><small>${escapeHtml(item.reason || 'Adapter status unavailable.')}</small><small>Device support: ${item.hardware ? 'detected' : 'not detected'} · Library: ${item.installed ? 'installed' : 'not bundled'}</small><small>Minecraft game bridge: ${item.minecraftGameBridgeReady ? 'READY' : 'NOT VERIFIED'} · World render: ${item.deviceRenderVerified ? 'VERIFIED' : 'NOT VERIFIED'}</small></div><span class="renderer-badge">${item.deviceRenderVerified ? 'GAME VERIFIED' : (item.installed ? 'LIBRARY ONLY' : (item.hardware ? 'HW DETECTED' : 'NO HW SIGNAL'))}</span></article>`).join('') || '<div class="empty-state">Belum ada adapter renderer yang terdaftar.</div>';
  }
  function renderServers() {
    const root = $('#server-list');
    if (!root || !state.data) return;
    const servers = state.data.servers || [];
    $('#server-count').textContent = servers.length + (servers.length === 1 ? ' server' : ' servers');
    root.innerHTML = servers.length ? servers.map(server => `
      <div class="server-item"><div class="server-symbol">⌖</div><div class="server-main"><b>${escapeHtml(server.name)}</b><small>${escapeHtml(server.host)}:${Number(server.port)}</small><small class="server-status">${escapeHtml(server.status || 'Belum diperiksa')}</small></div><div class="server-actions"><button class="mini-action" data-action="test-server" data-id="${escapeHtml(server.id)}">Check</button><button class="icon-action danger" data-action="remove-server" data-id="${escapeHtml(server.id)}">×</button></div></div>`).join('') : '<div class="empty-state">Belum ada bookmark server. Guest profile diperlukan untuk menyimpan daftar di perangkat ini.</div>';
  }
  function renderInvite() {
    const data = state.data || {};
    const relayInput = $('#invite-relay-url');
    if (relayInput && document.activeElement !== relayInput) relayInput.value = data.inviteRelayUrl || '';
    const inviteState = data.inviteStatus || {};
    const summary = inviteState.mode && inviteState.mode !== 'none'
      ? ('Sesi aktif: ' + inviteState.mode + '. LAN host ' + (inviteState.lanHostActive ? 'aktif' : 'tidak aktif')
        + ', online host ' + (inviteState.onlineHostActive ? 'aktif' : 'tidak aktif')
        + ', online guest ' + (inviteState.onlineGuestActive ? 'aktif' : 'tidak aktif') + '.')
      : 'Tidak ada sesi invite yang sedang berjalan.';
    const lan = $('#lan-invite-status');
    const online = $('#online-invite-status');
    if (lan && !lan.dataset.result) lan.textContent = summary;
    if (online && !online.dataset.result) online.textContent = (data.inviteRelayUrl ? 'Relay tersimpan: ' + data.inviteRelayUrl : 'Online relay belum dikonfigurasi.') + ' ' + summary;
  }
  function renderInviteResult(payload) {
    const result = payload || {};
    const mode = result.mode === 'lan' ? 'lan' : 'online';
    const output = mode === 'lan' ? $('#lan-invite-status') : $('#online-invite-status');
    if (!output) return;
    output.dataset.result = '1';
    if (!result.ok) {
      output.textContent = result.message || 'Invite gagal diproses.';
      return;
    }
    const safeCode = escapeHtml(result.code || '');
    const address = result.serverAddress ? ('Alamat tujuan: ' + escapeHtml(result.serverAddress) + '. ') : '';
    const port = result.port ? ('Port: ' + Number(result.port) + '. ') : '';
    const copyButton = result.code ? `<button class="mini-action" data-action="copy-invite" data-copy-value="${safeCode}">Copy code</button>` : '';
    const joinButton = result.serverAddress && !result.hostActive
      ? `<button class="mini-action" data-action="launch-join-game" data-server-address="${escapeHtml(result.serverAddress)}">Launch Minecraft & Join</button>` : '';
    output.innerHTML = `<b>${mode === 'lan' ? 'LAN room' : 'Online room'} ${safeCode}</b><p>${escapeHtml(result.message || '')}</p><p>${address}${port}${result.tcpReachable ? 'TCP host reachable. ' : ''}${result.localProxyReady ? 'Guest local TCP proxy ready; host tunnel opens on first game connection. ' : ''}</p>${copyButton}${joinButton}`;
  }

  function skinFaceMarkup(face, uv) {
    const [u, v, width, height] = uv;
    return `<span class="skin-face ${face}" style="width:${width * 4}px;height:${height * 4}px;background-position:-${u * 4}px -${v * 4}px"></span>`;
  }
  function skinCubeMarkup(name, dimensions, x, y, uv) {
    const [width, height, depth] = dimensions;
    const faces = ['front', 'back', 'left', 'right', 'top', 'bottom'];
    return `<div class="skin-cube ${name}" style="--cube-w:${width * 4}px;--cube-h:${height * 4}px;--cube-d:${depth * 4}px;left:${x}px;top:${y}px">${faces.map(face => skinFaceMarkup(face, uv[face])).join('')}</div>`;
  }
  function skinModelMarkup(texture) {
    const slim = state.skin.model === 'slim';
    const armWidth = slim ? 3 : 4;
    const leftArmX = slim ? 58 : 54;
    const rightArmX = 110;
    const rightArm = {
      front: [44, 20, armWidth, 12], back: [52, 20, armWidth, 12],
      left: [40, 20, 4, 12], right: [48, 20, 4, 12],
      top: [44, 16, armWidth, 4], bottom: [48 - (4 - armWidth), 16, armWidth, 4]
    };
    const leftArm = {
      front: [36, 52, armWidth, 12], back: [44, 52, armWidth, 12],
      left: [32, 52, 4, 12], right: [40, 52, 4, 12],
      top: [36, 48, armWidth, 4], bottom: [40 - (4 - armWidth), 48, armWidth, 4]
    };
    const head = { front:[8,8,8,8], back:[24,8,8,8], left:[0,8,8,8], right:[16,8,8,8], top:[8,0,8,8], bottom:[16,0,8,8] };
    const body = { front:[20,20,8,12], back:[32,20,8,12], left:[16,20,4,12], right:[28,20,4,12], top:[20,16,8,4], bottom:[28,16,8,4] };
    const rightLeg = { front:[4,20,4,12], back:[12,20,4,12], left:[0,20,4,12], right:[8,20,4,12], top:[4,16,4,4], bottom:[8,16,4,4] };
    const leftLeg = { front:[20,52,4,12], back:[28,52,4,12], left:[16,52,4,12], right:[24,52,4,12], top:[20,48,4,4], bottom:[24,48,4,4] };
    const parts = [
      skinCubeMarkup('head', [8,8,8], 74, 0, head),
      skinCubeMarkup('body', [8,12,4], 74, 32, body),
      skinCubeMarkup('arm left-arm', [armWidth,12,4], leftArmX, 32, leftArm),
      skinCubeMarkup('arm right-arm', [armWidth,12,4], rightArmX, 32, rightArm),
      skinCubeMarkup('leg left-leg', [4,12,4], 74, 78, rightLeg),
      skinCubeMarkup('leg right-leg', [4,12,4], 90, 78, leftLeg)
    ];
    return `<div class="skin-avatar ${slim ? 'slim' : 'classic'}" style="--skin-texture:url(${texture});--skin-yaw:${state.skin.yaw}deg">${parts.join('')}</div>`;
  }
  function renderSkins() {
    if (!state.data) return;
    const skins = state.data.skins || [];
    const count = $('#skin-count-label');
    if (count) count.textContent = skins.length + (skins.length === 1 ? ' skin' : ' skins');
    if (!skins.some(item => item.name === state.skin.selectedName)) state.skin.selectedName = skins[0] ? skins[0].name : '';
    const list = $('#skin-list');
    if (list) list.innerHTML = skins.length ? skins.map(item => `
      <button class="skin-item ${item.name === state.skin.selectedName ? 'selected' : ''}" data-action="select-skin" data-name="${escapeHtml(item.name)}" aria-pressed="${item.name === state.skin.selectedName ? 'true' : 'false'}">
        <span class="skin-file-icon">▧</span><span class="skin-item-copy"><b>${escapeHtml(item.name)}</b><small>${(Number(item.size || 0) / 1024).toFixed(1)} KB · Local PNG</small></span><span class="skin-selected-mark">${item.name === state.skin.selectedName ? '✓' : '→'}</span>
      </button>`).join('') : '<div class="empty-state wide-empty"><div class="empty-mark">▧</div><b>No skin files yet</b><p>Import PNG untuk melihat tekstur pada model karakter.</p></div>';
    const model = $('#skin-model');
    const empty = $('#skin-model-empty');
    const title = $('#skin-preview-title');
    const modelLabel = $('#skin-model-label');
    const caption = $('#skin-preview-caption');
    $$('.skin-model-button').forEach(button => button.classList.toggle('active', button.dataset.model === state.skin.model));
    if (modelLabel) modelLabel.textContent = state.skin.model === 'slim' ? 'SLIM / ALEX' : 'CLASSIC';
    if (state.skin.selectedName && model) {
      const texture = call('getSkinPreview', state.skin.selectedName);
      if (typeof texture === 'string' && texture.startsWith('data:image/png;base64,')) {
        model.innerHTML = skinModelMarkup(texture);
        model.hidden = false;
        if (empty) empty.hidden = true;
        if (title) title.textContent = state.skin.selectedName;
        if (caption) caption.textContent = 'Tekstur PNG dipetakan ke kepala, badan, tangan, dan kaki. Putar model atau ganti tipe lengan untuk membandingkan tampilan.';
        return;
      }
    }
    if (model) { model.innerHTML = ''; model.hidden = true; }
    if (empty) empty.hidden = false;
    if (title) title.textContent = 'Your Minecraft character';
    if (caption) caption.textContent = 'Pilih atau impor skin PNG untuk menampilkan tekstur karakter.';
  }
  function renderDevice() {
    const d = (state.data && state.data.device) || {};
    $('#perf-cores').textContent = d.cpuCores || '—';
    $('#perf-ram').textContent = d.availableMemoryMb ? (d.availableMemoryMb.toLocaleString('en-US') + ' MB') : '—';
    $('#perf-ram-total').textContent = d.totalMemoryMb ? ('of ' + d.totalMemoryMb.toLocaleString('en-US') + ' MB total') : 'Android memory info';
    $('#perf-thermal').textContent = d.thermalStatus || '—';
    $('#device-name').textContent = d.device || 'Android device';
    $('#device-android').textContent = d.android ? ('Android ' + d.android + ' / API ' + d.sdk) : '—';
    $('#device-abi').textContent = d.abi || '—';
    $('#device-total-ram').textContent = d.totalMemoryMb ? (d.totalMemoryMb.toLocaleString('en-US') + ' MB') : '—';
    $('#device-gpu').textContent = d.gpu || 'Not exposed';
    const preset = (state.data && state.data.performancePreset) || 'Balanced';
    $$('.preset-option').forEach(el => el.classList.toggle('active', el.dataset.preset === preset));
  }
  function selectedAssetInstance() {
    const selector = state.page === 'shaders' ? '#shader-instance' : (state.page === 'controls' ? '#control-instance' : '#mod-instance');
    const node = $(selector);
    return node && node.value ? node.value : (currentInstance() && currentInstance().id);
  }
  function loadInstanceAssets(instanceId) {
    if (!instanceId || !bridge()) return;
    const raw = call('getInstanceAssets', instanceId);
    const result = parseResult(raw);
    if (result && result.ok) {
      state.instanceAssets = result;
      renderInstanceAssets();
    }
  }
  function renderAssetList(selector, items, type, emptyText) {
    const root = $(selector);
    if (!root) return;
    const list = Array.isArray(items) ? items : [];
    root.innerHTML = list.length ? list.map(file => `
      <div class="asset-file-row"><div class="asset-file-symbol">${type === 'mod' ? 'JAR' : type === 'shader' ? 'SHD' : type === 'resourcepack' ? 'RPK' : 'JSON'}</div><div class="asset-file-main"><b>${escapeHtml(file.name)}</b><small>${(Number(file.size || 0) / 1024 / 1024).toFixed(2)} MB · local instance file</small></div><button class="icon-action danger" data-action="remove-asset" data-type="${type}" data-name="${escapeHtml(file.name)}" title="Remove file">×</button></div>`).join('') : `<div class="empty-state">${escapeHtml(emptyText)}</div>`;
  }
  function renderInstanceAssets() {
    const assets = state.instanceAssets || {};
    const mods = assets.mods || [];
    const shaders = assets.shaders || [];
    const resourcePacks = assets.resourcePacks || [];
    const controls = (assets.controls || []).filter(file => !String(file.name).endsWith('.axis.json'));
    if ($('#installed-mod-count')) $('#installed-mod-count').textContent = mods.length + (mods.length === 1 ? ' file' : ' files');
    if ($('#installed-shader-count')) $('#installed-shader-count').textContent = shaders.length + (shaders.length === 1 ? ' file' : ' files');
    if ($('#installed-resourcepack-count')) $('#installed-resourcepack-count').textContent = resourcePacks.length + (resourcePacks.length === 1 ? ' file' : ' files');
    if ($('#control-layout-count')) $('#control-layout-count').textContent = controls.length + (controls.length === 1 ? ' file' : ' files');
    renderAssetList('#installed-mod-list', mods, 'mod', 'Folder mods/ masih kosong. Import JAR, ZIP, atau MRPACK.');
    renderAssetList('#installed-shader-list', shaders, 'shader', 'Belum ada shaderpack di folder shaderpacks/.');
    renderAssetList('#installed-resourcepack-list', resourcePacks, 'resourcepack', 'Belum ada resource pack di folder resourcepacks/.');
    renderAssetList('#control-layout-list', controls, 'control', 'Belum ada layout kontrol JSON yang diimpor.');
    if ($('#control-button-count')) $('#control-button-count').textContent = ((state.controls.layout && state.controls.layout.buttons) || []).length + ' buttons';
    const toggle = $('#shader-optimize-toggle');
    if (toggle) toggle.checked = !!assets.shaderOptimizationEnabled;
  }
  function renderShaderResults() {
    const root = $('#shader-results');
    if (!root) return;
    const list = state.shaderResults || [];
    root.innerHTML = list.length ? list.map(shader => `
      <article class="mod-card"><div class="mod-card-top"><div class="mod-icon">◈</div><div><b>${escapeHtml(shader.title)}</b><small>${Number(shader.downloads || 0).toLocaleString('en-US')} downloads</small></div></div><p class="mod-description">${escapeHtml(shader.description || 'No description provided.')}</p><div class="mod-meta"><span>${escapeHtml(shader.latestVersion || 'No compatible release found')}</span><button class="mod-install" data-action="install-shader" data-version="${escapeHtml(shader.latestVersionId || '')}" ${shader.latestVersionId ? '' : 'disabled'}>Install shader ↓</button></div></article>`).join('') : '<div class="empty-state wide-empty"><b>No shaderpacks found</b><p>Coba kata pencarian lain atau periksa versi Minecraft instance.</p></div>';
  }

  function renderModResults() {
    const list = state.modResults || [];
    $('#mod-results-title').textContent = list.length ? (list.length + ' results found') : 'No matching projects';
    $('#mod-results').innerHTML = list.length ? list.map(mod => `
      <article class="mod-card"><div class="mod-card-top"><div class="mod-icon">${mod.iconUrl ? `<img src="${escapeHtml(mod.iconUrl)}" alt="" onerror="this.remove()">` : '✣'}</div><div><b>${escapeHtml(mod.title)}</b><small>${Number(mod.downloads || 0).toLocaleString('en-US')} downloads</small></div></div><p class="mod-description">${escapeHtml(mod.description || 'No description provided.')}</p><div class="mod-meta"><span>${escapeHtml(mod.latestVersion || 'Compatible version unavailable')}</span><button class="mod-install" data-action="install-mod" data-version="${escapeHtml(mod.latestVersionId || '')}" ${mod.latestVersionId ? '' : 'disabled'}>Download file ↓</button></div></article>`).join('') : '<div class="empty-state wide-empty" style="grid-column:1/-1"><b>No results yet</b><p>Gunakan pencarian untuk mengambil hasil dari Modrinth.</p></div>';
  }
  // Offline Java Edition save indexer and named waypoint manager.
  function worldInstanceOptions() {
    return (state.data && state.data.instances) || [];
  }
  function renderWorldInstanceSelect() {
    const select = $('#world-instance');
    if (!select) return;
    const list = worldInstanceOptions();
    const previous = state.world.instanceId;
    select.innerHTML = list.map(item => `<option value="${escapeHtml(item.id)}">${escapeHtml(item.name || item.id)} · ${escapeHtml(item.version || 'unknown')}</option>`).join('');
    state.world.instanceId = list.some(item => item.id === previous) ? previous : ((state.data && state.data.activeInstanceId) || (list[0] && list[0].id) || '');
    select.value = state.world.instanceId;
  }
  function loadWorldList() {
    renderWorldInstanceSelect();
    const id = state.world.instanceId;
    if (!id) {
      state.world.worlds = []; state.world.selectedWorld = ''; state.world.index = null;
      renderWorldSelector(); renderWorldIndex();
      return;
    }
    const result = parseResult(call('getWorlds', id));
    if (!result || !result.ok) {
      state.world.worlds = []; state.world.selectedWorld = ''; state.world.index = null;
      $('#world-scan-status').textContent = (result && result.message) || 'Daftar world tidak dapat dibaca.';
      renderWorldSelector(); renderWorldIndex();
      return;
    }
    state.world.worlds = result.worlds || [];
    if (!state.world.worlds.some(item => item.folder === state.world.selectedWorld)) {
      state.world.selectedWorld = state.world.worlds[0] ? state.world.worlds[0].folder : '';
    }
    $('#world-scan-status').textContent = result.message || 'Daftar world diperbarui.';
    renderWorldSelector();
    if (state.world.selectedWorld) scanSelectedWorld(); else { state.world.index = null; renderWorldIndex(); }
  }
  function renderWorldSelector() {
    const select = $('#world-select');
    if (!select) return;
    select.innerHTML = state.world.worlds.length
      ? state.world.worlds.map(item => `<option value="${escapeHtml(item.folder)}">${escapeHtml(item.folder)}</option>`).join('')
      : '<option value="">No saved worlds found</option>';
    select.value = state.world.selectedWorld;
  }
  function scanSelectedWorld() {
    if (!state.world.instanceId || !state.world.selectedWorld) {
      toast('Pilih instance dan world terlebih dahulu.'); return;
    }
    $('#world-scan-status').textContent = 'Membaca level.dat dan memindai region chunks...';
    const result = parseResult(call('inspectWorld', state.world.instanceId, state.world.selectedWorld));
    if (!result || !result.ok) {
      state.world.index = null;
      $('#world-scan-status').textContent = (result && result.message) || 'World scan gagal.';
      renderWorldIndex(); toast($('#world-scan-status').textContent); return;
    }
    state.world.index = result;
    $('#world-scan-status').textContent = 'World berhasil diindeks dari file save lokal.';
    renderWorldIndex();
    toast('World Atlas: ' + result.world.name + ' berhasil dipindai.');
  }
  function worldCoord(item) { return [item.x, item.y, item.z].map(value => Number(value || 0)).join(', '); }
  function renderWorldIndex() {
    const index = state.world.index;
    const has = !!index;
    $('#world-meta-name').textContent = has ? index.world.name : '—';
    $('#world-meta-version').textContent = has ? ((index.world.gameVersion || 'Unknown') + ' · DataVersion ' + (index.world.dataVersion || 0)) : 'Pilih world save';
    $('#world-spawn-coords').textContent = has ? worldCoord(index.spawn) : '—';
    $('#world-spawn-source').textContent = has ? 'Saved spawn in level.dat' : 'Belum dibaca';
    $('#world-structure-count').textContent = has ? String((index.structures || []).length) : '0';
    $('#world-biome-hostile-count').textContent = has ? ((index.biomes || []).length + ' / ' + (index.hostileMobs || []).length) : '0 / 0';
    const scan = has ? (index.scan || {}) : {};
    $('#world-scan-details').textContent = has
      ? ('Scan: ' + Number(scan.chunksScanned || 0) + ' chunks dari ' + Number(scan.regionsFound || 0) + ' region files; ' + Number(scan.regionsScanned || 0) + ' region dibaca. ' + (scan.truncated ? 'Hasil dibatasi untuk menjaga performa; scan belum lengkap.' : 'Seluruh region yang ditemukan masuk batas scan.') + ' ' + (scan.note || ''))
      : 'Struktur, biome, dan hostile mobs ditampilkan dari data world yang tersimpan.';
    renderWorldResults();
    renderWorldBaseList();
  }
  function worldEntries() {
    const index = state.world.index;
    if (!index) return [];
    const spawn = index.spawn ? [Object.assign({ id: 'world-spawn', name: 'World Spawn', kind: 'spawn' }, index.spawn)] : [];
    const bases = (index.bases || []).map(item => Object.assign({ kind: 'base' }, item));
    return spawn.concat(index.structures || [], index.biomes || [], index.hostileMobs || [], bases);
  }
  function worldEntryMarkup(item) {
    const coord = worldCoord(item);
    const kind = String(item.kind || 'base');
    const badge = kind === 'hostile' ? 'MOB' : kind === 'biome' ? 'BIOME' : kind === 'structure' ? 'STRUCTURE' : kind === 'spawn' ? 'SPAWN' : 'BASE';
    return `<article class="world-result-item"><div class="world-result-main"><span class="world-type-pill world-type-${escapeHtml(kind)}">${badge}</span><b>${escapeHtml(item.name || item.id || 'Location')}</b><small>${escapeHtml(item.id || '')} · ${escapeHtml(item.dimension || 'minecraft:overworld')}</small><strong>${escapeHtml(coord)}</strong></div><div class="world-result-actions"><button class="mini-action" data-action="use-world-coordinate" data-x="${Number(item.x || 0)}" data-y="${Number(item.y || 0)}" data-z="${Number(item.z || 0)}" data-dimension="${escapeHtml(item.dimension || 'minecraft:overworld')}">Use coords</button>${kind === 'base' ? `<button class="icon-action danger" data-action="delete-world-base" data-id="${escapeHtml(item.id)}" title="Delete base">×</button>` : ''}</div></article>`;
  }
  function renderWorldResults() {
    const container = $('#world-results');
    if (!container) return;
    const query = ($('#world-search') && $('#world-search').value || state.world.search || '').trim().toLowerCase();
    const kind = ($('#world-kind-filter') && $('#world-kind-filter').value) || state.world.kind || 'all';
    state.world.search = query; state.world.kind = kind;
    const results = worldEntries().filter(item => (kind === 'all' || item.kind === kind)
      && (!query || (String(item.name || '') + ' ' + String(item.id || '') + ' ' + String(item.dimension || '')).toLowerCase().includes(query)));
    $('#world-result-count').textContent = results.length + ' results';
    container.innerHTML = results.length ? results.slice(0, 500).map(worldEntryMarkup).join('')
      : '<div class="empty-state compact-empty">Tidak ada hasil. Coba kata pencarian lain atau ganti tipe data.</div>';
  }
  function renderWorldBaseList() {
    const container = $('#world-base-list');
    if (!container) return;
    const bases = state.world.index ? (state.world.index.bases || []) : [];
    const query = ($('#world-base-search') && $('#world-base-search').value || '').trim().toLowerCase();
    const matches = bases.filter(base => !query || String(base.name || '').toLowerCase().includes(query));
    container.innerHTML = matches.length ? matches.map(base => `<article class="world-base-row"><div><b>${escapeHtml(base.name)}</b><small>${escapeHtml(worldCoord(base))} · ${escapeHtml(base.dimension || 'minecraft:overworld')}</small></div><button class="mini-action" data-action="use-world-coordinate" data-x="${Number(base.x || 0)}" data-y="${Number(base.y || 0)}" data-z="${Number(base.z || 0)}" data-dimension="${escapeHtml(base.dimension || 'minecraft:overworld')}">Go</button></article>`).join('')
      : '<div class="empty-state compact-empty">' + (bases.length ? 'Tidak ada base dengan nama tersebut.' : 'Belum ada base yang disimpan.') + '</div>';
  }
  function selectedTeleportCommand() {
    const x = Number($('#world-tp-x').value), y = Number($('#world-tp-y').value), z = Number($('#world-tp-z').value);
    if (![x, y, z].every(Number.isFinite) || Math.abs(x) > 30000000 || Math.abs(z) > 30000000 || y < -2048 || y > 2048) return null;
    const dimension = $('#world-tp-dimension').value || 'minecraft:overworld';
    const coordinates = Math.floor(x) + ' ' + Math.floor(y) + ' ' + Math.floor(z);
    return dimension === 'minecraft:overworld' ? '/tp @s ' + coordinates : '/execute in ' + dimension + ' run tp @s ' + coordinates;
  }
  function copyNativeText(value) {
    const result = parseResult(call('copyText', value));
    toast(result.message || 'Clipboard tidak tersedia.');
  }

  // AXIS touch-control editor. Layouts are stored per instance. Events are sent
  // through JNI into the native queue and are accepted only while a game host is attached.
  const CONTROL_STORAGE_PREFIX = 'imzyy.axis.controls.v1:';
  const DEFAULT_CONTROL_LAYOUT = {
    schema: 'imzyy.axis.controls', version: 1, mouseEnabled: true,
    buttons: [
      { id: 'move-up', label: 'W', key: 'W', mode: 'hold', x: 13, y: 61, size: 54, kind: 'key', steps: [] },
      { id: 'move-left', label: 'A', key: 'A', mode: 'hold', x: 7, y: 72, size: 54, kind: 'key', steps: [] },
      { id: 'move-down', label: 'S', key: 'S', mode: 'hold', x: 13, y: 83, size: 54, kind: 'key', steps: [] },
      { id: 'move-right', label: 'D', key: 'D', mode: 'hold', x: 19, y: 72, size: 54, kind: 'key', steps: [] },
      { id: 'jump', label: 'JUMP', key: 'SPACE', mode: 'tap', x: 88, y: 81, size: 66, kind: 'key', steps: [] },
      { id: 'sneak', label: 'SHIFT', key: 'SHIFT', mode: 'hold', x: 74, y: 83, size: 58, kind: 'key', steps: [] },
      { id: 'inventory', label: 'E', key: 'E', mode: 'tap', x: 88, y: 64, size: 48, kind: 'key', steps: [] },
      { id: 'drop', label: 'Q', key: 'Q', mode: 'tap', x: 74, y: 65, size: 44, kind: 'key', steps: [] },
      { id: 'mouse-left', label: 'LMB', key: 'MOUSE_LEFT', mode: 'tap', x: 62, y: 83, size: 52, kind: 'mouse', steps: [] },
      { id: 'mouse-right', label: 'RMB', key: 'MOUSE_RIGHT', mode: 'tap', x: 62, y: 68, size: 52, kind: 'mouse', steps: [] }
    ]
  };

  function cloneControlLayout(source) {
    return JSON.parse(JSON.stringify(source));
  }
  function activeControlLayout() {
    return state.controls.layout || cloneControlLayout(DEFAULT_CONTROL_LAYOUT);
  }
  function selectedControl() {
    return activeControlLayout().buttons.find(button => button.id === state.controls.selectedId) || null;
  }
  function persistControlLayout() {
    const id = state.controls.instanceId;
    if (!id || !state.controls.layout) return false;
    try {
      localStorage.setItem(CONTROL_STORAGE_PREFIX + id, JSON.stringify(state.controls.layout));
      const output = $('#control-export-json');
      if (output) output.value = JSON.stringify(state.controls.layout, null, 2);
      if ($('#control-button-count')) $('#control-button-count').textContent = state.controls.layout.buttons.length + ' buttons';
      return true;
    } catch (_) {
      toast('Penyimpanan layout tidak tersedia atau ruang lokal penuh.');
      return false;
    }
  }
  function normalizeControlLayout(value) {
    const source = value && typeof value === 'object' ? value : {};
    const items = Array.isArray(source.buttons) ? source.buttons : [];
    const usedIds = new Set();
    const safeButtons = items.slice(0, 64).map((item, index) => {
      const button = item && typeof item === 'object' ? item : {};
      const fallbackKey = String(button.key || button.code || 'C').toUpperCase().slice(0, 16);
      let id = String(button.id || ('custom-' + index + '-' + Date.now())).replace(/[^A-Za-z0-9_-]/g, '-').slice(0, 64) || ('control-' + index);
      while (usedIds.has(id)) id = (id.slice(0, 54) + '-' + index + '-' + usedIds.size).slice(0, 64);
      usedIds.add(id);
      return {
        id,
        label: String(button.label || fallbackKey).slice(0, 12),
        key: fallbackKey,
        mode: ['tap', 'hold', 'toggle'].includes(button.mode) ? button.mode : 'tap',
        x: Math.max(3, Math.min(97, Number(button.x) || 50)),
        y: Math.max(5, Math.min(95, Number(button.y) || 50)),
        size: Math.max(36, Math.min(100, Number(button.size) || 56)),
        kind: button.kind === 'mouse' ? 'mouse' : 'key',
        steps: Array.isArray(button.steps) ? button.steps.slice(0, 16).map(step => ({
          type: ['key', 'mouse', 'wait'].includes(step && step.type) ? step.type : 'key',
          value: String(step && step.value != null ? step.value : '').toUpperCase().slice(0, 16)
        })) : []
      };
    });
    return { schema: 'imzyy.axis.controls', version: 1, mouseEnabled: source.mouseEnabled !== false, buttons: Array.isArray(source.buttons) ? safeButtons : cloneControlLayout(DEFAULT_CONTROL_LAYOUT).buttons };
  }
  function loadControlLayout(instanceId) {
    if (!instanceId) return;
    if (state.controls.instanceId === instanceId && state.controls.layout) {
      renderControlEditor();
      return;
    }
    state.controls.instanceId = instanceId;
    state.controls.selectedId = '';
    state.controls.toggled.clear();
    let saved = null;
    try {
      const raw = localStorage.getItem(CONTROL_STORAGE_PREFIX + instanceId);
      if (raw) saved = JSON.parse(raw);
    } catch (_) { saved = null; }
    state.controls.layout = normalizeControlLayout(saved || DEFAULT_CONTROL_LAYOUT);
    state.controls.mouse.enabled = state.controls.layout.mouseEnabled !== false;
    renderControlEditor();
  }
  function controlButtonMarkup(button) {
    const selected = button.id === state.controls.selectedId;
    const toggled = state.controls.toggled.has(button.id);
    const isMouse = button.kind === 'mouse' || button.key.startsWith('MOUSE_');
    return `<button type="button" class="axis-control-button ${selected ? 'selected' : ''} ${toggled ? 'is-toggled' : ''} ${isMouse ? 'mouse-control' : ''}" data-control-id="${escapeHtml(button.id)}" style="left:${button.x}%;top:${button.y}%;width:${button.size}px;height:${button.size}px" aria-label="${escapeHtml(button.label)} · ${escapeHtml(button.mode)}"><b>${escapeHtml(button.label)}</b><small>${escapeHtml(button.mode.toUpperCase())}</small></button>`;
  }
  function renderControlEditor() {
    const layout = activeControlLayout();
    const layer = $('#axis-control-layer');
    if (!layer) return;
    layer.innerHTML = layout.buttons.map(controlButtonMarkup).join('');
    const editing = state.controls.editing;
    $('#control-edit-toggle').textContent = 'Edit layout: ' + (editing ? 'ON' : 'OFF');
    $('#control-edit-state').textContent = editing ? 'DRAG TO MOVE' : 'PLAY PREVIEW';
    $('#axis-game-stage').classList.toggle('is-editing', editing);
    $('#control-mouse-enabled').checked = layout.mouseEnabled !== false;
    $('#control-mouse-pad').classList.toggle('hidden', layout.mouseEnabled === false);
    $('#control-mouse-cursor').classList.toggle('hidden', layout.mouseEnabled === false);
    $('#control-no-selection').hidden = !!selectedControl();
    $('#control-inspector').hidden = !selectedControl();
    const selected = selectedControl();
    if (selected) {
      $('#control-selected-label').value = selected.label;
      $('#control-selected-key').value = selected.key;
      $('#control-selected-mode').value = selected.mode;
      $('#control-selected-size').value = String(selected.size);
      $('#control-selected-size-value').textContent = selected.size + ' px';
      const steps = selected.steps || [];
      $('#control-combo-list').innerHTML = steps.length ? steps.map((step, index) => `<div class="control-combo-row"><span>${index + 1}. ${escapeHtml(step.type.toUpperCase())} · ${escapeHtml(step.value)}</span><button type="button" data-action="remove-control-step" data-step-index="${index}" aria-label="Remove action">×</button></div>`).join('') : '<div class="empty-state compact-empty">Belum ada kombinasi. Tombol menjalankan key di atas.</div>';
    } else {
      $('#control-combo-list').innerHTML = '<div class="empty-state compact-empty">Pilih tombol khusus untuk menambahkan kombinasi.</div>';
    }
    $('#control-button-count').textContent = layout.buttons.length + ' buttons';
    $('#control-export-json').value = JSON.stringify(layout, null, 2);
    const runtime = parseResult(call('getGameInputStatus'));
    if (runtime && $('#control-input-status')) {
      if (runtime.gameInputConnected) controlStatus('Native input queue attached to active AXIS game host · ' + Number(runtime.queuedEvents || 0) + ' queued.');
      else if (runtime.nativeRouterReady) controlStatus('Native input router ready · waiting for Minecraft/LWJGL host attachment.');
      else controlStatus('Native input router unavailable · editor preview only.');
    }
  }
  function selectControl(id) {
    state.controls.selectedId = id;
    renderControlEditor();
  }
  function controlStatus(message) {
    const status = $('#control-input-status');
    if (status) status.textContent = message;
  }
  function emitControlInput(type, payload) {
    const detail = Object.assign({ type, source: 'axis-control', at: Date.now() }, payload || {});
    try { window.dispatchEvent(new CustomEvent('axis-game-input', { detail })); } catch (_) { /* Older WebView: native dispatch below remains independent. */ }
    const code = String(detail.key || detail.button || detail.command || '');
    const x = Number(detail.deltaX != null ? detail.deltaX : (detail.x || 0));
    const y = Number(detail.deltaY != null ? detail.deltaY : (detail.y || 0));
    const value = Number(detail.value != null ? detail.value : (detail.deltaY || 0));
    const result = parseResult(call('dispatchGameInput', type, code, x, y, value, Number(detail.pointerId || 0)));
    controlStatus(result && result.ok && result.gameInputConnected
      ? ('Native event queued for AXIS game host · ' + type + (code ? ' · ' + code : ''))
      : 'LOCAL PREVIEW ONLY · native router menunggu Minecraft/LWJGL host; event belum masuk gameplay.');
  }
  function keyValue(button) {
    return String(button.key || button.label || '').trim().toUpperCase();
  }
  async function runControlSequence(button, pointerId) {
    const steps = Array.isArray(button.steps) && button.steps.length ? button.steps : [{ type: button.kind === 'mouse' ? 'mouse' : 'key', value: keyValue(button) }];
    for (const step of steps) {
      if (step.type === 'wait') {
        const delay = Math.max(0, Math.min(2000, Number(step.value) || 0));
        await new Promise(resolve => setTimeout(resolve, delay));
      } else if (step.type === 'mouse') {
        emitControlInput('mouseDown', { button: String(step.value || 'LEFT').replace(/^MOUSE_/, '').toUpperCase(), pointerId });
        emitControlInput('mouseUp', { button: String(step.value || 'LEFT').replace(/^MOUSE_/, '').toUpperCase(), pointerId });
      } else {
        emitControlInput('keyDown', { key: String(step.value || '').toUpperCase(), pointerId });
        emitControlInput('keyUp', { key: String(step.value || '').toUpperCase(), pointerId });
      }
    }
  }
  function startControlPress(button, pointerId) {
    if (String(button.key || '').startsWith('MOUSE_') && activeControlLayout().mouseEnabled === false) return;
    state.controls.activePointers.set(pointerId, button.id);
    if (button.mode === 'toggle') return;
    if (button.steps && button.steps.length) {
      runControlSequence(button, pointerId);
      return;
    }
    const key = keyValue(button);
    const isMouse = key.startsWith('MOUSE_');
    if (button.mode === 'tap') {
      if (isMouse) emitControlInput('mouseDown', { button: key.slice(6), pointerId });
      else emitControlInput('keyDown', { key, pointerId });
      const timer = setTimeout(() => {
        if (isMouse) emitControlInput('mouseUp', { button: key.slice(6), pointerId });
        else emitControlInput('keyUp', { key, pointerId });
        state.controls.tapTimers.delete(pointerId);
        state.controls.activePointers.delete(pointerId);
      }, 85);
      state.controls.tapTimers.set(pointerId, timer);
      return;
    }
    if (isMouse) emitControlInput('mouseDown', { button: key.slice(6), pointerId });
    else emitControlInput('keyDown', { key, pointerId });
  }
  function finishControlPress(button, pointerId) {
    // Keep tap pointers registered until their delayed key-up runs so a blur or
    // visibility change can release the key immediately instead of leaving it held.
    if (button.mode === 'tap') return;
    state.controls.activePointers.delete(pointerId);
    if (button.mode === 'toggle') {
      const releasing = state.controls.toggled.has(button.id);
      if (releasing) state.controls.toggled.delete(button.id);
      else state.controls.toggled.add(button.id);
      const steps = button.steps && button.steps.length ? button.steps.filter(step => step.type !== 'wait') : [{ type: button.kind === 'mouse' ? 'mouse' : 'key', value: keyValue(button) }];
      const ordered = releasing ? steps.slice().reverse() : steps;
      ordered.forEach(step => {
        const mouse = step.type === 'mouse' || String(step.value).startsWith('MOUSE_');
        const value = String(step.value || '').replace(/^MOUSE_/, '').toUpperCase();
        emitControlInput(mouse ? (releasing ? 'mouseUp' : 'mouseDown') : (releasing ? 'keyUp' : 'keyDown'), mouse ? { button: value, pointerId } : { key: value, pointerId });
      });
      renderControlEditor();
      return;
    }
    if (button.steps && button.steps.length) return;
    const key = keyValue(button);
    if (key.startsWith('MOUSE_')) emitControlInput('mouseUp', { button: key.slice(6), pointerId });
    else emitControlInput('keyUp', { key, pointerId });
  }
  function releaseAllControlInputs() {
    const layout = activeControlLayout();
    Array.from(state.controls.activePointers.entries()).forEach(([pointerId, id]) => {
      const button = layout.buttons.find(item => item.id === id);
      if (!button) return;
      const key = keyValue(button);
      const isMouse = key.startsWith('MOUSE_');
      if (button.mode === 'tap' && state.controls.tapTimers.has(pointerId)) {
        clearTimeout(state.controls.tapTimers.get(pointerId));
        state.controls.tapTimers.delete(pointerId);
        if (isMouse) emitControlInput('mouseUp', { button: key.slice(6), pointerId });
        else emitControlInput('keyUp', { key, pointerId });
      } else if (button.mode === 'hold' && !(button.steps && button.steps.length)) {
        if (isMouse) emitControlInput('mouseUp', { button: key.slice(6), pointerId });
        else emitControlInput('keyUp', { key, pointerId });
      }
    });
    state.controls.tapTimers.forEach(timer => clearTimeout(timer));
    state.controls.tapTimers.clear();
    state.controls.activePointers.clear();
    state.controls.toggled.forEach(id => {
      const button = layout.buttons.find(item => item.id === id);
      if (!button) return;
      const steps = button.steps && button.steps.length ? button.steps.filter(step => step.type !== 'wait') : [{ type: button.kind === 'mouse' ? 'mouse' : 'key', value: keyValue(button) }];
      steps.slice().reverse().forEach(step => {
        const value = String(step.value || '').replace(/^MOUSE_/, '').toUpperCase();
        const mouse = step.type === 'mouse' || String(step.value).startsWith('MOUSE_');
        emitControlInput(mouse ? 'mouseUp' : 'keyUp', mouse ? { button: value } : { key: value });
      });
    });
    state.controls.toggled.clear();
    if (state.page === 'controls') renderControlEditor();
  }

  function clampPercent(value, min, max) { return Math.max(min, Math.min(max, value)); }
  function layerElements(stage) { return stage.querySelectorAll('.axis-control-button[data-control-id]'); }
  function initControlPointerEvents() {
    const stage = $('#axis-game-stage');
    if (!stage || stage.dataset.pointerReady) return;
    stage.dataset.pointerReady = '1';
    let activeDrag = null;
    stage.addEventListener('pointerdown', event => {
      const buttonEl = event.target.closest('.axis-control-button');
      if (buttonEl) {
        const button = activeControlLayout().buttons.find(item => item.id === buttonEl.dataset.controlId);
        if (!button) return;
        event.preventDefault();
        try { stage.setPointerCapture(event.pointerId); } catch (_) { /* optional */ }
        selectControl(button.id);
        if (state.controls.editing) {
          const rect = stage.getBoundingClientRect();
          activeDrag = { type: 'button', id: button.id, pointerId: event.pointerId, rect };
        } else {
          startControlPress(button, event.pointerId);
        }
        return;
      }
      if (event.target.closest('#control-mouse-pad') && state.controls.layout.mouseEnabled) {
        const pad = $('#control-mouse-pad');
        const rect = pad.getBoundingClientRect();
        activeDrag = { type: 'mouse', pointerId: event.pointerId, rect, lastX: event.clientX, lastY: event.clientY };
        try { pad.setPointerCapture(event.pointerId); } catch (_) { /* optional */ }
        event.preventDefault();
      }
    });
    stage.addEventListener('pointermove', event => {
      if (!activeDrag || activeDrag.pointerId !== event.pointerId) return;
      if (activeDrag.type === 'button') {
        const button = activeControlLayout().buttons.find(item => item.id === activeDrag.id);
        if (!button) return;
        button.x = Number(clampPercent(((event.clientX - activeDrag.rect.left) / activeDrag.rect.width) * 100, 3, 97).toFixed(1));
        button.y = Number(clampPercent(((event.clientY - activeDrag.rect.top) / activeDrag.rect.height) * 100, 5, 95).toFixed(1));
        const element = stage.querySelector('[data-control-id="' + activeDrag.id.replace(/"/g, '') + '"]');
        if (element) { element.style.left = button.x + '%'; element.style.top = button.y + '%'; }
      } else if (activeDrag.type === 'mouse') {
        const dx = event.clientX - activeDrag.lastX;
        const dy = event.clientY - activeDrag.lastY;
        activeDrag.lastX = event.clientX; activeDrag.lastY = event.clientY;
        const cursor = $('#control-mouse-cursor');
        const stageRect = stage.getBoundingClientRect();
        const currentLeft = Number(cursor.dataset.x || 78);
        const currentTop = Number(cursor.dataset.y || 62);
        const nextX = clampPercent(currentLeft + dx * 100 / stageRect.width, 2, 98);
        const nextY = clampPercent(currentTop + dy * 100 / stageRect.height, 3, 97);
        cursor.dataset.x = String(nextX); cursor.dataset.y = String(nextY);
        cursor.style.left = nextX + '%'; cursor.style.top = nextY + '%';
        emitControlInput('mouseMove', { deltaX: Math.round(dx), deltaY: Math.round(dy), x: Math.round(nextX), y: Math.round(nextY), pointerId: event.pointerId });
      }
    });
    const finish = event => {
      if (!activeDrag || activeDrag.pointerId !== event.pointerId) {
        const id = state.controls.activePointers.get(event.pointerId);
        if (id) {
          const button = activeControlLayout().buttons.find(item => item.id === id);
          if (button) finishControlPress(button, event.pointerId);
        }
        return;
      }
      if (activeDrag.type === 'button') persistControlLayout();
      activeDrag = null;
    };
    stage.addEventListener('pointerup', finish);
    stage.addEventListener('pointercancel', finish);
    stage.addEventListener('lostpointercapture', finish);
    $('#control-mouse-cursor').style.left = '78%';
    $('#control-mouse-cursor').style.top = '62%';
    $('#control-mouse-cursor').dataset.x = '78';
    $('#control-mouse-cursor').dataset.y = '62';
  }
  function addCustomControl() {
    const label = ($('#control-new-label').value || 'C').trim().slice(0, 12);
    const key = ($('#control-new-key').value || label).trim().toUpperCase().slice(0, 16);
    if (!/^[A-Z0-9_+\- ]{1,16}$/.test(key)) { toast('Key hanya boleh huruf, angka, spasi, _ + atau -.'); return; }
    const layout = activeControlLayout();
    if (layout.buttons.length >= 64) { toast('Maksimal 64 tombol dalam satu layout.'); return; }
    const index = layout.buttons.length;
    const button = { id: 'custom-' + Date.now() + '-' + index, label: label || key, key, mode: 'tap', x: 35 + (index % 4) * 10, y: 34 + (index % 3) * 9, size: 56, kind: key.startsWith('MOUSE_') ? 'mouse' : 'key', steps: [] };
    layout.buttons.push(button);
    state.controls.selectedId = button.id;
    state.controls.editing = true;
    persistControlLayout(); renderControlEditor();
    toast('Tombol ditambahkan. Geser posisinya pada preview.');
  }
  function updateSelectedControl(field, value) {
    const button = selectedControl();
    if (!button) return;
    if (field === 'label') button.label = String(value || '').slice(0, 12);
    if (field === 'key') {
      const key = String(value || '').trim().toUpperCase().slice(0, 16);
      if (!/^[A-Z0-9_+\- ]{1,16}$/.test(key)) { toast('Format key tidak valid.'); return; }
      button.key = key;
      button.kind = key.startsWith('MOUSE_') ? 'mouse' : 'key';
    }
    if (field === 'mode' && ['tap', 'hold', 'toggle'].includes(value)) button.mode = value;
    if (field === 'size') {
      button.size = Math.max(36, Math.min(100, Number(value) || 56));
      const element = Array.from(layerElements($('#axis-game-stage'))).find(node => node.dataset.controlId === button.id);
      if (element) { element.style.width = button.size + 'px'; element.style.height = button.size + 'px'; }
      $('#control-selected-size-value').textContent = button.size + ' px';
      persistControlLayout();
      return;
    }
    persistControlLayout();
    renderControlEditor();
  }
  function addControlStep() {
    const button = selectedControl();
    if (!button) { toast('Pilih tombol custom terlebih dahulu.'); return; }
    if (!Array.isArray(button.steps)) button.steps = [];
    if (button.steps.length >= 16) { toast('Maksimal 16 aksi dalam satu tombol.'); return; }
    const type = $('#control-step-type').value;
    const value = $('#control-step-value').value.trim().toUpperCase();
    if (type !== 'wait' && !/^[A-Z0-9_+\- ]{1,16}$/.test(value)) { toast('Isi key atau tombol mouse dengan format yang valid.'); return; }
    if (type === 'wait' && (!/^\d{1,4}$/.test(value) || Number(value) > 2000)) { toast('Delay harus 0 sampai 2000 milidetik.'); return; }
    button.steps.push({ type, value });
    persistControlLayout(); renderControlEditor();
    toast('Aksi ditambahkan ke tombol ' + button.label + '.');
  }
  function exportControlLayout() {
    persistControlLayout();
    const text = $('#control-export-json').value;
    const output = $('#control-export-json');
    const fallbackCopy = () => {
      output.focus(); output.select();
      let copied = false;
      try { copied = !!(document.execCommand && document.execCommand('copy')); } catch (_) { copied = false; }
      toast(copied ? 'AXIS JSON disalin ke clipboard.' : 'JSON dipilih. Gunakan Copy untuk menyalinnya.');
    };
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(text).then(() => toast('AXIS JSON disalin ke clipboard.'), fallbackCopy);
      else fallbackCopy();
    } catch (_) { fallbackCopy(); }
  }
  function importControlJsonFile(file) {
    if (!file) return;
    if (file.size > 256 * 1024) { toast('File layout maksimal 256 KB.'); return; }
    const reader = new FileReader();
    reader.onload = () => {
      try {
        const parsed = JSON.parse(String(reader.result || '{}'));
        if (!parsed || parsed.schema !== 'imzyy.axis.controls' || !Array.isArray(parsed.buttons)) throw new Error('unsupported control layout');
        const normalized = normalizeControlLayout(parsed);
        state.controls.layout = normalized;
        state.controls.selectedId = normalized.buttons[0] ? normalized.buttons[0].id : '';
        persistControlLayout(); renderControlEditor();
        toast('Layout AXIS berhasil diimpor.');
      } catch (_) { toast('File JSON tidak valid atau format layout tidak didukung.'); }
    };
    reader.onerror = () => toast('Gagal membaca file layout.');
    reader.readAsText(file);
  }
  window.AxisControlRuntime = {
    getLayout: () => cloneControlLayout(activeControlLayout()),
    subscribe: listener => window.addEventListener('axis-game-input', listener),
    unsubscribe: listener => window.removeEventListener('axis-game-input', listener)
  };
  window.addEventListener('blur', releaseAllControlInputs);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) releaseAllControlInputs();
  });

  function onNativeEvent(event, payload) {
    if (event === 'bedrockLaunch' || event === 'bedrockQuickPack') {
      toast((payload && payload.message) || 'Operasi Minecraft Bedrock selesai.');
      if (state.page === 'bedrock') renderBedrockStatus();
    } else if (event === 'bedrockImport') {
      toast((payload && payload.message) || 'Bedrock import selesai diproses.');
      if (state.page === 'bedrock') renderBedrockStatus();
    } else if (event === 'bedrockShaderPort') {
      const result = payload || {};
      const label = $('#bedrock-shader-status');
      if (label) label.textContent = result.message || 'Template shader diproses.';
      toast(result.message || 'Template Bedrock dibuat.');
      if (state.page === 'bedrock') renderBedrockStatus();
    } else if (event === 'microsoftDeviceCode') {
      state.microsoftDeviceCode = payload || null;
      const panel = $('#microsoft-device-code');
      if (panel) {
        panel.hidden = false;
        panel.textContent = 'Microsoft verification code: ' + ((payload && payload.userCode) || 'unavailable') + '. Opening ' + ((payload && payload.verificationUri) || 'Microsoft device login') + '.';
      }
      toast('Masukkan kode Microsoft yang ditampilkan pada browser.');
      call('openMicrosoftVerification');
    } else if (event === 'microsoftAuthComplete') {
      const ok = !!(payload && payload.ok);
      toast((payload && payload.message) || (ok ? 'Microsoft sign-in complete.' : 'Microsoft sign-in failed.'));
      if (bridge()) updateState(JSON.parse(bridge().getInitialData()));
    } else if (event === 'instanceBackup') {
      toast((payload && payload.message) || 'Operasi backup instance selesai.');
      if (bridge()) updateState(JSON.parse(bridge().getInitialData()));
    } else if (event === 'library') {
      const result = payload || {};
      if ($('#library-status')) $('#library-status').textContent = result.message || 'Library operation completed.';
      toast(result.message || 'Library operation completed.');
      if (bridge()) updateState(JSON.parse(bridge().getInitialData()));
    } else if (event === 'state') updateState(payload);
    else if (event === 'versions') {
      state.versions = (payload && payload.versions) || [];
      state.latestRelease = payload.latestRelease || '';
      state.latestSnapshot = payload.latestSnapshot || '';
      renderVersions(); renderDashboard();
      toast('Katalog Mojang diperbarui: ' + state.versions.length + ' versi metadata.');
    } else if (event === 'mods') {
      state.modResults = (payload && payload.results) || [];
      renderModResults();
      if (!state.modResults.length) toast('Tidak ada hasil yang cocok untuk filter ini.');
    } else if (event === 'modInstall') {
      toast(payload && payload.ok ? (payload.message || 'File mod berhasil diunduh.') : ('Download mod gagal: ' + ((payload && payload.message) || 'unknown error')));
    } else if (event === 'instanceAssets') {
      state.instanceAssets = payload || {};
      renderInstanceAssets();
    } else if (event === 'assetImport') {
      toast((payload && payload.message) || 'Import aset selesai.');
      if (payload && payload.ok) loadInstanceAssets(selectedAssetInstance());
    } else if (event === 'shaders') {
      state.shaderResults = (payload && payload.results) || [];
      renderShaderResults();
      if (!state.shaderResults.length) toast('Tidak ada shaderpack cocok untuk versi instance ini.');
    } else if (event === 'shaderInstall') {
      toast((payload && payload.message) || 'Instalasi shader selesai.');
      if (payload && payload.ok) loadInstanceAssets(selectedAssetInstance());
    } else if (event === 'skinImported') {
      toast('Skin berhasil ditambahkan: ' + (payload.name || 'PNG'));
      if (payload && payload.name) state.skin.selectedName = payload.name;
      const refreshed = parseResult(call('getInitialData'));
      if (refreshed) updateState(refreshed);
    } else if (event === 'runtimeImport') {
      const result = payload || {};
      const message = result.message || 'Import runtime selesai.';
      if ($('#runtime-progress-fill')) $('#runtime-progress-fill').style.width = result.ok ? '100%' : '0%';
      if ($('#runtime-progress-percent')) $('#runtime-progress-percent').textContent = result.ok ? '100%' : '0%';
      if ($('#runtime-progress-label')) $('#runtime-progress-label').textContent = message;
      toast(message);
      renderRuntimes();
    } else if (event === 'runtimeDownloadProgress') {
      const total = Number(payload && payload.total || 0);
      const downloaded = Number(payload && payload.downloaded || 0);
      const percent = total > 0 ? Math.max(0, Math.min(99, Math.round(downloaded * 100 / total))) : 0;
      if ($('#runtime-progress-fill')) $('#runtime-progress-fill').style.width = percent + '%';
      if ($('#runtime-progress-percent')) $('#runtime-progress-percent').textContent = total > 0 ? percent + '%' : '…';
      if ($('#runtime-progress-label')) $('#runtime-progress-label').textContent = (payload && payload.message) || 'Mengunduh Java 21 Android ARM64...';
    } else if (event === 'nativeBundleImport') {
      const result = payload || {};
      toast(result.message || (result.ok ? 'Native bundle imported.' : 'Native bundle import failed.'));
      renderNativeBundles();
    } else if (event === 'runtimeHostProbe') {
      const result = payload || {};
      const message = (result.message || 'Tes JVM selesai.') + (result.output ? ' ' + result.output.trim() : '');
      toast(message);
      renderRuntimes();
    } else if (event === 'gameInstallEstimate') {
      const result = payload || {};
      const instanceId = String(result.instanceId || '');
      const version = String(result.version || '');
      if (!result.ok) {
        const message = result.message || 'Preflight engine gagal; file game tidak diunduh.';
        if ($('#game-progress-label')) $('#game-progress-label').textContent = message;
        if ($('#game-progress-fill')) $('#game-progress-fill').style.width = '0%';
        if ($('#game-progress-percent')) $('#game-progress-percent').textContent = '0%';
        toast(message);
        return;
      }
      const mib = Number(result.downloadMiB || 0);
      const storageMib = Number(result.requiredStorageMiB || 0);
      const cachedMib = Number(result.cachedBytes || 0) / (1024 * 1024);
      const resumableMib = Number(result.resumablePartialMiB || 0);
      const metadataMib = Number(result.metadataPreflightMiB || 0);
      const totalSessionMib = Number(result.totalSessionNetworkMiB || (mib + metadataMib));
      const engine = result.enginePreflight || {};
      const prompt = 'PEMERIKSAAN PAKET LOLOS — GAMEPLAY BELUM VERIFIED\n\n'
        + 'Minecraft: ' + version + '\n'
        + 'Java: ' + String(engine.javaMajor || result.javaMajor || '?') + '\n'
        + 'LWJGL: ' + String(engine.lwjglVersion || result.lwjglVersion || '?') + '\n'
        + 'Renderer kandidat: ' + String(engine.renderer || '?') + '\n\n'
        + 'Metadata + asset index yang sudah diambil untuk pemeriksaan: ' + metadataMib.toFixed(1) + ' MiB\n'
        + 'Tambahan download file game: ' + mib.toFixed(1) + ' MiB\n'
        + 'Estimasi payload total (metadata + game): ' + totalSessionMib.toFixed(1) + ' MiB\n'
        + 'File cache terverifikasi (SHA-1): ' + cachedMib.toFixed(1) + ' MiB\n'
        + 'File parsial lama yang akan dilanjutkan (belum tepercaya): ' + resumableMib.toFixed(1) + ' MiB\n'
        + 'Ruang kosong minimum tambahan: ' + storageMib.toFixed(1) + ' MiB\n\n'
        + 'Client JAR, libraries dan asset objects belum diunduh. Estimasi ini hanya untuk file Vanilla instance; tidak termasuk unduhan runtime Java/native bundle yang harus sudah terpasang, mod, resource pack atau shader pack. Byte parsial dari percobaan sebelumnya sudah pernah memakai kuota dan hanya akan dilanjutkan dari offset terakhir. Estimasi sesi ini tidak memasukkan overhead HTTP/TLS/redirect. Ada batas keras 3 GiB untuk payload game.\n\nUnduhan file besar dilanjutkan dengan HTTP Range jika server mendukungnya; bila tidak, AXIS berhenti sebelum membaca body ulang, membuang partial yang tak bisa dilanjutkan, dan meminta estimasi baru yang menghitung file penuh.\n\nPENTING: pemeriksaan ini hanya membuktikan file native kandidat dan java -version tersedia. Belum menguji EGL Surface, GLFW window di child JVM, renderer dlopen, suara, input atau Minecraft masuk world. Download tetap berisiko gagal saat Play. Lanjutkan hanya jika setuju dengan risiko tersebut.';
      if (!window.confirm(prompt)) {
        call('cancelMinecraftInstallEstimate', instanceId, version);
        toast('Download dibatalkan. Tidak ada file game yang diunduh.');
        return;
      }
      if ($('#game-progress-fill')) $('#game-progress-fill').style.width = '0%';
      if ($('#game-progress-percent')) $('#game-progress-percent').textContent = '0%';
      if ($('#game-progress-label')) $('#game-progress-label').textContent = 'Preflight lulus. Mengunduh file game sesuai estimasi...';
      call('installMinecraftVersion', instanceId, version);
    } else if (event === 'gameProgress') {
      const total = Number(payload && payload.total || 0);
      const current = Number(payload && payload.current || 0);
      const percent = total > 0 ? Math.max(0, Math.min(100, Math.round(current * 100 / total))) : (payload && payload.stage === 'complete' ? 100 : 0);
      $('#game-progress-fill').style.width = percent + '%';
      $('#game-progress-percent').textContent = percent + '%';
      $('#game-progress-label').textContent = (payload && payload.message) || 'Mengunduh...';
    } else if (event === 'gameInstallComplete') {
      const ok = !!(payload && payload.ok);
      $('#game-progress-fill').style.width = ok ? '100%' : '0%';
      $('#game-progress-percent').textContent = ok ? '100%' : '0%';
      $('#game-progress-label').textContent = (payload && payload.message) || 'Instalasi selesai.';
      toast((payload && payload.message) || 'Instalasi game files selesai.');
    } else if (event === 'inviteResult') {
      renderInviteResult(payload);
      toast((payload && payload.message) || 'Invite selesai diproses.');
    } else if (event === 'gameLaunch') {
      const result = payload || {};
      const output = $('#game-launch-output');
      if (result.stage === 'minecraft-main-invoked') {
        if (output) output.textContent = result.message || 'Minecraft main entry dipanggil; world belum terverifikasi.';
        toast(result.message || 'Minecraft main entry dipanggil; world belum terverifikasi.');
      } else if (result.stage === 'finished') {
        if (output) output.textContent = (result.message || 'Proses Minecraft selesai.') + (result.logTail ? '\n\n--- GAME LOG TAIL ---\n' + result.logTail : '');
        toast(result.message || 'Proses Minecraft selesai.');
      } else {
        if (output) output.textContent = result.message || 'Launch Minecraft gagal.';
        toast(result.message || 'Launch Minecraft gagal.');
      }
      if (bridge()) updateState(JSON.parse(bridge().getInitialData()));
    } else if (event === 'serverTest') {
      const servers = (state.data && state.data.servers) || [];
      const item = servers.find(server => server.id === payload.id);
      if (item) item.status = payload.ok ? ('TCP online · ' + payload.latencyMs + ' ms') : 'TCP offline';
      renderServers();
      toast(payload.message || 'Pemeriksaan server selesai.');
    } else if (event === 'notice') {
      toast((payload && payload.message) || 'Terjadi masalah.');
    }
  }

  window.AxisApp = { onNativeEvent };

  document.addEventListener('click', (event) => {
    const target = event.target.closest('[data-action]');
    if (!target || target.disabled) return;
    const action = target.dataset.action;
    if (action === 'navigate') setPage(target.dataset.page);
    else if (action === 'bedrock-refresh') renderBedrockStatus();
    else if (action === 'bedrock-launch') {
      const result = parseResult(call('launchBedrock')) || {};
      toast(result.message || 'Minecraft Bedrock tidak dapat dibuka.');
    } else if (action === 'bedrock-import-addon' || action === 'bedrock-import-texture' || action === 'bedrock-import-world') {
      const category = action === 'bedrock-import-world' ? 'world' : (action === 'bedrock-import-texture' ? 'resource' : 'addon');
      call('requestBedrockImport', category);
    } else if (action === 'bedrock-shader-port') call('requestJavaShaderPort');
    else if (action === 'bedrock-install-quickpack') {
      const result = parseResult(call('installBedrockQuickActionsPack')) || {};
      toast(result.message || 'Quick Actions pack diproses.');
    } else if (action === 'bedrock-shader-template') {
      const result = parseResult(call('createBedrockShaderTemplate')) || {};
      const label = $('#bedrock-shader-status');
      if (label) label.textContent = result.message || 'Template dibuat.';
      toast(result.message || 'Template Bedrock dibuat.');
    } else if (action === 'bedrock-command') {
      const command = String(target.dataset.command || '').trim();
      if (!command) return;
      const result = parseResult(call('copyText', '/' + command));
      toast(result.message || 'Command disalin. Buka chat Minecraft, aktifkan behavior pack, lalu tempel command.');
    } else if (action === 'guest-login' || action === 'guest-register') {
      const username = $('#guest-username').value.trim();
      const password = $('#guest-password').value;
      if (!username || !password) { $('#guest-message').textContent = 'Isi username dan password terlebih dahulu.'; return; }
      const raw = action === 'guest-register' ? call('registerGuest', username, password) : call('loginGuest', username, password);
      const result = parseResult(raw);
      $('#guest-password').value = '';
      $('#guest-message').textContent = result.message || 'Tidak ada respons.';
      if (result.ok) {
        const api = bridge();
        if (api) updateState(JSON.parse(api.getInitialData()));
        $('#guest-message').textContent = '';
        toast(result.message || 'Guest profile aktif.');
      }
    } else if (action === 'guest-logout') {
      const result = parseResult(call('logoutGuest'));
      toast(result.message || 'Signed out.');
    } else if (action === 'microsoft-login') {
      const result = parseResult(call('startMicrosoftLogin'));
      toast(result.message || 'Microsoft sign-in started.');
    } else if (action === 'microsoft-logout') {
      const result = parseResult(call('logoutMicrosoft'));
      toast(result.message || 'Microsoft account signed out.');
    } else if (action === 'egl-surface-test') {
      const renderer = ($('#renderer-choice') && $('#renderer-choice').value) || 'mobileglues';
      call('openEglSurfaceTest', renderer);
    } else if (action === 'launch') {
      const result = parseResult(call('launchMinecraft'));
      const output = $('#game-launch-output');
      if (output && result.message) output.textContent = result.message;
      toast(result.message || 'Permintaan launch dikirim.');
    } else if (action === 'launch-join-game') {
      const address = target.dataset.serverAddress || '';
      if (!address) { toast('Alamat server dari invite tidak ditemukan.'); return; }
      const result = parseResult(call('launchMinecraftToServer', address));
      const output = $('#game-launch-output');
      if (output && result.message) output.textContent = result.message;
      toast(result.message || 'Permintaan launch + join dikirim.');
    } else if (action === 'stop-game') {
      const result = parseResult(call('stopMinecraft'));
      toast(result.message || 'Permintaan berhenti dikirim.');
    } else if (action === 'test-jvm') {
      const result = parseResult(call('testRuntimeHost', target.dataset.id));
      toast(result.message || 'Tes JVM dimulai.');
    } else if (action === 'refresh-versions') {
      toast('Mengambil manifest resmi Mojang...'); call('refreshVersions');
    } else if (action === 'create-instance') {
      const name = $('#instance-name').value;
      const version = $('#instance-version').value || state.latestRelease || '';
      const loader = $('#instance-loader').value;
      const result = parseResult(call('createInstance', name, version, loader));
      toast(result.message || 'Tidak ada respons.');
      if (result.ok) { $('#instance-name').value = ''; }
    } else if (action === 'select-instance') {
      const result = parseResult(call('selectInstance', target.dataset.id)); toast(result.message || 'Aksi selesai.');
    } else if (action === 'clone-instance') {
      const item = (state.data.instances || []).find(x => x.id === target.dataset.id);
      const next = window.prompt('Nama instance hasil duplikasi:', item ? item.name + ' Copy' : 'Instance Copy');
      if (next !== null) { const result = parseResult(call('cloneInstance', target.dataset.id, next)); toast(result.message || 'Clone instance diproses.'); }
    } else if (action === 'export-instance') {
      toast('Pilih lokasi penyimpanan backup ZIP...');
      call('requestInstanceExport', target.dataset.id);
    } else if (action === 'import-instance-backup') {
      toast('Pilih file backup .axisbackup.zip...');
      call('requestInstanceImport');
    } else if (action === 'save-instance-options') {
      const id = $('#instance-options-target').value;
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      const result = parseResult(call('saveInstanceLaunchOptions', id, $('#instance-min-ram').value, $('#instance-max-ram').value, $('#instance-jvm-args').value));
      toast(result.message || 'Profil launch disimpan.');
    } else if (action === 'save-instance-graphics-options') {
      const id = $('#instance-options-target').value;
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      const result = parseResult(call('saveInstanceGraphicsOptions', id, $('#instance-fps-limit').value, $('#instance-render-scale').value, $('#instance-vsync').value, $('#instance-auto-performance').checked));
      toast(result.message || 'Profil grafis disimpan.');
    } else if (action === 'rename-instance') {
      const item = (state.data.instances || []).find(x => x.id === target.dataset.id);
      const next = window.prompt('Nama instance baru:', item ? item.name : '');
      if (next !== null) { const result = parseResult(call('renameInstance', target.dataset.id, next)); toast(result.message || 'Aksi selesai.'); }
    } else if (action === 'delete-instance') {
      if (window.confirm('Hapus instance ini beserta file lokal di dalam folder instance?')) {
        const result = parseResult(call('deleteInstance', target.dataset.id)); toast(result.message || 'Aksi selesai.');
      }
    } else if (action === 'version-filter') {
      state.versionFilter = target.dataset.filter;
      $$('.filter-tab').forEach(el => el.classList.toggle('active', el.dataset.filter === state.versionFilter));
      renderVersions();
    } else if (action === 'select-version') {
      $('#instance-version').value = target.dataset.version;
      toast('Versi ' + target.dataset.version + ' dipilih untuk instance baru.');
      setPage('instances');
    } else if (action === 'prepare-install') {
      $('#game-version').value = target.dataset.version;
      setPage('java');
      toast('Pilih instance tujuan, lalu mulai instalasi file resmi.');
    } else if (action === 'import-runtime') {
      call('requestRuntimeImport');
    } else if (action === 'download-java21') {
      if (!window.confirm('Unduh runtime Java 21 Android ARM64 sekitar 27 MB dari distribusi OpenJDK Amethyst? SHA-256 akan diverifikasi sebelum diekstrak.')) return;
      if ($('#runtime-progress-fill')) $('#runtime-progress-fill').style.width = '0%';
      if ($('#runtime-progress-percent')) $('#runtime-progress-percent').textContent = '0%';
      if ($('#runtime-progress-label')) $('#runtime-progress-label').textContent = 'Menghubungkan ke distribusi OpenJDK...';
      call('downloadRecommendedJava21');
    } else if (action === 'import-lwjgl-native-bundle') {
      call('requestLwjglNativeBundleImport');
    } else if (action === 'install-game-files') {
      const instanceId = $('#game-instance').value;
      const version = $('#game-version').value.trim();
      if (!instanceId) { toast('Buat dan pilih instance terlebih dahulu.'); return; }
      if (!version) { toast('Masukkan ID versi Minecraft dari katalog, termasuk snapshot jika tersedia.'); return; }
      if (!window.confirm('Pemeriksaan awal akan mengambil manifest, metadata versi dan (hanya jika native/runtime/LWJGL lulus) asset index Mojang. Batas keras respons metadata gabungan 24 MiB. Belum mengunduh client JAR, libraries, atau asset objects. Lanjutkan pemeriksaan data kecil ini?')) return;
      if ($('#game-progress-fill')) $('#game-progress-fill').style.width = '0%';
      if ($('#game-progress-percent')) $('#game-progress-percent').textContent = '0%';
      if ($('#game-progress-label')) $('#game-progress-label').textContent = 'Memeriksa runtime, GLFW/EGL candidate, LWJGL dan estimasi data. Belum mengunduh file game...';
      call('estimateMinecraftInstall', instanceId, version);
    } else if (action === 'prepare-library') {
      const id = $('#library-instance').value;
      const source = $('#library-source').value;
      const override = $('#library-version').value.trim();
      if (!id) { toast('Buat instance terlebih dahulu.'); return; }
      $('#library-status').textContent = 'Memeriksa metadata sumber...';
      call('prepareLibrary', id, source, override);
    } else if (action === 'import-curseforge') {
      const id = $('#library-instance').value;
      if (!id) { toast('Pilih instance tujuan terlebih dahulu.'); return; }
      call('requestCurseForgeImport', id);
    } else if (action === 'import-optifine') {
      const id = $('#library-instance').value;
      if (!id) { toast('Pilih instance tujuan terlebih dahulu.'); return; }
      call('requestOptiFineImport', id);
    } else if (action === 'save-renderer') {
      const id = $('#renderer-instance').value;
      const choice = $('#renderer-choice').value;
      if (!id) { toast('Buat instance terlebih dahulu.'); return; }
      const result = parseResult(call('setRendererPreference', id, choice));
      $('#renderer-choice-status').textContent = result.message || 'Preference disimpan.';
      toast(result.message || 'Preference disimpan.');
    } else if (action === 'start-lan-invite') {
      const port = $('#invite-game-port').value.trim();
      if (!port || Number(port) < 1 || Number(port) > 65535) { toast('Masukkan port server Minecraft yang aktif.'); return; }
      $('#lan-invite-status').dataset.result = '';
      $('#lan-invite-status').textContent = 'Memeriksa server lokal dan mengaktifkan UDP discovery...';
      call('startLanInviteHost', port);
    } else if (action === 'join-lan-invite') {
      const code = $('#lan-invite-code').value.trim();
      if (!code) { toast('Masukkan kode LAN terlebih dahulu.'); return; }
      $('#lan-invite-status').dataset.result = '';
      $('#lan-invite-status').textContent = 'Mencari host melalui broadcast LAN...';
      call('joinLanInvite', code);
    } else if (action === 'save-invite-relay') {
      const relay = $('#invite-relay-url').value.trim();
      const result = parseResult(call('setInviteRelayUrl', relay));
      $('#online-invite-status').dataset.result = '';
      $('#online-invite-status').textContent = result.message || 'Alamat relay diproses.';
      toast(result.message || 'Relay disimpan.');
    } else if (action === 'start-online-invite') {
      const port = $('#online-invite-port').value.trim();
      if (!port || Number(port) < 1 || Number(port) > 65535) { toast('Masukkan port server Minecraft yang aktif.'); return; }
      $('#online-invite-status').dataset.result = '';
      $('#online-invite-status').textContent = 'Membuat room online dan menghubungkan host ke WSS relay...';
      call('startOnlineInviteHost', port);
    } else if (action === 'join-online-invite') {
      const code = $('#online-invite-code').value.trim();
      const username = $('#online-invite-user').value.trim() || ((state.data && state.data.guestUsername) || 'GuestPlayer');
      if (!code) { toast('Masukkan kode online terlebih dahulu.'); return; }
      if (!/^[A-Za-z0-9_]{3,16}$/.test(username)) { toast('Username harus 3–16 huruf, angka, atau underscore.'); return; }
      $('#online-invite-status').dataset.result = '';
      $('#online-invite-status').textContent = 'Memvalidasi kode dan membuka proxy TCP lokal...';
      call('joinOnlineInvite', code, username);
    } else if (action === 'stop-invite-session') {
      $('#lan-invite-status').dataset.result = '';
      $('#online-invite-status').dataset.result = '';
      call('stopInviteSession');
    } else if (action === 'copy-invite') {
      call('copyText', target.dataset.copyValue || '');
      toast('Kode undangan disalin.');
    } else if (action === 'add-server') {
      const result = parseResult(call('addServer', $('#server-name').value, $('#server-host').value, $('#server-port').value));
      toast(result.message || 'Server diproses.');
      if (result.ok) { $('#server-name').value = ''; $('#server-host').value = ''; }
    } else if (action === 'test-server') {
      toast('Memeriksa koneksi TCP...');
      call('testServerConnection', target.dataset.id);
    } else if (action === 'remove-server') {
      const result = parseResult(call('removeServer', target.dataset.id));
      toast(result.message || 'Bookmark dihapus.');
    } else if (action === 'search-krypton') {
      const id = $('#mod-instance').value;
      const instance = (state.data.instances || []).find(x => x.id === id);
      if (!instance) { toast('Buat instance terlebih dahulu.'); return; }
      if ((instance.loader || 'vanilla').toLowerCase() !== 'fabric') {
        toast('Krypton membutuhkan instance Fabric. Buat instance Fabric dan siapkan loader-nya terlebih dahulu.');
        return;
      }
      $('#mod-query').value = 'Krypton';
      $('#mod-loader').value = 'fabric';
      setPage('mods');
      $('#mod-results').innerHTML = '<div class="empty-state wide-empty"><b>Searching Krypton...</b><p>Memeriksa rilis Fabric yang kompatibel.</p></div>';
      call('searchMods', 'Krypton', instance.version, 'fabric');
    } else if (action === 'search-mods') {
      const query = $('#mod-query').value.trim();
      const id = $('#mod-instance').value;
      const instance = (state.data.instances || []).find(x => x.id === id);
      const loader = $('#mod-loader').value;
      if (!query) { toast('Masukkan nama mod terlebih dahulu.'); return; }
      if (!instance) { toast('Buat instance lokal terlebih dahulu.'); return; }
      $('#mod-results').innerHTML = '<div class="empty-state wide-empty"><b>Searching Modrinth...</b><p>Mencari proyek dan versi yang sesuai.</p></div>';
      call('searchMods', query, instance.version, loader);
    } else if (action === 'install-mod') {
      const id = $('#mod-instance').value;
      if (!id || !target.dataset.version) { toast('Instance atau versi mod tidak valid.'); return; }
      if (!window.confirm('Mod dan dependency yang diperlukan akan diunduh ke folder mods/. File JAR pihak ketiga dapat menjalankan kode saat Minecraft dibuka. Lanjutkan hanya untuk proyek tepercaya.')) return;
      toast('Menyiapkan mod dan dependency, lalu memverifikasi checksum...');
      call('installMod', target.dataset.version, id);
    } else if (action === 'import-mod-package') {
      const id = $('#mod-instance').value;
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      if (!window.confirm('Import file JAR atau ZIP berisi JAR ke folder mods/. Hanya file dari sumber tepercaya yang sebaiknya dipasang.')) return;
      call('requestModPackageImport', id);
    } else if (action === 'import-resource-pack') {
      const id = $('#mod-instance').value;
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      call('requestResourcePackImport', id);
    } else if (action === 'import-mrpack') {
      const id = $('#mod-instance').value;
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      if (!window.confirm('Import Modrinth .mrpack. Versi Minecraft dan loader harus cocok; seluruh file client akan diverifikasi sebelum dipasang.')) return;
      call('requestMrpackImport', id);
    } else if (action === 'search-shaders') {
      const id = $('#shader-instance').value;
      const query = $('#shader-query').value.trim();
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      $('#shader-results').innerHTML = '<div class="empty-state wide-empty"><b>Searching shaderpacks...</b><p>Memeriksa rilis dan versi game.</p></div>';
      call('searchShaders', query, id);
    } else if (action === 'import-shader-pack') {
      const id = $('#shader-instance').value;
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      call('requestShaderPackImport', id);
    } else if (action === 'install-shader') {
      const id = $('#shader-instance').value;
      if (!id || !target.dataset.version) { toast('Shader atau instance tidak valid.'); return; }
      if (!window.confirm('Unduh shaderpack dan periksa checksum sebelum menyimpan ke shaderpacks/?')) return;
      call('installShader', target.dataset.version, id);
    } else if (action === 'scan-world') {
      scanSelectedWorld();
    } else if (action === 'use-world-coordinate') {
      const x = Number(target.dataset.x || 0), y = Number(target.dataset.y || 0), z = Number(target.dataset.z || 0);
      const dimension = target.dataset.dimension || 'minecraft:overworld';
      $('#world-tp-x').value = String(x); $('#world-tp-y').value = String(y); $('#world-tp-z').value = String(z);
      $('#world-tp-dimension').value = dimension;
      $('#world-base-x').value = String(x); $('#world-base-y').value = String(y); $('#world-base-z').value = String(z);
      $('#world-base-dimension').value = dimension;
      copyNativeText([x, y, z].join(', '));
    } else if (action === 'copy-teleport-command') {
      const command = selectedTeleportCommand();
      if (!command) { toast('Masukkan koordinat yang valid terlebih dahulu.'); return; }
      copyNativeText(command);
      $('#world-teleport-status').textContent = 'Command disalin. Di single-player, cheats harus aktif; di server, akun harus memiliki izin command.';
    } else if (action === 'send-teleport-command') {
      const command = selectedTeleportCommand();
      if (!command) { toast('Masukkan koordinat yang valid terlebih dahulu.'); return; }
      const result = parseResult(call('dispatchGameInput', 'command', command, 0, 0, 0, 0));
      $('#world-teleport-status').textContent = (result && result.ok)
        ? 'Command diteruskan ke game host. Minecraft/server tetap memeriksa permission.'
        : 'Belum terkirim: runtime Minecraft AXIS belum terhubung. Salin command lalu gunakan di chat game saat runtime tersedia.';
      toast((result && result.message) || $('#world-teleport-status').textContent);
    } else if (action === 'save-world-base') {
      if (!state.world.instanceId || !state.world.selectedWorld) { toast('Pilih world terlebih dahulu.'); return; }
      const result = parseResult(call('saveWorldBase', state.world.instanceId, state.world.selectedWorld,
        $('#world-base-name').value, $('#world-base-x').value, $('#world-base-y').value, $('#world-base-z').value, $('#world-base-dimension').value));
      toast(result.message || 'Base tidak berhasil disimpan.');
      if (result.ok && state.world.index) { state.world.index.bases = result.bases || []; $('#world-base-name').value = ''; renderWorldIndex(); }
    } else if (action === 'delete-world-base') {
      if (!window.confirm('Hapus waypoint base ini? File world dan chunk tidak berubah.')) return;
      const result = parseResult(call('deleteWorldBase', state.world.instanceId, state.world.selectedWorld, target.dataset.id));
      toast(result.message || 'Base tidak berhasil dihapus.');
      if (result.ok && state.world.index) { state.world.index.bases = result.bases || []; renderWorldIndex(); }
    } else if (action === 'toggle-control-edit') {
      state.controls.editing = !state.controls.editing;
      renderControlEditor();
      toast(state.controls.editing ? 'Mode edit aktif. Geser tombol pada preview.' : 'Mode preview aktif.');
    } else if (action === 'reset-controls') {
      if (!window.confirm('Kembalikan layout tombol instance ini ke pengaturan bawaan?')) return;
      state.controls.layout = cloneControlLayout(DEFAULT_CONTROL_LAYOUT);
      state.controls.selectedId = '';
      state.controls.toggled.clear();
      persistControlLayout(); renderControlEditor();
      toast('Layout kontrol dikembalikan ke default.');
    } else if (action === 'save-controls') {
      toast(persistControlLayout() ? 'Layout kontrol tersimpan pada instance ini.' : 'Layout belum berhasil disimpan.');
    } else if (action === 'add-custom-control') {
      addCustomControl();
    } else if (action === 'delete-selected-control') {
      const selected = selectedControl();
      if (!selected) return;
      state.controls.layout.buttons = state.controls.layout.buttons.filter(button => button.id !== selected.id);
      state.controls.selectedId = '';
      state.controls.toggled.delete(selected.id);
      persistControlLayout(); renderControlEditor();
      toast('Tombol dihapus.');
    } else if (action === 'add-control-step') {
      addControlStep();
    } else if (action === 'remove-control-step') {
      const selected = selectedControl();
      const stepIndex = Number(target.dataset.stepIndex);
      if (selected && Number.isInteger(stepIndex)) {
        selected.steps.splice(stepIndex, 1);
        persistControlLayout(); renderControlEditor();
      }
    } else if (action === 'export-controls') {
      exportControlLayout();
    } else if (action === 'import-controls-local') {
      $('#control-local-import').click();
    } else if (action === 'mouse-click-left' || action === 'mouse-click-right') {
      const button = action.endsWith('left') ? 'LEFT' : 'RIGHT';
      emitControlInput('mouseDown', { button }); emitControlInput('mouseUp', { button });
    } else if (action === 'mouse-scroll') {
      emitControlInput('mouseScroll', { deltaY: -120 });
    } else if (action === 'import-control-layout') {
      const id = $('#control-instance').value;
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      call('requestControlLayoutImport', id);
    } else if (action === 'remove-asset') {
      const id = selectedAssetInstance();
      if (!id) { toast('Pilih instance terlebih dahulu.'); return; }
      if (!window.confirm('Hapus file ' + target.dataset.name + ' dari instance?')) return;
      const result = parseResult(call('removeInstanceAsset', id, target.dataset.type, target.dataset.name));
      toast(result.message || 'File dihapus.');
    } else if (action === 'import-skin') {
      call('requestSkinImport');
    } else if (action === 'select-skin') {
      state.skin.selectedName = target.dataset.name || '';
      renderSkins();
    } else if (action === 'skin-model') {
      state.skin.model = target.dataset.model === 'slim' ? 'slim' : 'classic';
      renderSkins();
    } else if (action === 'skin-rotate') {
      const direction = target.dataset.direction;
      state.skin.yaw = direction === 'reset' ? -22 : (state.skin.yaw + (direction === 'left' ? -30 : 30)) % 360;
      renderSkins();
    } else if (action === 'set-preset') {
      const result = parseResult(call('setPerformancePreset', target.dataset.preset));
      toast(result.message || 'Preset diperbarui.');
    } else if (action === 'save-profile') {
      const result = parseResult(call('setProfileName', $('#profile-name-input').value));
      toast(result.message || 'Profil diperbarui.');
    } else if (action === 'clear-cache') {
      if (window.confirm('Bersihkan cache launcher? Instance dan skin tidak akan dihapus.')) {
        const result = parseResult(call('clearCache')); toast(result.message || 'Cache dibersihkan.');
      }
    } else if (action === 'copy-diagnostics') {
      const result = call('copyDiagnostics'); toast(result || 'Diagnostik disalin.');
    }
  });

  if ($('#world-instance')) $('#world-instance').addEventListener('change', event => {
    state.world.instanceId = event.target.value;
    state.world.selectedWorld = ''; state.world.index = null;
    loadWorldList();
  });
  if ($('#world-select')) $('#world-select').addEventListener('change', event => {
    state.world.selectedWorld = event.target.value;
    scanSelectedWorld();
  });
  if ($('#world-search')) $('#world-search').addEventListener('input', renderWorldResults);
  if ($('#world-kind-filter')) $('#world-kind-filter').addEventListener('change', renderWorldResults);
  if ($('#world-base-search')) $('#world-base-search').addEventListener('input', renderWorldBaseList);
  $('#version-filter').addEventListener('input', renderVersions);
  if ($('#instance-options-target')) $('#instance-options-target').addEventListener('change', renderInstanceLaunchOptions);
  if ($('#control-selected-label')) $('#control-selected-label').addEventListener('change', event => updateSelectedControl('label', event.target.value));
  if ($('#control-selected-key')) $('#control-selected-key').addEventListener('change', event => updateSelectedControl('key', event.target.value));
  if ($('#control-selected-mode')) $('#control-selected-mode').addEventListener('change', event => updateSelectedControl('mode', event.target.value));
  if ($('#control-selected-size')) $('#control-selected-size').addEventListener('input', event => updateSelectedControl('size', event.target.value));
  if ($('#control-mouse-enabled')) $('#control-mouse-enabled').addEventListener('change', event => {
    state.controls.layout.mouseEnabled = !!event.target.checked;
    state.controls.mouse.enabled = !!event.target.checked;
    persistControlLayout(); renderControlEditor();
  });
  if ($('#control-step-type')) $('#control-step-type').addEventListener('change', event => {
    $('#control-step-value').value = event.target.value === 'wait' ? '120' : (event.target.value === 'mouse' ? 'LEFT' : 'SHIFT');
  });
  if ($('#control-local-import')) $('#control-local-import').addEventListener('change', event => {
    importControlJsonFile(event.target.files && event.target.files[0]); event.target.value = '';
  });
  ['#mod-instance', '#shader-instance', '#control-instance'].forEach(selector => {
    const select = $(selector);
    if (select) select.addEventListener('change', () => {
      loadInstanceAssets(select.value);
      if (selector === '#control-instance') loadControlLayout(select.value);
      if (selector === '#mod-instance') {
        const item = (state.data.instances || []).find(x => x.id === select.value);
        if (item && item.loader && item.loader !== 'vanilla') $('#mod-loader').value = item.loader;
      }
    });
  });
  if ($('#shader-optimize-toggle')) {
    $('#shader-optimize-toggle').addEventListener('change', () => {
      const id = $('#shader-instance').value;
      if (!id) { $('#shader-optimize-toggle').checked = false; toast('Pilih instance terlebih dahulu.'); return; }
      const result = parseResult(call('setShaderOptimization', id, $('#shader-optimize-toggle').checked));
      if (!result || !result.ok) $('#shader-optimize-toggle').checked = !$('#shader-optimize-toggle').checked;
      toast(result.message || 'Shader options profile diperbarui.');
      loadInstanceAssets(id);
    });
  }

  function init() {
    const api = bridge();
    if (!api) { toast('Mode preview: buka aplikasi melalui APK Android untuk mengaktifkan fungsi native.'); return; }
    try {
      state.data = JSON.parse(api.getInitialData());
      state.versions = state.data.versions || [];
      updateState(state.data);
      renderVersions(); renderModResults();
      if (!state.versions.length && state.data.guestLoggedIn) call('refreshVersions');
    } catch (e) {
      toast('Gagal membaca data launcher: ' + (e && e.message ? e.message : 'unknown'));
    }
  }
  initControlPointerEvents();
  init();
})();
