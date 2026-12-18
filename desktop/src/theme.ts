export type ThemePreference = "system" | "light" | "dark";
export const THEME_STORAGE_KEY = "humming-theme";

export const normalizeTheme = (value: string | null | undefined): ThemePreference =>
  value === "light" || value === "dark" ? value : "system";

const defaultStore = () => (typeof window !== "undefined" ? window.localStorage : null);

export function readStoredTheme(storage: Pick<Storage, "getItem"> | null | undefined = defaultStore()): ThemePreference {
  if (!storage) return "system";
  try { return normalizeTheme(storage.getItem(THEME_STORAGE_KEY)); } catch { return "system"; }
}

export function saveTheme(pref: ThemePreference, storage: Pick<Storage, "setItem" | "removeItem"> | null | undefined = defaultStore()): void {
  if (!storage) return;
  try { if (pref === "system") storage.removeItem(THEME_STORAGE_KEY); else storage.setItem(THEME_STORAGE_KEY, pref); }
  catch { /* Ignore storage errors in restricted webview contexts. */ }
}

export function applyTheme(pref: ThemePreference, doc: Document | null | undefined = typeof document !== "undefined" ? document : null): ThemePreference {
  const norm = normalizeTheme(pref);
  if (!doc) return norm;
  if (norm === "system") delete doc.documentElement.dataset.theme;
  else doc.documentElement.dataset.theme = norm;
  const meta = doc.querySelector<HTMLMetaElement>('meta[name="color-scheme"]');
  if (meta) meta.content = norm === "system" ? "light dark" : norm;
  doc.querySelectorAll<HTMLButtonElement>("[data-theme-choice]").forEach((btn) => {
    const active = normalizeTheme(btn.dataset.themeChoice) === norm;
    btn.classList.toggle("active", active);
    btn.setAttribute("aria-pressed", active ? "true" : "false");
  });
  return norm;
}

export function initTheme(): ThemePreference {
  const initial = applyTheme(readStoredTheme());
  if (typeof document !== "undefined") {
    document.querySelectorAll<HTMLButtonElement>("[data-theme-choice]").forEach((btn) => {
      btn.addEventListener("click", () => { const next = normalizeTheme(btn.dataset.themeChoice); saveTheme(next); applyTheme(next); });
    });
  }
  if (typeof window !== "undefined") {
    window.addEventListener("storage", (ev) => { if (ev.key === null || ev.key === THEME_STORAGE_KEY) applyTheme(normalizeTheme(ev.newValue)); });
  }
  return initial;
}
