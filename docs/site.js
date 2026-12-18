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

    var pin = document.querySelector(".pin-download");
    var after = document.querySelector("[data-pin-after]");
    if (pin && after && "IntersectionObserver" in window) {
      new IntersectionObserver(function (entries) {
        var gone = !entries[0].isIntersecting && entries[0].boundingClientRect.top < 0;
        pin.classList.toggle("show", gone);
        pin.setAttribute("tabindex", gone ? "0" : "-1");
        pin.setAttribute("aria-hidden", gone ? "false" : "true");
      }).observe(after);
    }

    var reveal = function () {
      var target = location.hash.length > 1 && document.getElementById(location.hash.slice(1));
      if (target && target.tagName === "DETAILS") target.open = true;
    };
    reveal();
    window.addEventListener("hashchange", reveal);

    if (navigator.clipboard && window.isSecureContext) {
      Array.prototype.forEach.call(document.querySelectorAll("pre"), function (pre) {
        var box = document.createElement("div");
        box.className = "code";
        pre.parentNode.insertBefore(box, pre);
        box.appendChild(pre);
        var copy = document.createElement("button");
        copy.type = "button";
        copy.className = "copy";
        copy.textContent = "Copy";
        copy.setAttribute("aria-live", "polite");
        box.appendChild(copy);
        var reset = 0;
        var flash = function (text) {
          copy.textContent = text;
          clearTimeout(reset);
          reset = setTimeout(function () {
            copy.textContent = "Copy";
          }, 2000);
        };
        copy.addEventListener("click", function () {
          navigator.clipboard.writeText(pre.textContent.trim()).then(
            function () {
              flash("Copied");
            },
            function () {
              flash("Select and copy");
            }
          );
        });
      });
    }

    var shots = document.querySelectorAll(".phone img");
    if (shots.length && typeof HTMLDialogElement === "function") {
      var dialog = document.createElement("dialog");
      dialog.className = "lightbox";
      dialog.setAttribute("aria-label", "Screenshot");
      var big = document.createElement("img");
      var close = document.createElement("button");
      close.type = "button";
      close.className = "lightbox-close icon-btn";
      close.setAttribute("aria-label", "Close");
      close.innerHTML = '<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 4l8 8M12 4l-8 8" /></svg>';
      dialog.appendChild(close);
      document.body.appendChild(dialog);
      dialog.addEventListener("click", function () {
        dialog.close();
      });
      var opener = null;
      dialog.addEventListener("close", function () {
        big.remove();
        if (opener) opener.focus();
      });
      Array.prototype.forEach.call(shots, function (img) {
        var zoom = document.createElement("button");
        zoom.type = "button";
        zoom.className = "zoom";
        zoom.setAttribute("aria-label", img.alt ? "Enlarge screenshot: " + img.alt : "Enlarge screenshot");
        img.parentNode.insertBefore(zoom, img);
        zoom.appendChild(img);
        zoom.addEventListener("click", function () {
          big.src = img.currentSrc || img.src;
          big.alt = img.alt;
          dialog.appendChild(big);
          opener = zoom;
          dialog.showModal();
          close.focus();
        });
      });
    }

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
