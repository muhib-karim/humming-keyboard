export type PaletteCategory = "Tab" | "Setting" | "Model" | "Action";

export interface PaletteItem {
  id: string;
  label: string;
  category: PaletteCategory;
  keywords?: readonly string[];
  aliases?: readonly string[];
  hint?: string;
}

const fold = (value: string): string =>
  value.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase().trim();

/**
 * Pure accent- and case-insensitive ranking helper for the Ctrl/Cmd+K quick settings palette.
 * Matches all whitespace-separated query tokens across label, category, keywords, and aliases.
 */
export function rankPaletteItems(query: string, items: readonly PaletteItem[]): PaletteItem[] {
  const q = fold(query);
  if (!q) return items.slice();
  const tokens = q.split(/\s+/).filter(Boolean);
  const scored: { item: PaletteItem; score: number; index: number }[] = [];

  for (let index = 0; index < items.length; index++) {
    const item = items[index];
    const label = fold(item.label);
    const category = fold(item.category);
    const keywords = (item.keywords ?? []).map(fold).filter(Boolean);
    const aliases = (item.aliases ?? []).map(fold).filter(Boolean);
    const labelWords = label.split(/[^a-z0-9]+/).filter(Boolean);
    const haystack = [label, category, ...keywords, ...aliases].join(" ");

    if (!tokens.every((tok) => haystack.includes(tok))) continue;

    let score = 0;
    if (label === q) score += 1000;
    else if (label.startsWith(q)) score += 400;
    else if (label.includes(q)) score += 220;

    if (aliases.some((a) => a === q)) score += 360;
    else if (aliases.some((a) => a.startsWith(q))) score += 180;
    else if (aliases.some((a) => a.includes(q))) score += 120;

    if (keywords.some((k) => k === q)) score += 150;
    else if (keywords.some((k) => k.includes(q))) score += 80;

    for (const tok of tokens) {
      if (labelWords.some((w) => w.startsWith(tok))) score += 35;
      else if (label.includes(tok)) score += 20;
      else if (aliases.some((a) => a.includes(tok))) score += 15;
      else if (keywords.some((k) => k.includes(tok)) || category.includes(tok)) score += 8;
    }

    score -= label.length * 0.01;
    scored.push({ item, score, index });
  }

  scored.sort((a, b) => b.score - a.score || a.index - b.index);
  return scored.map((entry) => entry.item);
}

export interface QuickPaletteOptions {
  getItems: () => PaletteItem[];
  onSelect: (item: PaletteItem) => void;
}

export function mountQuickPalette(options: QuickPaletteOptions) {
  const dialog = document.getElementById("quick-palette") as HTMLDialogElement | null;
  const input = document.getElementById("palette-input") as HTMLInputElement | null;
  const list = document.getElementById("palette-list") as HTMLUListElement | null;
  const trigger = document.getElementById("palette-trigger") as HTMLButtonElement | null;

  if (!dialog || !input || !list) {
    return { open: () => {}, close: () => {}, isOpen: () => false };
  }

  let visible: PaletteItem[] = [];
  let activeIndex = 0;

  const isOpen = () => dialog.hasAttribute("open");

  const setActive = (nextIndex: number) => {
    if (visible.length === 0) {
      activeIndex = 0;
      input.removeAttribute("aria-activedescendant");
      return;
    }
    activeIndex = (nextIndex + visible.length) % visible.length;
    const rows = list.querySelectorAll<HTMLLIElement>("li[data-idx]");
    rows.forEach((row, idx) => {
      const selected = idx === activeIndex;
      row.classList.toggle("active", selected);
      row.setAttribute("aria-selected", selected ? "true" : "false");
      if (selected) {
        input.setAttribute("aria-activedescendant", row.id);
        row.scrollIntoView({ block: "nearest" });
      }
    });
  };

  const render = () => {
    visible = rankPaletteItems(input.value, options.getItems());
    activeIndex = 0;
    list.textContent = "";

    if (visible.length === 0) {
      const empty = document.createElement("li");
      empty.className = "palette-empty";
      empty.textContent = "No matching settings or commands.";
      list.appendChild(empty);
      input.removeAttribute("aria-activedescendant");
      return;
    }

    visible.forEach((item, idx) => {
      const li = document.createElement("li");
      li.id = `palette-opt-${idx}`;
      li.dataset.idx = String(idx);
      li.className = idx === activeIndex ? "palette-item active" : "palette-item";
      li.setAttribute("role", "option");
      li.setAttribute("aria-selected", idx === activeIndex ? "true" : "false");

      const main = document.createElement("span");
      main.className = "palette-label";
      main.textContent = item.label;

      const meta = document.createElement("span");
      meta.className = "palette-meta";
      if (item.hint) {
        const hint = document.createElement("span");
        hint.className = "palette-hint";
        hint.textContent = item.hint;
        meta.appendChild(hint);
      }
      const badge = document.createElement("span");
      badge.className = "palette-cat";
      badge.textContent = item.category;
      meta.appendChild(badge);

      li.appendChild(main);
      li.appendChild(meta);
      li.addEventListener("pointerenter", () => setActive(idx));
      li.addEventListener("click", () => {
        close();
        options.onSelect(item);
      });
      list.appendChild(li);
    });

    input.setAttribute("aria-activedescendant", "palette-opt-0");
  };

  const open = () => {
    input.value = "";
    render();
    if (!isOpen()) {
      if (typeof dialog.showModal === "function") dialog.showModal();
      else dialog.setAttribute("open", "");
    }
    window.setTimeout(() => input.focus(), 0);
  };

  const close = () => {
    if (!isOpen()) return;
    if (typeof dialog.close === "function") dialog.close();
    else dialog.removeAttribute("open");
  };

  input.addEventListener("input", render);
  input.addEventListener("keydown", (ev) => {
    if (ev.key === "ArrowDown") {
      ev.preventDefault();
      setActive(activeIndex + 1);
    } else if (ev.key === "ArrowUp") {
      ev.preventDefault();
      setActive(activeIndex - 1);
    } else if (ev.key === "Enter") {
      ev.preventDefault();
      const chosen = visible[activeIndex];
      if (chosen) {
        close();
        options.onSelect(chosen);
      }
    } else if (ev.key === "Escape") {
      ev.preventDefault();
      close();
    }
  });

  dialog.addEventListener("cancel", (ev) => {
    ev.preventDefault();
    close();
  });
  dialog.addEventListener("click", (ev) => {
    if (ev.target === dialog) close();
  });
  trigger?.addEventListener("click", () => open());

  window.addEventListener("keydown", (ev) => {
    if ((ev.ctrlKey || ev.metaKey) && !ev.altKey && ev.key.toLowerCase() === "k") {
      ev.preventDefault();
      if (isOpen()) close();
      else open();
    }
  });

  return { open, close, isOpen };
}
