// Executed in Chromium. Return structural identifiers and CSS pixels only.
// Never serialize text, URLs, attributes containing user data, or field values.
export async function measure() {
  await document.fonts.ready;
  await new Promise<void>((resolve) =>
    requestAnimationFrame(() => requestAnimationFrame(() => resolve())),
  );
  const visible = (el: Element) =>
    el.checkVisibility({ checkVisibilityCSS: true, checkOpacity: true }) &&
    el.getClientRects().length > 0 &&
    el.getBoundingClientRect().width > 0;
  const elements = (selector: string, root: Element | Document = document) =>
    [...root.querySelectorAll(selector)].filter(visible);
  const position = (el: Element) => el.getBoundingClientRect();
  const id = (el: Element) => {
    const parts = [];
    for (
      let node: Element | null = el;
      node && node !== document.body;
      node = node.parentElement
    ) {
      const index = node.parentElement
        ? [...node.parentElement.children].indexOf(node) + 1
        : 1;
      parts.unshift(node.localName + ":nth-child(" + index + ")");
      if (node.matches("main,body > header,body > footer")) break;
    }
    return parts.join(">");
  };
  const findings: { rule: string; targets: string[]; pixels: number[] }[] = [];
  function flag(rule: string, nodes: Element[], ...pixels: number[]) {
    findings.push({
      rule,
      targets: nodes.map(id),
      pixels: pixels.map((n) => Math.round(n * 10) / 10),
    });
  }
  const excess = document.documentElement.scrollWidth - innerWidth;
  if (excess > 1) flag("viewport-overflow", [document.documentElement], excess);

  // Compare both edges, including middle outliers, even if everything fits the viewport.
  const panels = elements(
    ".panel,.empty,.registration-card,.event-grid,.event-card,.job-panel,.coverage",
  );
  for (const parent of new Set(panels.map((el) => el.parentElement!))) {
    const stack = panels.filter((el) => el.parentElement === parent);
    if (stack.length < 2) continue;
    const boxes = stack.map(position);
    if (boxes.some((box, i) => i && box.top < boxes[i - 1].bottom - 1))
      continue;
    for (const edge of ["left", "right"] as const) {
      const values = boxes.map((b) => b[edge]);
      if (Math.max(...values) - Math.min(...values) > 1)
        flag("panel-" + edge, stack, ...values);
    }
    // Ignore gaps occupied by an intervening heading or another section.
    const children = [...parent.children].filter(visible);
    const gaps = boxes
      .slice(1)
      .flatMap((b, i) =>
        children[children.indexOf(stack[i]) + 1] === stack[i + 1]
          ? [b.top - boxes[i].bottom]
          : [],
      );
    if (Math.min(...gaps) < 4 || Math.max(...gaps) - Math.min(...gaps) > 4)
      flag("panel-gap", stack, ...gaps);
  }
  const controls = elements(
    "button,a,summary,input,textarea,select,label,p",
  ).filter(
    (el) =>
      !el.closest(".skip") &&
      !el.matches("p:has(> a:only-child)") &&
      !el.matches("input[type=checkbox],input[type=radio]"),
  );
  for (const [i, a] of controls.entries()) {
    const x = position(a);
    if (x.left < -1 || x.right > innerWidth + 1)
      flag("outside-viewport", [a], x.left, x.right);
    for (const b of controls.slice(i + 1)) {
      if (
        a.contains(b) ||
        b.contains(a) ||
        (!a.matches("button,.button") && !b.matches("button,.button"))
      )
        continue;
      // An open menu intentionally covers the underlying page.
      if (a.closest(".account-panel") !== b.closest(".account-panel")) continue;
      const y = position(b);
      const dx = Math.max(x.left - y.right, y.left - x.right);
      const dy = Math.max(x.top - y.bottom, y.top - x.bottom);
      if (dx < -1 && dy < -1) {
        // Full-width disclosure hit areas can extend under an absolutely
        // positioned action. Check the rendered name rather than empty space.
        const summary = a.matches("summary")
          ? a
          : b.matches("summary")
            ? b
            : null;
        if (summary) {
          const range = document.createRange();
          range.selectNodeContents(summary);
          const other = summary === a ? y : x;
          for (const line of range.getClientRects()) {
            const width =
              Math.min(line.right, other.right) -
              Math.max(line.left, other.left);
            const height =
              Math.min(line.bottom, other.bottom) -
              Math.max(line.top, other.top);
            if (width > 1 && height > 1) {
              flag("overlap", [a, b], width, height);
              break;
            }
          }
          continue;
        }
        flag("overlap", [a, b], -dx, -dy);
      } else if (
        dx < -1 &&
        dy >= -1 &&
        dy < 4 &&
        !a.matches("summary") &&
        !b.matches("summary")
      )
        flag("vertical-spacing", [a, b], dy);
      else if (dy < -1 && dx >= -1 && dx < 4 && !a.closest(".tabs"))
        flag("horizontal-spacing", [a, b], dx);
    }
  }
  const rows = ".action-row,.assign-form,.editor-times,.coverage-slot > header";
  for (const row of elements(rows)) {
    const items = elements(
      "button,a.button,select,input:not([type=checkbox])",
      row,
    ).filter((el) => el.closest(rows + ",details") === row);
    for (const [i, a] of items.entries())
      for (const b of items.slice(i + 1)) {
        const x = position(a),
          y = position(b);
        if (Math.min(x.bottom, y.bottom) - Math.max(x.top, y.top) <= 0)
          continue;
        const delta = (x.top + x.bottom - y.top - y.bottom) / 2;
        if (Math.abs(delta) > 2) flag("row-center", [a, b], delta);
      }
  }
  for (const slot of elements(".coverage-slot")) {
    const actions = elements("button", slot).filter(
      (b) => !b.closest(".shift-row"),
    );
    if (
      actions.length === 2 &&
      Math.abs(position(actions[0]).top - position(actions[1]).top) > 4
    )
      flag(
        "split-shift-actions",
        actions,
        ...actions.map((a) => position(a).left),
      );
  }
  // A normal line break between words is fine. Check for breaks inside a word.
  for (const el of elements("button,summary,nav a,h1,h2,h3")) {
    const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT);
    const range = document.createRange();
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      for (const word of (node.textContent ?? "").matchAll(/\p{L}{2,}/gu)) {
        range.setStart(node, word.index!);
        range.setEnd(node, word.index! + word[0].length);
        const lines = new Set(
          [...range.getClientRects()].map((r) => Math.round(r.top)),
        );
        if (lines.size > 1) flag("split-word", [el], lines.size);
      }
    }
  }
  return {
    width: innerWidth,
    findings,
    panels: panels.map((el) => ({
      target: id(el),
      left: Math.round(position(el).left),
      right: Math.round(position(el).right),
    })),
  };
}
