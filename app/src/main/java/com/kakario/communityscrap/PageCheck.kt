package com.kakario.communityscrap

import org.jsoup.Jsoup

/** 사이트가 띄우는 '사람 확인' 화면 감지. 통과는 사용자가 직접 한다 */
object PageCheck {
    // 2026-12 실제 접속으로 확인한 제목: 에펨코리아, 아카라이브(Cloudflare)
    private val titles = listOf("에펨코리아 보안 시스템", "Just a moment", "잠시만 기다리십시오")

    fun isCheckTitle(title: String?): Boolean = title != null && titles.any { title.contains(it, ignoreCase = true) }

    fun isCheckHtml(html: String): Boolean = isCheckTitle(runCatching { Jsoup.parse(html).title() }.getOrNull())

    /**
     * 지금 페이지의 뼈대만 글자로 뽑는다 (목록·글 규격 맞추기용).
     * 글 내용·닉네임은 가/a/0 으로 바꾸고, 입력값·쿠키·스크립트·주소 뒤 값은 넣지 않는다.
     */
    val STRUCTURE_JS = """
(function(){
  var MAX = 30000, out = [], size = 0, full = false;
  var SKIP = {SCRIPT:1,STYLE:1,NOSCRIPT:1,SVG:1,IFRAME:1,LINK:1,META:1,TEMPLATE:1,OPTION:1,TEXTAREA:1,CANVAS:1,OBJECT:1};
  function mask(t){ return t.replace(/\s+/g,' ').trim().slice(0,16).replace(/[^\x00-\x7F]/g,'가').replace(/[A-Za-z]/g,'a').replace(/[0-9]/g,'0'); }
  function name(s){ return String(s).replace(/[0-9]{3,}/g,'000').slice(0,80); }
  function link(u){
    try {
      var x = new URL(u, location.href);
      if (x.protocol.indexOf('http') !== 0) return x.protocol;
      var path = x.pathname.split('/').map(function(p){
        if (/^(@|%40)/.test(p)) return '@';
        if (/%/.test(p)) return '가';
        return p.length > 24 ? '~' : p.replace(/[0-9]{3,}/g,'000');
      }).join('/');
      var keys = []; x.searchParams.forEach(function(v,k){ keys.push(name(k)); });
      return (x.host === location.host ? '' : x.host) + path + (keys.length ? '?' + keys.join('&') : '');
    } catch(e) { return ''; }
  }
  function sig(e){ return e.tagName + '.' + (typeof e.className === 'string' ? name(e.className) : ''); }
  function put(s){ if (size + s.length + 1 > MAX) { full = true; return; } out.push(s); size += s.length + 1; }
  function walk(e, d){
    if (full || SKIP[e.tagName.toUpperCase()] || d > 40) return;
    var c = typeof e.className === 'string' ? e.className.trim().split(/\s+/).filter(Boolean).map(name).join('.') : '';
    var s = new Array(d + 1).join(' ') + e.tagName.toLowerCase() + (e.id ? '#' + name(e.id) : '') + (c ? '.' + c : '');
    if (e.tagName === 'A' && e.getAttribute('href')) s += ' →' + link(e.getAttribute('href'));
    if (e.tagName === 'IMG') s += ' [' + ['src','data-src','data-original'].filter(function(k){ return e.hasAttribute(k); }).join(',') + ']';
    var own = '';
    for (var i = 0; i < e.childNodes.length; i++) if (e.childNodes[i].nodeType === 3) own += e.childNodes[i].nodeValue;
    own = mask(own); if (own) s += ' "' + own + '"';
    put(s);
    var last = '', run = 0, more = 0;
    for (var j = 0; j < e.children.length; j++) {
      var k = e.children[j], g = sig(k);
      if (g === last) run++; else { if (more) put(new Array(d + 2).join(' ') + '…x' + more); last = g; run = 1; more = 0; }
      if (run > 3) { more++; continue; }
      walk(k, d + 1);
    }
    if (more) put(new Array(d + 2).join(' ') + '…x' + more);
  }
  walk(document.body, 0);
  return '[페이지 구조] ' + location.host + link(location.href) + ' 폭' + window.innerWidth + '\n' + out.join('\n') + (full ? '\n(길어서 잘림)' : '');
})()
"""
}
