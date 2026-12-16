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

          window.__spPolicy = {
            blockMedia: $blockMediaInitially,
            blockTelemetry: $blockTelemetryInitially,
            saveData: $saveDataInitially,
            frozen: false
          };

          window.__setPulseFrozen = function(frozen) {
            window.__spPolicy.frozen = !!frozen;
          };

          // Freeze background polling intervals & animation frames while page is idle-frozen
          var origSetInterval = window.setInterval;
          if (origSetInterval) {
            window.setInterval = function(fn, delay) {
              var args = Array.prototype.slice.call(arguments, 2);
              return origSetInterval(function() {
                if (window.__spPolicy.frozen && !domRunActive) return;
                if (typeof fn === 'function') return fn.apply(this, args);
              }, delay);
            };
          }
          var origRAF = window.requestAnimationFrame;
          if (origRAF) {
            var lastFrozenFrame = 0;
            window.requestAnimationFrame = function(cb) {
              return origRAF(function(ts) {
                if (window.__spPolicy.frozen && !domRunActive) {
                  if (ts - lastFrozenFrame < 1000) return;
                  lastFrozenFrame = ts;
                }
                return cb(ts);
              });
            };
          }

          // Signal Save-Data & constrained bandwidth to SPAs (AI Studio, YouTube, Spotify)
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
          var gateSeq = 0;

          window.__updatePulsePolicy = function(blockMedia, blockTelemetry, saveData) {
            window.__spPolicy.blockMedia = !!blockMedia;
            window.__spPolicy.blockTelemetry = !!blockTelemetry;
            window.__spPolicy.saveData = !!saveData;
            if (window.__spPolicy.blockMedia) {
              purgeMediaElements();
            }
          };

          window.__resolvePulseGate = function(gateId, allowed, reason) {
            var resolver = window.__spPendingGates[gateId];
            if (resolver) {
              delete window.__spPendingGates[gateId];
              resolver({ allowed: !!allowed, reason: reason || '' });
            }
          };

          window.__studioPulseCutStreams = function() {
            window.__spActiveAborts.forEach(function(ctrl) {
              try { ctrl.abort('StudioPulse stream cut'); } catch (e) {}
            });
            window.__spActiveAborts.clear();
            window.__spSockets.forEach(function(ws) {
              try { ws.close(1000, 'StudioPulse stream cut'); } catch (e) {}
            });
            window.__spSockets.clear();
            window.__spEventSources.forEach(function(es) {
              try { es.close(); } catch (e) {}
            });
            window.__spEventSources.clear();
            purgeMediaElements();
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
              var id = 'g_' + (++gateSeq) + '_' + Date.now();
              window.__spPendingGates[id] = resolve;
              try {
                bridge.requestGate(id, String(url || ''), String(method || 'GET'), String(kind || 'fetch'));
              } catch (e) {
                delete window.__spPendingGates[id];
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

          // Strip prefetch/preload/prerender tags and high-DPI srcset attributes before Chromium fetches them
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

          // 1. Instrument window.fetch with Freeze Gate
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
                  return Promise.reject(new DOMException(decision.reason || 'Frozen by StudioPulse', 'AbortError'));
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

                return origFetch.call(this, input, nextInit).then(function(response) {
                  var contentType = (response.headers && response.headers.get('content-type')) || '';
                  if (window.__spPolicy.blockMedia && (contentType.indexOf('video/') === 0 || contentType.indexOf('audio/') === 0)) {
                    controller.abort('Media stream cut');
                    window.__spActiveAborts.delete(controller);
                    reportStreamCount();
                    return Promise.reject(new DOMException('Media stream blocked by StudioPulse', 'AbortError'));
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
                  window.__spActiveAborts.delete(controller);
                  reportStreamCount();
                  throw err;
                });
              });
            };
          }

          // 2. Instrument XMLHttpRequest (blocks telemetry/frozen XHR before send)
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
              requestGate(url, method, 'xhr').then(function(decision) {
                if (!decision.allowed) {
                  try { xhr.abort(); } catch (e) {}
                  return;
                }
                try { origSend.call(xhr, body); } catch (e) {}
              });
            };
          }

          // 3. Block navigator.sendBeacon
          if (navigator.sendBeacon) {
            var origBeacon = navigator.sendBeacon.bind(navigator);
            navigator.sendBeacon = function(url, data) {
              if (window.__spPolicy.blockTelemetry) {
                try { bridge.requestGate('beacon_' + Date.now(), String(url || ''), 'POST', 'beacon'); } catch (e) {}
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

          // 5. Media Element Blocker
          function purgeMediaElements() {
            if (!window.__spPolicy.blockMedia) return;
            try {
              var media = document.querySelectorAll('video, audio');
              media.forEach(function(el) {
                if (!el.paused) el.pause();
                if (el.src || el.srcObject) {
                  el.removeAttribute('src');
                  el.srcObject = null;
                  el.load();
                }
              });
            } catch (e) {}
          }

          if (window.HTMLMediaElement && HTMLMediaElement.prototype.play) {
            var origPlay = HTMLMediaElement.prototype.play;
            HTMLMediaElement.prototype.play = function() {
              if (window.__spPolicy.blockMedia) {
                try {
                  this.pause();
                  bridge.requestGate('media_' + Date.now(), String(this.currentSrc || this.src || 'media://element'), 'GET', 'media');
                } catch (e) {}
                return Promise.reject(new DOMException('Media playback blocked by StudioPulse', 'NotAllowedError'));
              }
              return origPlay.apply(this, arguments);
            };
          }

          // 6. DOM Observer for AI Studio Run/Stop + prefetch removal
          var domRunActive = false;
          function checkAiStudioDom() {
            try {
              var stopBtn = document.querySelector('button[aria-label*="Stop"], button[mattooltip*="Stop"]');
              var isCurrentlyRunning = !!stopBtn && !stopBtn.disabled;
              if (isCurrentlyRunning && !domRunActive) {
                domRunActive = true;
                bridge.onAiRunStarted(extractPromptHint());
              } else if (!isCurrentlyRunning && domRunActive) {
                domRunActive = false;
                var turns = document.querySelectorAll('[data-turn-role="model"], .model-prompt-container, ms-chat-turn');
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
              if (window.__spPolicy.blockMedia) purgeMediaElements();
              checkAiStudioDom();
            });
            document.addEventListener('DOMContentLoaded', function() {
              stripPrefetchTags();
              if (document.documentElement) {
                obs.observe(document.documentElement, { childList: true, subtree: true });
              }
            }, { once: true });
          }

          // 7. Meter native Chromium HTTP/2 + Brotli resource transfers accurately
          if (window.PerformanceObserver) {
            try {
              var perfObs = new PerformanceObserver(function(list) {
                var entries = list.getEntries();
                for (var i = 0; i < entries.length; i++) {
                  var e = entries[i];
                  if (e && e.transferSize > 0 && e.name) {
                    try { bridge.onBytesTransferred(e.name, 'GET', e.transferSize); } catch (err) {}
                  }
                }
              });
              perfObs.observe({ entryTypes: ['resource'] });
            } catch (e) {}
          }

          var lastInteractionMs = 0;
          function notifyInteraction() {
            var now = Date.now();
            if (now - lastInteractionMs > 600) {
              lastInteractionMs = now;
              window.__spPolicy.frozen = false;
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
