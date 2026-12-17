/*
 * dc-lite: a small stand-alone runtime for the launcher design file
 * (design/stage-demo.dc.html), so the same design runs on the TV without the
 * design tool. It supports what that file uses: {{ path }} bindings in text and
 * attributes, <sc-if value>, <sc-for list as>, on* event attributes, and a
 * Component class with state, setState, forceUpdate and the usual lifecycle
 * methods. Rendering is keyed by template position, so elements keep their
 * identity (focus, running animations) across updates.
 */
(function () {
  'use strict';

  var SVG_NS = 'http://www.w3.org/2000/svg';
  var EVENTS = {
    onclick: 'click', onchange: 'input', oninput: 'input', onfocus: 'focus', onblur: 'blur',
    onkeydown: 'keydown', onkeyup: 'keyup', onwheel: 'wheel',
    onpointerenter: 'pointerenter', onpointerleave: 'pointerleave', onpointermove: 'pointermove',
    onpointerdown: 'pointerdown', onpointerup: 'pointerup'
  };
  var BIND = /\{\{\s*([^}]+?)\s*\}\}/g;
  var ONLY = /^\s*\{\{\s*([^}]+?)\s*\}\}\s*$/;
  var nextId = 0;

  // ---------------------------------------------------------------- compile
  function parts(str) {
    var out = [], last = 0, m;
    BIND.lastIndex = 0;
    while ((m = BIND.exec(str))) {
      if (m.index > last) out.push(str.slice(last, m.index));
      out.push({ path: m[1].trim().split('.') });
      last = m.index + m[0].length;
    }
    if (last < str.length) out.push(str.slice(last));
    return out;
  }

  function compile(node) {
    if (node.nodeType === 3) {
      if (!/\S/.test(node.nodeValue) && node.nodeValue.indexOf('\n') >= 0) return null;
      return { t: 'text', id: nextId++, parts: parts(node.nodeValue) };
    }
    if (node.nodeType !== 1) return null;
    var tag = node.tagName.toLowerCase();
    var kids = [];
    for (var c = node.firstChild; c; c = c.nextSibling) { var k = compile(c); if (k) kids.push(k); }
    if (tag === 'sc-if') return { t: 'if', id: nextId++, value: ONLY.exec(node.getAttribute('value'))[1].split('.'), kids: kids };
    if (tag === 'sc-for') return { t: 'for', id: nextId++, list: ONLY.exec(node.getAttribute('list'))[1].split('.'), as: node.getAttribute('as'), kids: kids };
    var attrs = [];
    for (var i = 0; i < node.attributes.length; i++) {
      var a = node.attributes[i], name = a.name;
      if (name.indexOf('hint-') === 0) continue;
      var only = ONLY.exec(a.value);
      if (EVENTS[name]) { if (only) attrs.push({ ev: EVENTS[name], path: only[1].split('.') }); continue; }
      attrs.push({ name: name === 'tabindex' ? 'tabindex' : name, only: only ? only[1].split('.') : null, parts: only ? null : parts(a.value) });
    }
    return { t: 'el', id: nextId++, tag: tag, svg: node.namespaceURI === SVG_NS, attrs: attrs, kids: kids };
  }

  // ---------------------------------------------------------------- render to vnodes
  function lookup(path, scope) {
    var v = scope;
    for (var i = 0; i < path.length; i++) { if (v == null) return undefined; v = v[path[i]]; }
    return v;
  }
  function text(ps, scope) {
    var s = '';
    for (var i = 0; i < ps.length; i++) { var p = ps[i]; if (typeof p === 'string') s += p; else { var v = lookup(p.path, scope); s += v == null ? '' : v; } }
    return s;
  }
  function child(scope, name, value) { var o = Object.create(scope); o[name] = value; return o; }

  function build(nodes, scope, key, out) {
    for (var i = 0; i < nodes.length; i++) {
      var n = nodes[i], k = key + '.' + n.id;
      if (n.t === 'text') out.push({ t: 'text', key: k, text: text(n.parts, scope) });
      else if (n.t === 'if') { if (lookup(n.value, scope)) build(n.kids, scope, k, out); }
      else if (n.t === 'for') {
        var list = lookup(n.list, scope) || [];
        for (var j = 0; j < list.length; j++) {
          // An item with a _key keeps its element when items before it come
          // or go, so its CSS transitions run instead of jumping.
          var it = list[j], ik = it && it._key != null ? '@' + it._key : j;
          build(n.kids, child(scope, n.as, it), k + '#' + ik, out);
        }
      } else {
        var props = {}, evs = {};
        for (var a = 0; a < n.attrs.length; a++) {
          var at = n.attrs[a];
          if (at.ev) evs[at.ev] = lookup(at.path, scope);
          else props[at.name] = at.only ? lookup(at.only, scope) : text(at.parts, scope);
        }
        var kids = [];
        build(n.kids, scope, k, kids);
        out.push({ t: 'el', key: k, tag: n.tag, svg: n.svg, props: props, evs: evs, kids: kids });
      }
    }
    return out;
  }

  // ---------------------------------------------------------------- patch the DOM
  function dispatcher(e) { var h = this.__h && this.__h[e.type]; if (typeof h === 'function') return h(e); }

  function setProps(el, v) {
    var old = el.__p || {}, p = v.props;
    for (var name in old) if (!(name in p)) el.removeAttribute(name);
    for (name in p) {
      var val = p[name];
      if (name === 'value' && (v.tag === 'input' || v.tag === 'textarea')) {
        var s = val == null ? '' : String(val);
        if (el.value !== s) el.value = s;
        continue;
      }
      if (old[name] === val && el.__p) continue;
      if (val == null || val === false) el.removeAttribute(name);
      else el.setAttribute(name, val === true ? '' : String(val));
    }
    el.__p = p;
    var h = el.__h || (el.__h = {});
    for (var ev in v.evs) {
      if (!h.hasOwnProperty(ev)) el.addEventListener(ev, dispatcher, ev === 'wheel' ? { passive: false } : false);
      h[ev] = v.evs[ev];
    }
    for (ev in h) if (!(ev in v.evs)) h[ev] = null;
  }

  function create(v, svg) {
    if (v.t === 'text') { var t = document.createTextNode(v.text); t.__k = v.key; return t; }
    var inSvg = svg || v.svg || v.tag === 'svg';
    var el = inSvg ? document.createElementNS(SVG_NS, v.tag) : document.createElement(v.tag);
    el.__k = v.key;
    setProps(el, v);
    for (var i = 0; i < v.kids.length; i++) el.appendChild(create(v.kids[i], inSvg));
    return el;
  }

  function same(v, el) {
    return v.t === 'text' ? el.nodeType === 3 : (el.nodeType === 1 && el.nodeName.toLowerCase() === v.tag);
  }

  function patchKids(parent, vs, svg) {
    var want = {}, old = {}, c, nx, i;
    for (i = 0; i < vs.length; i++) want[vs[i].key] = vs[i];
    // Drop what is gone first, so nothing that stays has to move (a moved
    // element loses focus and restarts its animations).
    for (c = parent.firstChild; c; c = nx) {
      nx = c.nextSibling;
      if (!c.__k) continue;
      if (want[c.__k] && same(want[c.__k], c)) old[c.__k] = c; else parent.removeChild(c);
    }
    var at = parent.firstChild;
    for (i = 0; i < vs.length; i++) {
      while (at && !at.__k) at = at.nextSibling;
      var v = vs[i], el = old[v.key];
      if (el) {
        if (v.t === 'text') { if (el.nodeValue !== v.text) el.nodeValue = v.text; }
        else { setProps(el, v); patchKids(el, v.kids, svg || v.svg || v.tag === 'svg'); }
      } else el = create(v, svg);
      if (el !== at) parent.insertBefore(el, at || null); else at = at.nextSibling;
    }
  }

  // ---------------------------------------------------------------- component base
  function DCLogic(props) { this.props = props || {}; this.state = {}; }
  DCLogic.prototype.setState = function (p, cb) {
    var next = typeof p === 'function' ? p(this.state, this.props) : p;
    this.state = Object.assign({}, this.state, next);
    this.__schedule(cb);
  };
  DCLogic.prototype.forceUpdate = function (cb) { this.__schedule(cb); };
  DCLogic.prototype.__schedule = function (cb) {
    var self = this;
    if (cb) (this.__cbs || (this.__cbs = [])).push(cb);
    if (this.__queued) return;
    this.__queued = true;
    Promise.resolve().then(function () { self.__queued = false; self.__render(); });
  };
  DCLogic.prototype.__render = function () {
    var data = this.renderVals();
    patchKids(this.__host, build(this.__tpl, data, 'r', []), false);
    if (this.__mounted) { if (this.componentDidUpdate) this.componentDidUpdate(); }
    var cbs = this.__cbs; this.__cbs = null;
    if (cbs) cbs.forEach(function (f) { f(); });
  };

  function mount(Component, host, markup, props) {
    var doc = new DOMParser().parseFromString('<!doctype html><body>' + markup, 'text/html');
    var tpl = [];
    for (var c = doc.body.firstChild; c; c = c.nextSibling) { var k = compile(c); if (k) tpl.push(k); }
    var comp = new Component(props);
    comp.__host = host;
    comp.__tpl = tpl;
    comp.__render();
    comp.__mounted = true;
    if (comp.componentDidMount) comp.componentDidMount();
    window.addEventListener('unload', function () { if (comp.componentWillUnmount) comp.componentWillUnmount(); });
    return comp;
  }

  window.DCLogic = DCLogic;
  window.dcLite = { mount: mount };
})();
