/* Orbo website — one optional behaviour: the light/dark theme toggle.
   The only data stored is the chosen theme, in this browser's localStorage
   (key "orbo-theme"). Nothing is sent anywhere; clearing site data removes it.
   Without JavaScript the site follows the system colour scheme. */
(function () {
  "use strict";

  var KEY = "orbo-theme";
  var root = document.documentElement;
  var media = window.matchMedia
    ? window.matchMedia("(prefers-color-scheme: dark)")
    : null;

  function readStored() {
    try {
      var value = window.localStorage.getItem(KEY);
      return value === "dark" || value === "light" ? value : null;
    } catch (error) {
      return null;
    }
  }

  function currentTheme() {
    var stored = readStored();
    if (stored) {
      return stored;
    }
    return media && media.matches ? "dark" : "light";
  }

  function applyTheme() {
    var theme = currentTheme();
    root.setAttribute("data-theme", theme);

    var button = document.getElementById("theme-toggle");
    if (button) {
      var next = theme === "dark" ? "light" : "dark";
      var label = "Switch to " + next + " theme";
      button.setAttribute("aria-label", label);
      button.setAttribute("title", label);
    }
  }

  function onToggle() {
    var next = currentTheme() === "dark" ? "light" : "dark";
    try {
      window.localStorage.setItem(KEY, next);
    } catch (error) {
      /* Storage unavailable (private mode etc.): the toggle still works for
         this page view via the attribute below. */
    }
    applyTheme();
  }

  applyTheme();

  document.addEventListener("DOMContentLoaded", function () {
    applyTheme();

    var button = document.getElementById("theme-toggle");
    if (button) {
      button.addEventListener("click", onToggle);
    }

    if (media) {
      var onSystemChange = function () {
        if (!readStored()) {
          applyTheme();
        }
      };
      if (media.addEventListener) {
        media.addEventListener("change", onSystemChange);
      } else if (media.addListener) {
        media.addListener(onSystemChange);
      }
    }
  });
})();
