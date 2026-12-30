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

  // The browser of the game does not tell the mod about links for a new window, so they would do nothing. Links in the
  // same window are opened by PageEvents.java in the system's browser, and the page stays as it is.
  function openOutside(url) {
    let link;
    try {
      link = new URL(url, location.href);
    } catch {
      return false;
    }
    if (link.origin === location.origin || !['http:', 'https:'].includes(link.protocol)) return false;
    location.href = link.href;
    return true;
  }
  function clicked(event) {
    const link = event.target.closest?.('a[href]');
    if (!link || event.defaultPrevented) return;
    const newWindow = (link.target && link.target !== '_self') || event.button === 1 || event.ctrlKey || event.shiftKey || event.metaKey;
    if (newWindow && openOutside(link.href)) event.preventDefault();
  }
  addEventListener('click', clicked);
  addEventListener('auxclick', clicked);
  const open = window.open;
  window.open = function (url, ...rest) {
    return url && openOutside(url) ? null : open.call(this, url, ...rest);
  };

  // Updates arrive by themselves when the game starts. Pages up to version 9.0.120 still have a button for them.
  addEventListener('DOMContentLoaded', () => document.getElementById('updateButton')?.remove());

  // The mod has a screen of its own for everything that it shows over the game. That also has the switch for the pins.
  addEventListener('DOMContentLoaded', () => {
    const settings = document.getElementById('pinsOverlaySettings');
    if (!settings) return;
    settings.querySelector('label')?.remove();
    const button = document.createElement('button');
    button.type = 'button';
    button.id = 'overlaySettings';
    button.textContent = 'Overlay settings';
    button.title = 'Turn the overlays on or off, move them and change their background';
    button.onclick = () => {
      document.getElementById('settings').open = false;
      invoke('overlays_edit');
    };
    settings.append(button);
  });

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
