/*
 * Origin-scoped Notification and navigator.permissions polyfill bridged over
 * window.GVoiceNativeBridge, plus a Generator.prototype.next depth-scoped hook
 * on ClientFlags so Google Voice's async-generator permission check is not
 * blocked by "mobileclient" while synchronous mobile layout checks keep it.
 */
(function () {
  function normalizePerm(raw) {
    if (raw === 'granted' || raw === 'denied') return raw;
    return 'default';
  }

  function toPermissionsApiState(perm) {
    if (perm === 'granted') return 'granted';
    if (perm === 'denied') return 'denied';
    return 'prompt';
  }

  function createSimpleEvent(type) {
    if (typeof Event === 'function') {
      return new Event(type);
    }
    var ev = document.createEvent('Event');
    ev.initEvent(type, false, false);
    return ev;
  }

  if (window.__gvoiceWvNotifPolyfillInit) {
    if (
      window.__gvoiceWvNotifPerm &&
      typeof window.__gvoiceWvSetNotificationPermission === 'function'
    ) {
      window.__gvoiceWvSetNotificationPermission(window.__gvoiceWvNotifPerm);
    }
    return;
  }
  window.__gvoiceWvNotifPolyfillInit = true;

  var currentPerm = normalizePerm(window.__gvoiceWvNotifPerm);
  var seq = 0;
  var reqSeq = 0;
  var activeMap = {};
  var activeOrder = [];
  var pendingRequests = {};
  var permStatusEntries = [];

  function postToBridge(payloadObj) {
    var bridge = window.GVoiceNativeBridge;
    if (!bridge || typeof bridge.postMessage !== 'function') {
      return false;
    }
    try {
      bridge.postMessage(JSON.stringify(payloadObj));
      return true;
    } catch (_) {
      return false;
    }
  }

  function dispatchPermStatusChange() {
    var nextApiState = toPermissionsApiState(currentPerm);
    for (var i = 0; i < permStatusEntries.length; i++) {
      var entry = permStatusEntries[i];
      if (entry.lastState !== nextApiState) {
        entry.lastState = nextApiState;
        entry.status.dispatchEvent(createSimpleEvent('change'));
      }
    }
  }

  function resolvePendingRequest(reqId, perm) {
    var pending = pendingRequests[reqId];
    if (!pending) return;
    delete pendingRequests[reqId];
    if (pending.timer) {
      clearTimeout(pending.timer);
    }
    var normalized = normalizePerm(perm);
    if (typeof pending.callback === 'function') {
      try {
        pending.callback(normalized);
      } catch (_) {}
    }
    try {
      pending.resolve(normalized);
    } catch (_) {}
  }

  window.__gvoiceWvSetNotificationPermission = function (perm) {
    var normalized = normalizePerm(perm);
    window.__gvoiceWvNotifPerm = normalized;
    if (normalized !== currentPerm) {
      currentPerm = normalized;
      dispatchPermStatusChange();
    }
  };

  window.__gvoiceWvResolvePermissionRequest = function (reqId, perm) {
    window.__gvoiceWvSetNotificationPermission(perm);
    resolvePendingRequest(reqId, perm);
  };

  window.__gvoiceWvDispatchNotificationClick = function (notifKey) {
    var instance = notifKey ? activeMap[notifKey] : null;
    if (!instance) return false;
    delete activeMap[notifKey];
    try {
      if (typeof window.focus === 'function') {
        window.focus();
      }
    } catch (_) {}
    try {
      instance.dispatchEvent(createSimpleEvent('click'));
      return true;
    } catch (_) {
      return false;
    }
  };

  function setupBridgeIncomingListener() {
    var bridge = window.GVoiceNativeBridge;
    if (!bridge || typeof bridge.addEventListener !== 'function') return;
    bridge.addEventListener('message', function (event) {
      var raw = event && event.data;
      if (typeof raw !== 'string') return;
      try {
        var msg = JSON.parse(raw);
        if (!msg || typeof msg !== 'object') return;
        if (msg.type === 'permission') {
          window.__gvoiceWvResolvePermissionRequest(msg.requestId, msg.permission);
        } else if (msg.type === 'click') {
          window.__gvoiceWvDispatchNotificationClick(msg.notifKey);
        }
      } catch (_) {}
    });
  }
  setupBridgeIncomingListener();

  function createPermissionStatus() {
    var listeners = [];
    var onchangeFn = null;
    var status = {
      get state() {
        return toPermissionsApiState(currentPerm);
      },
      get name() {
        return 'notifications';
      },
      get onchange() {
        return onchangeFn;
      },
      set onchange(fn) {
        onchangeFn = typeof fn === 'function' ? fn : null;
      },
      addEventListener: function (type, listener, options) {
        if (type !== 'change' || !listener) return;
        for (var i = 0; i < listeners.length; i++) {
          if (listeners[i].fn === listener) return;
        }
        var once = !!(options && typeof options === 'object' && options.once);
        listeners.push({ fn: listener, once: once });
      },
      removeEventListener: function (type, listener) {
        if (type !== 'change') return;
        for (var i = listeners.length - 1; i >= 0; i--) {
          if (listeners[i].fn === listener) {
            listeners.splice(i, 1);
          }
        }
      },
      dispatchEvent: function (event) {
        if (!event || event.type !== 'change') return true;
        if (typeof onchangeFn === 'function') {
          try {
            onchangeFn.call(status, event);
          } catch (_) {}
        }
        var snapshot = listeners.slice();
        for (var i = 0; i < snapshot.length; i++) {
          var item = snapshot[i];
          if (item.once) {
            status.removeEventListener('change', item.fn);
          }
          try {
            if (typeof item.fn === 'function') {
              item.fn.call(status, event);
            } else if (item.fn && typeof item.fn.handleEvent === 'function') {
              item.fn.handleEvent(event);
            }
          } catch (_) {}
        }
        return true;
      },
    };
    permStatusEntries.push({
      status: status,
      lastState: toPermissionsApiState(currentPerm),
    });
    return status;
  }

  if (typeof navigator !== 'undefined' && navigator.permissions && typeof navigator.permissions.query === 'function') {
    var origPermQuery = navigator.permissions.query.bind(navigator.permissions);
    navigator.permissions.query = function (descriptor) {
      if (descriptor && descriptor.name === 'notifications') {
        return Promise.resolve(createPermissionStatus());
      }
      return origPermQuery(descriptor);
    };
  }

  function GVoiceNotification(title, options) {
    if (!(this instanceof GVoiceNotification)) {
      return new GVoiceNotification(title, options);
    }

    var self = this;
    var opts = options && typeof options === 'object' ? options : {};
    var notifKey = 'gv-n-' + (++seq);
    var resolvedTag =
      opts.tag != null && String(opts.tag).length > 0
        ? String(opts.tag)
        : 'gv:' + notifKey;
    var listenerMap = {};
    var handlerProps = {
      onclick: null,
      onclose: null,
      onerror: null,
      onshow: null,
    };

    self.title = title != null ? String(title) : '';
    self.body = opts.body != null ? String(opts.body) : '';
    self.icon = opts.icon != null ? String(opts.icon) : '';
    self.tag = resolvedTag;
    self.requireInteraction = !!opts.requireInteraction;
    self.silent = !!opts.silent;

    function defineHandlerProp(propName) {
      Object.defineProperty(self, propName, {
        get: function () {
          return handlerProps[propName];
        },
        set: function (fn) {
          handlerProps[propName] = typeof fn === 'function' ? fn : null;
        },
        enumerable: true,
        configurable: true,
      });
    }

    defineHandlerProp('onclick');
    defineHandlerProp('onclose');
    defineHandlerProp('onerror');
    defineHandlerProp('onshow');

    self.addEventListener = function (type, listener, options) {
      if (!type || !listener) return;
      var list = listenerMap[type];
      if (!list) {
        list = [];
        listenerMap[type] = list;
      }
      for (var i = 0; i < list.length; i++) {
        if (list[i].fn === listener) return;
      }
      var once = !!(options && typeof options === 'object' && options.once);
      list.push({ fn: listener, once: once });
    };

    self.removeEventListener = function (type, listener) {
      var list = type && listenerMap[type];
      if (!list) return;
      for (var i = list.length - 1; i >= 0; i--) {
        if (list[i].fn === listener) {
          list.splice(i, 1);
        }
      }
    };

    self.dispatchEvent = function (event) {
      if (!event || !event.type) return true;
      var type = event.type;
      var propHandler = handlerProps['on' + type];
      if (typeof propHandler === 'function') {
        try {
          propHandler.call(self, event);
        } catch (_) {}
      }
      var list = listenerMap[type];
      if (list && list.length) {
        var snapshot = list.slice();
        for (var i = 0; i < snapshot.length; i++) {
          var item = snapshot[i];
          if (item.once) {
            self.removeEventListener(type, item.fn);
          }
          try {
            if (typeof item.fn === 'function') {
              item.fn.call(self, event);
            } else if (item.fn && typeof item.fn.handleEvent === 'function') {
              item.fn.handleEvent(event);
            }
          } catch (_) {}
        }
      }
      return true;
    };

    self.close = function () {
      delete activeMap[notifKey];
      postToBridge({
        type: 'close',
        notifKey: notifKey,
        tag: resolvedTag,
      });
      self.dispatchEvent(createSimpleEvent('close'));
    };

    activeMap[notifKey] = self;
    activeOrder.push(notifKey);
    while (activeOrder.length > 100) {
      var oldest = activeOrder.shift();
      if (oldest) delete activeMap[oldest];
    }

    postToBridge({
      type: 'show',
      notifKey: notifKey,
      title: self.title,
      body: self.body,
      tag: resolvedTag,
      requireInteraction: self.requireInteraction,
    });
  }

  Object.defineProperty(GVoiceNotification, 'permission', {
    get: function () {
      return currentPerm;
    },
    enumerable: true,
    configurable: true,
  });

  GVoiceNotification.requestPermission = function (callback) {
    if (currentPerm === 'granted') {
      if (typeof callback === 'function') {
        try {
          callback('granted');
        } catch (_) {}
      }
      return Promise.resolve('granted');
    }

    return new Promise(function (resolve) {
      var reqId = 'perm-' + (++reqSeq);
      var timer = setTimeout(function () {
        resolvePendingRequest(reqId, currentPerm);
      }, 60000);

      pendingRequests[reqId] = {
        resolve: resolve,
        callback: callback,
        timer: timer,
      };

      var sent = postToBridge({
        type: 'request_permission',
        requestId: reqId,
      });

      if (!sent) {
        resolvePendingRequest(reqId, currentPerm);
      }
    });
  };

  try {
    Object.defineProperty(window, 'Notification', {
      value: GVoiceNotification,
      writable: true,
      configurable: true,
    });
  } catch (_) {
    try {
      window.Notification = GVoiceNotification;
    } catch (__) {}
  }

  if (typeof globalThis !== 'undefined' && globalThis.Notification !== GVoiceNotification) {
    try {
      Object.defineProperty(globalThis, 'Notification', {
        value: GVoiceNotification,
        writable: true,
        configurable: true,
      });
    } catch (_) {
      try {
        globalThis.Notification = GVoiceNotification;
      } catch (__) {}
    }
  }

  var genDepth = 0;

  try {
    var genProto = Object.getPrototypeOf(Object.getPrototypeOf((function* () {})()));
    if (genProto && typeof genProto.next === 'function') {
      var origGenNext = genProto.next;
      genProto.next = function () {
        genDepth++;
        try {
          return origGenNext.apply(this, arguments);
        } finally {
          genDepth--;
        }
      };
    }
  } catch (_) {}

  function patchClientFlagsArray(cf) {
    if (!Array.isArray(cf)) return;
    for (var i = 0; i < cf.length; i++) {
      var arr = cf[i];
      if (!Array.isArray(arr) || arr.indexOf('mobileclient') < 0) continue;
      if (arr.__gvwvPatched || Object.isFrozen(arr)) return;
      try {
        Object.defineProperty(arr, '__gvwvPatched', {
          value: true,
          enumerable: false,
          configurable: true,
          writable: true,
        });
        Object.defineProperty(arr, 'indexOf', {
          value: function (searchElement, fromIndex) {
            if (searchElement === 'mobileclient' && genDepth > 0) {
              return -1;
            }
            return Array.prototype.indexOf.call(this, searchElement, fromIndex);
          },
          enumerable: false,
          configurable: true,
          writable: true,
        });
      } catch (_) {}
      return;
    }
  }

  function defineInterceptedProp(obj, prop, onValue) {
    if (!obj || (typeof obj !== 'object' && typeof obj !== 'function')) return;
    try {
      var desc = Object.getOwnPropertyDescriptor(obj, prop);
      if (desc && desc.get && desc.get.__gvwvWrapped) {
        onValue(obj[prop]);
        return;
      }
      if (desc && !desc.configurable) {
        onValue(obj[prop]);
        return;
      }
      var current = obj[prop];
      if (current !== undefined) {
        onValue(current);
      }
      var getter = function () {
        return current;
      };
      getter.__gvwvWrapped = true;
      Object.defineProperty(obj, prop, {
        configurable: true,
        enumerable: desc ? desc.enumerable : true,
        get: getter,
        set: function (nextVal) {
          current = nextVal;
          onValue(nextVal);
        },
      });
    } catch (_) {}
  }

  function wrapSoyProto(sp) {
    if (sp && typeof sp === 'object') {
      defineInterceptedProp(sp, 'ClientFlags', patchClientFlagsArray);
    }
  }

  function wrapGvObj(gv) {
    if (gv && typeof gv === 'object') {
      defineInterceptedProp(gv, 'soyProto', wrapSoyProto);
    }
  }

  defineInterceptedProp(window, '_gv', wrapGvObj);

  function patchClientFlagsIfPresent() {
    try {
      patchClientFlagsArray(
        window._gv && window._gv.soyProto && window._gv.soyProto.ClientFlags
      );
    } catch (_) {}
  }

  document.addEventListener('DOMContentLoaded', patchClientFlagsIfPresent, { once: true });
  window.addEventListener('load', patchClientFlagsIfPresent, { once: true });
  if (document.readyState === 'complete') {
    patchClientFlagsIfPresent();
  }
})();
