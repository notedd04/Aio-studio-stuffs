package com.example.browser

object PulseBridgeScript {

    fun buildDocumentStartScript(blockMediaInitially: Boolean, blockTelemetryInitially: Boolean): String = """
        (function() {
          if (window.__studioPulseInstalled) return;
          window.__studioPulseInstalled = true;

          var bridge = window.StudioPulseBridge;
          if (!bridge) return;

          window.__spPolicy = {
            blockMedia: $blockMediaInitially,
            blockTelemetry: $blockTelemetryInitially
          };

          window.__spPendingGates = Object.create(null);
          window.__spActiveAborts = new Set();
          window.__spSockets = new Set();
          window.__spEventSources = new Set();
          var gateSeq = 0;

          window.__updatePulsePolicy = function(blockMedia, blockTelemetry) {
            window.__spPolicy.blockMedia = !!blockMedia;
            window.__spPolicy.blockTelemetry = !!blockTelemetry;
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

          // 1. Instrument window.fetch
          var origFetch = window.fetch;
          if (origFetch) {
            window.fetch = function(input, init) {
              var url = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
              var method = (init && init.method) ? init.method : ((input && input.method) ? input.method : 'GET');
              var isAi = isAiEndpoint(url, method);

              return requestGate(url, method, 'fetch').then(function(decision) {
                if (!decision.allowed) {
                  return Promise.reject(new DOMException(decision.reason || 'Blocked by StudioPulse', 'AbortError'));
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

          // 2. Instrument navigator.sendBeacon (suppress telemetry beacons when enabled)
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

          // 3. Track EventSource & WebSocket for active stream killing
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

          // 4. Media Element Blocker (<video>, <audio>)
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

          // 5. DOM Observer for AI Studio Run/Stop button transitions & media insertions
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
              if (window.__spPolicy.blockMedia) purgeMediaElements();
              checkAiStudioDom();
            });
            document.addEventListener('DOMContentLoaded', function() {
              if (document.documentElement) {
                obs.observe(document.documentElement, { childList: true, subtree: true });
              }
            }, { once: true });
          }
        })();
    """.trimIndent()
}
