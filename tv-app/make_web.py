"""Builds the launcher's web page for the TV app from the design file.

Reads design/stage-demo.dc.html (the same file the design preview shows) and
writes assets/index.html: the design's styles, its template and its code,
run by web/dc-lite.js instead of the design tool. Nothing in the design is
copied by hand, so a change to the design reaches the TV app on the next build.
"""
import html
import json
import os
import re
import sys

here = os.path.dirname(os.path.abspath(__file__))
design = os.path.join(here, "..", "design", "stage-demo.dc.html")
out_dir = os.path.join(here, "assets")
src = open(design, encoding="utf-8").read()

helmet = re.search(r"<helmet>(.*?)</helmet>", src, re.S).group(1)
markup = re.search(r"</helmet>(.*?)</x-dc>", src, re.S).group(1)

# On the TV, effects that look fine on a computer make the WebView drop frames:
# glass blur behind panels, and slow background animations that never stop.
# Leave them in the design, and turn them off only in the TV build.
for name in ("drift", "slowdrift", "breathe", "sweep"):
    helmet = re.sub(r"animation:%s [^;}\"]*" % name, "animation:none", helmet)
    markup = re.sub(r"animation:\s*%s [^;}\"]*" % name, "animation:none", markup)
# The music screen's coloured glow is a huge blurred circle; a gradient looks
# the same and costs nothing to draw.
markup = markup.replace("background: {{ mc.c0 }}; filter: blur(140px); opacity: 0.16",
                        "background: radial-gradient(closest-side, {{ mc.c0 }}, transparent); opacity: 0.22")
script = re.search(r"<script type=\"text/x-dc\"[^>]*data-props='([^']*)'[^>]*>(.*?)</script>", src, re.S)
props_spec = json.loads(html.unescape(script.group(1)))
code = script.group(2)
props = {k: v["default"] for k, v in props_spec.items() if isinstance(v, dict) and "default" in v}

if "</script" in markup.lower() or "</script" in code.lower():
    sys.exit("the design holds a </script> tag, which this build can't embed")

