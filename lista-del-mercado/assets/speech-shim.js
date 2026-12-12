/*
 * Puente entre la Web Speech API y el reconocimiento de voz nativo de Android.
 * El WebView de Android no implementa SpeechRecognition, por lo que la pagina
 * seguiria mostrando "Voz no disponible". Este shim expone una implementacion
 * compatible con la API que ya usa la aplicacion.
 */
(function () {
  var bridge = window.AndroidSpeech;
  if (!bridge) return;

  function FakeRecognition() {
    this.lang = 'es-VE';
    this.continuous = false;
    this.interimResults = true;
    this.maxAlternatives = 1;
    this._active = false;
    window.__speechActive = this;
  }

  FakeRecognition.prototype.start = function () {
    this._active = true;
    window.__speechActive = this;
    try {
      bridge.start(String(this.lang || 'es-VE'), !!this.interimResults, !!this.continuous);
    } catch (e) {
      var self = this;
      setTimeout(function () {
        window.__speechEvent('error', { code: 'not-allowed', message: String(e) });
        window.__speechEvent('end', {});
      }, 0);
    }
  };

  FakeRecognition.prototype.stop = function () {
    try { bridge.stop(); } catch (e) {}
  };

  FakeRecognition.prototype.abort = function () {
    this._active = false;
    try { bridge.abort(); } catch (e) {}
  };

  window.__speechEvent = function (type, data) {
    var r = window.__speechActive;
    if (!r) return;
    data = data || {};
    try {
      if (type === 'start') {
        if (r.onstart) r.onstart({ type: 'start' });
      } else if (type === 'result') {
        var alt = [{ transcript: data.text || '', confidence: data.confidence || 0 }];
        alt.isFinal = !!data.isFinal;
        if (r.onresult) r.onresult({ resultIndex: 0, results: [alt] });
      } else if (type === 'error') {
        r._active = false;
        if (r.onerror) r.onerror({ error: data.code || 'unknown', message: data.message || '' });
      } else if (type === 'end') {
        r._active = false;
        if (r.onend) r.onend({ type: 'end' });
      }
    } catch (e) {}
  };

  window.SpeechRecognition = FakeRecognition;
  window.webkitSpeechRecognition = FakeRecognition;

  // Portapapeles nativo: navigator.clipboard no existe en file:///android_asset
  if (bridge.copy) {
    try {
      Object.defineProperty(navigator, 'clipboard', {
        configurable: true,
        value: {
          writeText: function (text) {
            return new Promise(function (resolve, reject) {
              try {
                bridge.copy(String(text));
                resolve();
              } catch (e) {
                reject(e);
              }
            });
          }
        }
      });
    } catch (e) {}
  }
})();
