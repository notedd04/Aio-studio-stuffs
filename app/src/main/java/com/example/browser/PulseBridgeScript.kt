package com.example.browser

object PulseBridgeScript {

    fun buildDocumentStartScript(
        blockMediaInitially: Boolean,
        blockTelemetryInitially: Boolean,
        saveDataInitially: Boolean
    ): String = """
        (function() {
          if (window.__studioPulseInstalled) return;
          window.__studioPulseInstalled = true;

          var bridge = window.StudioPulseBridge;
          if (!bridge) return;

          var STILLWATER_SAFETY_MS = 8000;

          window.__spPolicy = {
            blockMedia: $blockMediaInitially,
            blockTelemetry: $blockTelemetryInitially,
            saveData: $saveDataInitially,
            frozen: false
          };

          window.__spFrozenLocks = new Set();
          var inFlightFreezeRequests = 0;
          var domRunActive = false;

          var origDateNow = Date.now.bind(Date);
          var origPerfNow = (window.performance && window.performance.now)
            ? window.performance.now.bind(window.performance)
            : function() { return origDateNow(); };

          var origSetTimeout = window.setTimeout.bind(window);
          var origClearTimeout = window.clearTimeout.bind(window);
          var origSetInterval = window.setInterval.bind(window);
          var origRAF = window.requestAnimationFrame ? window.requestAnimationFrame.bind(window) : null;

          var deferredTimeouts = [];
          var canceledTimeoutIds = new Set();
          var fakeTimeoutSeq = 100000;
          var activeRealTimers = Object.create(null);

          // Stillwater virtualized clock state: subtracts frozen time so sites perceive instant network
          var totalFrozenMs = 0;
          var freezeStartedAtPerf = 0;
          var wasFrozen = false;
          var safetyThawTimer = null;

          function isLogicFrozen() {
            if (domRunActive) return false;
            return window.__spPolicy.frozen || window.__spFrozenLocks.size > 0 || inFlightFreezeRequests > 0;
          }

          function currentFrozenOffset() {
            if (freezeStartedAtPerf > 0) {
              return totalFrozenMs + Math.max(0, origPerfNow() - freezeStartedAtPerf);
            }
            return totalFrozenMs;
          }

          function syncFrozenTransition() {
            var nowFrozen = isLogicFrozen();
            if (nowFrozen && !wasFrozen) {
              wasFrozen = true;
              freezeStartedAtPerf = origPerfNow();
              try { bridge.onStillwaterHoldChanged(true); } catch (e) {}
              if (safetyThawTimer) origClearTimeout(safetyThawTimer);
              safetyThawTimer = origSetTimeout(function() {
                safetyThawTimer = null;
                forceSafetyThaw();
              }, STILLWATER_SAFETY_MS);
            } else if (!nowFrozen && wasFrozen) {
              wasFrozen = false;
              if (freezeStartedAtPerf > 0) {
                totalFrozenMs += Math.max(0, origPerfNow() - freezeStartedAtPerf);
                freezeStartedAtPerf = 0;
              }
              if (safetyThawTimer) {
                origClearTimeout(safetyThawTimer);
                safetyThawTimer = null;
              }
              try { bridge.onStillwaterHoldChanged(false); } catch (e) {}
              flushDeferredTimeouts();
            }
          }

          function forceSafetyThaw() {
            window.__spPolicy.frozen = false;
            window.__spFrozenLocks.clear();
            inFlightFreezeRequests = 0;
            syncFrozenTransition();
          }

          // Virtualize Date.now & performance.now so JS timeouts never trigger during Stillwater pauses
          try {
            Date.now = function() {
              return Math.floor(origDateNow() - currentFrozenOffset());
            };
          } catch (e) {}

          if (window.performance && window.performance.now) {
            try {
              Object.defineProperty(window.performance, 'now', {
                configurable: true,
                value: function() {
                  return Math.max(0, origPerfNow() - currentFrozenOffset());
                }
              });
            } catch (e) {}
          }

          function flushDeferredTimeouts() {
            if (isLogicFrozen() || deferredTimeouts.length === 0) return;
            var batch = deferredTimeouts.splice(0, deferredTimeouts.length);
            for (var i = 0; i < batch.length; i++) {
              (function(entry) {
                if (canceledTimeoutIds.has(entry.id)) {
                  canceledTimeoutIds.delete(entry.id);
                  return;
                }
                origSetTimeout(function() {
                  if (canceledTimeoutIds.has(entry.id)) return;
                  if (typeof entry.fn === 'function') {
                    entry.fn.apply(window, entry.args);
                  } else if (typeof entry.fn === 'string') {
                    try { (0, eval)(entry.fn); } catch (e) {}
                  }
                }, Math.min(entry.delay || 0, 50));
              })(batch[i]);
            }
          }

          window.__setPulseFrozen = function(frozen) {
            window.__spPolicy.frozen = !!frozen;
            syncFrozenTransition();
          };

          window.__setPulseGateLock = function(gateId, locked) {
            if (locked) {
              window.__spFrozenLocks.add(gateId);
            } else {
              window.__spFrozenLocks.delete(gateId);
            }
            syncFrozenTransition();
          };

          // Pause JS timers (>25ms) & polling intervals during Stillwater while keeping <=25ms UI paints smooth
          window.setTimeout = function(fn, delay) {
            var d = Number(delay) || 0;
            var args = Array.prototype.slice.call(arguments, 2);
            if (d <= 25) {
              return origSetTimeout.apply(window, arguments);
            }
            var virtualId = ++fakeTimeoutSeq;
            if (isLogicFrozen()) {
              deferredTimeouts.push({ id: virtualId, fn: fn, delay: d, args: args });
              return virtualId;
            }
            var realId = origSetTimeout(function() {
              delete activeRealTimers[virtualId];
              if (canceledTimeoutIds.has(virtualId)) {
                canceledTimeoutIds.delete(virtualId);
                return;
              }
              if (isLogicFrozen()) {
                deferredTimeouts.push({ id: virtualId, fn: fn, delay: 0, args: args });
                return;
              }
              if (typeof fn === 'function') {
                fn.apply(window, args);
              } else if (typeof fn === 'string') {
                try { (0, eval)(fn); } catch (e) {}
              }
            }, d);
            activeRealTimers[virtualId] = realId;
            return virtualId;
          };

          window.clearTimeout = function(id) {
            canceledTimeoutIds.add(id);
            if (activeRealTimers[id]) {
              origClearTimeout(activeRealTimers[id]);
              delete activeRealTimers[id];
            } else {
              origClearTimeout(id);
            }
          };

          window.setInterval = function(fn, delay) {
            var args = Array.prototype.slice.call(arguments, 2);
            return origSetInterval(function() {
              if (isLogicFrozen()) return;
              if (typeof fn === 'function') return fn.apply(window, args);
            }, delay);
          };

          if (origRAF) {
            window.requestAnimationFrame = function(cb) {
              return origRAF(function(ts) {
                var virtualTs = Math.max(0, ts - currentFrozenOffset());
                if (isLogicFrozen()) {
                  origSetTimeout(function() {
                    if (!isLogicFrozen()) {
                      origRAF(function(t2) { cb(Math.max(0, t2 - currentFrozenOffset())); });
                    } else {
                      deferredTimeouts.push({
                        id: ++fakeTimeoutSeq,
                        fn: function() { cb(window.performance.now()); },
                        delay: 0,
                        args: []
                      });
                    }
                  }, 120);
                  return;
                }
                return cb(virtualTs);
              });
            };
          }

          if (window.__spPolicy.saveData) {
            try {
              Object.defineProperty(navigator, 'connection', {
                configurable: true,
                get: function() {
                  return {
                    saveData: true,
                    effectiveType: '2g',
                    downlink: 0.25,
                    rtt: 450,
                    addEventListener: function() {},
                    removeEventListener: function() {}
                  };
                }
              });
            } catch (e) {}
          }

          window.__spPendingGates = Object.create(null);
          window.__spActiveAborts = new Set();
          window.__spSockets = new Set();
          window.__spEventSources = new Set();
          window.__haloUserMediaUnlock = false;
          var gateSeq = 0;

          window.__updatePulsePolicy = function(blockMedia, blockTelemetry, saveData) {
            window.__spPolicy.blockMedia = !!blockMedia;
            window.__spPolicy.blockTelemetry = !!blockTelemetry;
            window.__spPolicy.saveData = !!saveData;
            if (window.__spPolicy.blockMedia) {
              hushEnforceMediaElements();
            }
          };

          window.__resolvePulseGate = function(gateId, allowed, reason) {
            window.__spFrozenLocks.delete(gateId);
            var resolver = window.__spPendingGates[gateId];
            if (resolver) {
              delete window.__spPendingGates[gateId];
              resolver({ allowed: !!allowed, reason: reason || '' });
            }
            syncFrozenTransition();
          };

          window.__studioPulseCutStreams = function() {
            window.__haloUserMediaUnlock = false;
            window.__spActiveAborts.forEach(function(ctrl) {
              try { ctrl.abort('HALO Hush cut'); } catch (e) {}
            });
            window.__spActiveAborts.clear();
            window.__spSockets.forEach(function(ws) {
              try { ws.close(1000, 'HALO Hush cut'); } catch (e) {}
            });
            window.__spSockets.clear();
            window.__spEventSources.forEach(function(es) {
              try { es.close(); } catch (e) {}
            });
            window.__spEventSources.clear();
            hushEnforceMediaElements();
            reportStreamCount();
          };

          function reportStreamCount() {
            try {
              var count = window.__spActiveAborts.size + window.__spSockets.size + window.__spEventSources.size;
              bridge.onActiveStreamCountChanged(count);
            } catch (e) {}
          }

          function requestGate(url, method, kind) {
            return new Promise(function(resolve) {
              var id = 'g_' + (++gateSeq) + '_' + origDateNow();
              window.__spPendingGates[id] = resolve;
              window.__spFrozenLocks.add(id);
              syncFrozenTransition();
              var gateGuard = origSetTimeout(function() {
                if (window.__spPendingGates[id]) {
                  window.__resolvePulseGate(id, true, '8s safety thaw');
                }
              }, STILLWATER_SAFETY_MS);
              try {
                var wrappedResolve = function(res) {
                  origClearTimeout(gateGuard);
                  resolve(res);
                };
                window.__spPendingGates[id] = wrappedResolve;
                bridge.requestGate(id, String(url || ''), String(method || 'GET'), String(kind || 'fetch'));
              } catch (e) {
                origClearTimeout(gateGuard);
                window.__spFrozenLocks.delete(id);
                delete window.__spPendingGates[id];
                syncFrozenTransition();
                resolve({ allowed: true, reason: '' });
              }
            });
          }

          function isAiEndpoint(url, method) {
            var u = String(url || '').toLowerCase();
            return u.indexOf('generatecontent') !== -1 ||
                   u.indexOf('streamgeneratecontent') !== -1 ||
                   u.indexOf('makersuite') !== -1 ||
                   u.indexOf('alkali') !== -1 ||
                   u.indexOf('runprompt') !== -1 ||
                   u.indexOf('backend-api/conversation') !== -1 ||
                   u.indexOf('/api/append_message') !== -1 ||
                   (u.indexOf('aistudio.google.com') !== -1 && String(method || '').toUpperCase() === 'POST' && u.indexOf('rpc') !== -1);
          }

          function extractPromptHint() {
            try {
              var ta = document.querySelector('textarea, [contenteditable="true"]');
              if (ta) {
                var txt = (ta.value || ta.innerText || '').trim();
                if (txt.length > 0) return txt.slice(0, 120);
              }
            } catch (e) {}
            return '';
          }

          function extractResponsePreview(rawText) {
            try {
              var cleaned = String(rawText || '')
                .replace(/[{}\[\]"]/g, ' ')
                .replace(/\s+/g, ' ')
                .trim();
              if (cleaned.length > 180) return cleaned.slice(0, 180) + '…';
              return cleaned;
            } catch (e) {
              return '';
            }
          }

          function stripPrefetchTags() {
            try {
              var links = document.querySelectorAll('link[rel="prefetch"], link[rel="preload"], link[rel="prerender"], link[rel="modulepreload"]');
              links.forEach(function(el) {
                if (el.parentNode) el.parentNode.removeChild(el);
              });
              if (window.__spPolicy.saveData) {
                var imgs = document.querySelectorAll('img[srcset], source[srcset]');
                imgs.forEach(function(el) {
                  el.removeAttribute('srcset');
                });
              }
            } catch (e) {}
          }

          function isTelemetryUrl(url) {
            var u = String(url || '').toLowerCase();
            return u.indexOf('analytics') !== -1 ||
                   u.indexOf('doubleclick') !== -1 ||
                   u.indexOf('/log_event') !== -1 ||
                   u.indexOf('/gen_204') !== -1 ||
                   u.indexOf('qoe?') !== -1 ||
                   u.indexOf('telemetry') !== -1 ||
                   u.indexOf('sentry.io') !== -1;
          }

          // 1. Instrumented window.fetch with Stillwater clock freeze & 8s guarantee
          var origFetch = window.fetch;
          if (origFetch) {
            window.fetch = function(input, init) {
              var url = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
              var method = (init && init.method) ? init.method : ((input && input.method) ? input.method : 'GET');
              var isAi = isAiEndpoint(url, method);

              return requestGate(url, method, 'fetch').then(function(decision) {
                if (!decision.allowed) {
                  if (isTelemetryUrl(url)) {
                    return new Response('{}', { status: 200, headers: { 'Content-Type': 'application/json' } });
                  }
                  return Promise.reject(new DOMException(decision.reason || 'Blocked by HALO', 'AbortError'));
                }

                if (!isAi) {
                  inFlightFreezeRequests++;
                  syncFrozenTransition();
                }

                var controller = new AbortController();
                var outerSignal = init && init.signal;
                if (outerSignal) {
                  if (outerSignal.aborted) {
                    controller.abort(outerSignal.reason);
                  } else {
                    outerSignal.addEventListener('abort', function() {
                      controller.abort(outerSignal.reason);
                    }, { once: true });
                  }
                }

                var nextInit = Object.assign({}, init || {}, { signal: controller.signal });
                window.__spActiveAborts.add(controller);
                reportStreamCount();

                if (isAi) {
                  try { bridge.onAiRunStarted(extractPromptHint()); } catch (e) {}
                }

                return origFetch.call(window, input, nextInit).then(function(response) {
                  if (!isAi) {
                    inFlightFreezeRequests = Math.max(0, inFlightFreezeRequests - 1);
                    syncFrozenTransition();
                  }

                  var contentType = (response.headers && response.headers.get('content-type')) || '';
                  if (window.__spPolicy.blockMedia && !window.__haloUserMediaUnlock &&
                      (contentType.indexOf('video/') === 0 || contentType.indexOf('audio/') === 0)) {
                    controller.abort('Hush cut');
                    window.__spActiveAborts.delete(controller);
                    reportStreamCount();
                    try { bridge.onHushBlocked('fetch_media'); } catch (e) {}
                    return Promise.reject(new DOMException('Media cut by HALO Hush', 'AbortError'));
                  }

                  try {
                    var cloned = response.clone();
                    if (cloned.body && cloned.body.getReader) {
                      var reader = cloned.body.getReader();
                      var totalBytes = 0;
                      var previewBuf = '';
                      function pump() {
                        return reader.read().then(function(res) {
                          if (res.done) {
                            if (totalBytes > 0) {
                              try { bridge.onBytesTransferred(url, method, totalBytes); } catch (e) {}
                            }
                            if (isAi) {
                              try { bridge.onAiRunCompleted(extractResponsePreview(previewBuf)); } catch (e) {}
                            }
                            window.__spActiveAborts.delete(controller);
                            reportStreamCount();
                            return;
                          }
                          if (res.value && res.value.byteLength) {
                            totalBytes += res.value.byteLength;
                            if (isAi && previewBuf.length < 600) {
                              try {
                                previewBuf += new TextDecoder().decode(res.value, { stream: true });
                              } catch (e) {}
                            }
                          }
                          return pump();
                        }).catch(function() {
                          window.__spActiveAborts.delete(controller);
                          reportStreamCount();
                        });
                      }
                      pump();
                    } else {
                      window.__spActiveAborts.delete(controller);
                      reportStreamCount();
                    }
                  } catch (e) {
                    window.__spActiveAborts.delete(controller);
                    reportStreamCount();
                  }

                  return response;
                }).catch(function(err) {
                  if (!isAi) {
                    inFlightFreezeRequests = Math.max(0, inFlightFreezeRequests - 1);
                    syncFrozenTransition();
                  }
                  window.__spActiveAborts.delete(controller);
                  reportStreamCount();
                  throw err;
                });
              });
            };
          }

          // 2. Instrumented XMLHttpRequest
          if (window.XMLHttpRequest) {
            var origOpen = XMLHttpRequest.prototype.open;
            var origSend = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.open = function(method, url) {
              this.__spMethod = method || 'GET';
              this.__spUrl = String(url || '');
              return origOpen.apply(this, arguments);
            };
            XMLHttpRequest.prototype.send = function(body) {
              var xhr = this;
              var url = xhr.__spUrl || '';
              var method = xhr.__spMethod || 'GET';
              if (!url) return origSend.apply(xhr, arguments);
              var isAi = isAiEndpoint(url, method);
              requestGate(url, method, 'xhr').then(function(decision) {
                if (!decision.allowed) {
                  if (isTelemetryUrl(url)) {
                    try {
                      Object.defineProperty(xhr, 'readyState', { value: 4, configurable: true });
                      Object.defineProperty(xhr, 'status', { value: 200, configurable: true });
                      Object.defineProperty(xhr, 'responseText', { value: '{}', configurable: true });
                      if (typeof xhr.onreadystatechange === 'function') xhr.onreadystatechange();
                      if (typeof xhr.onload === 'function') xhr.onload();
                    } catch (e) {}
                    return;
                  }
                  try { xhr.abort(); } catch (e) {}
                  return;
                }
                if (!isAi) {
                  inFlightFreezeRequests++;
                  syncFrozenTransition();
                  var doneHandler = function() {
                    xhr.removeEventListener('loadend', doneHandler);
                    inFlightFreezeRequests = Math.max(0, inFlightFreezeRequests - 1);
                    syncFrozenTransition();
                  };
                  xhr.addEventListener('loadend', doneHandler);
                }
                try { origSend.call(xhr, body); } catch (e) {
                  if (!isAi) {
                    inFlightFreezeRequests = Math.max(0, inFlightFreezeRequests - 1);
                    syncFrozenTransition();
                  }
                }
              });
            };
          }

          // 3. Block navigator.sendBeacon
          if (navigator.sendBeacon) {
            var origBeacon = navigator.sendBeacon.bind(navigator);
            navigator.sendBeacon = function(url, data) {
              if (window.__spPolicy.blockTelemetry) {
                try { bridge.requestGate('beacon_' + origDateNow(), String(url || ''), 'POST', 'beacon'); } catch (e) {}
                return true;
              }
              return origBeacon(url, data);
            };
          }

          // 4. Track EventSource & WebSocket
          if (window.EventSource) {
            var OrigES = window.EventSource;
            window.EventSource = function(url, config) {
              var es = new OrigES(url, config);
              window.__spEventSources.add(es);
              reportStreamCount();
              es.addEventListener('error', function() {
                if (es.readyState === 2) {
                  window.__spEventSources.delete(es);
                  reportStreamCount();
                }
              });
              return es;
            };
            window.EventSource.prototype = OrigES.prototype;
          }

          if (window.WebSocket) {
            var OrigWS = window.WebSocket;
            window.WebSocket = function(url, protocols) {
              var ws = protocols ? new OrigWS(url, protocols) : new OrigWS(url);
              window.__spSockets.add(ws);
              reportStreamCount();
              ws.addEventListener('close', function() {
                window.__spSockets.delete(ws);
                reportStreamCount();
              });
              return ws;
            };
            window.WebSocket.prototype = OrigWS.prototype;
          }

          // 5. HUSH — 3-Layer Video & Stream Cutting
          // Layer 1: Document-start preload="none" + neutralize autoplay attribute & setter
          if (window.HTMLMediaElement) {
            try {
              Object.defineProperty(HTMLMediaElement.prototype, 'autoplay', {
                configurable: true,
                get: function() { return false; },
                set: function() {}
              });
            } catch (e) {}

            var origPlay = HTMLMediaElement.prototype.play;
            HTMLMediaElement.prototype.play = function() {
              if (window.__spPolicy.blockMedia && !this.dataset.haloUnlocked) {
                try {
                  this.pause();
                  this.preload = 'none';
                  injectPosterPill(this);
                  bridge.onHushBlocked('autoplay');
                } catch (e) {}
                return Promise.reject(new DOMException('Playback held by HALO Hush', 'NotAllowedError'));
              }
              return origPlay.apply(this, arguments);
            };
          }

          // Layer 2: Cut MediaSource / SourceBuffer.appendBuffer unless user tapped Play
          if (window.SourceBuffer && SourceBuffer.prototype.appendBuffer) {
            var origAppend = SourceBuffer.prototype.appendBuffer;
            SourceBuffer.prototype.appendBuffer = function(data) {
              if (window.__spPolicy.blockMedia && !window.__haloUserMediaUnlock) {
                try { bridge.onHushBlocked('mse'); } catch (e) {}
                return;
              }
              return origAppend.call(this, data);
            };
          }

          // Layer 3: Strip autoplay/preload on feed elements + clickable poster-pill replacement
          function injectPosterPill(mediaEl) {
            try {
              if (!mediaEl || mediaEl.dataset.haloPillAttached || mediaEl.dataset.haloUnlocked) return;
              if (mediaEl.tagName !== 'VIDEO') return;
              var parent = mediaEl.parentElement;
              if (!parent) return;
              mediaEl.dataset.haloPillAttached = '1';
              var pill = document.createElement('button');
              pill.type = 'button';
              pill.textContent = 'HUSH • Tap to play (Lite)';
              pill.style.cssText = 'position:relative;z-index:20;margin:6px auto;display:block;padding:8px 14px;border-radius:999px;border:1px solid rgba(255,255,255,0.22);background:rgba(15,17,21,0.92);color:#F3F4F6;font:500 12px/1 sans-serif;cursor:pointer;';
              pill.addEventListener('click', function(ev) {
                ev.preventDefault();
                ev.stopPropagation();
                window.__haloUserMediaUnlock = true;
                mediaEl.dataset.haloUnlocked = '1';
                mediaEl.preload = 'metadata';
                if (pill.parentNode) pill.parentNode.removeChild(pill);
                try { mediaEl.play(); } catch (err) {}
              });
              parent.insertBefore(pill, mediaEl.nextSibling);
            } catch (e) {}
          }

          function hushEnforceMediaElements() {
            if (!window.__spPolicy.blockMedia) return;
            try {
              var media = document.querySelectorAll('video, audio');
              media.forEach(function(el) {
                if (el.dataset.haloUnlocked) return;
                el.preload = 'none';
                el.removeAttribute('autoplay');
                el.removeAttribute('loop');
                if (!el.paused) el.pause();
                if (el.tagName === 'VIDEO') injectPosterPill(el);
                if (el.src || el.srcObject) {
                  if (!el.dataset.haloSavedSrc && el.src) el.dataset.haloSavedSrc = el.src;
                  el.removeAttribute('src');
                  el.srcObject = null;
                  try { el.load(); } catch (e) {}
                }
              });
            } catch (e) {}
          }

          // Pause all media cleanly if tab is hidden or app backgrounded
          document.addEventListener('visibilitychange', function() {
            if (document.hidden) {
              try {
                document.querySelectorAll('video, audio').forEach(function(el) {
                  if (!el.paused) el.pause();
                });
              } catch (e) {}
            }
          }, true);

          // 6. Multi-Provider AI Run/Stop DOM Observer (AI Studio, ChatGPT, Gemini, Claude)
          function checkAiDom() {
            try {
              var stopBtn = document.querySelector(
                'button[aria-label*="Stop"], button[mattooltip*="Stop"], button[data-testid="stop-button"], button[aria-label*="stop generating" i]'
              );
              var isCurrentlyRunning = !!stopBtn && !stopBtn.disabled && stopBtn.offsetParent !== null;
              if (isCurrentlyRunning && !domRunActive) {
                domRunActive = true;
                bridge.onAiRunStarted(extractPromptHint());
              } else if (!isCurrentlyRunning && domRunActive) {
                domRunActive = false;
                var turns = document.querySelectorAll('[data-turn-role="model"], .model-prompt-container, ms-chat-turn, [data-message-author-role="assistant"]');
                var lastText = '';
                if (turns && turns.length > 0) {
                  lastText = (turns[turns.length - 1].innerText || '').trim().slice(0, 200);
                }
                bridge.onAiRunCompleted(lastText);
              }
            } catch (e) {}
          }

          if (window.MutationObserver) {
            var obs = new MutationObserver(function() {
              stripPrefetchTags();
              if (window.__spPolicy.blockMedia) hushEnforceMediaElements();
              checkAiDom();
            });
            document.addEventListener('DOMContentLoaded', function() {
              stripPrefetchTags();
              if (window.__spPolicy.blockMedia) hushEnforceMediaElements();
              if (document.documentElement) {
                obs.observe(document.documentElement, { childList: true, subtree: true });
              }
            }, { once: true });
          }

          var lastInteractionMs = 0;
          function notifyInteraction() {
            var now = origDateNow();
            if (now - lastInteractionMs > 600) {
              lastInteractionMs = now;
              window.__spPolicy.frozen = false;
              syncFrozenTransition();
              try { bridge.onUserInteraction(); } catch (e) {}
            }
          }
          window.addEventListener('touchstart', notifyInteraction, { passive: true, capture: true });
          window.addEventListener('pointerdown', notifyInteraction, { passive: true, capture: true });
          window.addEventListener('scroll', notifyInteraction, { passive: true, capture: true });
          window.addEventListener('keydown', notifyInteraction, { passive: true, capture: true });
        })();
    """.trimIndent()
}
