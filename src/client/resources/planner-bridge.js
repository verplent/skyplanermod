// Runs before every page of the planner and stands in for the desktop app, which src/js/native.js of the desktop
// planner talks to. PlannerApp.java does what is asked for here.
(() => {
  const PROGRESS = 'verplent-mining-planner-v2';
  const listeners = new Map();

  async function invoke(command, args = {}) {
    const answer = await fetch(`/native/invoke/${command}`, { method: 'POST', body: JSON.stringify({ page: location.pathname, args }) });
    const { value = null, error } = await answer.json();
    if (error) throw error;
    return value;
  }

  window.__TAURI__ = {
    core: { invoke },
    event: {
      listen(name, listener) {
        if (!listeners.has(name)) listeners.set(name, []);
        listeners.get(name).push(listener);
      },
    },
  };
  // "linux" is where the pages ask the app to move the window. The game has to do that on every system.
  // The progress shared with the desktop planner, which PageServer.java puts first. Not there without the app.
  window.plannerStart = { platform: 'linux', import: null, shared: window.plannerShared, openKey: true, pinsOverlay: true };

  window.plannerGame = {
    emit(name, payload) {
      for (const listener of listeners.get(name) ?? []) listener({ payload });
    },
    search(text) {
      const box = document.getElementById('v7query');
      box.value = text;
      box.focus();
      box.dispatchEvent(new Event('input', { bubbles: true }));
    },
  };

  // The pinned recipes are also shown while playing.
  if (location.pathname !== '/index.html') return;
  let last;
  function sendPins(saved) {
    try {
      const { pins = [], bookmarks = [] } = JSON.parse(saved) ?? {};
      const names = [...pins, ...bookmarks];
      if (String(names) === String(last)) return;
      last = names;
      invoke('pins', { names });
    } catch {
      // Nothing is saved yet.
    }
  }
  const setItem = Storage.prototype.setItem;
  Storage.prototype.setItem = function (name, value) {
    setItem.call(this, name, value);
    if (name === PROGRESS && this === localStorage) sendPins(value);
  };
  sendPins(localStorage.getItem(PROGRESS) ?? '{}');
})();
