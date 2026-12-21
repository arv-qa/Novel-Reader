package com.arvqa.novelreader.reader

/**
 * Script that finds the element holding the chapter text at a tap, given as fractions of
 * the page's width and height, and returns a CSS selector for it, or "" when there is
 * nothing to find. The holder is the tapped paragraph's parent, or the paragraph itself
 * when it splits its text with line breaks. Ids and classes with digits in them change
 * from chapter to chapter, so the selector leaves them out (an id keeps the part before
 * its first digit), and it adds ancestors until the holder is the first element it finds,
 * or else gives the holder's place in the page.
 */
fun pickScript(x: Float, y: Float): String = """(function(fx, fy) {
  var el = document.elementFromPoint(fx * window.innerWidth, fy * window.innerHeight);
  while (el && el !== document.body && getComputedStyle(el).display === 'inline') el = el.parentElement;
  if (!el || el === document.body || el === document.documentElement) return '';
  var box = el.querySelector('br') ? el : el.parentElement;
  if (!box || box === document.body || box === document.documentElement) box = el;
  function part(e) {
    var tag = e.tagName.toLowerCase();
    if (e.id && !/\d/.test(e.id)) return '#' + CSS.escape(e.id);
    var stem = e.id.replace(/\d.*$/, '');
    if (stem.length >= 3) return tag + '[id^="' + stem.replace(/["\\]/g, '') + '"]';
    var classes = Array.prototype.filter.call(e.classList, function(c) { return !/\d/.test(c); }).slice(0, 2);
    return tag + classes.map(function(c) { return '.' + CSS.escape(c); }).join('');
  }
  var selector = part(box);
  var up = box.parentElement;
  for (var n = 0; n < 4 && up && up !== document.body && document.querySelector(selector) !== box; n++) {
    selector = part(up) + ' ' + selector;
    up = up.parentElement;
  }
  if (document.querySelector(selector) === box) return selector;
  // No names tell it apart, so its place among its siblings does.
  var path = [];
  for (var e = box; e && e !== document.body; e = e.parentElement) {
    var k = 1;
    for (var s = e.previousElementSibling; s; s = s.previousElementSibling) if (s.tagName === e.tagName) k++;
    path.unshift(e.tagName.toLowerCase() + ':nth-of-type(' + k + ')');
  }
  return 'body > ' + path.join(' > ');
})($x, $y)"""
