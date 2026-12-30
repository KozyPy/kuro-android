/* KURO promo site — progressive enhancements only. The page works without JS. */
(function () {
  "use strict";

  var root = document.documentElement;
  root.classList.add("js");

  // ------------------------------------------------------------ current year
  document.querySelectorAll("[data-year]").forEach(function (el) {
    el.textContent = String(new Date().getFullYear());
  });

  // ------------------------------------------------------------ header on scroll
  var header = document.querySelector(".site-header");
  function onScroll() {
    if (!header) return;
    header.classList.toggle("is-scrolled", window.scrollY > 8);
  }
  window.addEventListener("scroll", onScroll, { passive: true });
  onScroll();

  // ------------------------------------------------------------ mobile nav
  var toggle = document.querySelector(".nav-toggle");
  var nav = document.getElementById("site-nav");
  if (toggle && nav) {
    var closeNav = function () {
      toggle.setAttribute("aria-expanded", "false");
      nav.classList.remove("is-open");
      document.body.classList.remove("nav-open");
    };
    toggle.addEventListener("click", function () {
      var open = toggle.getAttribute("aria-expanded") === "true";
      toggle.setAttribute("aria-expanded", String(!open));
      nav.classList.toggle("is-open", !open);
      document.body.classList.toggle("nav-open", !open);
    });
    nav.querySelectorAll("a").forEach(function (link) {
      link.addEventListener("click", closeNav);
    });
    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape") closeNav();
    });
    window.addEventListener("resize", function () {
      if (window.innerWidth > 880) closeNav();
    });
  }

  // ------------------------------------------------------------ reveal on scroll
  var revealEls = Array.prototype.slice.call(document.querySelectorAll(".reveal"));
  if (revealEls.length) {
    var reduceMotion = window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (reduceMotion || !("IntersectionObserver" in window)) {
      revealEls.forEach(function (el) {
        el.classList.add("is-visible");
      });
    } else {
      var observer = new IntersectionObserver(
        function (entries) {
          entries.forEach(function (entry) {
            if (!entry.isIntersecting) return;
            entry.target.classList.add("is-visible");
            observer.unobserve(entry.target);
          });
        },
        { threshold: 0.12, rootMargin: "0px 0px -40px 0px" }
      );
      revealEls.forEach(function (el) {
        observer.observe(el);
      });
    }
  }

  // ------------------------------------------------------------ copy buttons
  document.querySelectorAll(".copy-btn").forEach(function (btn) {
    btn.addEventListener("click", function () {
      var text = btn.getAttribute("data-copy") || "";
      var original = btn.textContent;
      var done = function () {
        btn.textContent = "Copied";
        window.setTimeout(function () {
          btn.textContent = original;
        }, 1600);
      };
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).then(done).catch(function () {});
      } else {
        var ta = document.createElement("textarea");
        ta.value = text;
        ta.setAttribute("readonly", "");
        ta.style.position = "fixed";
        ta.style.opacity = "0";
        document.body.appendChild(ta);
        ta.select();
        try {
          document.execCommand("copy");
          done();
        } catch (e) {
          /* ignore */
        }
        document.body.removeChild(ta);
      }
    });
  });

  // ------------------------------------------------------------ latest release
  var REPO = "KozyPy/kuro-android";
  var FALLBACK_APK = "https://github.com/" + REPO + "/releases/latest/download/app-release.apk";

  function formatSize(bytes) {
    if (!bytes || bytes <= 0) return "";
    var mb = bytes / (1024 * 1024);
    if (mb >= 10) return Math.round(mb) + " MB";
    return mb.toFixed(1) + " MB";
  }

  function formatDate(iso) {
    if (!iso) return "";
    var d = new Date(iso);
    if (isNaN(d.getTime())) return "";
    try {
      return new Intl.DateTimeFormat("en", { month: "short", day: "numeric", year: "numeric" }).format(d);
    } catch (e) {
      return d.toISOString().slice(0, 10);
    }
  }

  function pickApk(assets, tag) {
    var apks = (assets || []).filter(function (a) {
      return a && typeof a.name === "string" && /\.apk$/i.test(a.name) && a.browser_download_url;
    });
    var versionedName = "kuro-release-" + tag + ".apk";
    var exact = apks.find(function (a) {
      return a.name.toLowerCase() === versionedName.toLowerCase();
    });
    if (exact) return exact;
    var prefixed = apks.find(function (a) {
      return /^kuro-release-/i.test(a.name);
    });
    if (prefixed) return prefixed;
    var appRelease = apks.find(function (a) {
      return a.name.toLowerCase() === "app-release.apk";
    });
    if (appRelease) return appRelease;
    var anyRelease = apks.find(function (a) {
      return /release/i.test(a.name) && !/debug/i.test(a.name);
    });
    if (anyRelease) return anyRelease;
    return null;
  }

  function setTextAll(selector, text) {
    document.querySelectorAll(selector).forEach(function (el) {
      el.textContent = text;
    });
  }

  function setApkLinks(url) {
    document.querySelectorAll("[data-apk-link]").forEach(function (a) {
      a.setAttribute("href", url);
    });
  }

  function loadLatestRelease() {
    var note = document.querySelector("[data-latest-note]");
    if (typeof fetch !== "function") {
      if (note) note.textContent = "Downloads open the latest release on GitHub Releases.";
      return;
    }
    fetch("https://api.github.com/repos/" + REPO + "/releases/latest", {
      headers: { Accept: "application/vnd.github+json" },
      cache: "no-store",
    })
      .then(function (res) {
        if (!res.ok) throw new Error("HTTP " + res.status);
        return res.json();
      })
      .then(function (release) {
        var tag = String(release.tag_name || "").trim();
        if (!tag) throw new Error("Missing tag");
        var version = tag.replace(/^v/i, "");
        var apk = pickApk(release.assets, tag);
        var url = apk ? apk.browser_download_url : FALLBACK_APK;
        var size = apk ? formatSize(apk.size) : "";
        var date = formatDate(release.published_at);

        setApkLinks(url);
        setTextAll("[data-latest-version]", "v" + version);
        if (size) setTextAll("[data-latest-size]", size);
        if (date) setTextAll("[data-latest-date]", "· Updated " + date);

        if (note) {
          note.classList.remove("is-error");
          var parts = ["Latest release from GitHub"];
          if (size) parts.push(size);
          if (date) parts.push("published " + date);
          note.textContent =
            parts.join(" · ") +
            ". Direct APK download. Updates install in place and keep your data.";
        }
      })
      .catch(function () {
        // Keep the static fallback links and version; just explain what the button does.
        setApkLinks(FALLBACK_APK);
        if (note) {
          note.classList.add("is-error");
          note.textContent =
            "Downloads open the latest release on GitHub Releases. Couldn't fetch live version info right now.";
        }
      });
  }

  loadLatestRelease();
})();
