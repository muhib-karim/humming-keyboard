export type ThemePreference = "system" | "light" | "dark";

export const THEME_STORAGE_KEY = "humming-theme";

export function normalizeTheme(value: string | null | undefined): ThemePreference {
  return value === "light" || value === "dark" ? value : "system";
}

export function readStoredTheme(storage?: Pick<Storage, "getItem"> | null): ThemePreference {
  const store = storage === undefined ? (typeof window !== "undefined" ? window.localStorage : null) : storage;
  if (!store) return "system";
  try {
    return normalizeTheme(store.getItem(THEME_STORAGE_KEY));
  } catch {
    return "system";
  }
}

export function saveTheme(
  pref: ThemePreference,
  storage?: Pick<Storage, "setItem" | "removeItem"> | null,
): void {
  const store = storage === undefined ? (typeof window !== "undefined" ? window.localStorage : null) : storage;
  if (!store) return;
  try {
    if (pref === "system") store.removeItem(THEME_STORAGE_KEY);
    else store.setItem(THEME_STORAGE_KEY, pref);
  } catch {
    // Ignore storage errors in restricted webview contexts.
  }
}

export function applyTheme(pref: ThemePreference, doc?: Document | null): ThemePreference {
  const target = doc === undefined ? (typeof document !== "undefined" ? document : null) : doc;
  const normalized = normalizeTheme(pref);
  if (!target) return normalized;

  const root = target.documentElement;
  if (normalized === "system") {
    delete root.dataset.theme;
  } else {
    root.dataset.theme = normalized;
  }

  const meta = target.querySelector<HTMLMetaElement>('meta[name="color-scheme"]');
  if (meta) {
    meta.content = normalized === "system" ? "light dark" : normalized;
  }

  target.querySelectorAll<HTMLButtonElement>("[data-theme-choice]").forEach((btn) => {
    const active = normalizeTheme(btn.dataset.themeChoice) === normalized;
    btn.classList.toggle("active", active);
    btn.setAttribute("aria-pressed", active ? "true" : "false");
  });

  return normalized;
}

export function initTheme(): ThemePreference {
  const initial = applyTheme(readStoredTheme());
  if (typeof document !== "undefined") {
    document.querySelectorAll<HTMLButtonElement>("[data-theme-choice]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const next = normalizeTheme(btn.dataset.themeChoice);
        saveTheme(next);
        applyTheme(next);
      });
    });
  }
  if (typeof window !== "undefined") {
    window.addEventListener("storage", (ev) => {
      if (ev.key === null || ev.key === THEME_STORAGE_KEY) {
        applyTheme(normalizeTheme(ev.newValue));
      }
    });
  }
  return initial;
}
