/* ============================================================
   NChat — interactions & animations
   All vanilla JS. No dependencies.
   ============================================================ */
(() => {
  "use strict";

  const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  const $ = (s, c = document) => c.querySelector(s);
  const $$ = (s, c = document) => [...c.querySelectorAll(s)];
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

  /* ---------------- Loading veil ---------------- */
  const veil = $("#veil");
  const hideVeil = () => veil && veil.classList.add("hide");
  if (reduced) hideVeil();
  else {
    window.addEventListener("load", () => setTimeout(hideVeil, 350), { once: true });
    setTimeout(hideVeil, 2200); // hard fallback — never trap the page
  }

  /* ---------------- Scroll progress ---------------- */
  const bar = $("#progressBar");
  const onScrollProgress = () => {
    const h = document.documentElement;
    const max = h.scrollHeight - h.clientHeight;
    if (bar) bar.style.width = (max > 0 ? (h.scrollTop / max) * 100 : 0) + "%";
  };
  document.addEventListener("scroll", onScrollProgress, { passive: true });
  onScrollProgress();

  /* ---------------- Nav state + scrollspy ---------------- */
  const nav = $("#nav");
  const spyLinks = $$("[data-spy]");
  const spyTargets = spyLinks
    .map((a) => ({ a, el: $(a.getAttribute("href")) }))
    .filter((t) => t.el);

  const onScrollNav = () => {
    if (nav) nav.classList.toggle("scrolled", window.scrollY > 24);

    const y = window.scrollY + 140;
    let current = null;
    for (const t of spyTargets) {
      if (t.el.offsetTop <= y) current = t;
    }
    spyLinks.forEach((a) => a.classList.toggle("active", !!current && a === current.a));
  };
  document.addEventListener("scroll", onScrollNav, { passive: true });
  onScrollNav();

  /* ---------------- Mobile menu ---------------- */
  const burger = $("#burger");
  const menu = $("#mobileMenu");
  const setMenu = (open) => {
    if (!burger || !menu) return;
    burger.setAttribute("aria-expanded", String(open));
    burger.setAttribute("aria-label", open ? "Close menu" : "Open menu");
    if (open) {
      menu.hidden = false;
      requestAnimationFrame(() => menu.classList.add("open"));
      document.body.style.overflow = "hidden";
    } else {
      menu.classList.remove("open");
      document.body.style.overflow = "";
      setTimeout(() => { menu.hidden = true; }, reduced ? 0 : 380);
    }
  };
  burger && burger.addEventListener("click", () => setMenu(burger.getAttribute("aria-expanded") !== "true"));
  menu && $$("a", menu).forEach((a) => a.addEventListener("click", () => setMenu(false)));
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && burger && burger.getAttribute("aria-expanded") === "true") setMenu(false);
  });

  /* ---------------- Reveal on scroll ---------------- */
  const revealEls = $$("[data-reveal]");
  if (reduced || !("IntersectionObserver" in window)) {
    revealEls.forEach((el) => el.classList.add("in"));
  } else {
    const io = new IntersectionObserver(
      (entries) => {
        entries.forEach((e) => {
          if (e.isIntersecting) {
            e.target.classList.add("in");
            io.unobserve(e.target);
          }
        });
      },
      { threshold: 0.16, rootMargin: "0px 0px -6% 0px" }
    );
    revealEls.forEach((el) => io.observe(el));
  }

  /* ---------------- Animated counters ---------------- */
  const counters = $$(".count");
  const runCounter = (el) => {
    const target = parseInt(el.dataset.count, 10) || 0;
    if (reduced || target === 0) { el.textContent = String(target); return; }
    const dur = 1600;
    const t0 = performance.now();
    const tick = (t) => {
      const p = Math.min((t - t0) / dur, 1);
      const eased = 1 - Math.pow(1 - p, 4);
      el.textContent = String(Math.round(target * eased));
      if (p < 1) requestAnimationFrame(tick);
    };
    requestAnimationFrame(tick);
  };
  if (counters.length) {
    if (!("IntersectionObserver" in window)) counters.forEach(runCounter);
    else {
      const cio = new IntersectionObserver(
        (entries) => entries.forEach((e) => {
          if (e.isIntersecting) { runCounter(e.target); cio.unobserve(e.target); }
        }),
        { threshold: 0.5 }
      );
      counters.forEach((c) => cio.observe(c));
    }
  }

  /* ---------------- FAQ — one open at a time ---------------- */
  const faqItems = $$(".faq-item");
  faqItems.forEach((item) => {
    item.addEventListener("toggle", () => {
      if (item.open) faqItems.forEach((o) => o !== item && (o.open = false));
    });
  });

  /* ---------------- Card spotlight ---------------- */
  if (!reduced && matchMedia("(hover: hover)").matches) {
    $$(".spotlight").forEach((card) => {
      card.addEventListener("pointermove", (e) => {
        const r = card.getBoundingClientRect();
        card.style.setProperty("--mx", ((e.clientX - r.left) / r.width) * 100 + "%");
        card.style.setProperty("--my", ((e.clientY - r.top) / r.height) * 100 + "%");
      });
    });
  }

  /* ---------------- Phone tilt ---------------- */
  const stage = $("#heroStage");
  const frame = stage && $(".phone-frame", stage);
  if (stage && frame && !reduced && matchMedia("(hover: hover)").matches) {
    stage.addEventListener("pointermove", (e) => {
      const r = stage.getBoundingClientRect();
      const x = (e.clientX - r.left) / r.width - 0.5;
      const y = (e.clientY - r.top) / r.height - 0.5;
      frame.style.transform = `rotateY(${x * 12}deg) rotateX(${-y * 10}deg) translateZ(0)`;
    });
    stage.addEventListener("pointerleave", () => {
      frame.style.transform = "rotateY(0deg) rotateX(0deg)";
    });
  }

  /* ---------------- Cursor glow ---------------- */
  const glow = $("#cursorGlow");
  if (glow && !reduced && matchMedia("(hover: hover)").matches) {
    let gx = -400, gy = -400, tx = -400, ty = -400, glowOn = false;
    document.addEventListener("pointermove", (e) => {
      tx = e.clientX; ty = e.clientY;
      if (!glowOn) { glowOn = true; glow.classList.add("on"); gx = tx; gy = ty; }
    });
    document.addEventListener("pointerleave", () => { glowOn = false; glow.classList.remove("on"); });
    const lerp = () => {
      gx += (tx - gx) * 0.14;
      gy += (ty - gy) * 0.14;
      glow.style.transform = `translate(${gx}px, ${gy}px) translate(-50%, -50%)`;
      requestAnimationFrame(lerp);
    };
    requestAnimationFrame(lerp);
  }

  /* ---------------- Hero chat sequence ---------------- */
  const body = $("#chatBody");
  const presence = $("#presence");

  const tickSvg = `<span class="tick"><svg viewBox="0 0 18 12" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M1.5 6.5 5 10l6.5-7.5"/><path d="M7.5 9.6 9.6 11.8 16 4"/></svg></span>`;

  const addMsg = (side, text, time) => {
    const m = document.createElement("div");
    m.className = `msg ${side}`;
    m.innerHTML = `${text}<span class="meta">${side === "out" ? tickSvg : ""}<span>${time}</span></span>`;
    body.appendChild(m);
    body.scrollTop = body.scrollHeight;
    return m;
  };
  const addTyping = () => {
    const t = document.createElement("div");
    t.className = "msg in typing-bubble";
    t.innerHTML = "<i></i><i></i><i></i>";
    body.appendChild(t);
    body.scrollTop = body.scrollHeight;
    return t;
  };
  const clearMsgs = () => {
    $$(".msg", body).forEach((m) => m.remove());
  };

  const script = [
    { side: "in",  text: "Hey! Is this chat really private?", time: "9:41" },
    { side: "out", text: "Completely — end-to-end encrypted by default 🔐", time: "9:41", read: true },
    { typing: true, for: 1300, speaker: "in" },
    { side: "in",  text: "Even photos? Calls? My status?", time: "9:42" },
    { side: "out", text: "Everything. Only we can ever see them.", time: "9:42", read: true },
    { typing: true, for: 1200, speaker: "in" },
    { side: "in",  text: "No ads either? 👀", time: "9:43" },
    { side: "out", text: "Zero. Free forever, too. Welcome to NChat 💜", time: "9:43", read: true },
  ];

  let chatRunning = false;
  const playChat = async () => {
    if (chatRunning || !body) return;
    chatRunning = true;
    while (chatRunning) {
      clearMsgs();
      if (presence) { presence.textContent = "online"; presence.classList.remove("typing"); }
      await sleep(600);
      for (const step of script) {
        if (!chatRunning) return;
        if (step.typing) {
          if (presence) { presence.textContent = "typing…"; presence.classList.add("typing"); }
          const t = addTyping();
          await sleep(step.for);
          t.remove();
          if (presence) { presence.textContent = "online"; presence.classList.remove("typing"); }
          continue;
        }
        const m = addMsg(step.side, step.text, step.time);
        if (step.read) setTimeout(() => m.classList.add("read"), 1100);
        await sleep(step.side === "in" ? 1500 : 1850);
      }
      await sleep(3400);
    }
  };
  const stopChat = () => { chatRunning = false; };

  if (body) {
    if (reduced) {
      // Static conversation for reduced-motion users
      script.filter((s) => !s.typing).forEach((s) => {
        const m = addMsg(s.side, s.text, s.time);
        if (s.read) m.classList.add("read");
      });
    } else if ("IntersectionObserver" in window) {
      const chio = new IntersectionObserver(
        (entries) => entries.forEach((e) => (e.isIntersecting ? playChat() : stopChat())),
        { threshold: 0.25 }
      );
      chio.observe(body);
      document.addEventListener("visibilitychange", () => {
        if (document.hidden) stopChat();
      });
    } else {
      playChat();
    }
  }

  /* ---------------- Call timer ---------------- */
  const timer = $("#callTimer");
  if (timer) {
    let secs = 42;
    setInterval(() => {
      if (document.hidden) return;
      secs++;
      const mm = String(Math.floor(secs / 60)).padStart(2, "0");
      const ss = String(secs % 60).padStart(2, "0");
      timer.textContent = `${mm}:${ss}`;
    }, 1000);
  }

  /* ---------------- Aurora particles ---------------- */
  const canvas = $("#particles");
  if (canvas && !reduced) {
    const ctx = canvas.getContext("2d");
    let w = 0, h = 0, dots = [], raf = null, visible = true;

    const resize = () => {
      const rect = canvas.parentElement.getBoundingClientRect();
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      w = rect.width; h = rect.height;
      canvas.width = w * dpr;
      canvas.height = h * dpr;
      canvas.style.width = w + "px";
      canvas.style.height = h + "px";
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      const count = Math.min(60, Math.floor((w * h) / 16000));
      dots = Array.from({ length: count }, () => ({
        x: Math.random() * w,
        y: Math.random() * h,
        r: Math.random() * 1.7 + 0.5,
        vx: (Math.random() - 0.5) * 0.22,
        vy: (Math.random() - 0.5) * 0.22,
        a: Math.random() * 0.5 + 0.25,
        tw: Math.random() * Math.PI * 2,
        hue: Math.random() > 0.72 ? "217,70,239" : "167,139,250",
      }));
    };

    const draw = () => {
      ctx.clearRect(0, 0, w, h);
      for (const d of dots) {
        d.x += d.vx; d.y += d.vy; d.tw += 0.02;
        if (d.x < -8) d.x = w + 8; if (d.x > w + 8) d.x = -8;
        if (d.y < -8) d.y = h + 8; if (d.y > h + 8) d.y = -8;
        const alpha = d.a * (0.6 + 0.4 * Math.sin(d.tw));
        ctx.beginPath();
        ctx.fillStyle = `rgba(${d.hue},${alpha})`;
        ctx.arc(d.x, d.y, d.r, 0, Math.PI * 2);
        ctx.fill();
      }
      if (visible) raf = requestAnimationFrame(draw);
    };

    resize();
    draw();
    window.addEventListener("resize", () => { resize(); }, { passive: true });
    document.addEventListener("visibilitychange", () => {
      visible = !document.hidden;
      if (visible && !raf) raf = requestAnimationFrame(draw);
      if (!visible && raf) { cancelAnimationFrame(raf); raf = null; }
    });
    const heroIO = new IntersectionObserver((entries) => {
      entries.forEach((e) => {
        visible = e.isIntersecting && !document.hidden;
        if (visible && !raf) raf = requestAnimationFrame(draw);
        if (!visible && raf) { cancelAnimationFrame(raf); raf = null; }
      });
    }, { threshold: 0.02 });
    heroIO.observe(canvas);
  }

  /* ---------------- Footer year ---------------- */
  const year = $("#year");
  if (year) year.textContent = String(new Date().getFullYear());
})();
