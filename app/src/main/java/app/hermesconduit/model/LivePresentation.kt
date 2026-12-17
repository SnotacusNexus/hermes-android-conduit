package app.hermesconduit.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Live Pages presentation opt-in, ported from iOS `LivePresentation`:
 * a page whose first bytes are `<!doctype html>` followed by
 * `<!-- conduit:slides-v1 -->` gets slide navigation in presentation mode.
 * Ordinary Live Pages are untouched.
 */
object LivePresentation {
    const val marker = "<!-- conduit:slides-v1 -->"

    private val optIn = Regex(
        """^[\t\n\f\r ]*<!doctype html>[\t\n\f\r ]*<!-- conduit:slides-v1 -->""",
        RegexOption.IGNORE_CASE,
    )

    fun recognizes(html: String): Boolean = optIn.containsMatchIn(html.take(256))

    /** Prompt left in the composer of a new chat by "Create presentation" (not sent). */
    val PROMPT = """
Create a presentation about [topic] for [audience]. Publish it as a new Hermes Live Page using conduit_page_publish and return its Live Page card. Use a clear opening, one key idea per slide, and a specific closing recommendation.

Make it a self-contained HTML document. Start with <!doctype html> followed on the next line by <!-- conduit:slides-v1 -->. In the body place the slides inside one <main data-conduit-deck>. Each slide must be a direct <section data-conduit-slide> child with its own heading. Use responsive CSS and keep every slide readable on a phone; no CDN, external fonts, JavaScript, or custom navigation needed. Conduit adds presentation controls. Keep the unpresented HTML usable as a scrolling document. When I ask for revisions, publish a new version of the same page, not a duplicate.
""".trim()

    /**
     * CSS + JS prelude that turns `main[data-conduit-deck] > section[data-conduit-slide]`
     * into a slide deck: prev/next buttons, slide counter, arrow/PageUp/PageDown/Home/End
     * keys, and horizontal swipe. Same runtime and labels as iOS.
     */
    fun prelude(previous: String, next: String, countLabel: String, controlFontSize: Int = 16): String {
        val labels = listOf(previous, next, countLabel)
        // An HTML parser must never see a closing script tag in label data.
        val safe = JsonArray(labels.map { JsonPrimitive(it) }).toString().replace("<", "\\u003c")
        val size = controlFontSize.coerceIn(16, 64)
        return slidesCss(size) + "<script>\n(" + SLIDES_RUNTIME + ")(" + safe + ");\n</script>"
    }

    private fun slidesCss(controlFontSize: Int): String = """
        <style>
        html.conduit-presenting{--conduit-slide-control-size:${controlFontSize}px}
        html.conduit-presenting body{padding-bottom:calc(var(--conduit-slide-control-size) * 3.75 + .5rem + env(safe-area-inset-bottom))!important}
        html.conduit-presenting [data-conduit-slide][hidden]{display:none!important}
        #conduit-slide-controls{position:fixed;z-index:2147483646;right:0;bottom:0;left:0;
          background:#171923;color:#fff;display:flex;align-items:center;justify-content:center;
          gap:clamp(.25rem,3vw,1rem);min-height:3.5em;padding:.25rem .5rem max(.25rem,env(safe-area-inset-bottom));
          font:600 var(--conduit-slide-control-size) -apple-system,BlinkMacSystemFont,sans-serif}
        #conduit-slide-controls button{border:1px solid #a0a9bc;background:#242a38;color:#fff;
          border-radius:.7rem;font:inherit;font-size:1.3em;min-width:44px;min-height:44px;width:2.3em;height:1.8em;cursor:pointer}
        #conduit-slide-controls button:disabled{opacity:.4;cursor:default}
        #conduit-slide-controls button:focus-visible{outline:3px solid #a9d3ff;outline-offset:2px}
        #conduit-slide-count{min-width:0;text-align:center;font-variant-numeric:tabular-nums}
        </style>
        """.trimIndent()

