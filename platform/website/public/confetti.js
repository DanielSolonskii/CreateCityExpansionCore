// A single burst on entry. Keep downloads, controls and screen readers unobstructed.
export function celebrate(layer) {
  if (!window.matchMedia || !layer.animate) return;
  const motion = window.matchMedia('(prefers-reduced-motion: reduce)');
  if (motion.matches) return;
  const colors = ['#ffb545', '#ff795f', '#74d5bc', '#fff0c8', '#81c2ff'];
  const { width, height } = layer.getBoundingClientRect();
  const count = Math.min(115, Math.max(42, Math.round(width / 10)));
  const clear = () => {
    layer.replaceChildren();
    motion.removeEventListener('change', clear);
  };
  motion.addEventListener('change', clear);
  let remaining = count;
  for (let i = 0; i < count; i++) {
    const piece = document.createElement('span');
    const size = 5 + Math.random() * 5;
    const drift = Math.random() * 180 - 90;
    const spin = (Math.random() < .5 ? -1 : 1) * (360 + Math.random() * 480);
    Object.assign(piece.style, {
      position: 'absolute', top: '-20px', left: Math.random() * 100 + '%',
      background: colors[i % colors.length], width: size + 'px', height: size * 1.65 + 'px',
      borderRadius: i % 4 === 0 ? '50%' : '1px'
    });
    layer.append(piece);
    const fall = piece.animate([
      { transform: 'translate(0,0) rotate(0) rotateX(0)' },
      { transform: 'translate(' + drift + 'px,' + (height + 30) + 'px) rotate(' + spin + 'deg) rotateX(720deg)' }
    ], { delay: 200 + Math.random() * 1400, duration: 2000 + Math.random() * 1900, easing: 'cubic-bezier(.27,.12,.65,.9)' });
    fall.onfinish = () => {
      piece.remove();
      if (--remaining === 0) clear();
    };
  }
  return clear;
}
