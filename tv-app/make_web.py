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
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>TV Home</title>
%(helmet)s
<style>
html,body{margin:0;height:100%%;background:#000;overflow:hidden}
#stage{position:absolute;left:0;top:0;width:1920px;height:1080px;transform-origin:0 0}
</style>
</head>
<body>
<div id="stage"></div>
<script id="tpl" type="text/x-template">%(markup)s</script>
<script>%(runtime)s</script>
<script>
%(code)s
(function () {
  var stage = document.getElementById('stage');
  function fit() { var s = Math.min(innerWidth / 1920, innerHeight / 1080); stage.style.transform = 'scale(' + s + ')'; }
  fit();
  addEventListener('resize', fit);
  window.launcher = dcLite.mount(Component, stage, document.getElementById('tpl').textContent, %(props)s);
  window.launcherBack = function () { window.launcher.goBack(); };
  window.launcherHome = function () {
    var l = window.launcher;
    l.pending = 'stage';
    l.setState({ full: null, music: false, settings: false, allset: false, web: false, menu: null, idle: false, closing: null, barOpen: false, grab: null, focus: 'stage' });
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