    private const val SLIDES_RUNTIME = """
function(labels) {
  function mount() {
    const deck = document.querySelector('main[data-conduit-deck]');
    if (!deck) return;
    const slides = Array.from(deck.children).filter(child => child.matches('section[data-conduit-slide]'));
    if (!slides.length) return;

    let index = 0;
    const bar = document.createElement('nav');
    bar.id = 'conduit-slide-controls';
    bar.setAttribute('aria-label', labels[2]);
    const control = (label, symbol) => {
      const button = document.createElement('button');
      button.type = 'button';
      button.setAttribute('aria-label', label);
      button.textContent = symbol;
      return button;
    };
    const previous = control(labels[0], '\u2190');
    const next = control(labels[1], '\u2192');
    const count = document.createElement('span');
    count.id = 'conduit-slide-count';
    count.setAttribute('aria-live', 'polite');
    bar.append(previous, count, next);
    document.body.append(bar);
    document.documentElement.classList.add('conduit-presenting');

    function show(requested) {
      index = Math.min(slides.length - 1, Math.max(0, requested));
      slides.forEach((slide, position) => { slide.hidden = position !== index; });
      const step = (index + 1).toLocaleString() + ' / ' + slides.length.toLocaleString();
      count.textContent = step;
      count.setAttribute('aria-label', labels[2] + ' ' + step);
      previous.disabled = index === 0;
      next.disabled = index === slides.length - 1;
      window.scrollTo(0, 0);
    }

    previous.addEventListener('click', () => show(index - 1));
    next.addEventListener('click', () => show(index + 1));
    document.addEventListener('keydown', event => {
      if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey ||
          event.target?.closest?.('input,textarea,select,[contenteditable]')) return;
      const to = {ArrowLeft: index - 1, ArrowRight: index + 1, PageUp: index - 1,
                  PageDown: index + 1, Home: 0, End: slides.length - 1}[event.key];
      if (typeof to !== 'number') return;
      event.preventDefault();
      show(to);
    });
    let touch = null;
    deck.addEventListener('touchstart', event => {
      const point = event.touches[0];
      touch = event.touches.length === 1 && !event.target?.closest?.('a,button,input,textarea,select,[contenteditable]')
        ? {x: point.clientX, y: point.clientY} : null;
    }, {passive: true});
    deck.addEventListener('touchcancel', () => { touch = null; }, {passive: true});
    deck.addEventListener('touchend', event => {
      const point = event.changedTouches[0];
      const start = touch;
      touch = null;
      if (!start || !point || event.touches.length) return;
      const dx = point.clientX - start.x, dy = point.clientY - start.y;
      if (Math.abs(dx) >= 60 && Math.abs(dx) > 1.5 * Math.abs(dy)) show(index + (dx < 0 ? 1 : -1));
    }, {passive: true});
    show(0);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', mount, {once: true});
  else mount();
}
"""

    private val HEAD_OPEN = Regex("""(?i)<head(\s[^>]*)?>""")
    private val DOCTYPE_PREFIX = Regex("""(?i)^[\t\n\f\r ]*<!doctype[^>]*>""")

    /**
     * Insert [addition] as early as possible: right after the first real `<head>` opening
     * (one inside an HTML comment is skipped), else after a leading doctype, else at the start.
     */
    fun injectIntoHead(document: String, addition: String): String {
        if (addition.isEmpty()) return document
        val head = HEAD_OPEN.findAll(document).firstOrNull { m ->
            val open = document.lastIndexOf("<!--", m.range.first)
            val close = document.lastIndexOf("-->", m.range.first)
            open <= close
        }
        if (head != null) {
            val at = head.range.last + 1
            return document.substring(0, at) + addition + document.substring(at)
        }
        val doctype = DOCTYPE_PREFIX.find(document)
        if (doctype != null) {
            val at = doctype.range.last + 1
            return document.substring(0, at) + addition + document.substring(at)
        }
        return addition + document
    }
}
