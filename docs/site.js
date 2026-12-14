(function () {
  var root = document.documentElement;
  var key = "focusguard-theme";
  var colors = { dark: "#000000", light: "#f6f6f8" };

  function current() {
    var chosen = root.getAttribute("data-theme");
    if (chosen === "light" || chosen === "dark") return chosen;
    return window.matchMedia && window.matchMedia("(prefers-color-scheme: light)").matches ? "light" : "dark";
  }

  function paintBar(theme) {
    var metas = document.querySelectorAll('meta[name="theme-color"]');
    for (var i = 0; i < metas.length; i++) {
      metas[i].setAttribute("content", colors[theme]);
      metas[i].removeAttribute("media");
    }
  }

  try {
    var saved = localStorage.getItem(key);
    if (saved === "light" || saved === "dark") {
      root.setAttribute("data-theme", saved);
      paintBar(saved);
    }
  } catch (e) {}

  document.addEventListener("DOMContentLoaded", function () {
    var toggle = document.getElementById("theme-toggle");
    if (toggle) {
      var label = function () {
        var text = current() === "dark" ? "Switch to light theme" : "Switch to dark theme";
        toggle.setAttribute("aria-label", text);
        toggle.setAttribute("title", text);
      };
      label();
      toggle.addEventListener("click", function () {
        var next = current() === "dark" ? "light" : "dark";
        root.setAttribute("data-theme", next);
        paintBar(next);
        try {
          localStorage.setItem(key, next);
        } catch (e) {}
        label();
      });
    }

    var reveal = function () {
      var target = location.hash.length > 1 && document.getElementById(location.hash.slice(1));
      if (target && target.tagName === "DETAILS") target.open = true;
    };
    reveal();
    window.addEventListener("hashchange", reveal);

    var links = Array.prototype.slice.call(document.querySelectorAll('.toc a[href^="#"]'));
    var ids = links.map(function (a) {
      return a.getAttribute("href").slice(1);
    });
    var sections = ids.map(function (id) {
      return document.getElementById(id);
    });
    if (!links.length || sections.indexOf(null) !== -1) return;
    var pinned = ids.indexOf(location.hash.slice(1));
    var queued = false;

    function show(index) {
      links.forEach(function (a, i) {
        a.classList.toggle("active", i === index);
        if (i === index) a.setAttribute("aria-current", "true");
        else a.removeAttribute("aria-current");
      });
    }

    function update() {
      queued = false;
      if (pinned !== -1) return show(pinned);
      var view = window.innerHeight;
      var line = Math.max((parseFloat(getComputedStyle(root).scrollPaddingTop) || 0) + 40, view * 0.3);
      var left = Math.max(root.scrollHeight - view - window.scrollY, 0);
      var reach = Math.min(view * 0.5, root.scrollHeight - view);
      if (left < reach) line += (view - line) * (1 - left / reach);
      var index = 0;
      sections.forEach(function (section, i) {
        if (section.getBoundingClientRect().top <= line) index = i;
      });
      show(index);
    }

    function schedule() {
      if (queued) return;
      queued = true;
      window.requestAnimationFrame(update);
    }

    links.forEach(function (a, i) {
      a.addEventListener("click", function () {
        pinned = i;
        show(i);
      });
    });
    ["wheel", "touchstart", "keydown", "pointerdown"].forEach(function (type) {
      window.addEventListener(
        type,
        function () {
          pinned = -1;
        },
        { passive: true }
      );
    });
    window.addEventListener("hashchange", function () {
      var index = ids.indexOf(location.hash.slice(1));
      if (index !== -1) pinned = index;
      schedule();
    });
    window.addEventListener("scroll", schedule, { passive: true });
    window.addEventListener("resize", schedule);
    update();
  });
})();
