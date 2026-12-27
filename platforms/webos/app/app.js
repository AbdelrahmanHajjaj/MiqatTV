(function (window, document) {
  'use strict';
  var A = window.Miqat, D = window.MiqatData;
  var homeNavigation = window['tv.miqat:core'].tv.miqat.core.HomeNavigation;
  var allAppsNavigation = window['tv.miqat:core'].tv.miqat.core.AllAppsNavigation;
  var favouriteRules = window['tv.miqat:core'].tv.miqat.core.FavouriteRules;
  var uiContract = window['tv.miqat:core'].tv.miqat.core.UiContract;
  var qiblaRules = window['tv.miqat:core'].tv.miqat.core.QiblaRules;
  var displayText = window['tv.miqat:core'].tv.miqat.core.DisplayText;
  var adhanScreenControl = uiContract.bind('reminders.screen', 'action');
  var offsetsControl = uiContract.bind('prayer.offsets', 'action');
  var facingControl = uiContract.bind('prayer.facing', 'number');
  var AppearanceDraft = window['tv.miqat:core'].tv.miqat.core.AppearanceDraft;
  var backgroundRules = window['tv.miqat:core'].tv.miqat.core.PhoneBackground;
  var appearanceCarousel = window['tv.miqat:core'].tv.miqat.core.AppearanceCarousel;
  var appearanceRotation = window['tv.miqat:core'].tv.miqat.core.AppearanceRotation;
  var appearanceLighting = window['tv.miqat:core'].tv.miqat.core.AppearanceLighting;
  var appFocusLighting = window['tv.miqat:core'].tv.miqat.core.AppFocusLighting;
  var themePalette = window['tv.miqat:core'].tv.miqat.core.ThemePalette;
  var appearanceDraft = null, appearanceAdvanced = false;
  var appearanceFocus = '', paletteDraft = null, light = false, paintedKey = '';
  var paletteKinds = {
    accent: {label: 'paletteAccent', names: 'accentNames', role: 'gold-400', choices: themePalette.accentChoices(), change: 'withAccent', byHue: 'accentOf'},
    page: {label: 'palettePage', names: 'pageNames', role: 'lapis-700', choices: themePalette.pageChoices(), change: 'withPage', byHue: 'pageOf'}
  };
  var themeStyle = window.MiqatThemeStyle, themeTemplate = window.MiqatThemeTemplate;
  var homeRotation = null;
  var rotationChoices = appearanceRotation.choices(D.themes, D.backgrounds);
  var prayerRules = window['tv.miqat:core'].tv.miqat.core.PrayerRules;
  var tv = typeof window.PalmServiceBridge !== 'undefined';
  // TVs up to webOS 3 start with a still sky: their engine is either pre-Chrome WebKit or Chrome 38.
  var engine = /Chrome\/(\d+)/.exec(window.navigator ? window.navigator.userAgent : ''), olderTv = tv && (!engine || Number(engine[1]) < 53);
  var prefs = A.prefs(), startup = false, loaded = false, busy = false;
  var systemFormats = {language: displayText.language('system', ''), clock: displayText.clock('system', '', ''), fallback: true};
  var systemFormatBridge = null, systemFormatTimer = null, pendingSystemFormats = null;
  var splashStarted = Date.now(), splashPending = true;
  var pointerDown = false, sidebarKey = 0;
  var settingsConflict = false;
  var companionBridge = null, companionSession = '', companionUi = '', companionTimer = null;
  var companion = {supported: null, starting: false, phones: [], open: false}, pairingMessage = '';
  var pairingSequence = 0, pairingAttempt = 0;
  var lastRemoteRequest = '', pairingSvgKey = '', pairingSvg = '', pairingRenderKey = '';
  var input = null, inputs = [], view = 'input', picker = null, page = 0, inputStarted = false;
  var bridges = [], instance = String(Date.now()), cachedDay = null, cacheKey = '', noticeTimer;
  var lastError = null;
  var section = 'prayer', testPrayer = 0, dockTimer, overlayTimer, audioTimer, mediaTimer, media = null;
  var roomDraft = null;
  var pendingLaunch = null, seenLaunch = null, radioBeforeCall = false, audioSerial = 0, volumeSerial = 0, country = null, dayViewMinute = -1, previewTestTimer;
  var returnContext = null, voicePreview = null, coldAlert = false;
  var settingsParent = 'home', dayParent = 'home';
  var homeNodes = [], homeAppCount = 0, lastHomeApp = homeNavigation.FIRST_APP;
  var appNodes = [], favouriteMenu = null, pressedApp = null, appHoldTimer = null;
  var pickerControl = null;
  var onlineId = null, onlineSerial = 0, onlineData = null, onlineError = false;
  var appearanceKeys = A.appearanceKeys;
  var sections = ['prayer', 'reminders', 'radio', 'appearance', 'display', 'network', 'device', 'tests'];
  var sectionGroups = ['appearance', 'network'];
  var SYSTEM_FORMAT_TIMEOUT_MS = 6000, APP_HOLD_MS = 600;
  var aboutScroll = 0, aboutText = 'changelog', aboutUpdate = null;
  var firstSettingsRow = '[class~=settings-rows] button:not(:disabled):not([tabindex="-1"])';
  function sectionName(id) { return {
    prayer: t('الصلاة والقبلة', 'Prayer & Qibla'), reminders: t('الأذان والتنبيهات', 'Adhan & reminders'),
    radio: t('إذاعة القرآن', 'Quran radio'), display: t('العرض والتحكم', 'Display & controls'),
    appearance: t('الرئيسية والمظهر', 'Home & appearance'), network: t('الشبكة', 'Network'), device: t('التلفاز والتشغيل', 'TV & startup'),
    tests: t('اختبار التنبيهات', 'Test alerts')
  }[id]; }
  function language() { return displayText.language(prefs.lang, systemFormats.language); }
  function clock(time) { return A.clock(time, prefs, systemFormats); }
  function t(ar, en) { return language() === 'ar' ? ar : en; }
  function s(key) { return D.strings[key][language()]; }
  function f(key) { return D.formatText[language()][key]; }
  function escape(value) { return String(value).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;'); }
  function digits(value) { return prefs.digits === 'eastern' || prefs.digits === 'auto' && language() === 'ar' ? String(value).replace(/[0-9]/g, function (n) { return '٠١٢٣٤٥٦٧٨٩'.charAt(Number(n)); }) : String(value); }
  function button(action, label, value, className, accessibleLabel, control, choiceValues, checked, expanded) {
    var binding = control && control.id && {id: control.id, kind: control.kind, values: choiceValues};
    return '<button data-action="' + action + '" data-value="' + escape(value === undefined ? '' : value) + '" class="' + (className || '') + '"' +
      (binding ? ' data-ui="' + binding.id + '" data-ui-kind="' + binding.kind + '"' : '') +
      (binding && binding.values ? ' data-ui-values="' + escape(JSON.stringify(binding.values)) + '"' : '') +
      (control && control.parent ? ' data-ui-parent="' + control.parent + '"' : '') +
      (typeof checked === 'boolean' ? ' role="switch" aria-checked="' + checked + '"' : '') +
      (typeof expanded === 'boolean' ? ' aria-expanded="' + expanded + '"' : '') +
      (accessibleLabel ? ' aria-label="' + escape(accessibleLabel) + '" title="' + escape(accessibleLabel) + '"' : '') + '>' + label + '</button>';
  }
  function icon(name) {
    var shape = name === 'home' ? '<path d="M3 11l9-8 9 8M5 9v12h5v-7h4v7h5V9"/>' : name === 'minus' ? '<path d="M5 12h14"/>' : D.icons[name] || '<circle cx="12" cy="12" r="9"/><path d="M12 6v6l4 2"/>';
    return '<svg viewBox="0 0 24 24" width="36" height="36" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + shape + '</svg>';
  }
  function dockActions() {
    return '<div class="dock-actions">' + button('home', icon('home'), '', 'icon-button', t('الرئيسية', 'Home')) +
      button('inputs', icon('input'), '', 'icon-button', t('المداخل', 'Inputs')) +
      button('settings', icon('gear'), '', 'icon-button', t('الإعدادات', 'Settings')) +
      button('input', icon('minus'), '', 'icon-button', t('إخفاء الشريط', 'Hide prayer bar')) + '</div>';
  }
  function homeControls() {
    return '<nav class="home-quick courtyard" aria-label="' + t('الوصول السريع', 'Quick access') + '">' + [
      ['prayer-day', 'compass', t('اليوم والقبلة', 'Today & Qibla')],
      ['inputs', 'input', t('المداخل', 'Inputs')],
      ['radio', 'radio', t('إذاعة القرآن', 'Quran radio')],
      ['tv-settings', 'wifi', t('إعدادات تلفاز LG والشبكة', 'LG TV & network settings')],
      ['settings', 'gear', t('الإعدادات', 'Settings')]
    ].map(function (item) { return button(item[0], icon(item[1]) + '<span class="quick-caption">' + (prefs.quickLabels && item[0] === 'tv-settings' ? f('networkLabel') : item[2]) + '</span>', '', 'quick-button', item[2]); }).join('') + '</nav>';
  }
  function appTile(item) {
    var favourite = prefs.favourites.indexOf(item.id) >= 0;
    var name = item[language()];
    return button('native-app', icon(item.icon) + '<span>' + escape(name) + '</span>', item.id,
      'app-tile' + (favourite ? ' favourite' : ''), favourite ? name + ' · ' + s('favourite') : '');
  }
  function favouriteLayout(p) {
    var classic = p.favouriteRows === 'classic', count = p.favourites.length;
    return {count: favouriteRules.visibleCount(count, classic), columns: favouriteRules.columns(count, classic)};
  }
  function appFocus(id) { return '[data-action="native-app"][data-value=' + JSON.stringify(id) + ']'; }
  function favouriteMarkup() {
    var app = favouriteMenu.app, name = A.app(app)[language()];
    var content;
    if (favouriteMenu.replacing) {
      content = prefs.favourites.map(function (id, index) {
        return button('favourites-slot', escape(s('putInPlaceOf').replace('{app}', A.app(id)[language()])), index, 'item');
      }).join('') + favouriteButton('favourites.cancel');
    } else {
      content = favouriteRules.actions(prefs.favourites, app).map(favouriteButton).join('');
    }
    return '<section class="page favourites-page">' + header(escape(favouriteMenu.replacing ? s('replaceFavourite') : name)) +
      '<div class="picker favourites-options">' + (favouriteMenu.replacing ? '<h2>' + escape(name) + '</h2>' : '') +
      content + '</div></section>';
  }
  function favouriteButton(id) {
    var control = uiContract.bind(id, 'action');
    return button(id, escape(controlLabel(control)), '', 'item', '', control);
  }
  function activateFavourite(action, value) {
    var app = favouriteMenu.app;
    if (action === 'favourites.cancel') {
      if (favouriteMenu.replacing) { favouriteMenu.replacing = false; render('favourites.replace'); }
      else { favouriteMenu = null; show('apps', appFocus(app)); }
      return;
    }
    if (action === 'favourites.replace') {
      favouriteMenu.replacing = true; render('favourites-slot'); return;
    }
    if (settingsConflict) { favouriteMenu = null; show('settings', 'reload-settings'); return; }
    var next = A.prefs(prefs);
    var slot = action === 'favourites-slot' ? Number(value) : -1;
    next.favourites = favouriteRules.edit(next.favourites, app, slot < 0 ? action : 'favourites.replace', slot);
    savePrefs(next, appFocus(app), 'apps', function () { favouriteMenu = null; });
  }
  function cancelAppHold() {
    clearTimeout(appHoldTimer);
    appHoldTimer = pressedApp = null;
  }
  function preview(method, data) {
    if (method === 'onlinePrayer') { return {returnValue: data.action === 'cancel'}; }
    if (method === 'checkUpdates') { return {returnValue: false}; }
    if (method === 'audioVolume') { return {returnValue: true, mode: 'element'}; }
    var state;
    try { state = JSON.parse(localStorage.getItem('miqat-webos-preview') || '{}'); } catch (error) { console.warn('Preview state unreadable'); state = {}; }
    if (method === 'savePrefs') {
      var merged = A.mergePrefs(state.prefs, data.expected, data.prefs);
      if (merged.conflicts.length) { return {returnValue: false, conflicts: merged.conflicts, prefs: merged.prefs}; }
      state.prefs = merged.prefs;
    }
    if (method === 'setStartup') { state.startup = {enabled: data.enabled}; }
    if (method === 'selectInput') { state.input = data.id; }
    if (method === 'testAlert') {
      clearTimeout(previewTestTimer);
      previewTestTimer = setTimeout(function () { startAlert({mode: data.mode, prayer: data.prayer, test: true}); }, 30000);
      return {returnValue: true, due: Date.now() + 30000};
    }
    if (method === 'cancelTest') { clearTimeout(previewTestTimer); }
    if (method !== 'report') { localStorage.setItem('miqat-webos-preview', JSON.stringify(state)); }
    return {returnValue: true, state: state, prefs: state.prefs, enabled: state.startup && state.startup.enabled,
      current: A.input(state.input || 'HDMI_1'), inputs: [A.input('HDMI_1'), A.input('HDMI_2'), A.input('HDMI_3'), A.input('DTV')]};
  }
  function request(method, data, callback) {
    callback = callback || function () {};
    if (!tv) {
      try { callback(preview(method, data)); } catch (error) { console.warn('Preview request failed', error && error.message); callback({returnValue: false, errorText: error && error.message}); }
      return;
    }
    var bridge = new PalmServiceBridge(), done = false;
    bridges.push(bridge);
    var timeout = setTimeout(function () { finish({returnValue: false, errorText: 'Service response timed out'}); }, method === 'audioVolume' ? 30000 : 16000);
    function finish(reply) {
      if (done) { return; } done = true; clearTimeout(timeout);
      var index = bridges.indexOf(bridge); if (index >= 0) { bridges.splice(index, 1); }
      callback(reply);
    }
    bridge.onservicecallback = function (raw) {
      var reply;
      try { reply = JSON.parse(raw); } catch (error) { console.warn('Service response unreadable'); reply = {returnValue: false, errorText: 'Invalid service response'}; }
      finish(reply || {returnValue: false});
    };
    try { bridge.call('luna://tv.miqat.webos.service/' + method, JSON.stringify(data)); }
    catch (error) { console.warn('Service call failed', error && error.message); finish({returnValue: false, errorText: error && error.message}); }
  }
  function localeTag(value) {
    return typeof value === 'string' && /^[a-z]{2,8}(?:[-_][a-z0-9]{1,8}){0,6}$/i.test(value) ? value.replace(/_/g, '-') : '';
  }
  function localeClock(locale) {
    var intl = window.Intl;
    if (!locale || !intl || typeof intl.DateTimeFormat !== 'function') { return ''; }
    try {
      if (typeof intl.DateTimeFormat.supportedLocalesOf === 'function' && !intl.DateTimeFormat.supportedLocalesOf([locale]).length) { return ''; }
      var options = new intl.DateTimeFormat(locale, {hour: 'numeric'}).resolvedOptions();
      if (typeof options.hour12 === 'boolean') { return options.hour12 ? '12' : '24'; }
      return options.hourCycle === 'h23' || options.hourCycle === 'h24' ? '24' :
        options.hourCycle === 'h11' || options.hourCycle === 'h12' ? '12' : '';
    } catch (error) { console.warn('TV clock locale unavailable', error && error.message); return ''; }
  }
  function stopSystemFormats() {
    var bridge = systemFormatBridge;
    systemFormatBridge = null;
    clearTimeout(systemFormatTimer);
    pendingSystemFormats = null;
    if (bridge) {
      try { bridge.cancel(); } catch (error) { console.warn('TV settings cancellation failed', error && error.message); }
    }
  }
  function refreshSystemFormats() {
    if (!loaded || systemFormatBridge || document.hidden || document.webkitHidden) { return; }
    function apply(reply) {
      var info = reply.returnValue && reply.settings && reply.settings.localeInfo || {};
      var locales = info.locales || {};
      var tvLocale = localeTag(locales.UI) || localeTag(locales.TV);
      var browserLocale = localeTag(window.navigator && window.navigator.language);
      var nativeClock = info.clock === '12' || info.clock === '24' ? info.clock : '';
      var convention = nativeClock ? '' : localeClock(localeTag(locales.FMT) || tvLocale) || localeClock(browserLocale);
      var result = {language: displayText.language('system', tvLocale || browserLocale), clock: displayText.clock('system', nativeClock, convention),
        fallback: !nativeClock && !convention};
      pendingSystemFormats = result.language === systemFormats.language && result.clock === systemFormats.clock &&
        result.fallback === systemFormats.fallback ? null : result;
      repaintForSystemFormats();
    }
    if (!tv) { apply({}); return; }
    var bridge = new PalmServiceBridge();
    systemFormatBridge = bridge;
    systemFormatTimer = setTimeout(function () {
      if (systemFormatBridge === bridge && !document.hidden && !document.webkitHidden) { apply({}); }
    }, SYSTEM_FORMAT_TIMEOUT_MS);
    bridge.onservicecallback = function (raw) {
      if (systemFormatBridge !== bridge || document.hidden || document.webkitHidden) { return; }
      clearTimeout(systemFormatTimer);
      var reply;
      try { reply = JSON.parse(raw); } catch (error) { console.warn('TV settings response unreadable', error && error.message); }
      if (!reply || !reply.returnValue || reply.subscribed === false) { stopSystemFormats(); }
      apply(reply || {});
    };
    try { bridge.call('luna://com.webos.settingsservice/getSystemSettings', JSON.stringify({keys: ['localeInfo'], subscribe: true})); }
    catch (error) { console.warn('TV settings subscription failed', error && error.message); stopSystemFormats(); apply({}); }
  }
  function applyPendingSystemFormats() {
    if (!pendingSystemFormats || busy || overlay.firstChild || document.hidden || document.webkitHidden) { return false; }
    systemFormats = pendingSystemFormats;
    pendingSystemFormats = null;
    return true;
  }
  function repaintForSystemFormats() {
    var previous = systemFormats;
    if (!applyPendingSystemFormats()) { return false; }
    var redraw = prefs.lang === 'system' && previous.language !== systemFormats.language ||
      prefs.clock === 'system' && previous.clock !== systemFormats.clock ||
      view === 'settings' && section === 'display' && previous.fallback !== systemFormats.fallback;
    if (!redraw || view === 'input') { report(); return false; }
    render(focusRestoreSelector());
    return true;
  }
  function report(name) {
    if (!name && (document.hidden || document.webkitHidden)) { return; }
    companionUiState();
    request('report', {view: document.hidden || document.webkitHidden ? 'hidden' : name || view,
      instance: instance, input: input ? input.id : null, error: lastError,
      systemFormats: {language: systemFormats.language, clock: systemFormats.clock}});
  }
  function tvEditing() { return !!(busy || appearanceDraft || view === 'picker' || view === 'room-bearing' || view === 'favourites' || media || overlay.firstChild || settingsConflict); }
  function companionUiState() {
    if (!companionSession || !companionBridge || companion.supported !== true) { return; }
    var value = {session: companionSession, editing: tvEditing(), pairingPage: view === 'pairing'};
    var signature = JSON.stringify(value); if (signature === companionUi) { return; } companionUi = signature;
    request('companionUi', value, function (reply) { if (!reply.returnValue) { companionUi = ''; } });
  }
  function stopCompanion() {
    var bridge = companionBridge, session = companionSession;
    endPairingAttempt();
    companionBridge = null; companionSession = ''; companionUi = ''; pairingSvgKey = ''; pairingSvg = ''; clearTimeout(companionTimer);
    companion = {supported: null, starting: false, phones: [], open: false};
    if (session) { request('companionLeave', {session: session}); }
    if (bridge) { bridge.onservicecallback = function () {}; try { bridge.cancel(); } catch (error) { console.warn('Companion cancel failed', error && error.message); } }
  }
  function startCompanion() {
    if (!loaded || companionBridge || document.hidden || document.webkitHidden) { return; }
    if (!tv) { companion = {supported: false, phones: [], open: false}; return; }
    var bridge = new PalmServiceBridge(); companionBridge = bridge;
    companionTimer = setTimeout(function () {
      if (companionBridge !== bridge || companionSession) { return; }
      stopCompanion(); companion.failure = 'service'; if (view === 'pairing') { render(); }
    }, 16000);
    bridge.onservicecallback = function (raw) {
      if (companionBridge !== bridge || document.hidden || document.webkitHidden) { return; }
      var reply;
      try { reply = JSON.parse(raw); } catch (error) { console.warn('Companion reply unreadable'); reply = {returnValue: false}; }
      if (!reply.returnValue || !reply.subscribed || typeof reply.session !== 'string' || !reply.companion) {
        stopCompanion(); companion.failure = 'service'; if (view === 'pairing') { render(); } return;
      }
      clearTimeout(companionTimer); companionSession = reply.session;
      var oldNonce = companion.pending && companion.pending.nonce, previous = JSON.stringify(companion);
      var nextNonce = reply.companion.pending && reply.companion.pending.nonce;
      if (reply.protocolUpdate) {
        if (pairingAttempt && reply.companion.attempt === pairingAttempt && oldNonce === nextNonce &&
            (reply.protocolUpdate === 'pairPhoneProtocolUpdate' || reply.protocolUpdate === 'pairProtocolUpdate')) {
          notify(s(reply.protocolUpdate), null, true);
        }
        return;
      }
      if (!reply.companion.starting && !reply.companion.open && reply.companion.attempt === pairingAttempt) { endPairingAttempt(); }
      else if (oldNonce !== nextNonce) { clearProtocolNotice(); }
      companion = reply.companion;
      if (companion.attempt !== pairingAttempt) { discardPairingWindow(); }
      if (companion.starting || companion.open) { pairingMessage = ''; }
      var focus = focusRestoreSelector();
      var refresh = false, conflict = reply.currentUnavailable;
      if (conflict) { notify(s('pairingFailed')); }
      if (reply.current) {
        try {
          if (!reply.current.prefs || Object.keys(reply.current.prefs).sort().join(',') !== Object.keys(A.defaults).sort().join(',') || typeof reply.current.startup !== 'boolean') { throw new Error('Incomplete settings notification'); }
          var current = A.prefs(reply.current.prefs);
          if (JSON.stringify(current) !== JSON.stringify(prefs) || startup !== reply.current.startup) {
            if (conflict || tvEditing()) { conflict = true; }
            else { setPrefs(current); startup = !!reply.current.startup; refresh = true; }
          }
        } catch (error) { console.warn('Companion settings update failed', error && error.message); conflict = true; }
      }
      if (conflict) {
        settingsConflict = true;
        refresh = view === 'settings' || view === 'room-bearing' && !overlay.firstChild;
      }
      if (companion.pending && companion.pending.nonce !== oldNonce && companion.ownsPairing) { focus = 'pairing-reject'; }
      if (companion.pending && companion.approved) { focus = 'pairing-cancel'; }
      companionUiState();
      if (reply.command) { runRemoteCommand(reply.command); }
      if (refresh || view === 'pairing' && previous !== JSON.stringify(companion)) { render(focus); }
    };
    try { bridge.call('luna://tv.miqat.webos.service/companionForeground', JSON.stringify({subscribe: true})); }
    catch (error) { console.warn('Companion subscribe failed', error && error.message); stopCompanion(); companion.failure = 'service'; }
  }
  function pairingMarkup() {
    var content = '', qr = companion.qr;
    if (qr && companion.open) {
      var payload = window.PairingQr.encode(qr), key = payload + ':' + themeKey();
      if (key !== pairingSvgKey) {
        var code = window.qrcode(0, D.qrStyle.errorCorrection); code.addData(payload, 'Alphanumeric'); code.make();
        pairingSvg = window.mihrabQr(code, D.qrStyle, colorsFor(prefs.theme, prefs.customPalette), D.palettes.mihrab['plaster-100'], D.qrMark);
        pairingSvgKey = key;
      }
      content = '<div class="pairing-qr" role="img" aria-label="' + escape(s('pairingScan')) + '"><div class="pairing-symbol">' + pairingSvg + '</div></div>';
    } else { pairingSvgKey = ''; pairingSvg = ''; }
    return '<section class="page pairing-page">' + header(s('companionPhones'), 'pairing-back') +
      '<div class="pairing-body' + (qr && companion.open ? ' has-qr' : '') + '">' + content + '<div class="pairing-controls">' + pairingControlsMarkup() + '</div></div></section>';
  }
  function pairingControlsMarkup() {
    var status = companion.starting || companion.supported === null ? s('pairingLoading') : companion.supported === false ? s('pairingUnavailable') :
      companion.failure ? s('pairingNetwork') : pairingMessage;
    var actions = '';
    if (companion.open && companion.ownsPairing) {
      if (companion.pending) {
        actions += '<h2 dir="auto">' + escape(companion.pending.name) + '</h2><strong class="pairing-code" dir="ltr">' + escape(companion.pending.code) + '</strong><p>' +
          escape(s(companion.approved ? 'pairingWaiting' : 'pairingConfirm')) + '</p>';
        if (!companion.approved) {
          actions += button('pairing-reject', s('rejectPhone'), '', '', '', uiContract.bind('pairing.reject', 'action')) +
            button('pairing-approve', s('approvePhone'), '', '', '', uiContract.bind('pairing.approve', 'action'));
        }
      } else { actions += '<p>' + escape(s('pairingScan')) + '</p>'; }
      actions += button('pairing-cancel', s('cancel'), '', '', '', uiContract.bind('pairing.cancel', 'action'));
    } else {
      actions += button('pairing-open', s('pairPhone'), '', '', '', uiContract.bind('pairing.open', 'action'));
      if (!companion.phones.length) { actions += '<p>' + escape(s('pairingEmpty')) + '</p>'; }
      companion.phones.forEach(function (phone) {
        actions += button('pairing-revoke', escape(phone.name) + '<span class="value">' + escape(s('revokePhone')) + '</span>', phone.id, '', '', uiContract.bind('pairing.revoke', 'action'));
      });
    }
    if (companion.failure) { actions += button('pairing-retry', t('حاول مجدداً', 'Retry')); }
    return (status ? '<p role="status">' + escape(status) + '</p>' : '') + actions;
  }

  function runRemoteCommand(command) {
    if (!command || typeof command.request !== 'string' || !/^[A-Za-z0-9_-]{43}$/.test(command.request) ||
        D.companionCommands.indexOf(command.id) < 0 || typeof command.value !== 'string' || command.value.length > 2048 || lastRemoteRequest === command.request) { return; }
    lastRemoteRequest = command.request;
    function done(status) { request('companionResult', {session: companionSession, request: command.request, status: status}); }
    var stopping = command.id === 'radio.stop' || command.id === 'tests.cancel';
    if ((document.hidden || document.webkitHidden) || !stopping && tvEditing()) { done('busy'); return; }
    try {
      if (command.id === 'device.inputs' && command.value) {
        var selected = null;
        inputs.forEach(function (candidate) { if (candidate.id === command.value) { selected = candidate; } });
        if (!selected) { done('unavailable'); return; }
        busy = true; request('selectInput', {id: selected.id}, function (reply) {
          busy = false;
          if (!reply.returnValue) { done('unavailable'); return; }
          input = selected; play(input); show('input'); done('accepted');
        }); return;
      }
      if (command.id === 'device.home') { show('home'); }
      else if (command.id === 'device.inputs') { show('inputs'); }
      else if (command.id === 'device.exit-input') { show('input'); }
      else if (command.id === 'radio.play') { if (!media || media.kind !== 'radio') { startRadio(); } }
      else if (command.id === 'radio.stop') { if (media && media.kind === 'radio') { radioBeforeCall = false; stopAudio('stopped', true); } }
      else if (command.id === 'tests.adhan-short') { startAlert({mode: 'adhan', prayer: 2, test: true, full: false}); if (media) { media.remotePreview = true; } }
      else if (command.id === 'tests.cancel') { if (media && media.remotePreview) { stopAudio('stopped', true); } }
      else { done('unavailable'); return; }
      done('accepted');
    } catch (error) { console.warn('Remote command failed', error && error.message); done('unavailable'); }
  }
  function pairingAction(action, id) {
    if (!companionSession || companion.supported !== true || companion.starting || companion.failure) { return; }
    var payload = {session: companionSession, action: action, id: id, nonce: companion.pending && companion.pending.nonce};
    if (action === 'open') { pairingAttempt = ++pairingSequence; payload.attempt = pairingAttempt; }
    if (action === 'cancel' || action === 'reject') { endPairingAttempt(); }
    busy = true; companionUiState();
    request('companionPairing', payload, function (reply) {
      busy = false; pairingMessage = reply.returnValue ? '' : s('pairingFailed');
      if (view === 'pairing') { render(companion.approved ? 'pairing-cancel' : action === 'approve' ? 'pairing-reject' : 'pairing-back'); }
      else { companionUiState(); }
    });
  }
  function discardPairingWindow() { companion.qr = null; companion.ownsPairing = false; }
  function endPairingAttempt() { pairingAttempt = 0; discardPairingWindow(); clearProtocolNotice(); }
  function clearProtocolNotice() {
    var el = document.getElementById('notice');
    if (el.getAttribute('data-protocol-view')) { clearTimeout(noticeTimer); el.style.display = 'none'; }
  }
  function notify(text, error, protocolUpdate) {
    var el = document.getElementById('notice'); el.textContent = text; el.style.display = 'block';
    if (protocolUpdate) { el.setAttribute('data-protocol-view', view); } else { el.removeAttribute('data-protocol-view'); }
    clearTimeout(noticeTimer); noticeTimer = setTimeout(function () { el.style.display = 'none'; }, 9000);
    if (error) { lastError = error; report('error'); }
  }
  function schedule(now) {
    var date = A.wall(now, prefs), key = date.getUTCFullYear() + '-' + date.getUTCMonth() + '-' + date.getUTCDate() + JSON.stringify(prefs);
    if (key !== cacheKey) { cachedDay = A.day(now, prefs); cacheKey = key; }
    return cachedDay;
  }
  function prayerLabel(index, label) {
    var icon = D.prayerIcons.prayers[index];
    if (!icon) throw new Error('Invalid prayer icon');
    return '<svg class="prayer-icon" aria-hidden="true" viewBox="0 0 ' + D.prayerIcons.size + ' ' + D.prayerIcons.size + '" fill="none" stroke="currentColor" stroke-width="' + D.prayerIcons.strokeWidth + '" stroke-linecap="round" stroke-linejoin="round"><path d="' + icon.path + '"/></svg>' + escape(label);
  }
  function prayers(now) {
    var day = schedule(now), selected = A.select(day, now), next = {index: selected.next, time: selected.nextTime}, labels = s('prayerNames');
    var times = day.times.slice();
    if (view === 'home') { times[next.index] = next.time; }
    var current = selected.current;
    if (view === 'home' && prefs.prayerMode === 'current' && current < 0) { return '<p class="muted">' + t('لا توجد صلاة حالية', 'No current prayer') + '</p>'; }
    var indices = [0, 1, 2, 3, 4, 5];
    if (view === 'home' && prefs.prayerMode === 'current') { indices = [current]; }
    if (view === 'home' && prefs.prayerMode === 'next') { indices = [next.index]; }
    if (view === 'home' && prefs.prayerMode === 'both') { indices = current < 0 ? [next.index] : [current, next.index]; }
    return '<div class="prayers">' + indices.map(function (i) {
      var time = times[i];
      var upcoming = i === next.index && time === next.time;
      var text = digits(clock(time)), period = text.lastIndexOf(' ');
      var label = view === 'home' && period > 0 ? escape(text.slice(0, period)) + ' <small>' + escape(text.slice(period + 1)) + '</small>' : escape(text);
      return '<div class="prayer' + (upcoming ? ' next' : i === current ? ' current' : time < +now ? ' past' : '') + '">' +
        (view === 'home' ? '<span class="prayer-head">' + prayerLabel(i, '') : '') +
        '<span class="prayer-tag">' + (upcoming ? t(i === 1 ? 'التالي' : 'التالية', 'Next') : i === current ? t('الآن', 'Now') : '&nbsp;') + '</span>' +
        (view === 'home' ? '</span><span class="prayer-label">' + escape(labels[i]) + '</span>' : prayerLabel(i, labels[i])) +
        '<span class="time">' + label + '</span></div>';
    }).join('') + '</div>';
  }
  function inputName() { return input ? (input.id === 'DTV' || input.id === 'ATV' ? t('البث التلفزيوني', 'Live TV') : input.label) : t('اختر المدخل', 'Choose an input'); }
  function startupInputLabel(id) {
    return id === 'DTV' || id === 'ATV' ? t('البث التلفزيوني', 'Live TV') : A.input(id).label;
  }
  function actions(home) {
    return '<div class="actions">' + button('input', t('متابعة المشاهدة', 'Watch input')) +
      (home ? '' : button('home', t('الرئيسية', 'Home'))) +
      button('inputs', t('المداخل', 'Inputs')) + button('settings', t('الإعدادات', 'Settings')) +
      (home ? button('exit', t('الخروج من المشغل', 'Exit launcher')) : '') + '</div>';
  }
  function header(title, back) {
    return '<div class="header">' + (back ? button(back, icon('back'), '', 'round-back', t('رجوع', 'Back')) : '') + '<span class="brand"><img src="mark.png" width="48" height="48" alt="">' + t('ميقات', 'Miqat') + '</span><span class="subtitle">' + title +
      '</span><span class="clock" data-clock></span></div>';
  }
  function zoneName() {
    var offset = prefs.utcOffset === null ? -new Date().getTimezoneOffset() : prefs.utcOffset;
    return (prefs.utcOffset === null ? t('توقيت التلفاز', 'TV time zone') + ' · ' : '') + 'UTC' +
      (offset < 0 ? '−' : '+') + Math.floor(Math.abs(offset) / 60) + ':' + (Math.abs(offset) % 60 < 10 ? '0' : '') + Math.abs(offset) % 60;
  }
  function controlLabel(control) {
    var parts = control.labelKey.split(':'), label = s(parts[0]);
    return parts.length === 1 ? label : label[Number(parts[1])];
  }
  function stepper(value, direction) {
    return '<span class="value inline-step"><span data-number-step="-1" aria-hidden="true">−</span><strong dir="' + direction + '">' +
      value + '</strong><span data-number-step="1" aria-hidden="true">+</span></span>';
  }
  function row(id, action, value, kind) {
    var control = uiContract.bind(id, kind || 'action');
    var label = '<span class="row-label">' + escape(controlLabel(control)) + '</span>';
    if (control.range === 'prayer-offset') { var index = D.prayerIcons.prayers.map(function (p) { return p.id; }).indexOf(id.slice(8)); label = '<span class="row-label">' + prayerLabel(index, controlLabel(control)) + '</span>'; }
    var help = id === 'appearance.mihrab-opacity' ? '<small class="opacity-help">' + escape(digits(s('mihrabOpacityHelp'))) + '</small>' : '';
    if (control.kind === 'number' && uiContract.numberEditor(id) === 'inline') {
      var suffix = control.range === 'percent' || control.range === 'ui-scale' || control.range === 'mihrab-opacity' ? '%' : control.range === 'prayer-offset' ? ' ' + f('minuteUnit') : '';
      return button(action, label + stepper(digits(inlineValue(action)) + escape(suffix), 'ltr') + help, '', '', '', control);
    }
    var values = control.kind === 'choice' ? choiceValues(id, choices(action, true)) : null;
    if (control.kind === 'choice' && uiContract.choiceEditor(id) === 'segments') {
      var selected = inlineValue(action);
      var segments = choices(action).map(function (item, index) {
        return '<span data-choice-index="' + index + '" class="segment' + (String(item.value) === String(selected) ? ' selected' : '') + '">' + escape(action === 'digits' ? item.label : digits(item.label)) + '</span>';
      }).join('');
      return button(action, label + '<span class="value segments">' + segments + '</span>', '', values.length <= 3 ? 'choice-row inline-choice' : 'choice-row', '', control, values);
    }
    if (control.kind === 'toggle') {
      var checked = action === 'adhanCircle' ? roundCall : action === 'startup' ? startup : action === 'radioPlayback' ? radioPlaying() : !!prefs[action];
      return button(action, label + '<span class="value switch' + (checked ? ' on' : '') + '" aria-hidden="true"><span></span></span>', '', '', controlLabel(control), control, null, checked);
    }
    return button(action, label + '<span class="value">' + escape(value) + '<span class="chevron" aria-hidden="true">›</span></span>', '', '', '', control, values);
  }
  function choiceValues(id, items) {
    var values = items.map(function (item) {
      if (id === 'prayer.method' && item.value === '') { return 'city-default'; }
      if (id === 'prayer.zone' && item.value === '') { return 'system'; }
      if (id === 'prayer.asr') { return item.value ? 'hanafi' : 'shafi'; }
      if (id === 'appearance.background' && item.value === 'plain') { return 'solid'; }
      return String(item.value);
    });
    uiContract.validateChoices(id, values);
    return values;
  }
  function currentAppearance() {
    return appearanceDraft || new AppearanceDraft(
      prefs.preset || (prefs.theme !== 'custom' && (prefs.background === 'theme' || prefs.background === D.presetBackgrounds[prefs.theme]) ? prefs.theme : 'mihrab'), prefs.theme, prefs.background);
  }
  function backgroundMode(theme, background, preset) {
    return background === 'theme' ? D.presetBackgrounds[backgroundRules.recipeTheme(theme, preset)] : background;
  }
  function svgImage(svg) { return 'url("data:image/svg+xml,' + encodeURIComponent(svg) + '")'; }
  function skyline(colors, prayer) {
    var art = window.MiqatBackgroundArt;
    if (!light) { return svgImage(art.stillwaterSvg(colors, prayer)); }
    // The scene in the page's light colours, under a pale veil that keeps text readable.
    var ground = colors['lapis-900'], accent = colors['gold-400'];
    function veil(opacity, stop) { return tintColor(rgbColor(ground), opacity) + ' ' + stop + '%'; }
    return 'linear-gradient(' + [veil(.86, 28), veil(.74, 47), veil(.84, 56)].join(',') + '),' +
      svgImage(art.stillwaterSvg({'lapis-950': ground, 'lapis-900': accent, 'gold-400': accent}, prayer));
  }
  // Custom and light colours need a contrast shade between artwork and text.
  function shaded(theme) { return theme === 'custom' || light; }
  function backgroundImage(theme, mode, now, complete, colors, home) {
    var image = '';
    if (mode === 'miqat_signature') { image = skyline(colors, A.next(schedule(now), now).index); }
    else if (D.scenes.indexOf(mode) >= 0) { image = 'url("backgrounds/' + mode + '.jpg")'; }
    else if (D.patterns.indexOf(mode) >= 0) { image = 'url("' + patternImage(theme, colors, mode) + '")'; }
    else if (mode !== 'plain') {
      var art = window.MiqatBackgroundArt;
      image = svgImage(mode === 'lattice' ? art.latticeSvg(D.backgroundTile, colors) :
        art.sceneSvg(mode, colors, A.lighting(prefs, theme), now.getHours() + now.getMinutes() / 60));
    }
    // Home draws its own ambient light and shade.
    if (!complete || home || light && mode === 'miqat_signature') { return image; }
    if (shaded(theme)) {
      var ambient = ambientLighting(prefs, theme, mode, colors);
      if (ambient && ambient.opacity) {
        image = gradient(tintColor(rgbColor(ambient.color), ambient.opacity)) + (image ? ',' + image : '');
      }
      return image && gradient(customShade(colors)) + ',' + image;
    }
    return D.scenes.indexOf(mode) >= 0 && mode !== 'miqat_signature' ? gradient('rgba(0,0,0,.2)') + ',' + image : image;
  }
  function gradient(color) { return 'linear-gradient(' + color + ',' + color + ')'; }
  function tintColor(rgb, alpha) { return 'rgba(' + [rgb >>> 16, (rgb >>> 8) & 255, rgb & 255, alpha].join(',') + ')'; }
  function rgbColor(color) { return parseInt(color.slice(1), 16); }
  function artworkShade(colors) {
    return themePalette.artworkOpacity(rgbColor(colors['lapis-900']), rgbColor(colors['plaster-100']),
      rgbColor(colors['mist-400']), rgbColor(colors['gold-400']), 0);
  }
  function customShade(colors) { return tintColor(rgbColor(colors['lapis-900']), artworkShade(colors) / 255); }
  function customSurfaceOpacity(colors, panel, desired) {
    return themePalette.surfaceOpacity(rgbColor(colors['lapis-900']), rgbColor(panel), rgbColor(colors['plaster-100']),
      rgbColor(colors['mist-400']), rgbColor(colors['gold-400']), artworkShade(colors), Math.round(desired * 255)) / 255;
  }
  function backgroundAttributes(theme, mode, now, complete, colors, home) {
    colors = colors || colorsFor(theme, prefs.customPalette);
    var image = backgroundImage(theme, mode, now, complete, colors, home);
    var style = 'background-color:' + colors['lapis-900'] + ';' +
      (image ? 'background-image:' + image + ';' + (complete ? 'background-size:100% 100%;' : '') : '');
    return ' style="' + escape(style) + '"' + (mode === 'daylight' ? ' data-daylight-theme="' + theme + '"' +
      (complete ? ' data-daylight-full=""' : '') + ' data-daylight-minute="' + Math.floor(+now / 60000) + '"' : '');
  }
  function previewAppearance() {
    var draft = currentAppearance(), result = A.prefs(prefs);
    result.preset = draft.preset;
    result.theme = draft.theme;
    if (draft.theme === 'custom') { result.customPalette = customColors(draft); }
    result.background = draft.background;
    return result;
  }
  function clearAppearance() { appearanceDraft = null; paletteDraft = null; }
  function authoredColors(theme, custom) { return theme === 'custom' ? custom || D.palettes.mihrab : D.palettes[theme]; }
  // A new custom theme starts as a copy of the theme on show.
  function customColors(draft) { return paletteDraft || prefs.customPalette || authoredColors(draft.theme); }
  function paletteValues(colors) { return D.paletteRoles.map(function (role) { return colors[role]; }); }
  function paletteOf(values) {
    return D.paletteRoles.reduce(function (colors, role, index) { colors[role] = values[index]; return colors; }, {});
  }
  function shownColors(theme, colors) {
    return !light ? colors : theme === 'mihrab' ? D.lightColors : paletteOf(themePalette.light(D.paletteRoles, paletteValues(colors)));
  }
  function colorsFor(theme, custom) { return shownColors(theme, authoredColors(theme, custom)); }
  function surfaceFor(theme, colors) {
    return themeStyle.surface(themeTemplate.tokens, colors, theme === 'custom' ? 'classic' : D.surfaces[theme].name);
  }
  function currentLook(home) {
    var look = previewAppearance();
    if (home) { var shown = homeAppearance(); look.theme = shown.theme; look.background = shown.background; }
    return look;
  }
  function paintTheme(look) {
    // The clock and the full-screen Adhan stay dark.
    light = look.mode === 'light' && view !== 'clock' && overlay.className.indexOf('adhan-overlay') < 0;
    var link = document.getElementById('theme-style');
    var sheet = look.theme === 'mihrab' || look.theme === 'custom' ? 'style.css' : 'theme-' + look.theme + '.css';
    // A theme being tried on is painted over the saved one, so the page never waits for its file.
    if (!appearanceDraft && link.getAttribute('href') !== sheet) { link.setAttribute('href', sheet); }
    document.getElementById('stage').setAttribute('data-light', String(light));
    var colors = colorsFor(look.theme, look.customPalette);
    var key = appearanceDraft || shaded(look.theme) ? look.theme + light + JSON.stringify(colors) : '';
    if (key === paintedKey) { return; }
    paintedKey = key;
    document.getElementById('custom-theme-style').textContent = key ? themeStyle.stylesheet(themeTemplate.css, themeTemplate.tokens,
      colors, colors, surfaceFor(look.theme, colors), shaded(look.theme) ? {nextPrayerOpacity: customSurfaceOpacity(colors, colors['lapis-800'],
        themeTemplate.tokens.surface['next-prayer-opacity'].$value)} : null) : '';
  }
  function themeKey() { return prefs.theme === 'custom' ? JSON.stringify(prefs.customPalette) : prefs.theme; }
  function patternImage(theme, colors, background) {
    if (!shaded(theme)) { return 'patterns/' + theme + '-' + background + '.svg'; }
    var svg = themeStyle.pattern(themeTemplate.patterns[background], colors['gold-400'], appearanceLighting.DEFAULT, themeTemplate.tokens);
    return 'data:image/svg+xml,' + encodeURIComponent(svg).replace(/[()']/g, function (c) { return '%' + c.charCodeAt(0).toString(16); });
  }
  function ambientLighting(p, theme, mode, colors) {
    if (mode !== 'lattice' && D.proceduralBackgrounds.indexOf(mode) >= 0) { return null; }
    var delta = appearanceLighting.ambient(p.lighting, D.presetLighting[theme]);
    return {color: delta < 0 ? '#000000' : (colors || colorsFor(theme, p.customPalette))['gold-400'], opacity: Math.abs(delta)};
  }
  function updateFocusLighting(target, obscured) {
    if (view !== 'home' || !prefs.focusLighting) { return; }
    var light = screen.querySelector('.home-focus-light');
    if (!light) { return; }
    obscured = obscured || document.hidden || document.webkitHidden || !!overlay.firstChild;
    light.style.visibility = obscured ? 'hidden' : '';
    var app = !obscured && target && target.tagName === 'BUTTON' && target.getAttribute('data-action') === 'native-app' &&
      A.app(target.getAttribute('data-value'));
    if (!app) { light.style.backgroundColor = 'transparent'; return; }
    var theme = homeAppearance().theme, tint = app.tint || colorsFor(theme, prefs.customPalette)['gold-400'];
    var strength = appearanceLighting.focusStrength(prefs.lighting, D.presetLighting[theme], D.presetLighting.mihrab);
    light.style.backgroundColor = tintColor(rgbColor(tint), appFocusLighting.alpha(strength) / 255);
  }
  function rotatingHome() {
    return view === 'home' && loaded && !busy && !document.hidden && !document.webkitHidden &&
      !appearanceDraft && !media && !overlay.firstChild && prefs.appearanceCycle !== 0;
  }
  function setPrefs(next) {
    prefs = next; cacheKey = '';
    homeRotation = prepareHome(Date.now(), false);
  }
  function prepareHome(now, active) {
    return appearanceRotation.prepare(homeRotation, prefs.theme, prefs.background, prefs.appearanceCycle,
      prefs.preset, backgroundMode(prefs.theme, prefs.background, prefs.preset), now, active);
  }
  function homeAppearance() {
    homeRotation = prepareHome(Date.now(), rotatingHome());
    return homeRotation;
  }
  function tick() {
    if (rotatingHome()) {
      var now = Date.now(), home = prepareHome(now, true);
      homeRotation = appearanceRotation.advance(home, now, rotationChoices, Math.random);
      if (homeRotation !== home) {
        render(focusRestoreSelector());
        return;
      }
    }
    updateClock();
  }
  function changeSection(next) {
    if (section !== next) {
      var hadDraft = !!appearanceDraft;
      clearAppearance(); appearanceAdvanced = false;
      if (hadDraft) { companionUiState(); }
    }
    section = next;
  }
  function carouselIndex(list, value) {
    for (var i = 0; i < list.length; i++) { if (list[i].value === value) { return i; } }
    return 0;
  }
  function carousel(id, key) {
    var control = uiContract.bind(id, 'choice'), label = controlLabel(control);
    var draft = currentAppearance(), list = choices(key), index = carouselIndex(list, draft[key]), rtl = language() === 'ar';
    function arrow(delta, disabled) {
      return '<button tabindex="-1" data-action="carousel-step" data-value="' + key + ':' + delta + '" class="carousel-arrow ' + (delta < 0 ? 'previous' : 'next') + '"' +
        (disabled ? ' disabled' : '') + ' aria-label="' + escape(label + ': ' + (delta < 0 ? t('السابق', 'Previous') : t('التالي', 'Next'))) + '">' + ((delta < 0) !== rtl ? '‹' : '›') + '</button>';
    }
    var cards = '', now = new Date();
    var start = appearanceCarousel.start(index, list.length);
    for (var i = start; i < Math.min(list.length, start + 3); i++) {
      var theme = key === 'background' ? draft.theme : list[i].value;
      var background = backgroundMode(theme, key === 'background' ? list[i].value : 'theme', draft.preset);
      var colors = colorsFor(theme, customColors(draft));
      var selected = i === index && (key !== 'preset' || draft.matchesPreset(D.presetBackgrounds[draft.preset]));
      var art = key === 'theme' ? ['lapis-900','lapis-800','gold-400','plaster-100'].map(function (color) {
        return '<span style="background:' + colors[color] + '"></span>';
      }).join('') : key === 'preset' ? homeModel(theme, background) : '';
      cards += '<span class="carousel-card' + (i === index ? ' current' : '') + (selected ? ' selected' : '') + '" data-card="' + list[i].value + '"><span class="carousel-art' + (key === 'theme' ? ' carousel-swatches' : '') + '"' + (key === 'preset' ? '' : backgroundAttributes(theme, key === 'theme' ? 'plain' : background, now, false, colors)) + '>' + art + '</span><span>' + (selected ? '✓ ' : '') + escape(list[i].label) + '</span></span>';
    }
    return '<div class="carousel-row ' + key + '-row">' + button('carousel', '<span class="row-label">' + escape(label) + '</span><span class="carousel-cards">' + cards + '</span>', key, 'carousel-main', '', control, choiceValues(id, list)) +
      arrow(-1, index === 0) + arrow(1, index === list.length - 1) + '</div>';
  }

  function changeAppearance(key, delta) {
    if (!loaded || busy || settingsConflict) { return; }
    var draft = currentAppearance(), list = choices(key), index = carouselIndex(list, draft[key]);
    var next = list[Math.max(0, Math.min(list.length - 1, index + delta))].value;
    if (next === draft[key] && (delta !== 0 || key !== 'preset' || draft.matchesPreset(D.presetBackgrounds[next]))) { return; }
    var scene = backgroundMode(draft.theme, draft.background, draft.preset);
    if (key === 'theme' && next === 'custom') { paletteDraft = customColors(draft); }
    tryAppearance(key === 'preset' ? draft.pickPreset(next, D.presetBackgrounds[next]) :
      key === 'theme' ? draft.pickTheme(next, scene) : draft.pickBackground(next), '[data-action=carousel][data-value=' + key + ']');
  }
  function tryAppearance(draft, focus) {
    appearanceDraft = draft; appearanceFocus = focus;
    companionUiState(); render(focus);
  }
  function dropAppearance() { clearAppearance(); companionUiState(); render(appearanceFocus); }
  function changedColors(kind, value) {
    return paletteOf(themePalette[kind.change](D.paletteRoles, paletteValues(customColors(currentAppearance())), value));
  }
  function paletteChoice(kind) {
    var current = customColors(currentAppearance())[kind.role];
    for (var i = 0; i < kind.choices.length; i++) { if (changedColors(kind, kind.choices[i])[kind.role] === current) { return i; } }
    return -1;
  }
  function paletteRows() {
    var group = {parent: 'appearance.palette'}, rtl = language() === 'ar';
    return Object.keys(paletteKinds).map(function (id) {
      var kind = paletteKinds[id], label = s(kind.label), chosen = paletteChoice(kind);
      function shown(value) { return shownColors('custom', changedColors(kind, value))[kind.role]; }
      var stops = [];
      for (var hue = 0; hue <= 360; hue += 30) { stops.push(shown(themePalette[kind.byHue](Math.min(359, hue)))); }
      var swatches = kind.choices.map(function (value, index) {
        return '<span class="swatch' + (index === chosen ? ' selected' : '') + '" data-swatch="' + index + '" title="' + escape(s(kind.names)[index]) +
          '" style="background:' + shown(value) + '"></span>';
      }).join('');
      var colors = customColors(currentAppearance());
      return button('palette-' + id, '<span class="row-label">' + escape(label) + '</span><span class="value swatches">' + swatches + '</span>', '', 'palette-row',
        label + (chosen < 0 ? '' : ': ' + s(kind.names)[chosen]), group) +
        button('palette-' + id + '-hue', '<span class="hue-track" style="background:linear-gradient(to ' + (rtl ? 'left' : 'right') + ',' + stops.join(',') + ')"><span class="hue-thumb" style="' +
          (rtl ? 'right' : 'left') + ':' + themePalette.hue(colors[kind.role]) / 3.59 + '%;background:' + shownColors('custom', colors)[kind.role] + '"></span></span>',
        '', 'palette-row', label + ': ' + s('paletteColour'), group);
    }).join('');
  }
  function paletteStep(action) { return /^palette-(accent|page)(-hue)?$/.test(action); }
  function pickColor(action, value) {
    if (!loaded || busy || settingsConflict) { return; }
    var kind = paletteKinds[action.split('-')[1]];
    if (/-hue$/.test(action)) { value = themePalette[kind.byHue](Math.max(0, Math.min(359, value))); }
    else { value = kind.choices[Math.max(0, Math.min(kind.choices.length - 1, value))]; }
    paletteDraft = changedColors(kind, value);
    tryAppearance(currentAppearance(), action);
  }
  function changePalette(action, delta) {
    var kind = paletteKinds[action.split('-')[1]];
    pickColor(action, /-hue$/.test(action) ? themePalette.hue(customColors(currentAppearance())[kind.role]) + delta * 10 : paletteChoice(kind) + delta);
  }
  function methodName(id) { return D.methodNames[id][language()]; }
  function onOff(value) { return value ? t('مفعّل', 'On') : t('متوقف', 'Off'); }
  function settingRows() {
    var city = A.city(prefs.city), result = '';
    if (section === 'prayer') {
      result = row('prayer.location', 'city', city[language()], 'choice') +
        row('prayer.method', 'method', methodName(prefs.method || city.method), 'choice') +
        row('prayer.asr', 'hanafi', prefs.hanafi ? t('حنفي', 'Hanafi') : t('شافعي / قياسي', 'Shafi / Standard'), 'choice') +
        row('prayer.zone', 'zone', zoneName(), 'choice') +
        row('prayer.hijri', 'hijriOffset', digits(prefs.hijriOffset), 'number') +
        row(facingControl.id, 'room-bearing', prefs.facing < 0 ? s('notSet') : bearingLabel(prefs.facing), 'number') +
        row('prayer.today', 'prayer-day', '') + row('prayer.online', 'online-prayer', '');
    } else if (section === 'reminders') {
      result = row('reminders.enabled', 'automatic', onOff(prefs.automatic), 'toggle') +
        row(offsetsControl.id, 'offsets', t('بالدقائق', 'Minutes')) +
        row('reminders.before', 'remind', prefs.remind ? digits(prefs.remind) + f('minuteUnit') : onOff(false), 'choice') +
        row('reminders.large-card', 'largeCard', onOff(prefs.largeCard), 'toggle') +
        row('reminders.spoken', 'remindVoice', onOff(prefs.remindVoice), 'toggle') +
        row('reminders.adhan', 'adhan', onOff(prefs.adhan), 'toggle') +
        row('reminders.announce', 'announce', onOff(prefs.announce), 'toggle') +
        row('reminders.voice', 'voice', A.voice(prefs.voice)[language()], 'choice') +
        row('reminders.fajr-voice', 'fajrVoice', A.voice(prefs.fajrVoice)[language()], 'choice') +
        row('reminders.volume', 'volume', digits(prefs.volume) + '%', 'number') +
        row('reminders.screen', 'adhan-screen', '') +
        row('reminders.per-prayer', 'prayer-day', '') + row('tests.open', 'tests', '');
    } else if (section === 'radio') {
      result = row('radio.station', 'station', A.station(prefs.station)[language()], 'choice') +
        row('radio.playback', 'radioPlayback', '', 'toggle') +
        row('radio.resume', 'radioResume', onOff(prefs.radioResume), 'toggle');
    } else if (section === 'display') {
      result = row('display.language', 'language', t('العربية', 'English'), 'choice') +
        row('display.digits', 'digits', prefs.digits === 'auto' ? t('حسب اللغة', 'Follow language') : prefs.digits === 'eastern' ? '٠١٢٣' : '0123', 'choice') +
        row('display.clock', 'clock', digits(prefs.clock), 'choice') +
        row('display.size', 'uiScale', digits(prefs.uiScale) + '%', 'number') +
        row('display.quick-labels', 'quickLabels', onOff(prefs.quickLabels), 'toggle') +
        row('display.bar-position', 'dockPosition', prefs.dockPosition === 'top' ? t('أعلى', 'Top') : t('أسفل', 'Bottom'), 'choice') +
        row('display.bar-timeout', 'dockAutoHide', prefs.dockAutoHide ? digits(prefs.dockAutoHide) + t(' ثانية', ' sec') : t('يدويًا', 'Manually'), 'choice') +
        row('display.open-bar', 'bar', '') + row('display.open-clock', 'clock-view', '');
    } else if (section === 'appearance') {
      result = row('appearance.mode', 'mode', '', 'choice') + uiContract.appearanceRows(appearanceAdvanced).map(function (id) {
        var control = uiContract.control(id);
        if (control.component === 'carousel') {
          return carousel(id, id === 'appearance.presets' ? 'preset' : id.split('.')[1]);
        }
        if (id === 'appearance.palette') { return currentAppearance().theme === 'custom' ? paletteRows() : row(id, 'palette-own', ''); }
        if (control.component === 'disclosure') {
          return button('appearance-customize', escape(controlLabel(control)) + '<span class="value">' + (appearanceAdvanced ? '−' : '+') + '</span>',
            '', '', '', uiContract.bind(id, 'action'), null, null, appearanceAdvanced);
        }
        if (id === 'appearance.cancel' || id === 'appearance.apply') { return ''; }
        throw new Error('Missing appearance row: ' + id);
      }).join('') + '<h3 class="appearance-group">' + escape(s('homeLayout')) + '</h3>' +
        row('appearance.countdown', 'homeLayout', '', 'choice') +
        (prefs.homeLayout === 'compact' ? row('appearance.position', 'homeBar', '', 'choice') :
          prefs.homeLayout === 'mihrab' ? row('appearance.position', 'archSide', '', 'choice') : '') +
        row('appearance.prayers', 'prayerMode', '', 'choice') +
        row('appearance.favourites', 'favouriteRows', '', 'choice') +
        row('appearance.mihrab-opacity', 'mihrabOpacity', '', 'number') +
        row('appearance.lighting', 'lighting', '', 'number') +
        row('appearance.cycle', 'appearanceCycle', '', 'choice') +
        row('appearance.focus-lighting', 'focusLighting', '', 'toggle') +
        row('appearance.sky-motion', 'skyMotion', onOff(prefs.skyMotion), 'toggle') +
        row('appearance.counterclockwise', 'counterclockwise', onOff(prefs.counterclockwise), 'toggle') +
        row('appearance.prayer-glow', 'prayerGlow', onOff(prefs.prayerGlow), 'toggle') +
        row('appearance.reduce-motion', 'reduceMotion', '', 'toggle') +
        row('appearance.reset', 'reset-layout', '') +
        row('appearance.home', 'home', '');
    } else if (section === 'network') {
      result = row('network.settings', 'tv-settings', '');
    } else if (section === 'device') {
      result = row('device.startup', 'startup', onOff(startup), 'toggle') +
        row('device.startup-show-input', 'bootToInput', onOff(prefs.bootToInput), 'toggle') +
        (prefs.bootToInput ? row('device.startup-input', 'bootInput', startupInputLabel(prefs.bootInput), 'choice') : '') +
        row('device.inputs', 'inputs', inputName()) + row('device.apps', 'apps', '') +
        row('device.settings', 'tv-settings', '') +
        row('device.companion', 'companion', '') +
        row('device.health', 'health', '') + row('device.exit-input', 'exit', '') + row('device.about', 'about', '');
    } else if (section === 'tests') {
      result = row('tests.prayer', 'testPrayer', s('prayerNames')[testPrayer], 'choice') +
        row('tests.banner', 'test-banner', t('بلا صوت', 'Silent')) +
        row('tests.card', 'test-card', t('بلا صوت', 'Silent')) +
        row('tests.adhan-short', 'test-adhan', '') +
        row('tests.adhan-full', 'test-full', '') +
        row('tests.spoken', 'test-spoken', '') +
        row('tests.announcement', 'test-announcement', '') +
        row('tests.background', 'test-background', '') +
        row('tests.cancel', 'cancel-test', '');
    } else if (section === 'adhan-screen') {
      result =
        row('reminders.close', 'callClose', prefs.callClose ? digits(prefs.callClose) + f('minuteUnit') : t('عند نهاية الصوت', 'When audio ends'), 'choice') +
        row('reminders.adhan-circle', 'adhanCircle', onOff(roundCall), 'toggle');
    } else if (section === 'offsets') {
      for (var i = 0; i < 6; i++) { result += row('offsets.' + ['fajr', 'sunrise', 'dhuhr', 'asr', 'maghrib', 'isha'][i], 'offset-' + i, digits(prefs.offsets[i]) + f('minuteUnit'), 'number'); }
      result += row('offsets.reset', 'reset-offsets', '');
    }
    return result;
  }
  function settingsConflictMarkup() {
    return '<p role="status">' + t('تغيرت الإعدادات على التلفاز.', 'Settings changed on the TV.') + '</p>' +
      button('reload-settings', t('تحديث وإلغاء التعديل', 'Reload and discard draft'));
  }
  // Cancel and Apply stay in view beside the heading while a choice is being tried.
  function appearanceHead() {
    return '<div class="appearance-head' + (appearanceDraft ? ' trying' : '') + '"><h2>' + sectionName(section) + '</h2><div class="appearance-bar">' +
      ['appearance.cancel', 'appearance.apply'].map(function (id) {
        var control = uiContract.bind(id, 'action');
        return button(id.replace('.', '-'), escape(controlLabel(control)), '', '', '', control);
      }).join('') + '</div></div>';
  }
  var sectionIcons = {prayer: 'compass', reminders: 'bell', radio: 'radio', display: 'input',
    appearance: 'home', network: 'wifi', device: 'gear', tests: 'play'};
  function settingsMarkup() {
    return '<section class="page settings-page' + (section === 'appearance' ? ' appearance-settings' : '') + '"><div class="settings-sidebar" aria-hidden="true"></div><div class="settings-heading">' + button('settings-back', '<img src="mark.png" width="64" height="64" alt="">', '', 'settings-brand', t('رجوع', 'Back')) + '<h1>' + t('الإعدادات', 'Settings') + '</h1></div>' +
      '<nav class="settings-nav" aria-label="' + t('الأقسام', 'Sections') + '">' + sections.map(function (id) {
        return button('section', icon(sectionIcons[id]) + '<span>' + sectionName(id) + '</span>', id, (sectionGroups.indexOf(id) >= 0 ? 'group-start ' : '') +
          (id === section || section === 'adhan-screen' && id === adhanScreenControl.section || section === 'offsets' && id === offsetsControl.section ? 'selected' : ''));
      }).join('') + '</nav>' + (section === 'appearance' ? appearanceHead() : '') + '<div class="settings-rows">' + (section === 'appearance' ? '' : '<h2>' + (section === 'adhan-screen' ? controlLabel(adhanScreenControl) : section === 'offsets' ? controlLabel(offsetsControl) : sectionName(section)) + '</h2>') +
      (settingsConflict ? settingsConflictMarkup() : '') + settingRows() + '</div></section>';
  }
  function onlineMarkup() {
    var body = '<p role="status">' + escape(s(onlineError ? 'onlineUnavailable' : 'onlineLoading')) + '</p>';
    if (onlineData) {
      body = '<p class="online-meta">' + escape(A.city(prefs.city)[language()] + ' · ' + methodName(prefs.method || A.city(prefs.city).method) +
        ' · ' + s('asrSchools')[prefs.hanafi ? 1 : 0] + ' · ' + digits(onlineData.date) + ' · ' + onlineData.timezone) + '</p><table><thead><tr><th></th><th>' +
        escape(s('onlineCalculated')) + '</th><th>' + escape(s('onlineReference')) + '</th><th>' + escape(s('onlineDifference')) + '</th></tr></thead><tbody>';
      for (var i = 0; i < 6; i++) {
        var delta = onlineData.differences[i];
        body += '<tr><th scope="row">' + escape(s('prayerNames')[i]) + '</th><td dir="ltr">' + digits(clock(new Date(onlineData.calculated[i]))) +
          '</td><td dir="ltr">' + digits(clock(new Date(onlineData.reference[i]))) + '</td><td dir="ltr">' + digits((delta > 0 ? '+' : '') + delta) + '</td></tr>';
      }
      body += '</tbody></table>';
    }
    return '<section class="page online-check">' + header(escape(s('checkOnline')), 'online-back') + body +
      '<p class="online-note">' + escape(s('onlineAdvisory')) + '</p>' + (onlineData || onlineError ? button('online-retry', escape(s('checkOnline'))) : '') + '</section>';
  }
  function cancelOnline() {
    if (!onlineId) { return; }
    var id = onlineId; onlineId = null; onlineError = !onlineData;
    request('onlinePrayer', {action: 'cancel', id: id});
  }
  function checkOnline() {
    cancelOnline(); onlineData = null; onlineError = false; show('online-prayer');
    var id = instance + '-' + (++onlineSerial); onlineId = id;
    request('onlinePrayer', {action: 'check', id: id}, function (reply) {
      if (onlineId !== id || view !== 'online-prayer') { return; }
      onlineId = null; onlineData = reply.returnValue && reply.comparison || null; onlineError = !onlineData;
      if (!returnContext && !(document.hidden || document.webkitHidden)) {
        var action = document.activeElement && document.activeElement.getAttribute('data-action');
        render(action || 'online-back');
      }
    });
  }
  // Home in small, in the theme's own colours and the saved layout.
  function homeModel(theme, mode) {
    var p = prefs, c = colorsFor(theme), rtl = language() === 'ar', name = s('themeNames')[D.themes.indexOf(theme)];
    var surface = surfaceFor(theme, c);
    var mihrab = p.homeLayout === 'mihrab', compact = p.homeLayout === 'compact';
    var onRight = p.archSide === 'right' || p.archSide === 'auto' && rtl;
    var archWidth = mihrabWidth(p), x = mihrab && !onRight ? 96 + archWidth + D.homeMihrab.gap : 96;
    var width = mihrab ? 1728 - archWidth - D.homeMihrab.gap : 1728, archX = onRight ? 1824 - archWidth : 96;
    var cells = p.prayerMode === 'none' ? 0 : p.prayerMode === 'all' ? 6 : p.prayerMode === 'both' ? 2 : 1;
    var top = compact && p.homeBar === 'top' ? 370 : 290, tiles = compact && p.homeBar === 'top' ? 540 : 452;
    if (p.quickLabels) { top = compact && p.homeBar === 'top' ? 466 : 362; tiles = compact ? p.homeBar === 'top' ? 616 : 504 : 520; }
    function rect(rx, ry, rw, rh, fill, stroke, prayerCell) {
      return '<rect x="' + rx + '" y="' + ry + '" width="' + rw + '" height="' + rh + '" rx="' + (prayerCell ? surface.prayerRadius : surface.radius === null ? 14 : surface.radius) + '" fill="' + (fill === c['lapis-800'] ? surface.fill : fill) + '"' + (stroke ? ' stroke="' + (surface.stroke ? surface.edge : stroke) + '" stroke-width="' + (surface.stroke || 3) + '"' : '') + '/>';
    }
    var ambient = shaded(theme) ? null : ambientLighting(p, theme, mode);
    var svg = ambient ? '<rect width="1920" height="1080" fill="' + ambient.color + '" fill-opacity="' + ambient.opacity + '"/>' : '';
    // Old WebKit clips later controls when the preview SVG uses an image or pattern paint server.
    var background = backgroundAttributes(theme, mode, new Date(), true, c);
    var centered = centeredLayout(p, mode === 'miqat_signature');
    if (centered) {
      x = 96;
      width = 1728;
      top = 680;
      if (compact) { svg += rect(320, p.homeBar === 'bottom' ? 518 : 210, 1280, 100, c['lapis-800']); }
      if (mihrab) { svg += '<circle cx="960" cy="320" r="284" fill="' + c['lapis-950'] + '" fill-opacity=".44" stroke="' + c['gold-400'] + '" stroke-width="6" stroke-dasharray="1289 496" transform="rotate(140 960 320)"/>' +
        '<text x="960" y="268" text-anchor="middle" font-size="64" fill="' + c['gold-400'] + '">' + escape(s('prayerNames')[3]) + '</text>' +
        '<text x="960" y="423" direction="ltr" text-anchor="middle" font-size="132" fill="' + c['plaster-100'] + '">' + digits('45:00') + '</text>'; }
    } else if (mihrab && mode === 'miqat_signature') {
      var cx = archX + archWidth / 2;
      svg += '<circle cx="' + cx + '" cy="626" r="' + (archWidth / 2 - 10) + '" fill="' + c['lapis-950'] + '" fill-opacity=".44" stroke="' + c['gold-400'] + '" stroke-width="6"/>' +
        '<text x="' + cx + '" y="660" direction="ltr" text-anchor="middle" font-size="98" fill="' + c['plaster-100'] + '">' + digits('45:00') + '</text>';
    } else if (mihrab) {
      var archOpacity = shaded(theme) ? customSurfaceOpacity(c, surface.archFill, p.mihrabOpacity / 100) : p.mihrabOpacity / 100;
      svg += '<path transform="translate(' + archX + ' 124) scale(' + archWidth / D.homeMihrab.width + ' 1)" d="' + D.mihrab.outer + '" fill="' + surface.archFill + '" fill-opacity="' + archOpacity + '" stroke="' + surface.archEdge + '" stroke-width="' + surface.archStroke + '"/>' +
        '<text x="' + (archX + archWidth / 2) + '" y="570" text-anchor="middle" font-size="76" fill="' + c['gold-400'] + '">' + escape(s('nextPrayer')) + '</text>';
    } else if (compact) { svg += rect(96, p.homeBar === 'bottom' ? 916 : p.quickLabels ? 342 : 242, 1728, 100, c['lapis-800'], c['gold-400']); }
    svg += '<text x="' + (rtl ? x + width : x) + '" y="150" text-anchor="' + (rtl ? 'end' : 'start') + '" direction="ltr" font-size="88" fill="' + c['plaster-100'] + '">' + digits(clock(new Date())) + '</text>';
    for (var i = 0; !centered && i < 5; i++) { svg += rect(p.quickLabels ? x + i * width / 5 : rtl ? x + i * 80 : x + width - 64 - i * 80, p.quickLabels ? compact ? 250 : 270 : 56, p.quickLabels ? width / 5 - 12 : 64, 64, c['lapis-700']); }
    for (i = 0; i < cells; i++) { svg += rect(x + i * (width / cells), top, width / cells - 12, 110, c['lapis-800'], i === cells - 1 ? c['gold-400'] : c['lapis-700'], true); }
    var favourites = favouriteLayout(p), tileWidth = width / favourites.columns;
    if (centered) {
      var count = 5 + favourites.count;
      for (i = 0; i < count; i++) {
        svg += rect(x + (i + .5) * width / count - 62, 842, 124, 124, c['lapis-800'], c['lapis-700']);
      }
    }
    for (i = 0; !centered && i < favourites.count; i++) {
      svg += rect(x + i % favourites.columns * tileWidth, tiles + 48 + Math.floor(i / favourites.columns) * 114,
        tileWidth - 24, 96, c['lapis-800'], c['lapis-700']);
    }
    if (!centered) { svg += rect(x, tiles + 276, 300, 76, c['lapis-800']) + rect(x + 320, tiles + 276, 260, 76, c['lapis-800']); }
    return '<svg width="1920" height="1080" viewBox="0 0 1920 1080" xmlns="http://www.w3.org/2000/svg"' + background + ' role="img" aria-label="' + escape(name) + '">' + svg + '</svg>';
  }
  function centeredLayout(p, skyline) {
    return (p.homeLayout !== 'mihrab' || skyline && p.archSide === 'auto') && p.favouriteRows !== 'classic' && p.uiScale <= 110;
  }
  function centeredHome() {
    return view === 'home' && centeredLayout(prefs, !!screen.querySelector('.water-sky'));
  }
  function bindHomeFocus() {
    homeNodes = [];
    homeNodes[homeNavigation.TODAY] = screen.querySelector('.home-quick [data-action=prayer-day]');
    homeNodes[homeNavigation.INPUTS] = screen.querySelector('.home-quick [data-action=inputs]');
    homeNodes[homeNavigation.RADIO] = screen.querySelector('.home-quick [data-action=radio]');
    homeNodes[homeNavigation.NETWORK] = screen.querySelector('.home-quick [data-action=tv-settings]');
    homeNodes[homeNavigation.SETTINGS] = screen.querySelector('.home-quick [data-action=settings]');
    if (prefs.homeLayout === 'mihrab' || centeredHome()) { homeNodes[homeNavigation.LOCATION] = screen.querySelector('.city-name'); }
    homeNodes[homeNavigation.ALL_APPS] = screen.querySelector('.home-links [data-action=apps]');
    homeNodes[homeNavigation.WATCH_INPUT] = screen.querySelector('.home-links [data-action=input]');
    var apps = screen.querySelectorAll('.home-apps button');
    homeAppCount = apps.length;
    for (var i = 0; i < apps.length; i++) { homeNodes[homeNavigation.FIRST_APP + i] = apps[i]; }
    document.getElementById('stage').setAttribute('data-centered', String(centeredHome()));
    if (centeredHome()) {
      var row = homeNavigation.dock(homeAppCount, !!homeNodes[homeNavigation.WATCH_INPUT]);
      var step = Math.min(192, 1696 / row.length);
      for (var j = 0; j < row.length; j++) {
        var tile = homeNodes[row[j]];
        tile.setAttribute('data-dock', row.length > 12 ? 'dense' : 'regular');
        tile.style[language() === 'ar' ? 'right' : 'left'] = (960 + (j - row.length / 2) * step + 3) + 'px';
        tile.style.width = (step - 6) + 'px';
      }
    }
    homeNodes.forEach(function (node, id) { if (node) { node.setAttribute('data-home-focus', String(id)); } });
  }
  function bindAppsFocus() {
    appNodes = Array.prototype.slice.call(screen.querySelectorAll('.app-grid .app-tile'));
    appNodes[allAppsNavigation.BACK] = screen.querySelector('[data-action=apps-back]');
    appNodes[allAppsNavigation.PRAYER] = screen.querySelector('[data-action=prayer-day]');
    appNodes[allAppsNavigation.SETTINGS] = screen.querySelector('[data-action=settings]');
    Object.keys(appNodes).forEach(function (id) { appNodes[id].setAttribute('data-app-focus', id); });
  }
  function bearingLabel(angle) { return digits(angle) + '° · ' + f('octants')[qiblaRules.bearingOctant(angle)]; }
  function relativeLabel(angle) { return f('qiblaPrefix') + f('relativeDirections')[qiblaRules.bearingOctant(angle)]; }
  function roomAngle(bearing, facing) { return bearing === null ? null : qiblaRules.relativeBearing(bearing, facing); }
  function bearingRotation(angle) { return 'rotate(' + angle + 'deg)'; }
  function compassMarkup(angle, facing) {
    return '<div class="bearing-compass" aria-hidden="true"><span class="bearing-marker">' + escape(s(facing ? 'tvMarker' : 'north')) +
      '</span><div class="bearing-dial">' + (angle === null ? '' :
      '<span class="qibla-arrow" style="-webkit-transform:' + bearingRotation(angle) + ';transform:' + bearingRotation(angle) + '">↑</span>') + '</div></div>';
  }
  function roomBearingMarkup() {
    var facing = roomDraft.facing, relative = roomAngle(A.qibla(prefs), facing);
    return '<section class="page room-bearing">' + header(escape(controlLabel(facingControl)), 'room-cancel') +
      '<div class="room-card">' + compassMarkup(relative, true) + '<div class="room-instructions">' +
      '<strong class="room-value" aria-live="polite">' + escape(bearingLabel(facing)) + '</strong>' +
      '<p class="room-relative">' + (relative === null ? '—' : escape(relativeLabel(relative))) + '</p>' +
      (settingsConflict ? settingsConflictMarkup() : '<p class="footnote">' + escape(s('roomTip')) + '</p><p class="room-keys" dir="ltr">' + escape(s('roomKeys')) + '</p>' +
        button('room-confirm', t('حفظ', 'Save'))) + '</div></div></section>';
  }
  function adjustRoomBearing(direction, snapToOctant) {
    roomDraft.facing = qiblaRules.adjustFacing(roomDraft.facing, direction, snapToOctant);
    var relative = roomAngle(A.qibla(prefs), roomDraft.facing);
    screen.querySelector('.room-value').textContent = bearingLabel(roomDraft.facing);
    if (relative !== null) {
      screen.querySelector('.room-relative').textContent = relativeLabel(relative);
      var arrow = screen.querySelector('.qibla-arrow');
      arrow.style.webkitTransform = arrow.style.transform = bearingRotation(relative);
    }
  }
  function prayerDayMarkup(now, city) {
    var today = schedule(now), daySelection = A.select(today, now), h = A.hijri(now, prefs), bearing = A.qibla(prefs);
    var calibrated = prefs.facing >= 0, relative = calibrated ? roomAngle(bearing, prefs.facing) : null;
    return '<section class="page">' + header(t('اليوم والقبلة', 'Today & Qibla')) + '<div class="day-times">' + today.times.map(function (time, i) {
      var state = i === daySelection.next && time === daySelection.nextTime ? 'next' : i === daySelection.current ? 'current' : time < +now ? 'past' : 'up';
      return '<div class="day-row ' + state + '"><span>' + prayerLabel(i, s('prayerNames')[i]) + '</span><strong>' + digits(clock(time)) + '</strong>' +
        (!prayerRules.isPrayer(i) ? '<span class="muted">' + t('لا أذان للشروق', 'No adhan') + '</span>' : button('bell', '<span class="switch' + (prefs.bells[i] ? ' on' : '') + '" aria-hidden="true"><span></span></span>', i, '', t('أذان ', 'Adhan for ') + s('prayerNames')[i], uiContract.bind(uiContract.prayerAdhanId(i), 'toggle'), null, prefs.bells[i])) + '</div>';
    }).join('') + '</div><div class="day-details"><h2>' + escape(city[language()]) + '</h2><p>' +
      (h ? digits(h.day + ' ' + s('hijriMonths')[h.month] + ' ' + h.year) : t('التاريخ الهجري غير متاح', 'Hijri date unavailable')) +
      '</p>' + compassMarkup(calibrated ? relative : bearing, calibrated) + '<h2 class="qibla-true-north">' +
      t('القبلة ', 'Qibla ') + (bearing === null ? '—' : '<span dir="ltr">' + digits(qiblaRules.normalizeBearing(Math.round(bearing))) + '°</span>') +
      '<small>' + t(' من الشمال الحقيقي', ' from true north') + '</small></h2>' +
      (calibrated ? '<p class="footnote">' + (relative === null ? '' : '<strong class="room-relative">' + escape(relativeLabel(relative)) + '</strong><br>') +
      escape(f('facingPrefix') + bearingLabel(prefs.facing)) + '</p>' : '') +
      button('room-bearing', escape(f(calibrated ? 'roomChange' : 'roomSet')), '', 'room-opener', '', facingControl) +
      button('tests', t('اختبار التنبيهات', 'Test alerts')) + button('home', t('الرئيسية', 'Home')) + '</div></section>';
  }
  function render(focusAction) {
    if (pairingAttempt && view !== 'pairing') { endPairingAttempt(); }
    if (view === 'room-bearing' && settingsConflict) { focusAction = 'reload-settings'; }
    applyPendingSystemFormats();
    var previousRows = screen.querySelector('.settings-rows'), savedScroll = previousRows ? previousRows.scrollTop : 0;
    if (splashPending) {
      splashPending = false;
      setTimeout(function () { document.getElementById("splash").style.display = "none"; }, Math.max(0, 600 - (Date.now() - splashStarted)));
    }
    document.documentElement.lang = language(); document.documentElement.dir = language() === 'ar' ? 'rtl' : 'ltr';
    var look = currentLook(view === 'home'), stage = document.getElementById('stage');
    paintTheme(look);
        stage.setAttribute('data-layout', prefs.homeLayout); stage.setAttribute('data-side', prefs.archSide);
    stage.setAttribute('data-sky-motion', String(prefs.skyMotion));
    stage.setAttribute('data-prayer-glow', String(prefs.prayerGlow));
    stage.setAttribute('data-reduce-motion', String(prefs.reduceMotion));
    var background = backgroundMode(look.theme, look.background, look.preset);
    stage.setAttribute('data-pattern', background); stage.setAttribute('data-prayers', prefs.prayerMode);
    stage.setAttribute('data-home-bar', prefs.homeBar); stage.setAttribute('data-quick-labels', String(prefs.quickLabels));
    var pairingKey = view === 'pairing' && companion.open && companion.qr ? window.PairingQr.encode(companion.qr) + ':' + themeKey() + ':' + language() + ':' + prefs.uiScale : '';
    var pairingControls = pairingKey && pairingKey === pairingRenderKey && screen.querySelector('.pairing-controls');
    var html = '', now = new Date(), city = A.city(prefs.city);
    try {
      if (view === 'bar') {
        html = '<section class="bar ' + prefs.dockPosition + '" aria-label="' + escape(inputName() + ' · ' + city[language()]) + '"><div class="dock-prayers" data-prayers>' + prayers(now) + '</div>' + dockActions() + '</section>';
      } else if (view === 'home') {
        var favourites = favouriteLayout(prefs);
        var homeColors = colorsFor(look.theme, look.customPalette), shade = shaded(look.theme), water = background === 'miqat_signature';
        var backgroundStyle = water ? ' style="background:' + homeColors['lapis-900'] + '"' : shade || D.proceduralBackgrounds.indexOf(background) >= 0 ?
          backgroundAttributes(look.theme, background, now, true, homeColors, true) : '';
        var ambient = light ? null : ambientLighting(prefs, look.theme, background, homeColors);
        var noDial = centeredLayout(prefs, water) && prefs.homeLayout !== 'mihrab';
        var cityLink = button('home-city', escape(city[language()]), '', 'city-name', controlLabel(uiContract.bind('prayer.location', 'choice')) + ': ' + city[language()]);
        var archFill = surfaceFor(look.theme, homeColors).archFill, opacity = prefs.mihrabOpacity / 100;
        if (shade) { opacity = customSurfaceOpacity(homeColors, archFill, opacity); }
        html = '<section class="page home"' + backgroundStyle + '>' +
          (water ? '<div class="water-sky" aria-hidden="true"></div>' : '') + (ambient ? '<div class="home-ambient" aria-hidden="true" style="background-color:' + ambient.color +
          ';opacity:' + ambient.opacity + '"></div>' : '') +
          (prefs.focusLighting ? '<div class="home-focus-light" aria-hidden="true"></div>' : '') +
          (shade && !(light && water) ? '<div class="home-shade" aria-hidden="true" style="background-color:' + customShade(homeColors) + '"></div>' : '') +
          '<div class="signature-title"><img src="mark.png" width="54" height="54" alt="">' + t('ميقات', 'Miqat') + '</div>' +
          (noDial ? '<div class="home-city">' + cityLink + '</div><div class="home-verse" lang="ar" dir="rtl" style="background:' + tintColor(rgbColor(homeColors['lapis-900']), .82) + '">' + D.sacred.prayerVerse.map(escape).join(' ') + '</div>' : '') +
          '<div class="arch">' + (water ? '<svg class="water-ring" viewBox="0 0 600 600" aria-hidden="true" style="background:' + tintColor(rgbColor(homeColors['lapis-900']), .5) + '"><g transform="' + (prefs.counterclockwise ? 'translate(600 0) scale(-1 1) ' : '') + 'rotate(140 300 300)" stroke-width="3"><circle cx="300" cy="300" r="286" fill="none" stroke="currentColor" opacity=".36" stroke-dasharray="1298 1800"/><g data-marker="true"><circle data-progress="true" cx="300" cy="300" r="286" fill="none" stroke="currentColor" stroke-linecap="round" stroke-dasharray="1298 1800"/><circle cx="586" cy="300" r="24" fill="currentColor" opacity=".2"/><circle cx="586" cy="300" r="12" fill="currentColor"/></g></g></svg>' : '') + '<svg class="arch-shape" viewBox="0 0 600 900" aria-hidden="true">' +
          '<path class="outer" style="fill:' + archFill + ';fill-opacity:' + opacity + '" d="' + D.mihrab.outer + '"/>' +
          // The custom palette contrast calculation assumes a uniform panel behind the countdown.
          (shade ? '' : window.MiqatBackgroundArt.callMosque()) +
      '<path class="inner" d="' + D.mihrab.inner + '"/></svg>' +
          '<div class="verse" lang="ar" dir="rtl">' + D.sacred.prayerVerse.map(escape).join(' <br>') + '</div>' +
          '<div class="arch-info"><div class="card-metadata"><div class="card-hijri" data-hijri></div><div class="card-city">' + (noDial ? '' : cityLink) + '</div></div><p class="eyebrow" data-next-title></p>' +
          '<div class="prayer-name" dir="' + (language() === 'ar' ? 'rtl' : 'ltr') + '" data-next-label></div>' +
          '<p class="prayer-time" data-next-time></p><div class="countdown" data-countdown></div></div></div>' +
          '<div class="home-clock courtyard"><div class="clock" data-clock></div><div class="muted header-hijri" data-hijri></div><div class="muted" data-gregorian></div></div>' + homeControls() +
          '<div class="home-prayers courtyard" data-prayers>' + prayers(now) + '</div><div class="home-actions courtyard"><p class="eyebrow">' +
          t('التطبيقات المفضلة', 'Favourite apps') + '</p><div class="home-apps" data-columns="' + favourites.columns + '">' +
          prefs.favourites.slice(0, favourites.count).map(A.app).map(appTile).join('') + '</div><div class="home-links">' +
          button('input', icon('input') + '<span>' + t('متابعة ', 'Watch ') + escape(inputName()) + '</span>') +
          button('apps', icon('folder') + '<span>' + t('كل التطبيقات', 'All apps') + ' · ' + digits(D.apps.length) + '</span>') +
          '</div></div></section>';
      } else if (view === 'settings') {
        html = settingsMarkup();
      } else if (view === 'pairing') {
        html = pairingControls ? pairingControlsMarkup() : pairingMarkup();
      } else if (view === 'about') {
        html = aboutMarkup();
      } else if (view === 'about-text') {
        html = aboutTextMarkup();
      } else if (view === 'prayer-day') {
        dayViewMinute = Math.floor(+now / 60000);
        html = prayerDayMarkup(now, city);
      } else if (view === 'room-bearing') {
        html = roomBearingMarkup();
      } else if (view === 'online-prayer') {
        html = onlineMarkup();
      } else if (view === 'radio') {
        var station = A.station(prefs.station);
        html = '<section class="page">' + header(t('إذاعة القرآن', 'Quran radio')) + '<div class="media-page radio-player">' + icon('radio') + '<h1>' + escape(station[language()]) +
          '</h1><p>' + escape(station[language() === 'ar' ? 'whereAr' : 'whereEn'] || '') + '</p><p data-radio-status>' +
          playbackStatus(radioPlaying()) + '</p><div class="actions">' +
          '<span data-radio-toggle>' + radioToggle() + '</span>' + button('radio-settings', t('اختيار المحطة', 'Choose station')) +
          button('input', t('العودة للمشاهدة', 'Back to input')) + '</div></div></section>';
      } else if (view === 'apps') {
        var apps = prefs.favourites.map(A.app).concat(D.apps.filter(function (item) { return prefs.favourites.indexOf(item.id) < 0; }));
        html = '<section class="page apps-page"><div class="apps-heading">' + button('apps-back', icon('back'), '', 'round-back', t('رجوع', 'Back')) +
          '<h1>' + t('كل التطبيقات', 'All apps') + '</h1><span class="apps-count">' + digits(D.apps.length) + '</span></div><div class="apps-tools">' +
          button('prayer-day', '<span data-app-prayer></span><span data-app-time></span>', '', 'next-chip', t('اليوم والقبلة', 'Today & Qibla')) +
          button('settings', icon('gear'), '', 'round-back', t('الإعدادات', 'Settings')) + '</div><div class="app-grid">' + apps.map(appTile).join('') +
          '</div><p class="apps-hint">' + t('اضغط مطولًا على OK لترتيب المفضلة', 'Hold OK to arrange favourites') + '</p></section>';
      } else if (view === 'favourites') {
        html = favouriteMarkup();
      } else if (view === 'clock') {
        html = '<section class="page clock-page"><div class="clock-face"><div data-clock></div><p data-date></p><span data-next-label></span> · <span data-next-time></span></div>' + button('input', t('العودة للمشاهدة', 'Back to input')) + '</section>';
      } else if (view === 'inputs') {
        html = '<section class="page inputs-page">' + header(t('المداخل', 'Inputs')) + '<div class="picker">' + inputs.map(function (item) {
          return button('select-input', escape(item.id === 'DTV' ? t('البث التلفزيوني', 'Live TV') : item.label) + (input && item.id === input.id ? ' ✓' : ''), item.id, 'item');
        }).join('') + button('refresh', t('تحديث المداخل', 'Refresh inputs')) + ' ' + button('input', t('العودة للمشاهدة', 'Back to input')) + '</div></section>';
      } else if (view === 'picker') {
        if (picker === 'voice' || picker === 'fajrVoice') {
          html = '<section class="page">' + header(picker === 'fajrVoice' ? t('صوت أذان الفجر', 'Fajr voice') : t('صوت الأذان', 'Adhan voice')) +
            '<p class="voice-count">' + digits(D.voices.length) + t(' صوتًا', ' voices') + '</p><div class="voice-list">' +
            D.voices.map(function (v) { return '<div class="voice-row">' + button('choose', escape(v[language()]) + (prefs[picker] === v.id ? ' ✓' : ''), v.id, 'voice-name') +
              button('preview-voice', voicePreview === v.id ? t('إيقاف', 'Stop') : t('معاينة', 'Preview'), v.id, 'voice-preview', (voicePreview === v.id ? t('إيقاف ', 'Stop ') : t('معاينة ', 'Preview ')) + v[language()]) + '</div>'; }).join('') +
            '</div><div class="voice-footer">' + button('settings', t('رجوع', 'Back')) + '</div></section>';
        } else {
          var list = choices(), start = page * 6;
          html = '<section class="page">' + header(pickerTitle()) +
          '<div class="picker">' + list.slice(start, start + 6).map(function (item) { return button('choose', escape(item.label), item.value, 'item'); }).join('') +
          '<div class="actions">' + (page > 0 ? button('previous', t('السابق', 'Previous')) : '') +
          (start + 6 < list.length ? button('next', t('التالي', 'Next')) : '') + button('settings', t('رجوع', 'Back')) + '</div></div></section>';
        }
      }
      if (!pairingControls && view !== 'home' && view !== 'bar' && view !== 'clock' &&
          html.indexOf('<section class="page') === 0) {
        var artwork = backgroundAttributes(look.theme, background, now, true, colorsFor(look.theme, look.customPalette));
        html = html.replace('>', function () {
          return '><div class="page-landscape" aria-hidden="true"' + artwork + '></div>';
        });
      }
    } catch (error) { console.warn('Page render failed', error && error.message); html = '<section class="page">' + header(t('تعذر عرض الصفحة', 'Page unavailable')) + actions(false) + '</section>'; lastError = error.message; }
    if (pairingControls) { pairingControls.innerHTML = html; }
    else { screen.innerHTML = html; }
    pairingRenderKey = pairingKey;
    if (view === 'pairing') {
      var open = screen.querySelector('[data-action=pairing-open]');
      if (open) { open.disabled = companion.supported !== true || companion.starting || !!companion.failure; }
    }
    sizeUi();
    if (view === 'home') { updateClock(); bindHomeFocus(); }
    if (view === 'apps') { bindAppsFocus(); }
    if (view !== 'input') {
      var target = focusAction && screen.querySelector(focusAction.charAt(0) === '[' ? focusAction : '[data-action="' + focusAction + '"]');
      target = target || (view === 'settings' ? screen.querySelector(section === 'offsets' || section === 'adhan-screen' ? '.settings-rows button' : '.settings-nav .selected') :
        view === 'home' ? homeNodes[homeNavigation.initial(homeAppCount, 0)] :
        view === 'apps' ? screen.querySelector('.app-tile') : screen.querySelector('button')); if (target) { focusControl(target); }
    }
    var currentRows = screen.querySelector('.settings-rows');
    if (currentRows && previousRows && focusAction && focusAction !== firstSettingsRow && focusAction.indexOf('section') < 0) { currentRows.scrollTop = savedScroll; }
    if (view !== 'home') { updateClock(); } report();
  }
  function armDock() { clearTimeout(dockTimer); if (view === 'bar' && prefs.dockAutoHide) { dockTimer = setTimeout(function () { show('input'); }, prefs.dockAutoHide * 1000); } }
  function zoomUi(el, factor, origin) {
    if (!el) { return; }
    el.style.webkitTransformOrigin = el.style.transformOrigin = origin || '50% 50%';
    el.style.webkitTransform = el.style.transform = 'scale(' + factor + ')';
  }
  function focusControl(el) {
    el.focus();
    screen.scrollLeft = screen.scrollTop = 0;
    overlay.scrollLeft = overlay.scrollTop = 0;
  }
  function focusRestoreSelector() {
    var element = document.activeElement, action = element && element.getAttribute('data-action');
    return action && '[data-action=' + JSON.stringify(action) + '][data-value=' + JSON.stringify(element.getAttribute('data-value')) + ']';
  }
  function mihrabWidth(p) {
    var factor = window['tv.miqat:core'].tv.miqat.core.UiScale.percent(p.uiScale) / 100;
    return Math.max(D.homeMihrab.minWidth, D.homeMihrab.width / Math.max(1, factor));
  }
  function sizeUi() {
    var factor = window['tv.miqat:core'].tv.miqat.core.UiScale.percent(prefs.uiScale) / 100;
    var content = screen.firstElementChild, width = 1920 / factor, height = 1080 / factor, large = factor > 1.1;
    document.getElementById('stage').setAttribute('data-large-ui', String(large));
    screen.setAttribute('data-page', String(view !== 'input' && view !== 'bar'));
    zoomUi(content, factor, view === 'bar' ? '50% ' + (prefs.dockPosition === 'bottom' ? '100%' : '0') : null);
    // Reserve a focus-ring edge when enlarged pages consume the top overscan margin.
    if (content && view !== 'bar') {
      var safePadding = Math.max(96, (1920 - width) / 2 + 12 / factor);
      content.style.paddingLeft = content.style.paddingRight = (large ? 96 : safePadding) + 'px';
      var dayDetails = content.querySelector('.day-details');
      if (dayDetails) { dayDetails.style[language() === 'ar' ? 'left' : 'right'] = (large ? 96 : safePadding) + 'px'; }
      if (large) {
        content.style.width = width + 'px'; content.style.height = height + 'px';
        content.style.left = (1920 - width) / 2 + 'px'; content.style.top = (1080 - height) / 2 + 'px';
      } else { content.style.top = Math.max(0, (1080 - height) / 2 + 12 / factor - 56) + 'px'; }
    }
    var nav = content && content.querySelector('.settings-nav'), rows = content && content.querySelector('.settings-rows');
    var pairingFrame = content && content.querySelector('.pairing-qr');
    if (pairingFrame) {
      var qrScale = Math.max(1, factor), symbol = pairingFrame.querySelector('.pairing-symbol');
      pairingFrame.style.width = pairingFrame.style.height = (400 / qrScale) + 'px';
      symbol.style.width = symbol.style.height = symbol.firstChild.style.width = symbol.firstChild.style.height = (400 / qrScale) + 'px';
      var pairingControls = content.querySelector('.pairing-controls');
      pairingControls.style[language() === 'ar' ? 'marginRight' : 'marginLeft'] = (400 / qrScale + 56) + 'px';
    }
    var inset = Math.max(72, (1920 - width) / 2 + 72 / factor);
    // Keep both Settings columns and their focus rings inside the scaled viewport.
    if (nav) {
      var navInset = large ? 72 : inset, sidebarWidth = D.settingsLayout.sidebarWidth / Math.max(1, factor);
      var contentStart = sidebarWidth + D.settingsLayout.gap;
      content.style.paddingLeft = content.style.paddingRight = navInset + 'px';
      content.querySelector('.settings-sidebar').style.width = sidebarWidth + 'px';
      nav.style[language() === 'ar' ? 'right' : 'left'] = navInset + 'px';
      nav.style.width = Math.min(420, sidebarWidth - navInset - 24) + 'px';
      if (large) {
        nav.style.height = (height - 220) + 'px';
        // Rendering a row or child page rebuilds the rail without focusing it.
        var activeSection = nav.querySelector('.selected');
        if (activeSection) {
          nav.scrollTop = Math.max(0, activeSection.offsetTop - (nav.clientHeight - activeSection.offsetHeight) / 2);
        }
      }
      rows.style.left = (language() === 'ar' ? navInset : contentStart) + 'px';
      rows.style.width = ((large ? width : 1920) - contentStart - navInset) + 'px';
      if (large) { rows.style.height = (height - (section === 'appearance' ? 268 : 172) - 48) + 'px'; }
      var head = content.querySelector('.appearance-head');
      if (head) { head.style.left = rows.style.left; head.style.width = rows.style.width; }
    }
    if (large && content) {
      var grid = content.querySelector('.app-grid'), voices = content.querySelector('.voice-list');
      var favouriteOptions = content.querySelector('.favourites-options');
      if (grid) { grid.style.height = (height - 248) + 'px'; }
      if (voices) { voices.style.height = (height - 392) + 'px'; }
      if (favouriteOptions) { favouriteOptions.style.height = (height - 232) + 'px'; }
    }
    if (content && view === 'home' && prefs.homeLayout === 'mihrab') {
      var archWidth = mihrabWidth(prefs), arch = content.querySelector('.arch');
      var onRight = prefs.archSide === 'right' || prefs.archSide === 'auto' && language() === 'ar';
      var edge = D.homeMihrab.gap / 2, homeInset = large ? 96 : Math.max(96, (1920 - width) / 2 + edge / factor);
      arch.style.width = archWidth + 'px'; arch.style.left = onRight ? 'auto' : homeInset + 'px'; arch.style.right = onRight ? homeInset + 'px' : 'auto';
      if (!large && factor > 1) {
        // Enlarging the fixed canvas consumes the TV-safe outer margin.
        var frame = document.getElementById('stage').getBoundingClientRect();
        var pageTop = (content.getBoundingClientRect().top - frame.top) / (frame.width / 1920);
        arch.style.top = Math.min(124, (1080 - edge - pageTop) / factor - 900) + 'px';
      }
      arch.querySelector('svg').setAttribute('preserveAspectRatio', 'none');
      arch.querySelector('.arch-info').style.width = (archWidth - 80) + 'px';
      arch.querySelector('.verse').style.width = (archWidth - 140) + 'px';
      var courts = content.querySelectorAll('.courtyard'), side = homeInset + archWidth + D.homeMihrab.gap;
      for (var i = 0; i < courts.length; i++) {
        var fullRow = large && /home-clock|home-quick/.test(courts[i].className);
        courts[i].style.left = (fullRow || onRight ? homeInset : side) + 'px';
        courts[i].style.right = (fullRow || !onRight ? homeInset : side) + 'px';
      }
    }
    if (view === 'bar' && content) {
      content.style.width = width + 'px'; content.style.left = (1920 - width) / 2 + 'px';
      content.querySelector('.dock-prayers').style.width = (width - 432) + 'px';
    }
    var call = overlay.querySelector('.call-column');
    if (call) { zoomUi(call, Math.min(factor, 1.2)); }
    else { zoomUi(overlay.querySelector('.alert-content'), factor); }
    zoomUi(overlay.querySelector('.call-input-sound'), factor, language() === 'ar' ? '0 100%' : '100% 100%');
    var banner = overlay.querySelector('.banner-box');
    if (banner) {
      var bannerWidth = Math.min(780, 1792 / factor);
      banner.style.width = bannerWidth + 'px'; banner.style.right = 'auto';
      banner.style.left = ((1920 - 1920 / factor) / 2 + (language() === 'ar' ? 64 / factor : 1856 / factor - bannerWidth)) + 'px';
      banner.style.top = ((1080 - 1080 / factor) / 2 + 36 / factor) + 'px';
    }
    var notice = document.getElementById('notice'), noticeWidth = 1480 / factor;
    notice.style.width = noticeWidth + 'px'; notice.style.left = (1920 - noticeWidth) / 2 + 'px'; notice.style.right = 'auto';
    zoomUi(notice, factor, '50% 0');
  }
  function show(nextView, focusAction) {
    if (nextView !== 'settings' && view === 'settings') {
      clearAppearance(); appearanceAdvanced = false;
    }
    if (nextView !== 'online-prayer') { cancelOnline(); }
    clearTimeout(noticeTimer); document.getElementById('notice').style.display = 'none';
    view = nextView; render(focusAction); armDock();
    if ((nextView === 'input' || nextView === 'bar') && input && !media && !video.firstChild) { play(input); }
  }
  function aboutMarkup() {
    var code = window.qrcode(0, D.qrStyle.errorCorrection);
    code.addData(D.feedbackUrl);
    code.make();
    var qr = window.mihrabQr(code, D.qrStyle, colorsFor(prefs.theme, prefs.customPalette), D.palettes.mihrab['plaster-100'], D.qrMark);
    return '<section class="page about-page">' + header(s('aboutMiqat'), 'about-back') +
      '<div class="about-body"><div class="about-details"><p>' + escape(s('aboutVersion')) +
      ' <strong dir="ltr" class="about-version">' + escape(D.appVersion) + '</strong></p><p>' + escape(s('aboutDeveloper')) +
      '</p><p>' + escape(s('aboutSadaqah')) + '</p><button type="button" disabled>' + escape(s('aboutEmail')) +
      '</button></div><div class="about-feedback"><p>' + escape(s('aboutGithub')) +
      '</p><div class="about-qr" role="img" aria-label="' + escape(s('aboutGithub')) + '">' + qr + '</div></div></div><div class="actions about-actions">' +
      button('about-changelog', escape(s('aboutChangelog')), '', '', '', uiContract.bind('about.changelog', 'action')) +
      button('about-credits', escape(s('aboutCredits')), '', '', '', uiContract.bind('about.credits', 'action')) +
      button('about-updates', escape(s('aboutCheckUpdates')), '', '', '', uiContract.bind('about.check-updates', 'action')) + '</div></section>';
  }
  function updateStatus() {
    var status = '<p>' + escape(s(aboutUpdate.label)) + (aboutUpdate.version ? ' · <strong dir="ltr" class="about-version">' +
      escape(aboutUpdate.version) + '</strong>' : '') + '</p>';
    if (aboutUpdate.label === 'aboutNewUpdate' || aboutUpdate.label === 'aboutUpdateFailed') {
      status += '<p>' + escape(t('على هاتف ميقات، افتح «التلفاز»، واختر هذا التلفاز، ثم اختر «التحقق من التحديثات».',
        'On Miqat Phone, open TV, select this TV, then choose Check for updates.')) + '</p>';
    }
    return status;
  }
  function checkForUpdates() {
    aboutText = 'updates';
    if (aboutUpdate && aboutUpdate.label === 'aboutCheckingUpdates') { show('about-text', 'about-text-back'); return; }
    aboutUpdate = {label: 'aboutCheckingUpdates', version: ''};
    show('about-text', 'about-text-back');
    request('checkUpdates', {}, function (reply) {
      if (reply.returnValue === true && typeof reply.available === 'boolean' && typeof reply.version === 'string') {
        aboutUpdate = {label: reply.available ? 'aboutNewUpdate' : 'aboutNoUpdate', version: reply.available ? reply.version : ''};
      } else { aboutUpdate = {label: 'aboutUpdateFailed', version: ''}; }
      var status = screen.querySelector('.about-update-status');
      if (status) { status.innerHTML = updateStatus(); }
    });
  }
  function aboutTextMarkup() {
    if (aboutText === 'updates') {
      return '<section class="page about-text-page">' + header(s('aboutCheckUpdates'), 'about-text-back') +
        '<div class="about-text about-update-status" role="status">' + updateStatus() + '</div></section>';
    }
    function list(lines) { return '<ul>' + lines.map(function (line) { return '<li>' + escape(line) + '</li>'; }).join('') + '</ul>'; }
    var lang = language();
    function sections(entries, key) {
      return entries.map(function (section) {
        return '<h2>' + escape(section.title[lang].replace(/[\u2066\u2069]/g, '')) + '</h2>' + list(section[key].map(function (line) { return line[lang]; }));
      }).join('');
    }
    var body = aboutText === 'credits' ? sections(D.credits, 'items') : sections(D.changelog, 'changes');
    return '<section class="page about-text-page">' + header(s(aboutText === 'credits' ? 'aboutCredits' : 'aboutChangelog'), 'about-text-back') +
      '<div class="about-text">' + body + '</div></section>';
  }
  function closeAbout() {
    show('settings', 'about');
    screen.querySelector('.settings-rows').scrollTop = aboutScroll;
  }
  function updateClock() {
    if (document.hidden || document.webkitHidden || repaintForSystemFormats() || view === 'input') { return; }
    var now = new Date();
    if (view === 'home' || view === 'settings' && section === 'appearance') {
      var minute = String(Math.floor(+now / 60000)), daylight = screen.querySelectorAll('[data-daylight-theme]');
      for (var backgroundIndex = 0; backgroundIndex < daylight.length; backgroundIndex++) {
        var element = daylight[backgroundIndex];
        if (element.getAttribute('data-daylight-minute') !== minute) {
          var theme = element.getAttribute('data-daylight-theme');
          var colors = colorsFor(theme, customColors(currentAppearance()));
          element.style.backgroundImage = backgroundImage(theme, 'daylight', now, element.hasAttribute('data-daylight-full'), colors, view === 'home');
          element.setAttribute('data-daylight-minute', minute);
        }
      }
    }
    function put(selector, text) { var list = screen.querySelectorAll(selector); for (var i = 0; i < list.length; i++) { list[i].textContent = text; } }
    function putPrayer(selector, index, text) { var list = screen.querySelectorAll(selector); for (var i = 0; i < list.length; i++) list[i].innerHTML = prayerLabel(index, text); }
    put('[data-clock]', digits(clock(now)));
    if (view === 'apps') { var appNext = A.next(schedule(now), now); putPrayer('[data-app-prayer]', appNext.index, s('prayerNames')[appNext.index]); put('[data-app-time]', digits(clock(appNext.time))); }
    if (view === 'prayer-day' && dayViewMinute !== Math.floor(+now / 60000)) {
      var focused = document.activeElement, action = focused && focused.getAttribute('data-action');
      var selector = action === 'bell' ? '[data-action=bell][data-value="' + focused.getAttribute('data-value') + '"]' :
        action === 'room-bearing' ? action : 'home';
      render(selector); return;
    }
    if (view !== 'home' && view !== 'bar' && view !== 'clock') { return; }
    try {
      var next = A.next(schedule(now), now);
      var sky = screen.querySelector('.water-sky');
      if (sky && sky.getAttribute('data-prayer') !== String(next.index)) {
        sky.style.backgroundImage = skyline(colorsFor(homeAppearance().theme, prefs.customPalette), next.index);
        sky.setAttribute('data-prayer', String(next.index));
      }
      var arc = screen.querySelector('.water-ring [data-progress]');
      if (arc) {
        // The bright arc is the time left: it shrinks behind the marker.
        var fraction = A.progress(cachedDay, next, now);
        arc.setAttribute('stroke-dasharray', Math.round(1298 * (1 - fraction)) + ' 1800');
        screen.querySelector('.water-ring [data-marker]').setAttribute('transform', 'rotate(' + (260 * fraction) + ' 300 300)');
      }
      var title = screen.querySelector('[data-next-title]');
      if (title) {
        title.textContent = s(next.index === 1 ? 'fajrEnds' : 'nextPrayer');
        if (next.index === 1) { title.setAttribute('data-sunrise', ''); } else { title.removeAttribute('data-sunrise'); }
      }
      putPrayer('[data-next-label]', next.index, (view === 'bar' ? ' · ' : '') + s('prayerNames')[next.index]);
      put('[data-countdown]', digits(A.duration(next.time - +now)));
      put('[data-next-time]', (next.time === cachedDay.tomorrowFajr ? t('غدًا · ', 'Tomorrow · ') : '') + digits(clock(next.time)));
      var rows = screen.querySelectorAll('[data-prayers]');
      var date = A.wall(now, prefs);
      var h = A.hijri(now, prefs);
      put('[data-hijri]', h ? digits(h.day + ' ' + s('hijriMonths')[h.month] + ' ' + h.year) : '');
      put('[data-gregorian]', digits(date.getUTCFullYear() + '/' + (date.getUTCMonth() + 1) + '/' + date.getUTCDate()));
      put('[data-date]', (h ? digits(h.day + ' ' + s('hijriMonths')[h.month] + ' ' + h.year) + ' · ' : '') + digits(date.getUTCFullYear() + '/' + (date.getUTCMonth() + 1) + '/' + date.getUTCDate()));
      var key = cacheKey + ':' + next.index + ':' + Math.floor(+now / 60000);
      for (var i = 0; i < rows.length; i++) {
        if (rows[i].getAttribute('data-key') !== key) { rows[i].innerHTML = prayers(now); rows[i].setAttribute('data-key', key); }
      }
    } catch (error) { console.warn('Countdown update failed', error && error.message); put('[data-countdown]', '—'); }
    if (view === 'home' && window['tv.miqat:core'].tv.miqat.core.UiScale.percent(prefs.uiScale) > 110) { layoutLargeHome(); }
  }
  function layoutLargeHome() {
    var page = screen.firstElementChild, clock = page.querySelector('.home-clock'), quick = page.querySelector('.home-quick');
    var prayers = page.querySelector('.home-prayers'), apps = page.querySelector('.home-actions'), arch = page.querySelector('.arch');
    var gap = D.homeHeader.gap, full = page.offsetWidth - 192, meta = Math.round(full * D.homeHeader.clockShare);
    var toolbar = full - meta - gap, rtl = language() === 'ar';
    clock.style.left = rtl ? 'auto' : '96px'; clock.style.right = rtl ? '96px' : 'auto'; clock.style.width = meta + 'px';
    clock.querySelector('.clock').style.width = '100%';
    quick.style.left = (rtl ? 96 : 96 + meta + gap) + 'px'; quick.style.right = (rtl ? 96 + meta + gap : 96) + 'px';
    var buttons = quick.querySelectorAll('button');
    for (var i = 0; i < buttons.length; i++) {
      buttons[i].style.width = prefs.quickLabels ? (toolbar - (buttons.length - 1) * gap) / buttons.length + 'px' : '64px';
      buttons[i].style.margin = '0';
      if (i > 0) { buttons[i].style[rtl ? 'marginRight' : 'marginLeft'] = gap + 'px'; }
    }
    quick.style.top = (56 + Math.max(0, (clock.offsetHeight - quick.offsetHeight) / 2)) + 'px';
    var top = 56 + Math.max(clock.offsetHeight, quick.offsetHeight) + gap;
    arch.style.top = top + 'px'; arch.style.bottom = 'auto';
    if (prefs.homeLayout === 'compact' && prefs.homeBar === 'top') { top += arch.offsetHeight + gap; }
    prayers.style.top = top + 'px';
    apps.style.top = (top + (prayers.offsetHeight ? prayers.offsetHeight + gap / 2 : 0)) + 'px';
    if (prefs.homeLayout === 'compact' && prefs.homeBar === 'bottom') { arch.style.top = (parseFloat(apps.style.top) + apps.offsetHeight + gap) + 'px'; }
  }
  function choices(key, allCountries) {
    key = key || picker;
    if (key === 'bootInput') {
      return inputs.map(function (item) { return {value: item.id, label: startupInputLabel(item.id)}; });
    }
    if (key === 'country') {
      var seen = {}, countries = [];
      D.cities.forEach(function (c) { if (!seen[c.countryEn]) { seen[c.countryEn] = true; countries.push({value: c.countryEn, label: c[language() === 'ar' ? 'countryAr' : 'countryEn']}); } });
      return countries;
    }
    if (key === 'city') { return D.cities.filter(function (c) { return allCountries || !country || c.countryEn === country; }).map(function (c) { return {value: c.id, label: c[language()]}; }); }
    if (key === 'method') {
      return [{value: '', label: t('طريقة المدينة الافتراضية', 'City default') }].concat(D.methods.map(function (id) { return {value: id, label: methodName(id)}; }));
    }
    if (key === 'voice' || key === 'fajrVoice') { return D.voices.map(function (v) { return {value: v.id, label: v[language()]}; }); }
    if (key === 'station') { return D.stations.map(function (v) { return {value: v.id, label: v[language()] + ' · ' + (v[language() === 'ar' ? 'whereAr' : 'whereEn'] || '')}; }); }
    if (key === 'theme' || key === 'preset') { return (key === 'theme' ? D.themes.concat('custom') : D.themes).map(function (id, i) { return {value: id, label: s('themeNames')[i]}; }); }
    if (key === 'testPrayer') { return [0, 2, 3, 4, 5].map(function (i) { return {value: i, label: s('prayerNames')[i]}; }); }
    var options = {
      mode: uiContract.choices('appearance.mode').slice(0, 2).map(function (value, index) { return [value, s('lookModes')[index]]; }),
      language: [['system', t('لغة التلفاز', 'TV language')], ['ar', 'العربية'], ['en', 'English']],
      hanafi: [[false, t('شافعي / قياسي', 'Shafi / Standard')], [true, t('حنفي', 'Hanafi')]],
      remind: [[0, t('متوقف', 'Off')], [5, '5'], [10, '10'], [15, '15'], [20, '20'], [30, '30']],
      callClose: [[0, t('عند نهاية الصوت', 'When audio ends')], [1, t('دقيقة', '1 minute')], [5, t('٥ دقائق', '5 minutes')], [10, t('١٠ دقائق', '10 minutes')]],
      digits: [['auto', t('حسب اللغة', 'Follow language')], ['western', '0123'], ['eastern', '٠١٢٣']],
      clock: [['system', systemFormats.fallback ? s('tvClockFallback') : s('clocks')[0]],
        ['12', t('١٢ ساعة', '12-hour')], ['24', t('٢٤ ساعة', '24-hour')]],
      dockPosition: [['top', t('أعلى', 'Top')], ['bottom', t('أسفل', 'Bottom')]],
      dockAutoHide: [[0, t('يدويًا', 'Manually')], [10, '10'], [20, '20'], [30, '30']],
      homeLayout: [['mihrab', s('homeCountdowns')[0]], ['compact', t('شريط مختصر', 'Compact strip')], ['hidden', t('مخفي', 'Hidden')]],
      archSide: [['auto', s('homeSides')[0]], ['left', t('يسار', 'Left')], ['right', t('يمين', 'Right')]],
      homeBar: [['top', t('أعلى', 'Top')], ['bottom', t('أسفل', 'Bottom')]],
      prayerMode: [['all', t('كل المواقيت', 'All prayers')], ['current', t('الحالية فقط', 'Current only')], ['next', t('الصلاة التالية', 'Next prayer')], ['both', t('الحالية والقادمة', 'Current and next')], ['none', t('مخفية', 'Hidden')]],
      favouriteRows: uiContract.choices('appearance.favourites').map(function (value, index) { return [value, s('homeLayouts')[index]]; }),
      appearanceCycle: uiContract.choices('appearance.cycle').map(function (value, index) {
        return [Number(value), s('appearanceCycleChoices')[index]];
      })
    };
    if (key === 'background') {
      return uiContract.choices('appearance.background').map(function (id) {
        return {value: id === 'solid' ? 'plain' : id, label: s('backgroundNames')[D.backgroundLabelIds.indexOf(id)]};
      });
    }
    if (options[key]) { return options[key].map(function (v) { return {value: v[0], label: v[1]}; }); }
    return uiContract.choices('prayer.zone').map(function (value) {
      if (value === 'system') { return {value: '', label: t('توقيت التلفاز', 'TV time zone')}; }
      var offset = Number(value);
      return {value: value, label: 'UTC' + (offset < 0 ? '−' : '+') + Math.floor(Math.abs(offset) / 60) + ':' + (Math.abs(offset) % 60 < 10 ? '0' : '') + Math.abs(offset) % 60};
    });
  }
  function pickerTitle() {
    if (picker === 'country') { return t('الدولة', 'Country'); }
    if (picker === 'city') { return t('المدينة', 'City'); }
    if (picker === 'method') { return t('طريقة الحساب', 'Calculation method'); }
    if (picker === 'zone') { return t('التوقيت', 'Time zone'); }
    if (picker === 'bootInput') { return s('startupInput'); }
    if (/^offset-/.test(picker)) { return s('prayerNames')[Number(picker.slice(7))]; }
    return sectionName(section) || t('اختر', 'Choose');
  }
  function inlineValue(key) {
    if (key === 'lighting') { return A.lighting(prefs, currentAppearance().theme); }
    return /^offset-/.test(key) ? prefs.offsets[Number(key.slice(7))] : prefs[key === 'language' ? 'lang' : key];
  }
  function inlineControl(key) {
    var row = screen.querySelector('.settings-rows [data-action="' + key + '"][data-ui]');
    var id = row && row.getAttribute('data-ui');
    var kind = row && row.getAttribute('data-ui-kind');
    return id && (kind === 'number' && uiContract.numberEditor(id) === 'inline' || kind === 'choice' && uiContract.choiceEditor(id) === 'segments') ? id : null;
  }
  function openPicker(key) {
    picker = key; page = 0;
    var source = screen.querySelector('.settings-rows [data-action="' + (key === 'country' ? 'city' : key) + '"][data-ui]');
    if (source) { pickerControl = source.getAttribute('data-ui'); }
    else if (!((key === 'country' || key === 'city') && pickerControl === 'prayer.location')) { throw new Error('Missing UI editor binding: ' + key); }
    uiContract.bind(pickerControl, 'choice');
    var selected = key === 'country' ? A.city(prefs.city).countryEn : key === 'zone' ? prefs.utcOffset : key === 'testPrayer' ? testPrayer : prefs[key];
    var list = choices();
    if (key !== 'country') { choiceValues(pickerControl, list); }
    for (var i = 0; i < list.length; i++) { if (String(list[i].value) === String(selected === null ? '' : selected)) { page = Math.floor(i / 6); } }
    show('picker');
  }
  function changeInlineNumber(key, delta) {
    if (paletteStep(key)) { changePalette(key, delta); return; }
    var id = inlineControl(key); if (!id) { return; }
    var current = inlineValue(key), value;
    if (uiContract.control(id).kind === 'number') { value = uiContract.adjustNumber(id, current, delta); }
    else {
      var list = choices(key), index = 0;
      list.forEach(function (item, i) { if (String(item.value) === String(current)) { index = i; } });
      value = list[Math.max(0, Math.min(list.length - 1, index + delta))].value;
    }
    if (String(value) !== String(current)) { saveInline(key, value); }
  }
  function saveInline(key, value) {
    var changed = A.prefs(prefs);
    if (/^offset-/.test(key)) { changed.offsets[Number(key.slice(7))] = value; }
    else { changed[key === 'language' ? 'lang' : key] = value; }
    savePrefs(changed, key);
  }
  function savePrefs(next, focusAction, returnView, saved) {
    if (!loaded || busy || settingsConflict) { return; } busy = true;
    var conflictView = view === 'room-bearing' ? view : 'settings';
    screen.setAttribute('aria-busy', 'true'); companionUiState();
    request('savePrefs', {expected: prefs, prefs: next}, function (reply) {
      busy = false; screen.setAttribute('aria-busy', 'false');
      if (reply.returnValue) {
        if (saved) { saved(); }
        setPrefs(A.prefs(reply.prefs)); renderAfterSave(returnView || 'settings', focusAction);
        notify(reply.scheduleResult && !reply.scheduleResult.returnValue ? t('تم الحفظ لكن تعذر جدولة التنبيهات. راجع حالة الخدمة.', 'Saved, but alert scheduling failed. Check service status.') : t('تم الحفظ', 'Saved'));
      }
      else if (reply.conflicts && reply.conflicts.length) {
        settingsConflict = true; renderAfterSave(conflictView, 'reload-settings');
        notify(t('تغيرت الإعدادات على التلفاز. راجع القيم الحالية قبل إعادة التعديل.', 'Settings changed on the TV. Reload current values before editing again.'));
      }
      else { notify(t('لم تُحفظ الإعدادات. حاول مرة أخرى.', 'Settings were not saved. Please try again.'), reply.errorText); }
    });
  }
  function renderAfterSave(destination, focusAction) {
    if (returnContext && overlay.firstChild) {
      if (!returnContext.external) {
        returnContext.view = destination;
        returnContext.focus = focusAction;
      }
      return;
    }
    view = destination; render(focusAction);
  }
  function play(target, adhanInputMode) {
    if (!target) { show('inputs'); return; }
    input = target; lastError = null;
    var showVideo = tv && (!media || adhanInputMode) && !(document.hidden || document.webkitHidden);
    if (showVideo) {
      if (!adhanInputMode) { inputStarted = true; }
      video.style.display = 'block';
      video.pause(); while (video.firstChild) { video.removeChild(video.firstChild); }
      video.muted = false;
      if (adhanInputMode) {
        if (adhanInputMode === 'lower') { video.volume = 0.15; }
        if (adhanInputMode === 'mute' || video.volume !== 0.15) {
          video.muted = true;
          if (!video.muted) { releaseVideo(); return false; }
        }
      } else if (video.volume < 1) { video.volume = 1; }
      var source = document.createElement('source'); source.type = target.type; source.src = target.url;
      if (video.muted) { source.type += ';mediaOption=' + encodeURI(JSON.stringify({option: {mediaFormat: {type: 'video_only'}}})); }
      video.appendChild(source); video.load();
      var started = video.play();
      if (adhanInputMode && started && started.catch) {
        started.catch(function (error) { console.warn('Adhan video playback failed', error && error.message); if (media && media.kind === 'adhan' && video.firstChild === source) { hideAdhanInput(); } });
      }
    }
    report();
    return showVideo;
  }
  function discover(initial, retry) {
    request('inputs', {}, function (reply) {
      if (!reply.returnValue) {
        if (!retry) { setTimeout(function () { discover(initial, true); }, 1000); return; }
        notify(t('تعذر قراءة المداخل. افتح المداخل للتحديث.', 'Could not read inputs. Open Inputs to refresh.'), reply.errorText); show('home'); return;
      }
      inputs = reply.inputs.filter(function (item) { return !!A.input(item.id); });
      if (initial) {
        var target = prefs.bootToInput && inputs.some(function (item) { return item.id === prefs.bootInput; }) && A.input(prefs.bootInput);
        input = target || reply.current && A.input(reply.current.id);
        if (target) { play(target); show('input'); }
        else { inputStarted = false; releaseVideo(); show('home'); }
        consumeAlert();
      } else if (view === 'inputs') { render('refresh'); }
      if (reply.discoveryFailed) { notify(t('تعذر تحديث بعض المداخل؛ يمكنك المحاولة مجددًا.', 'Some inputs could not be refreshed. Please try again.')); }
    });
  }
  function releaseVideo() {
    video.pause();
    while (video.firstChild) { video.removeChild(video.firstChild); }
    video.removeAttribute('src'); if (tv) { video.load(); } video.style.display = 'none';
  }
  function hideAdhanInput() {
    releaseVideo();
    var action = overlay.querySelector('.call-input-sound');
    if (action && document.activeElement === action) { focusControl(overlay.querySelector('[data-action=dismiss-alert]')); }
    overlay.className = overlay.className.replace(' over-input', '');
  }
  function rememberContext() {
    var focused = document.activeElement, list = screen.querySelector('.voice-list') || screen.querySelector('.settings-rows');
    return {view: view, section: section, picker: picker, page: page, country: country, scroll: list ? list.scrollTop : 0,
      action: focused && focused.getAttribute('data-action'), value: focused && focused.getAttribute('data-value')};
  }
  function restoreContext() {
    var context = returnContext; returnContext = null;
    if (context && context.external && tv) {
      releaseVideo(); radioBeforeCall = false; report('hidden'); window.close(); return false;
    }
    if (!context) { show('input'); return; }
    section = context.section; picker = context.picker; page = context.page; country = context.country; view = context.view;
    render(context.focus || (context.action ? '[data-action="' + context.action + '"][data-value="' + escape(context.value || '') + '"]' : null));
    var list = screen.querySelector('.voice-list') || screen.querySelector('.settings-rows'); if (list && !context.focus) { list.scrollTop = context.scroll; }
    armDock();
  }
  function finishOverlay() {
    dismissOverlay();
    if (media && media.kind !== 'radio' && returnContext && !returnContext.external) { media.viewRestored = true; }
    restoreContext();
  }
  function mediaReport(event, detail) {
    if (media) { request('media', {kind: media.kind, event: event, time: isFinite(media.audio.currentTime) ? media.audio.currentTime : 0, detail: detail || ''}); }
  }
  function dismissOverlay() {
    clearTimeout(overlayTimer); overlay.innerHTML = '';
    var adhan = overlay.className.indexOf('adhan-overlay') >= 0; overlay.className = '';
    if (adhan) { paintTheme(currentLook(view === 'home')); }
    screen.style.visibility = ''; companionUiState(); }
  function releaseAudioVolume(item, callback) {
    var id = item.volumeId;
    request('audioVolume', {action: 'release', id: id}, function (reply) {
      if (!reply.returnValue && (!media || media === item && item.volumeId === id)) { notify(t('تعذر استعادة مستوى صوت التلفاز.', 'Could not restore the TV audio level.'), reply.errorText); }
      if (callback) { callback(); }
    });
  }
  function stopForInput() {
    radioBeforeCall = false; returnContext = null; media.viewRestored = false;
    stopAudio('stopped', true);
  }
  function stopAudio(reason, restore, detail) {
    if (!media) { if (restore) { finishOverlay(); } return; }
    mediaReport(reason || 'stopped', detail);
    var old = media; media = null; voicePreview = null; audioSerial++;
    clearTimeout(audioTimer); clearTimeout(mediaTimer); clearInterval(old.progressTimer); clearTimeout(old.deadline);
    old.audio.pause(); old.audio.removeAttribute('src'); old.audio.load();
    if (old.audio.parentNode) { old.audio.parentNode.removeChild(old.audio); }
    dismissOverlay();
    var restoreSerial = audioSerial, external = returnContext && returnContext.external;
    var keepCurrentView = !returnContext && (old.viewRestored || old.keepViewOnEnd && (reason === 'ended' || reason === 'error'));
    var keepView = returnContext ? returnContext.view !== 'input' : keepCurrentView && view !== 'input';
    if (restore && !external && !keepCurrentView && !(document.hidden || document.webkitHidden)) { restoreContext(); }
    refreshRadioPlayback();
    releaseAudioVolume(old, function () {
      if (restoreSerial !== audioSerial || media || !restore || document.hidden || document.webkitHidden) { return; }
      if (external && restoreContext() === false) { return; }
      mediaTimer = setTimeout(function () {
        if (restoreSerial !== audioSerial || media) { return; }
        if (radioBeforeCall && prefs.radioResume) { radioBeforeCall = false; startRadio(keepView); }
        else { radioBeforeCall = false; if (input || !keepView) { play(input); } }
      }, 450);
    });
  }
  function startAudio(kind, url, seconds, keepViewOnEnd) {
    if (media) { stopAudio('stopped', false); }
    var adhanInput = kind === 'adhan' && input && /^HDMI_[1-4]$/.test(input.id) ? input : null;
    // Legacy TVs ignore element mute and may change master volume during preparation.
    releaseVideo();
    var audio = document.createElement('audio'), serial = ++audioSerial, decoderReadyAt = Date.now() + 450;
    audio.setAttribute('preload', 'none'); audio.volume = prefs.volume / 100;
    var id = instance + '-' + (++volumeSerial);
    var item = {kind: kind, audio: audio, serial: serial, started: false, volumeId: id, keepViewOnEnd: keepViewOnEnd, viewRestored: false};
    media = item;
    refreshRadioPlayback();
    companionUiState();
    document.getElementById('stage').appendChild(audio);
    function active() { return media && media.serial === serial; }
    function failed(detail) {
      if (!active()) { return; }
      var staysOnPage = !returnContext && view !== 'input' && (item.viewRestored || item.keepViewOnEnd);
      stopAudio('error', true, detail);
      notify(staysOnPage ? t('تعذر تشغيل الصوت.', 'Audio could not play.')
        : t('تعذر تشغيل الصوت. تمت العودة للمدخل.', 'Audio could not play. Returning to input.'), detail);
    }
    function startPlayback() {
      clearTimeout(mediaTimer); clearTimeout(audioTimer);
      request('audioVolume', {action: 'prepare', id: id}, function (reply) {
        if (!active()) {
          request('audioVolume', {action: 'release', id: id}); return;
        }
        if (!reply.returnValue || ['tv', 'element'].indexOf(reply.mode) < 0) { failed(reply.errorText || 'Audio level unavailable'); return; }
        if (adhanInput && reply.mode === 'element') {
          var action = overlay.querySelector('.call-input-sound');
          if (play(adhanInput, action ? 'lower' : 'mute')) {
            if (action) {
              // shortcut: readback cannot confirm HDMI sound, automate escalation if webOS exposes actual output.
              if (video.muted) { action.textContent = s('adhanHideInput'); }
              overlay.className += ' over-input';
            }
            decoderReadyAt = Date.now() + 450;
          }
          adhanInput = null;
        }
        audio.volume = reply.mode === 'tv' ? 1 : prefs.volume / 100;
        if (kind !== 'radio') {
          item.deadline = setTimeout(function () { if (active()) { stopAudio('stopped', true); } }, (seconds || (prefs.callClose ? prefs.callClose * 60 : 600)) * 1000);
        }
        // Wait for the decoder handoff; only this prepared owner may start playback.
        mediaTimer = setTimeout(function () {
          if (!active()) { return; }
          audio.src = url; audio.load();
          try { var started = audio.play(); if (started && started.catch) { started.catch(function (error) { console.warn('Audio playback failed', error && error.message); failed(error.message); }); } }
          catch (error) { console.warn('Audio playback failed', error && error.message); failed(error.message); }
          if (active() && !item.started) {
            audioTimer = setTimeout(function () { failed('Audio did not start within 15 seconds'); }, 15000);
          }
        }, Math.max(0, decoderReadyAt - Date.now()));
      });
    }
    audio.addEventListener('playing', function () {
      if (!active()) { return; } media.started = true; clearTimeout(audioTimer); mediaReport('playing');
      var status = overlay.querySelector('[data-audio-status]') || screen.querySelector('[data-radio-status]');
      if (status) { status.textContent = playbackStatus(true); }
    });
    audio.addEventListener('error', function () { failed('Media error ' + (audio.error ? audio.error.code : 'unknown')); });
    audio.addEventListener('ended', function () {
      if (!active()) { return; } mediaReport('ended');
      if (kind === 'radio') { stopAudio('ended', true); }
      else if (!seconds && prefs.callClose > 0 && kind === 'adhan') {
        releaseAudioVolume(item);
        var status = overlay.querySelector('[data-audio-status]'); if (status) { status.textContent = t('انتهى الأذان', 'Adhan finished'); }
      } else { stopAudio('ended', true); }
    });
    var progressCount = 0;
    media.progressTimer = setInterval(function () {
      if (!active()) { return; }
      progressCount++;
      if (progressCount === 2 || progressCount === 15) { mediaReport('progress'); }
      if (progressCount >= 15) { clearInterval(media.progressTimer); }
    }, 1000);
    mediaReport('loading');
    startPlayback();
  }
  function startRadio(keepView) {
    radioBeforeCall = false; dismissOverlay(); startAudio('radio', A.station(prefs.station).url, 0, keepView); if (!keepView) { show('radio'); }
  }
  function radioPlaying() { return !!media && media.kind === 'radio'; }
  function playbackStatus(playing) { return playing ? t('جارٍ التشغيل', 'Playing') : t('متوقفة', 'Stopped'); }
  function radioToggle() {
    var playing = radioPlaying(), control = uiContract.bind(playing ? 'radio.stop' : 'radio.play', 'action');
    return button(playing ? 'radio-stop' : 'radio-play', escape(controlLabel(control)), '', '', '', control);
  }
  function refreshRadioPlayback() {
    var playing = radioPlaying(), status = screen.querySelector('[data-radio-status]');
    if (status) { status.textContent = playbackStatus(playing); }
    var toggle = screen.querySelector('[data-radio-toggle]');
    if (toggle) {
      var focused = toggle.contains(document.activeElement);
      toggle.innerHTML = radioToggle();
      if (focused) { focusControl(toggle.querySelector('button')); }
    }
    var control = screen.querySelector('[data-action=radioPlayback]');
    if (!control) { return; }
    control.setAttribute('aria-checked', String(playing));
    control.querySelector('.switch').className = 'value switch' + (playing ? ' on' : '');
  }
  // A local view preference, independent of the TV setup and the active decoder.
  var roundCall = false;
  try { roundCall = !!window.localStorage && window.localStorage.getItem('miqat-adhan-frame') === 'circle'; }
  catch (error) { console.warn('Adhan frame unavailable', error); }
  function callBackground(prayer) {
    var theme = homeAppearance().theme, colors = colorsFor(theme, prefs.customPalette);
    var mode = backgroundMode(theme, prefs.background, prefs.preset);
    if (mode === 'miqat_signature') {
      var shade = theme === 'custom' ? gradient(customShade(colors)) + ',' : '';
      return ' style="' + escape('background-image:' + shade + skyline(colors, prayer)) + '"';
    }
    return backgroundAttributes(theme, mode, new Date(), true, colors);
  }
  function callFrame() {
    var outer = roundCall ? 'M300 3 A297 297 0 1 1 300 597 A297 297 0 1 1 300 3Z' : D.mihrab.outer;
    var inner = roundCall ? 'M300 13 A287 287 0 1 1 300 587 A287 287 0 1 1 300 13Z' : D.mihrab.inner;
    return '<svg class="call-frame" viewBox="0 0 600 ' + (roundCall ? 600 : 900) + '" aria-hidden="true">' +
      '<path class="outer" d="' + outer + '"/>' +
      '<path class="inner" d="' + inner + '"/>' +
      (roundCall ? '<circle cx="510" cy="90" r="6" fill="currentColor"/>' : '') + '</svg>';
  }
  function adhanMarkup(alert, label) {
    return '<div class="alert-content"' + callBackground(alert.prayer) + '><div class="call-art" data-round="' + roundCall + '">' +
      callFrame() + '</div><section class="call-column">' +
      '<div class="call-verse" lang="ar" dir="rtl">' + escape(D.sacred.adhanCall) + '</div><p class="call-label">' + (alert.test ? t('اختبار الأذان', 'Adhan test') : t('حان وقت الصلاة', 'Time for prayer')) +
      '</p><div class="call-name">' + escape(label) + '</div><div class="call-time">' + digits(clock(alert.prayerTime || new Date())) + '</div>' +
      button('dismiss-alert', t('إغلاق', 'Close'), '', 'call-dismiss') +
      '<p class="call-status" data-audio-status>' + t('جارٍ تحميل الصوت…', 'Loading audio…') + '</p></section></div>' +
      button('quiet-input', s('adhanMuteInput'), '', 'call-input-sound', '', uiContract.bind('adhan.quiet-input', 'action'));
  }
  function startAlert(alert) {
    if ([0, 2, 3, 4, 5].indexOf(alert.prayer) < 0 || ['banner', 'card', 'adhan', 'spoken', 'announcement'].indexOf(alert.mode) < 0) { return; }
    cancelOnline();
    var audible = ['adhan', 'spoken', 'announcement'].indexOf(alert.mode) >= 0, hadAudio = !!media;
    var changedInput = alert.input && (!input || input.id !== alert.input);
    if (!returnContext || !overlay.firstChild) {
      returnContext = alert.returnToPrevious ? {external: true} : rememberContext();
    }
    if (alert.input && A.input(alert.input)) { input = A.input(alert.input); }
    if (audible && media && media.kind === 'radio') { radioBeforeCall = true; }
    if (media && (audible || alert.test)) { stopAudio('stopped', false); }
    dismissOverlay();
    if (!audible && (!media || alert.test) || view === 'input') { show('input'); }
    clearTimeout(noticeTimer); document.getElementById('notice').style.display = 'none';
    if (!audible && !media && (hadAudio || changedInput)) { play(input); }
    var title = alert.mode === 'banner' || alert.mode === 'card' || alert.mode === 'spoken' ? t('اقترب موعد صلاة ', 'Prayer approaching: ') : t('حان الآن موعد صلاة ', 'It is time for ');
    var label = s('prayerNames')[alert.prayer], isFriday = A.wall(new Date(), prefs).getUTCDay() === 5;
    if (isFriday && alert.prayer === 2) { label = t('الجمعة', 'Jumuah'); }
    if (audible) {
      var file;
      if (alert.mode === 'adhan') { file = 'audio/adhan/' + (alert.prayer === 0 ? prefs.fajrVoice : prefs.voice) + '.mp3'; }
      else { file = 'audio/announce/' + (alert.mode === 'spoken' ? 'before_' : 'now_') + (isFriday && alert.prayer === 2 ? 'jumuah' : ['fajr', '', 'dhuhr', 'asr', 'maghrib', 'isha'][alert.prayer]) + '.mp3'; }
      startAudio(alert.mode, file, alert.test && !alert.full ? 12 : 0);
    }
    var reminder = alert.mode === 'banner' || (!alert.test && alert.mode === 'spoken');
    var largeReminder = alert.mode === 'card' || (!alert.test && prefs.largeCard && reminder);
    overlay.className = audible && !reminder ? 'audio-overlay' : largeReminder ? 'card-overlay' : 'banner-overlay';
    if (alert.mode === 'adhan') {
      overlay.className += ' adhan-overlay'; screen.style.visibility = 'hidden';
      paintTheme(currentLook(true));
      overlay.innerHTML = adhanMarkup(alert, label);
    } else {
      overlay.innerHTML = '<div class="alert-content"><section class="alert-box' + (reminder && !largeReminder ? ' banner-box' : '') + '"><p class="eyebrow">' + (alert.test ? t('اختبار · ميقات', 'Test · Miqat') : t('تذكير بالصلاة', 'Prayer reminder')) +
      '</p><h1>' + title + prayerLabel(alert.prayer, label) + '</h1><p>' + escape(A.city(prefs.city)[language()]) + ' · ' + digits(clock(alert.prayerTime || new Date())) +
      '</p>' + (audible ? '<p data-audio-status>' + t('جارٍ تحميل الصوت…', 'Loading audio…') + '</p>' : '') +
      button('dismiss-alert', audible ? t('إيقاف والعودة', 'Stop & return') : t('إغلاق', 'Dismiss')) + '</section></div>';
    }
    sizeUi(); companionUiState();
    focusControl(overlay.querySelector('button'));
    if (!audible) { overlayTimer = setTimeout(finishOverlay, alert.test ? 16000 : 20000); }
  }
  function consumeAlert() {
    if (!loaded || !pendingLaunch || pendingLaunch === seenLaunch) { return; }
    var id = pendingLaunch, cold = coldAlert; seenLaunch = id; coldAlert = false;
    request('takeAlert', {id: id}, function (reply) {
      if (reply.returnValue) { if (cold) { reply.alert.returnToPrevious = true; } startAlert(reply.alert); }
    });
  }
  function activate(action, value) {
    if (overlay.firstChild) {
      if (action === 'dismiss-alert') { if (media && media.kind !== 'radio') { stopAudio('stopped', true); } else { finishOverlay(); } return; }
      if (action === 'quiet-input' && video.firstChild) {
        if (!video.muted) {
          video.muted = true;
          if (video.muted) { overlay.querySelector('.call-input-sound').textContent = s('adhanHideInput'); return; }
        }
        hideAdhanInput();
        return;
      }
      return;
    }
    if (busy) { return; }
    armDock();
    if (view === 'apps' && action === 'favourites-menu' && A.app(value)) {
      favouriteMenu = {app: value, replacing: false}; show('favourites'); return;
    }
    if (view === 'favourites' && /^favourites[.-]/.test(action)) { activateFavourite(action, value); return; }
    if (action === 'room-bearing' && (view === 'settings' || view === 'prayer-day')) {
      if (!loaded) { return; }
      roomDraft = {facing: qiblaRules.initialFacing(prefs.facing), parent: view};
      show('room-bearing', 'room-confirm'); return;
    }
    if (view === 'room-bearing' && action === 'room-cancel') {
      var parent = roomDraft.parent;
      roomDraft = null; show(parent, 'room-bearing'); return;
    }
    if (view === 'room-bearing' && action === 'room-confirm') {
      var room = A.prefs(prefs);
      room.facing = roomDraft.facing;
      savePrefs(room, 'room-bearing', roomDraft.parent, function () { roomDraft = null; }); return;
    }
    if (action === 'companion') { pairingMessage = ''; startCompanion(); show('pairing', 'pairing-back'); return; }
    if (action === 'pairing-back') { show('settings', 'companion'); return; }
    if (action === 'about' && view === 'settings') {
      aboutScroll = screen.querySelector('.settings-rows').scrollTop;
      show('about', 'about-back'); return;
    }
    if (action === 'about-back') { closeAbout(); return; }
    if (action === 'about-changelog' || action === 'about-credits') { aboutText = action.slice(6); show('about-text', 'about-text-back'); return; }
    if (action === 'about-updates' && view === 'about') { checkForUpdates(); return; }
    if (action === 'about-text-back') { show('about', 'about-' + aboutText); return; }
    if (action === 'pairing-retry') { stopCompanion(); startCompanion(); render('pairing-back'); return; }
    if (['pairing-open', 'pairing-cancel', 'pairing-approve', 'pairing-reject', 'pairing-revoke'].indexOf(action) >= 0) { pairingAction(action.slice(8), value); return; }
    if (action === 'reload-settings' && settingsConflict) {
      var roomParent = view === 'room-bearing' ? roomDraft.parent : null;
      busy = true; request('status', {}, function (reply) {
        busy = false;
        if (!reply.returnValue) { notify(t('تعذر تحميل الإعدادات.', 'Could not load settings.'), reply.errorText); return; }
        setPrefs(A.prefs(reply.state.prefs));
        startup = !!(reply.state.startup && reply.state.startup.enabled);
        clearAppearance(); roomDraft = null; settingsConflict = false;
        renderAfterSave(roomParent || 'settings', roomParent ? 'room-bearing' : null);
      });
      return;
    }
    if (inlineControl(action)) { return; }
    if (action === 'online-prayer' || action === 'online-retry') { checkOnline(); return; }
    if (action === 'online-back') { show('settings', 'online-prayer'); return; }
    if (voicePreview && action !== 'preview-voice') { stopAudio('stopped', true); }
    if (action === 'apps-back') { show('home', 'apps'); return; }
    if (action === 'settings-back') {
      if (section === 'adhan-screen') { section = adhanScreenControl.section; render('adhan-screen'); }
      else if (section === 'offsets') { section = offsetsControl.section; render('offsets'); }
      else { show(settingsParent, 'settings'); }
      return;
    }
    if (action === 'carousel') {
      if (value === 'preset') { changeAppearance(value, 0); }
      if (appearanceDraft) { focusControl(screen.querySelector('[data-action=appearance-apply]')); }
      return;
    }
    if (action === 'carousel-step') { var step = value.split(':'); changeAppearance(step[0], Number(step[1])); return; }
    if (action === 'palette-own') {
      changeAppearance('theme', D.themes.length); focusControl(screen.querySelector('[data-action=palette-accent]')); return;
    }
    if (paletteStep(action)) { if (appearanceDraft) { focusControl(screen.querySelector('[data-action=appearance-apply]')); } return; }
    if (action === 'appearance-cancel') { if (appearanceDraft) { dropAppearance(); } return; }
    if (action === 'appearance-customize') { appearanceAdvanced = !appearanceAdvanced; render(action); return; }
    if (action === 'appearance-apply') {
      if (!appearanceDraft) { return; }
      savePrefs(previewAppearance(), appearanceFocus, null, function () { clearAppearance(); homeRotation = null; });
      return;
    }
    if (action === 'reset-layout') {
      var layout = A.prefs(prefs);
      ['mode', 'homeLayout', 'archSide', 'homeBar', 'prayerMode', 'favouriteRows'].forEach(function (key) { layout[key] = A.defaults[key]; });
      savePrefs(layout, 'reset-layout'); return;
    }
    if (action === 'preview-voice') {
      if (!A.voice(value)) { return; }
      if (voicePreview === value) { stopAudio('stopped', true); return; }
      returnContext = rememberContext();
      startAudio('adhan', 'audio/adhan/' + value + '.mp3', 12); voicePreview = value;
      var scroll = returnContext.scroll; render('[data-action=preview-voice][data-value="' + value + '"]');
      screen.querySelector('.voice-list').scrollTop = scroll; return;
    }
    if (['input', 'home', 'settings', 'inputs', 'bar', 'prayer-day', 'radio', 'apps'].indexOf(action) >= 0) {
      if (action === 'input' && media) { stopForInput(); return; }
      if (action === 'input' && !input) { show('inputs'); discover(false); return; }
      if (action === 'settings' && view !== 'picker' && view !== 'settings') { settingsParent = view === 'apps' ? 'apps' : 'home'; }
      if (action === 'prayer-day') { dayParent = view === 'apps' || view === 'settings' ? view : 'home'; }
      show(action, action === 'settings' && view === 'picker' ? picker === 'country' ? 'city' : picker : null);
      if (action === 'inputs') { discover(false); } return;
    }
    var next = A.prefs(prefs);
    if (action === 'section') { changeSection(value); render(firstSettingsRow); return; }
    if (action === 'adhanCircle') {
      roundCall = !roundCall;
      try { localStorage.setItem('miqat-adhan-frame', roundCall ? 'circle' : 'mihrab'); }
      catch (error) { console.warn('Adhan frame change not saved', error); }
      render(action);
      return;
    }
    if (action === 'tests') { section = 'tests'; show('settings', firstSettingsRow); return; }
    if (action === 'offsets') { section = 'offsets'; render(); return; }
    if (action === 'adhan-screen') { section = 'adhan-screen'; render(); return; }
    if (action === 'reset-offsets') { next.offsets = [0, 0, 0, 0, 0, 0]; savePrefs(next, action); return; }
    if (action === 'bell') { if (!prayerRules.isPrayer(Number(value))) { return; } next.bells[Number(value)] = !next.bells[Number(value)]; savePrefs(next, '[data-action=bell][data-value="' + value + '"]', 'prayer-day'); return; }
    if (['automatic', 'adhan', 'largeCard', 'remindVoice', 'announce', 'radioResume', 'quickLabels', 'bootToInput', 'skyMotion', 'counterclockwise', 'prayerGlow', 'focusLighting', 'reduceMotion'].indexOf(action) >= 0) {
      next[action] = !next[action]; savePrefs(next, action); return;
    }
    if (action === 'hanafi') { next.hanafi = !next.hanafi; savePrefs(next, action); }
    if (action === 'city') { openPicker('country'); }
    if (['method', 'zone', 'voice', 'fajrVoice', 'station', 'testPrayer', 'remind', 'callClose', 'digits', 'clock', 'dockPosition',
      'dockAutoHide', 'bootInput'].indexOf(action) >= 0) { openPicker(action); }
    if (action === 'next' || action === 'previous') { page += action === 'next' ? 1 : -1; render(); }
    if (action === 'choose') {
      if (!choices().some(function (item) { return String(item.value) === String(value); })) { throw new Error('Unknown offered UI value'); }
      if (picker !== 'country') { choiceValues(pickerControl, [{value: value}]); }
      if (picker === 'country') { country = value; openPicker('city'); return; }
      if (picker === 'testPrayer') { testPrayer = Number(value); show('settings'); return; }
      if (picker === 'city') { next.city = value; next.method = null; next.hanafi = A.city(value).hanafi; }
      else if (picker === 'method') { next.method = value || null; }
      else if (picker === 'zone') { next.utcOffset = value === '' ? null : Number(value); }
      else { next[picker] = typeof A.defaults[picker] === 'number' ? Number(value) : value; }
      savePrefs(next, picker);
    }
    if (action === 'startup') {
      if (!loaded) { return; } busy = true;
      request('setStartup', {enabled: !startup}, function (reply) {
        busy = false; if (typeof reply.enabled === 'boolean') { startup = reply.enabled; }
        render('startup');
        if (!reply.returnValue) { notify(t('تعذر تحديث التشغيل التلقائي.', 'Could not update automatic startup.'), reply.errorText || 'Startup activity failed'); }
      });
    }
    if (action === 'select-input') {
      if (media) { radioBeforeCall = false; stopAudio('stopped', false); }
      busy = true; request('selectInput', {id: value}, function (reply) {
        busy = false;
        if (reply.returnValue) { play(A.input(value)); show('input'); }
        else { notify(t('تعذر حفظ المدخل.', 'Could not save the input.'), reply.errorText); }
      });
    }
    if (action === 'refresh') { discover(false); }
    if (action === 'clock-view') { show('clock'); }
    if (action === 'radioPlayback') {
      if (radioPlaying()) {
        radioBeforeCall = false; returnContext = rememberContext(); stopAudio('stopped', true);
      } else { startRadio(true); }
      return;
    }
    if (action === 'radio-play') { startRadio(); }
    if (action === 'radio-stop') { radioBeforeCall = false; returnContext = rememberContext(); stopAudio('stopped', true); }
    if (action === 'home-city') { settingsParent = 'home'; section = 'prayer'; show('settings'); openPicker('country'); }
    if (action === 'radio-settings') { section = 'radio'; show('settings'); openPicker('station'); }
    if (/^test-(banner|card|adhan|full|spoken|announcement)$/.test(action)) {
      startAlert({mode: action === 'test-full' ? 'adhan' : action.slice(5), prayer: testPrayer, test: true, full: action === 'test-full'});
    }
    if (action === 'test-background') {
      request('testAlert', {mode: 'adhan', prayer: testPrayer}, function (reply) {
        if (reply.returnValue) { show('input'); notify(t('اختبار الأذان بعد ٣٠ ثانية', 'Adhan test in 30 seconds')); }
        else { notify(t('تعذر جدولة الاختبار', 'Could not schedule the test'), reply.errorText); }
      });
    }
    if (action === 'cancel-test') { request('cancelTest', {}, function (reply) { notify(reply.returnValue ? t('تم إلغاء الاختبار', 'Test cancelled') : t('تعذر الإلغاء', 'Could not cancel')); }); }
    if (action === 'native-app' || action === 'tv-settings') {
      if (busy) { return; } busy = true;
      request('launchApp', {id: action === 'tv-settings' ? 'com.palm.app.settings' : value}, function (reply) {
        busy = false;
        if (!reply.returnValue) { notify(t('تعذر فتح تطبيق التلفاز', 'Could not open the TV app'), reply.errorText); }
      });
    }
    if (action === 'health') {
      request('status', {}, function (reply) {
        var state = reply.state || {};
        notify(t('التشغيل التلقائي: ', 'Auto-start: ') + onOff(!!(state.startup && state.startup.enabled)) + ' · ' +
          t('التنبيه التالي: ', 'Next alert: ') + (state.alarm ? digits(clock(state.alarm.time)) : t('لا يوجد', 'None')) +
          (state.alarmResult && !state.alarmResult.returnValue ? ' · ' + t('خطأ في الجدولة', 'Scheduling error') : ''));
      });
    }
    if (action === 'exit') {
      if (!input) { if (tv) { window.close(); } return; }
      busy = true; request('exitToInput', {id: input.id}, function (reply) {
        busy = false;
        if (reply.returnValue) { video.pause(); if (tv) { window.close(); } }
        else { notify(t('تعذر الخروج إلى المدخل. استخدم زر المداخل في الريموت.', 'Could not return to the input. Use the remote’s Input button.'), reply.errorText); }
      });
    }
  }
  var screen = document.getElementById('screen'), video = document.getElementById('input-video');
  var overlay = document.getElementById('overlay');
  document.getElementById('stage').addEventListener('click', function (event) {
    if (overlay.firstChild ? !overlay.contains(event.target) : busy) { return; }
    var stepTarget = event.target;
    while (stepTarget && stepTarget !== document.getElementById('stage')) {
      var card = stepTarget.getAttribute && stepTarget.getAttribute('data-card');
      if (card) {
        while (stepTarget && stepTarget.tagName !== 'BUTTON') { stepTarget = stepTarget.parentNode; }
        if (stepTarget) {
          var key = stepTarget.getAttribute('data-value'), list = choices(key);
          changeAppearance(key, carouselIndex(list, card) - carouselIndex(list, currentAppearance()[key]));
        }
        return;
      }
      var swatch = stepTarget.getAttribute && stepTarget.getAttribute('data-swatch');
      if (swatch) {
        while (stepTarget && stepTarget.tagName !== 'BUTTON') { stepTarget = stepTarget.parentNode; }
        if (stepTarget) { pickColor(stepTarget.getAttribute('data-action'), Number(swatch)); }
        return;
      }
      if (String(stepTarget.className).indexOf('hue-track') >= 0) {
        var track = stepTarget.getBoundingClientRect(), share = (event.clientX - track.left) / track.width;
        pickColor(stepTarget.parentNode.getAttribute('data-action'), Math.round((language() === 'ar' ? 1 - share : share) * 359));
        return;
      }
      var choiceIndex = stepTarget.getAttribute && stepTarget.getAttribute('data-choice-index');
      if (choiceIndex !== null && choiceIndex !== undefined) {
        while (stepTarget && stepTarget.tagName !== 'BUTTON') { stepTarget = stepTarget.parentNode; }
        var choiceKey = stepTarget && stepTarget.getAttribute('data-action');
        if (choiceKey && inlineControl(choiceKey)) {
          saveInline(choiceKey, choices(choiceKey)[Number(choiceIndex)].value);
        }
        return;
      }
      var delta = stepTarget.getAttribute && stepTarget.getAttribute('data-number-step');
      if (delta !== null && delta !== undefined) {
        while (stepTarget && stepTarget.tagName !== 'BUTTON') { stepTarget = stepTarget.parentNode; }
        if (stepTarget) { changeInlineNumber(stepTarget.getAttribute('data-action'), Number(delta)); }
        return;
      }
      stepTarget = stepTarget.parentNode;
    }
    var el = event.target;
    while (el && el !== document.getElementById('stage') && el.tagName !== 'BUTTON') { el = el.parentNode; }
    if (el && el.tagName === 'BUTTON') { activate(el.getAttribute('data-action'), el.getAttribute('data-value')); }
    else if (view === 'input' && !overlay.firstChild) { show('bar'); }
  });
  document.addEventListener('mousedown', function () { pointerDown = true; }, true);
  document.addEventListener('mouseup', function () { pointerDown = false; }, true);
  window.addEventListener('blur', function () { pointerDown = false; sidebarKey = 0; cancelAppHold(); updateFocusLighting(null, true); });
  window.addEventListener('focus', function () { updateFocusLighting(document.activeElement); });
  document.addEventListener('blur', function (event) { updateFocusLighting(event.relatedTarget); }, true);
  document.addEventListener('focus', function (event) { updateFocusLighting(event.target); }, true);
  screen.addEventListener('scroll', function (event) {
    if (view !== 'home' || event.target !== screen.firstElementChild) { return; }
    var layers = event.target.querySelectorAll('.home-focus-light, .home-shade'), top = event.target.scrollTop + 'px';
    for (var i = 0; i < layers.length; i++) { layers[i].style.top = top; }
  }, true);
  document.addEventListener('keyup', function (event) {
    if (event.keyCode === sidebarKey) { sidebarKey = 0; }
    if (event.keyCode === 13 && pressedApp) {
      var app = pressedApp, shortPress = appHoldTimer !== null;
      cancelAppHold();
      if (shortPress && view === 'apps' && document.activeElement === app) { app.click(); }
    }
  });
  screen.addEventListener('focus', function (event) {
    var id = Number(event.target.getAttribute('data-home-focus'));
    if (view === 'home' && id >= homeNavigation.FIRST_APP && id < homeNavigation.FIRST_APP + homeAppCount) { lastHomeApp = id; }
    // Moving a pointer target between mousedown and mouseup loses its click.
    if (pointerDown) { return; }
    if (view === 'settings' && event.target.getAttribute('data-action') === 'section') {
      var focusedSection = event.target.getAttribute('data-value');
      if (focusedSection !== section) { changeSection(focusedSection); render(); return; }
    }
    var factor = window['tv.miqat:core'].tv.miqat.core.UiScale.percent(prefs.uiScale) / 100;
    if (factor <= 1.1 && view !== 'settings' && view !== 'favourites') { return; }
    var page = screen.firstElementChild;
    if (view === 'home' && event.target.getAttribute('data-action') === 'apps') { page.scrollTop = page.scrollHeight; }
    if (view === 'home' && String(event.target.parentNode.className).indexOf('home-quick') >= 0) { page.scrollTop = 0; }
    // Native focus scrolling exposes the button box; leave room for its painted ring too.
    var parent = event.target.parentNode;
    while (parent && parent !== screen) {
      if (parent.scrollHeight > parent.clientHeight && getComputedStyle(parent).overflowY === 'auto') {
        var box = event.target.getBoundingClientRect(), frame = parent.getBoundingClientRect(), edge = 12 * factor;
        if (box.top < frame.top + edge) { parent.scrollTop -= (frame.top + edge - box.top) / factor; }
        else if (box.bottom > frame.bottom - edge) { parent.scrollTop += (box.bottom - frame.bottom + edge) / factor; }
      }
      parent = parent.parentNode;
    }
  }, true);
  function focusable(el) { return !el.disabled && el.getAttribute('tabindex') !== '-1' && el.offsetWidth > 0; }
  // The city sits in the countdown panel, past the outer edge of the shared Home grid.
  function moveHomeGrid(from, horizontal, logicalHorizontal, vertical) {
    var location = homeNavigation.LOCATION, onRight = prefs.archSide === 'right' || prefs.archSide === 'auto' && language() === 'ar';
    if (from === location) {
      return vertical < 0 ? homeNavigation.TODAY : vertical > 0 || horizontal === (onRight ? -1 : 1) ? homeNavigation.initial(homeAppCount, 0) : from;
    }
    var to = homeNavigation.move(from, homeAppCount, 0, favouriteLayout(prefs).columns, lastHomeApp, logicalHorizontal, vertical, !!homeNodes[homeNavigation.WATCH_INPUT]);
    return to === from && horizontal === (onRight ? 1 : -1) ? location : to;
  }
  // Settings rows are one column. Cancel and Apply sit above its first row.
  function moveSettingsRow(current, vertical) {
    var rows = Array.prototype.filter.call(screen.querySelectorAll('.settings-rows button'), focusable);
    var index = rows.indexOf(current), inBar = current && current.parentNode.className === 'appearance-bar';
    if (inBar) { if (vertical > 0) { focusControl(rows[0]); } return vertical > 0; }
    if (index < 0) { return false; }
    if (index + vertical < 0) {
      if (appearanceDraft) { focusControl(screen.querySelector('[data-action=appearance-apply]')); }
      return !!appearanceDraft;
    }
    if (rows[index + vertical]) { focusControl(rows[index + vertical]); }
    return true;
  }
  function move(horizontal, vertical, logicalHorizontal) {
    var current = document.activeElement;
    if (view === 'about-text' && vertical) {
      var text = screen.querySelector('.about-text');
      text.scrollTop += vertical * Math.round(text.clientHeight * 0.6);
      return;
    }
    if (view === 'pairing' && vertical) {
      var column = Array.prototype.filter.call(screen.querySelectorAll('[data-action=pairing-back], .pairing-controls button'), function (button) {
        return !button.disabled && button.getAttribute('tabindex') !== '-1';
      });
      var index = column.indexOf(current), next = index < 0 ? 0 : Math.max(0, Math.min(column.length - 1, index + vertical));
      if (column[next]) { focusControl(column[next]); }
      return;
    }
    if (view === 'home' || view === 'apps') {
      if (view === 'apps') {
        var from = current && current.getAttribute('data-app-focus');
        var appTarget = allAppsNavigation.move(from === null ? allAppsNavigation.NONE : Number(from), appNodes.length, 0, logicalHorizontal, vertical);
        if (appNodes[appTarget]) { focusControl(appNodes[appTarget]); }
        return;
      }
      var target = centeredHome() ? homeNavigation.dockMove(homeNodes.indexOf(current), homeAppCount,
        !!homeNodes[homeNavigation.WATCH_INPUT], lastHomeApp, logicalHorizontal, vertical) : moveHomeGrid(homeNodes.indexOf(current), horizontal, logicalHorizontal, vertical);
      if (homeNodes[target] && !homeNodes[target].disabled) { focusControl(homeNodes[target]); }
      return;
    }
    if (view === 'settings' && vertical && moveSettingsRow(current, vertical)) { return; }
    var items = screen.querySelectorAll('button');
    if (!current || current.tagName !== 'BUTTON') { if (items[0]) { focusControl(items[0]); } return; }
    var from = current.getBoundingClientRect(), x = (from.left + from.right) / 2, y = (from.top + from.bottom) / 2;
    var best = null, score = Infinity;
    for (var i = 0; i < items.length; i++) {
      if (items[i] === current || !focusable(items[i])) { continue; }
      var rect = items[i].getBoundingClientRect(), dx = (rect.left + rect.right) / 2 - x, dy = (rect.top + rect.bottom) / 2 - y;
      var primary = horizontal ? horizontal * dx : vertical * dy;
      var secondary = Math.abs(horizontal ? dy : dx);
      if (primary > 1 && secondary < primary * 2 && primary + secondary * 3 < score) { score = primary + secondary * 3; best = items[i]; }
    }
    if (best) { focusControl(best); }
  }
  document.addEventListener('keydown', function (event) {
    var key = event.keyCode;
    if ([13, 27, 37, 38, 39, 40, 461, 413].indexOf(key) < 0) { return; }
    event.preventDefault();
    if (busy && !overlay.firstChild) { return; }
    var horizontal = key === 37 ? -1 : key === 39 ? 1 : 0;
    var vertical = key === 38 ? -1 : key === 40 ? 1 : 0;
    var logicalHorizontal = language() === 'ar' ? -horizontal : horizontal;
    if (key !== 13 && pressedApp) { cancelAppHold(); }
    armDock();
    if (key === 413) { if (media) { radioBeforeCall = false; stopAudio('stopped', true); } return; }
    if (overlay.firstChild) {
      if (key === 461 || key === 27) { activate('dismiss-alert'); }
      else if (key === 13) { var focusedOverlay = document.activeElement; if (focusedOverlay && overlay.contains(focusedOverlay) && focusedOverlay.tagName === 'BUTTON') { focusedOverlay.click(); } }
      else if (vertical) {
        var overlayButtons = Array.prototype.filter.call(overlay.querySelectorAll('button'), function (button) { return button.offsetWidth > 0; });
        var index = overlayButtons.indexOf(document.activeElement) + vertical;
        if (overlayButtons.length) { focusControl(overlayButtons[Math.max(0, Math.min(index, overlayButtons.length - 1))]); }
      }
      return;
    }
    if (view === 'room-bearing') {
      if (key === 27 || key === 461) { activate('room-cancel'); return; }
      if (!settingsConflict && (horizontal || vertical)) { adjustRoomBearing(vertical ? -vertical : horizontal, !!vertical); return; }
    }
    var inlineKey = document.activeElement && document.activeElement.getAttribute('data-action');
    if (key === 13 && pressedApp) { return; }
    if (key === 13 && view === 'apps' && inlineKey === 'native-app') {
      pressedApp = document.activeElement;
      appHoldTimer = setTimeout(function () {
        appHoldTimer = null;
        if (view === 'apps' && document.activeElement === pressedApp) {
          activate('favourites-menu', pressedApp.getAttribute('data-value'));
        }
      }, APP_HOLD_MS);
      return;
    }
    if (view === 'favourites' && horizontal) { return; }
    if (view === 'settings' && inlineKey === 'section' && vertical) {
      if (!event.repeat && sidebarKey !== key) {
        sidebarKey = key;
        var nextSection = sections.indexOf(section) + vertical;
        if (nextSection < 0) { focusControl(screen.querySelector('[data-action=settings-back]')); }
        else if (nextSection < sections.length) {
          focusControl(screen.querySelector('[data-action=section][data-value=' + sections[nextSection] + ']'));
        }
      }
      return;
    }
    if (view === 'settings' && horizontal && inlineKey && (inlineControl(inlineKey) || paletteStep(inlineKey))) {
      changeInlineNumber(inlineKey, logicalHorizontal); return;
    }
    if (view === 'settings' && horizontal && inlineKey === 'carousel') {
      changeAppearance(document.activeElement.getAttribute('data-value'), logicalHorizontal); return;
    }
    if (key === 461 || key === 27) {
      if (voicePreview) { stopAudio('stopped', true); }
      if (view === 'favourites') { activate('favourites.cancel'); }
      else if (view === 'settings' && appearanceDraft) { dropAppearance(); }
      else if (view === 'picker' && picker === 'city') { openPicker('country'); }
      else if (view === 'picker') { activate('settings'); }
      else if (view === 'settings' && section === 'adhan-screen') { section = adhanScreenControl.section; render('adhan-screen'); }
      else if (view === 'settings' && section === 'offsets') { section = offsetsControl.section; render('offsets'); }
      else if (view === 'settings' && document.activeElement && ['section', 'settings-back'].indexOf(document.activeElement.getAttribute('data-action')) < 0) { render('[data-action=section][data-value=' + section + ']'); }
      else if (view === 'apps') { show('home', 'apps'); }
      else if (view === 'settings') { show(settingsParent, 'settings'); }
      else if (view === 'prayer-day') { show(dayParent, 'prayer-day'); }
      else if (view === 'online-prayer') { show('settings', 'online-prayer'); }
      else if (view === 'pairing') { show('settings', 'companion'); }
      else if (view === 'about') { closeAbout(); }
      else if (view === 'about-text') { activate('about-text-back'); }
      else {
        var backView = ['settings', 'inputs', 'prayer-day', 'radio', 'apps'].indexOf(view) >= 0 ? 'home' : view === 'input' ? 'bar' : 'input';
        if (backView === 'input' && media) { stopForInput(); } else { show(backView); }
      }
    }
    else if (view === 'input') { show('bar'); }
    else if (key === 13) { if (document.activeElement && document.activeElement.tagName === 'BUTTON') { document.activeElement.click(); } }
    else { move(horizontal, vertical, logicalHorizontal); }
  });
  video.addEventListener('error', function () {
    if (media && media.kind === 'adhan' && video.firstChild) { hideAdhanInput(); }
    if (media || !video.firstChild || document.hidden || document.webkitHidden) { return; }
    notify(t('تعذر عرض المدخل. اضغط OK لاختيار مدخل آخر.', 'Input playback failed. Press OK to choose another input.'), 'Media error ' + (video.error ? video.error.code : 'unknown'));
  });
  function visibility() {
    if (document.hidden || document.webkitHidden) {
      cancelAppHold();
      stopSystemFormats();
      stopCompanion();
      if (view === 'pairing') { render(); }
      cancelOnline();
      var restoreEditor = returnContext && !returnContext.external &&
        (returnContext.focus || returnContext.view === 'room-bearing' || returnContext.view === 'favourites');
      if (!restoreEditor) { returnContext = null; }
      radioBeforeCall = false;
      if (media) { stopAudio('stopped', false); }
      dismissOverlay();
      if (restoreEditor) { restoreContext(); }
      releaseVideo(); report('hidden');
    } else {
      refreshSystemFormats();
      if (input && !media && (inputStarted || view === 'input' || view === 'bar')) { play(input); }
      if (view === 'online-prayer') { render('online-back'); }
      updateClock(); report(); startCompanion();
    }
    updateFocusLighting(document.activeElement);
  }
  document.addEventListener('visibilitychange', visibility);
  document.addEventListener('webkitvisibilitychange', visibility);
  document.addEventListener('webOSLocaleChange', refreshSystemFormats);
  window.addEventListener('pagehide', stopSystemFormats);
  window.addEventListener('beforeunload', stopSystemFormats);
  window.addEventListener('pagehide', stopCompanion);
  window.addEventListener('beforeunload', stopCompanion);
  function launched(event) {
    var p = event.detail || {};
    if (typeof p === 'string') { try { p = JSON.parse(p); } catch (error) { console.warn('Launch parameters unreadable'); p = {}; } }
    if (typeof p.alertId === 'string' && p.alertId.length < 120) { pendingLaunch = p.alertId; consumeAlert(); }
    else if (loaded && !media) { discover(true); }
  }
  document.addEventListener('webOSRelaunch', launched);
  document.addEventListener('webOSLaunch', launched);
  if (tv && window.PalmSystem && PalmSystem.launchParams) { launched({detail: PalmSystem.launchParams}); }
  function scale() {
    var ratio = Math.min(window.innerWidth / 1920, window.innerHeight / 1080);
    document.getElementById('stage').style.webkitTransform = 'scale(' + ratio + ')';
    document.getElementById('stage').style.transform = 'scale(' + ratio + ')';
  }
  window.addEventListener('resize', scale); scale();
  if (!tv) { document.getElementById('preview').style.display = 'block'; }
  // Saved once as ordinary choices, so the switches and paired phones show what this TV does.
  function stillOlderTv() {
    var mark = 'miqat-older-tv-still';
    try {
      if (!olderTv || localStorage.getItem(mark)) { return; }
      if (!prefs.skyMotion && !prefs.prayerGlow) { localStorage.setItem(mark, '1'); return; }
    } catch (error) { console.warn('Motion default unavailable', error); return; }
    var next = A.prefs(prefs); next.skyMotion = next.prayerGlow = false; busy = true;
    request('savePrefs', {expected: prefs, prefs: next}, function (reply) {
      busy = false;
      if (!reply.returnValue) { return; }
      localStorage.setItem(mark, '1'); setPrefs(A.prefs(reply.prefs));
      var stage = document.getElementById('stage');
      stage.setAttribute('data-sky-motion', String(prefs.skyMotion)); stage.setAttribute('data-prayer-glow', String(prefs.prayerGlow));
    });
  }
  function load(retry) {
    request('status', {}, function (reply) {
      if (!reply.returnValue) {
        if (!retry) { setTimeout(function () { load(true); }, 1000); return; }
        show('home'); notify(t('تعذر تحميل الإعدادات. أعد فتح المشغل للمحاولة.', 'Settings could not be loaded. Reopen the launcher to retry.'), reply.errorText); return;
      }
      try { setPrefs(A.prefs(reply.state.prefs)); } catch (error) { console.warn('Saved settings unreadable', error && error.message); show('home'); notify(t('تعذر قراءة الإعدادات المحفوظة.', 'Saved settings could not be read.'), error.message); return; }
      startup = !!(reply.state.startup && reply.state.startup.enabled); loaded = true;
      stillOlderTv();
      refreshSystemFormats();
      if (!reply.state.startup) {
        request('setStartup', {enabled: true}, function (result) {
          startup = !!result.enabled;
          if (view === 'settings' && section === 'device') { render('startup'); }
          if (!result.returnValue) { notify(t('تعذر تحديث التشغيل التلقائي.', 'Could not update automatic startup.'), result.errorText); }
        });
      }
      startCompanion();
      if (reply.state.pendingAlert && !reply.state.pendingAlert.displayedAt) { pendingLaunch = reply.state.pendingAlert.id; coldAlert = true; }
      request('audioVolume', {action: 'recover', id: instance + '-0'}, function (result) {
        if (!result.returnValue) { notify(t('تعذر استعادة مستوى صوت التلفاز.', 'Could not restore the TV audio level.'), result.errorText); }
        discover(true);
      });
      if (prefs.automatic) { request('syncAlerts', {}, function (result) { if (!result.returnValue) { notify(t('تعذر جدولة التنبيهات', 'Could not schedule alerts'), result.errorText); } }); }
    });
  }
  load(false); setInterval(tick, 1000);
}(window, document));
