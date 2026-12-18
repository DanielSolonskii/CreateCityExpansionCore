(() => {
  if (!Element.prototype.animate || !window.IntersectionObserver) return;
  const reduced = matchMedia('(prefers-reduced-motion: reduce)');
  const active = new Map();

  function play(el, start, end, ms = 440, delay = 0) {
    if (!el || reduced.matches || document.hidden) return;
    active.get(el)?.cancel();
    const animation = el.animate([start, end], {
      duration: ms, easing: 'cubic-bezier(.2,.78,.22,1)', delay, fill: 'backwards'
    });
    active.set(el, animation);
    const clear = () => { if (active.get(el) === animation) active.delete(el); };
    animation.onfinish = animation.oncancel = clear;
  }
  reduced.addEventListener('change', () => {
    if (reduced.matches) active.forEach(animation => animation.cancel());
  });
  function rise(el, distance = 14, delay = 0, ms = 440) {
    play(el, {opacity: .3, translate: '0 ' + distance + 'px'}, {opacity: 1, translate: '0 0'}, ms, delay);
  }

  // Never gate the first paint or the primary actions on animation.
  const watch = new IntersectionObserver(entries => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue;
      const el = entry.target;
      watch.unobserve(el);
      if (el.matches('.atlas')) {
        for (const layer of el.querySelectorAll('.rails,.trains')) {
          play(layer, {clipPath:'inset(0 100% 0 0)'}, {clipPath:'inset(0 0% 0 0)'}, 640);
        }
      } else if (el.matches('.ct-book')) {
        play(el.querySelector('.ct-sign'), {translate:'0 -20%', rotate:'-2deg'}, {translate:'0 0', rotate:'0deg'}, 570);
      } else {
        rise(el);
      }
    }
  }, { threshold: .04 });
  document.querySelectorAll('#freight .atlas,.community-intro,.social-preview,.ct-book,.night-copy figure')
    .forEach(el => watch.observe(el));

  const changes = new MutationObserver(records => {
    for (const record of records) {
      if (record.type === 'attributes' && !record.target.hidden) rise(record.target, 7, 0, 260);
      if (record.target.matches('.conversation')) {
        record.addedNodes.forEach((node, i) => { if (node.nodeType === 1) rise(node, 9, i * 120, 300); });
      } else if (record.target.matches('.ct-chat p')) rise(record.target.parentElement, 7, 0, 290);
    }
  });
  document.querySelectorAll('#community [role=tabpanel]').forEach(panel =>
    changes.observe(panel, {attributes:true, attributeFilter:['hidden']}));
  document.querySelectorAll('.conversation,.ct-chat p').forEach(el => changes.observe(el, {childList:true}));
})();