runtime = open(os.path.join(here, "web", "dc-lite.js"), encoding="utf-8").read()
shell = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no">
<title>TV Home</title>
%(helmet)s
<style>
html,body{margin:0;height:100%%;background:#000;overflow:hidden}
#frame{position:fixed;left:0;top:0;width:100vw;height:100vh;overflow:hidden}
#stage{position:absolute;left:0;top:0;width:1920px;height:1080px;transform-origin:0 0}
*,*::before,*::after{-webkit-backdrop-filter:none!important;backdrop-filter:none!important}
.blur .glass{background:var(--glass)}
/* Music screen on the TV: keep its look, but make every moving part
   something the GPU can move without redrawing. The playing disc spins as
   one ready-drawn layer; grooves and sheen are drawn once; the hand-drawn
   ring draws in once instead of flickering forever; only the front disc has
   the big soft shadow. */
.dk-art.spin{will-change:transform}
.dk[data-mnav="0"] .dk-face{box-shadow:none}
.dk[data-mnav="0"] .dk-face.back{display:none}
/* On the TV the discs start lighter: they still spin, but without the
   grooves, sheen and soft shadows, which cost the most to draw (the TV dipped
   to ~30 fps whenever a disc was picked). */
.dk-groove,.dk-sheen{display:none}
.dk-face{box-shadow:none!important}
/* If this TV still can't keep up, the page switches itself to these: no spin or ring either (see below). */
.mu-lite .dk-art.spin{animation:none}
.mu-lite .scrib{display:none!important}
.mu-lite .dk-groove,.mu-lite .dk-sheen{display:none}
.mu-lite .dk-face{box-shadow:none!important}
#fps{position:fixed;left:12px;top:12px;z-index:99;padding:6px 12px;border-radius:10px;background:rgba(0,0,0,.7);color:#fff;font:600 18px/1.2 sans-serif;display:none}
.scrib path{opacity:1;animation:scribDraw .62s cubic-bezier(.4,0,.2,1) forwards!important}
.scrib path:nth-child(n+2){display:none}
</style>
</head>
<body>
<div id="frame"><div id="stage"></div></div>
<script id="tpl" type="text/x-template">%(markup)s</script>
<script>%(runtime)s</script>
<script>
%(code)s
(function () {
  var stage = document.getElementById('stage');
  // Fit the 1920x1080 design to the window. When only the height drops (the
  // on-screen keyboard opening), keep the size so the launcher doesn't shrink.
  var W = 0, H = 0;
  function fit() {
    // The frame's size, not innerWidth: on screens with a pixel ratio above 1
    // the 1920px design would otherwise widen the page and zoom it in.
    var fr = document.getElementById('frame'), w = fr.clientWidth, h = fr.clientHeight;
    if (w === W && h < H) return;
    W = w; H = h;
    console.log('tvhome fit ' + W + 'x' + H + ' dpr ' + devicePixelRatio);
    var s = Math.min(W / 1920, H / 1080);
    stage.style.transform = 'translate(' + Math.round((W - 1920 * s) / 2) + 'px,' + Math.round((H - 1080 * s) / 2) + 'px) scale(' + s + ')';
  }
  fit();
  addEventListener('resize', fit);
  // The TV's keyboard opens whenever a text box gets focus. Moving through the
  // home screen with the arrows shouldn't do that, so a text box stays read-only
  // until OK is pressed on it. The browser's address box opens on OK already.
  function typable(el) { return el && el.tagName === 'INPUT' && el.getAttribute('data-id') !== 'wb-input'; }
  document.addEventListener('focusin', function (e) {
    if (typable(e.target) && !e.target.__typing) e.target.readOnly = true;
  }, true);
  document.addEventListener('focusout', function (e) {
    if (typable(e.target)) { e.target.__typing = false; e.target.readOnly = true; }
  }, true);
  document.addEventListener('keydown', function (e) {
    var el = e.target;
    // A key from a real keyboard (or the remote's number keys) types straight away.
    if (typable(el) && el.readOnly && e.key && e.key.length === 1) { el.__typing = true; el.readOnly = false; return; }
    if (typable(el) && el.readOnly && (e.key === 'Enter' || e.keyCode === 23)) {
      e.preventDefault(); e.stopPropagation();
      el.__typing = true; el.readOnly = false;
      if (window.AiwaHost && AiwaHost.showKeyboard) AiwaHost.showKeyboard();
    }
  }, true);
  // Frame rate on the music screen. While it is open, count frames; if the TV
  // stays under about 40 frames a second for two checks in a row, switch the
  // discs to the lighter look (no spin, ring, grooves or shadows) for this
  // session. The 0 key on the remote shows the count in the corner.
  (function () {
    var box = document.createElement('div'); box.id = 'fps'; document.body.appendChild(box);
    var show = false, slow = 0, n = 0, t0 = 0, running = false;
    function open() { return !!document.querySelector('.msh, .msh2'); }
    function frame(t) {
      if (!open() && !show) { running = false; return; }
      if (!t0) { t0 = t; n = 0; }
      n++;
      if (t - t0 >= 2000) {
        var fps = n * 1000 / (t - t0);
        box.textContent = Math.round(fps) + ' fps' + (document.body.classList.contains('mu-lite') ? ' · lighter discs' : '');
        if (open() && !document.body.classList.contains('mu-lite')) {
          slow = fps < 40 ? slow + 1 : 0;
          if (slow >= 2) { document.body.classList.add('mu-lite'); console.log('tvhome music screen slow (' + Math.round(fps) + ' fps): lighter discs'); }
        }
        t0 = t; n = 0;
      }
      requestAnimationFrame(frame);
    }
    function start() { if (!running) { running = true; t0 = 0; requestAnimationFrame(frame); } }
    setInterval(function () { if (open()) start(); }, 1000);
    document.addEventListener('keydown', function (e) {
      if (e.key === '0' && !(e.target && e.target.tagName === 'INPUT')) { show = !show; box.style.display = show ? 'block' : 'none'; if (show) start(); }
    }, true);
  })();
  window.launcher = dcLite.mount(Component, stage, document.getElementById('tpl').textContent, %(props)s);
  window.launcherBack = function () { window.launcher.goBack(); };
  // If the focused cover disappears, keys land on the page itself and the
  // screen seems frozen: hand them to the launcher and put focus back.
  document.addEventListener('keydown', function (e) {
    var t = e.target;
    if (t !== document.body && t !== document.documentElement) return;
    var l = window.launcher, root = document.querySelector('[data-st-root]');
    if (!l || !root) return;
    var back = document.querySelector('[data-id="mu-disc"]') || document.querySelector('[data-id="stage"]') || root;
    back.focus({ preventScroll: true });
    l.handleKey({ key: e.key, keyCode: e.keyCode, repeat: e.repeat, target: back, preventDefault: function () { e.preventDefault(); }, stopPropagation: function () {} });
  });
  window.launcherHome = function () {
    var l = window.launcher;
    l.pending = 'stage';
    l.setState({ br: null, muSaver: false, pick: null, flipped: null, full: null, music: false, settings: false, allset: false, web: false, menu: null, idle: false, closing: null, barOpen: false, grab: null, focus: 'stage' });
  };
  setTimeout(function () { var el = document.querySelector('[data-id="stage"]') || document.querySelector('[data-st-root]'); if (el) el.focus({ preventScroll: true }); }, 50);
})();
</script>
</body>
</html>
"""
os.makedirs(out_dir, exist_ok=True)
page = shell % {"helmet": helmet, "markup": markup, "runtime": runtime, "code": code, "props": json.dumps(props)}
with open(os.path.join(out_dir, "index.html"), "w", encoding="utf-8") as f:
    f.write(page)
print("wrote", os.path.join(out_dir, "index.html"), len(page), "bytes", file=sys.stderr)
