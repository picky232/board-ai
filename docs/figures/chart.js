// 발표 그림용 최소 SVG 차트 도우미. 로그 축과 점·선·글자만 그린다.
const NS = 'http://www.w3.org/2000/svg';
function el(svg, tag, attrs, text) {
  const e = document.createElementNS(NS, tag);
  for (const k in attrs) e.setAttribute(k, attrs[k]);
  if (text !== undefined) e.textContent = text;
  svg.appendChild(e);
  return e;
}
function scale(d0, d1, r0, r1, log) {
  const f = log ? Math.log10 : (v) => v;
  return (v) => r0 + ((f(v) - f(d0)) / (f(d1) - f(d0))) * (r1 - r0);
}
function line(svg, pts, color, width = 4, dash) {
  el(svg, 'polyline', { points: pts.map((p) => p.join(',')).join(' '), fill: 'none', stroke: color, 'stroke-width': width, 'stroke-dasharray': dash || '' });
}
function dot(svg, x, y, color, r = 9) {
  el(svg, 'circle', { cx: x, cy: y, r, fill: color, stroke: '#fff', 'stroke-width': 3 });
}
function text(svg, x, y, s, size = 20, opts = {}) {
  return el(svg, 'text', { x, y, 'font-size': size, fill: opts.fill || '#1f2430', 'text-anchor': opts.anchor || 'start', 'font-weight': opts.weight || 500 }, s);
}
