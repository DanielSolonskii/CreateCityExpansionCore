'use strict';

(() => {
  const allowedTags = ['p', 'br', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'strong', 'em', 'ul', 'ol', 'li', 'blockquote', 'pre', 'code', 'hr', 'a'];
  function safeUrl(value) {
    try {
      const url = new URL(value);
      if (url.protocol === 'http:' || url.protocol === 'https:') return !!url.hostname && !url.username && !url.password;
      return url.protocol === 'mailto:' && /^[^\s?<>@]+@[^\s?<>@]+$/.test(url.pathname) && !url.search && !url.hash;
    } catch { return false; }
  }
  const parser = window.markdownit('commonmark', { html: false, breaks: false, linkify: false, typographer: false, maxNesting: 64 });
  parser.validateLink = safeUrl;
  // Covers use the existing upload control. Markdown never fetches a remote image.
  parser.renderer.rules.image = (tokens, index) => parser.utils.escapeHtml(tokens[index].content || '');

  function fragment(source) {
    const clean = window.DOMPurify.sanitize(parser.render(source), {
      ALLOWED_TAGS: allowedTags, ALLOWED_ATTR: ['href', 'title', 'start'],
      ALLOW_DATA_ATTR: false, ALLOW_ARIA_ATTR: false, RETURN_DOM_FRAGMENT: true
    });
    for (const link of clean.querySelectorAll('a')) {
      if (!safeUrl(link.getAttribute('href') || '')) { link.replaceWith(...link.childNodes); continue; }
      link.target = '_blank'; link.rel = 'noopener noreferrer';
    }
    return clean;
  }

  function plain(source) {
    function walk(node, depth = 0) {
      if (node.nodeType === 3) return node.nodeValue;
      const tag = node.nodeName.toLowerCase();
      const children = () => [...node.childNodes].map((child) => walk(child, depth)).join('');
      if (tag === 'br') return '\n';
      if (tag === 'hr') return '——\n\n';
      if (tag === 'pre') return node.textContent.replace(/\n$/, '') + '\n\n';
      if (tag === 'a') {
        const label = children(), url = node.getAttribute('href');
        return label === url ? label : label + ' (' + url + ')';
      }
      if (tag === 'ul' || tag === 'ol') {
        let number = Number(node.getAttribute('start')) || 1;
        return [...node.children].filter((child) => child.nodeName === 'LI').map((child) => {
          const prefix = tag === 'ol' ? number++ + '. ' : '• ';
          return '  '.repeat(depth) + prefix + [...child.childNodes].map((part) => walk(part, depth + 1)).join('').trim();
        }).join('\n') + '\n\n';
      }
      if (tag === 'blockquote') return children().trim().split('\n').map((line) => '> ' + line).join('\n') + '\n\n';
      if (/^(p|h[1-6])$/.test(tag)) return children().trim() + '\n\n';
      return children();
    }
    return walk(fragment(source)).replace(/\n{3,}/g, '\n\n').trim();
  }

  function render(node, source, format, channel = 'markdown') {
    node.classList.toggle('markdown-content', format === 'MARKDOWN' && channel !== 'launcher');
    node.classList.toggle('telegram-markdown', format === 'MARKDOWN' && channel === 'telegram');
    if (format !== 'MARKDOWN') { node.textContent = source; return; }
    if (channel === 'launcher') { node.textContent = plain(source); return; }
    node.replaceChildren(fragment(source));
  }
  window.NewsroomMarkdown = Object.freeze({ render, fragment, plain, safeUrl });
})();
