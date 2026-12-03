(function () {
  var VIEWPORT_ID = 'gvoice-wv-viewport';
  var CSS_ID = 'gvoice-wv-mobile-css';

  function ensureViewport() {
    var parent = document.head || document.documentElement;
    if (!parent) return;
    if (!document.getElementById(VIEWPORT_ID)) {
      var meta = document.createElement('meta');
      meta.id = VIEWPORT_ID;
      meta.name = 'viewport';
      meta.content = 'width=device-width, initial-scale=1.0, maximum-scale=5.0';
      parent.appendChild(meta);
    }
  }

  function extractRouteName() {
    var path = window.location.pathname || '';
    var match = path.match(/^\/u\/\d+\/([a-z0-9_-]+)/i) || path.match(/^\/([a-z0-9_-]+)/i);
    return match ? match[1].toLowerCase() : '';
  }

  function syncLayoutState() {
    ensureViewport();
    var root = document.documentElement;
    if (!root) return;

    var routeName = extractRouteName();
    root.dataset.gvwvRoute = routeName;

    var hasItem = false;
    try {
      hasItem = new URLSearchParams(window.location.search).has('itemId');
    } catch (_) {
      hasItem = window.location.search.indexOf('itemId=') >= 0;
    }
    root.dataset.gvwvDetailOpen = hasItem ? 'true' : 'false';

    var threadLists = document.querySelectorAll('gv-thread-list');
    for (var i = 0; i < threadLists.length; i++) {
      var listEl = threadLists[i];
      delete listEl.dataset.gvwvCollapsibleList;
      var parent = listEl.parentElement;
      var hasSibling = parent && parent.children && parent.children.length > 1;
      var containsDetail = !!listEl.querySelector(
        'gv-thread-details, gv-call-log-item-detail, gv-voicemail-content, gv-message-list, gv-call-details, gv-voicemail-details, textarea'
      );
      if (hasSibling && !containsDetail) {
        listEl.dataset.gvwvCollapsibleList = 'true';
      }
    }

    var sidebars = document.querySelectorAll('gv-call-sidebar');
    for (var j = 0; j < sidebars.length; j++) {
      var sidebar = sidebars[j];
      delete sidebar.dataset.gvwvIdleSidebar;
      delete sidebar.dataset.gvwvActiveCall;
      var hasActiveCallUi = !!sidebar.querySelector(
        'gv-incoming-call, gv-in-call-button-panel, gv-in-call-remote-party, gv-in-call-status, gv-redial-panel, button[gv-test-id="in-call-end-call"], button[gv-test-id="in-call-pickup-call"], [aria-label*="Hang up" i], [aria-label*="End call" i], [aria-label*="Leave call" i], [aria-label*="Answer call" i], [aria-label*="Decline" i]'
      );
      if (hasActiveCallUi) {
        sidebar.dataset.gvwvActiveCall = 'true';
      } else {
        sidebar.dataset.gvwvIdleSidebar = 'true';
      }
    }
  }

  if (window.__gvoiceWvMobileInit) {
    if (typeof window.__gvoiceWvSync === 'function') {
      window.__gvoiceWvSync();
    }
    return;
  }

  window.__gvoiceWvMobileInit = true;
  window.__gvoiceWvSync = syncLayoutState;

  var rafPending = false;
  function scheduleSync() {
    if (rafPending) return;
    rafPending = true;
    var schedule = window.requestAnimationFrame || function (cb) { return setTimeout(cb, 16); };
    schedule(function () {
      rafPending = false;
      if (window.__gvoiceWvMobileInit) {
        syncLayoutState();
      }
    });
  }

  if (!window.__gvoiceWvHistoryPatched) {
    window.__gvoiceWvHistoryPatched = true;
    var origPush = history.pushState;
    var origReplace = history.replaceState;
    history.pushState = function () {
      var res = origPush.apply(this, arguments);
      scheduleSync();
      return res;
    };
    history.replaceState = function () {
      var res = origReplace.apply(this, arguments);
      scheduleSync();
      return res;
    };
    window.addEventListener('popstate', scheduleSync);
    window.addEventListener('DOMContentLoaded', scheduleSync);
  }

  var observer = null;
  if (typeof MutationObserver !== 'undefined' && document.documentElement) {
    observer = new MutationObserver(scheduleSync);
    observer.observe(document.documentElement, { childList: true, subtree: true });
  }

  window.__gvoiceWvDisableMobile = function () {
    window.__gvoiceWvMobileInit = false;
    if (observer) {
      observer.disconnect();
      observer = null;
    }
    var styleEl = document.getElementById(CSS_ID);
    if (styleEl && styleEl.parentNode) styleEl.parentNode.removeChild(styleEl);
    var vpEl = document.getElementById(VIEWPORT_ID);
    if (vpEl && vpEl.parentNode) vpEl.parentNode.removeChild(vpEl);
    if (document.documentElement) {
      delete document.documentElement.dataset.gvwvRoute;
      delete document.documentElement.dataset.gvwvDetailOpen;
    }
    var collapsible = document.querySelectorAll('[data-gvwv-collapsible-list]');
    for (var i = 0; i < collapsible.length; i++) {
      delete collapsible[i].dataset.gvwvCollapsibleList;
    }
    var sidebars = document.querySelectorAll('[data-gvwv-idle-sidebar]');
    for (var j = 0; j < sidebars.length; j++) {
      delete sidebars[j].dataset.gvwvIdleSidebar;
    }
    var activeSidebars = document.querySelectorAll('[data-gvwv-active-call]');
    for (var k = 0; k < activeSidebars.length; k++) {
      delete activeSidebars[k].dataset.gvwvActiveCall;
    }
  };

  syncLayoutState();
})();
