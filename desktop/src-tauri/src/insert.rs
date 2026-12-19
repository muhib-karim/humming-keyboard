//! Puts text into the focused app via clipboard + Ctrl/Cmd+V (default) or synthetic typing.

use enigo::{Direction, Enigo, Key, Keyboard, Settings};
use std::thread::sleep;
use std::time::Duration;

fn enigo() -> Result<Enigo, String> {
    Enigo::new(&Settings::default()).map_err(|e| if cfg!(target_os = "macos") {
        format!("cannot send keystrokes ({e}). Allow Humming in System Settings > Privacy & Security > Accessibility")
    } else { format!("cannot send keystrokes ({e})") })
}

fn chord(e: &mut Enigo, ch: char, vk: u16) -> Result<(), String> {
    let _ = (ch, vk);
    #[cfg(target_os = "macos")] let (modifier, key) = (Key::Meta, Key::Unicode(ch));
    #[cfg(target_os = "windows")] let (modifier, key) = (Key::Control, Key::Other(vk as u32));
    #[cfg(not(any(target_os = "macos", target_os = "windows")))] let (modifier, key) = (Key::Control, Key::Unicode(ch));
    e.key(modifier, Direction::Press).map_err(|x| x.to_string())?;
    let r = e.key(key, Direction::Click).map_err(|x| x.to_string());
    e.key(modifier, Direction::Release).map_err(|x| x.to_string())?;
    r
}

pub fn erase(n: usize) -> Result<(), String> {
    if n == 0 { return Ok(()); }
    let mut e = enigo()?;
    for _ in 0..n { e.key(Key::Backspace, Direction::Click).map_err(|x| x.to_string())?; }
    Ok(())
}

pub fn insert(text: &str, method: &str, restore_clipboard: bool, paste_delay_ms: u64) -> Result<(), String> {
    if text.is_empty() { return Ok(()); }
    let mut e = enigo()?;
    if method == "type" { return e.text(text).map_err(|x| x.to_string()); }
    let mut cb = arboard::Clipboard::new().map_err(|e| format!("clipboard unavailable: {e}"))?;
    let previous = if restore_clipboard { cb.get_text().ok() } else { None };
    cb.set_text(text.to_string()).map_err(|e| format!("clipboard write failed: {e}"))?;
    sleep(Duration::from_millis(40));
    let result = chord(&mut e, 'v', 0x56);
    sleep(Duration::from_millis(paste_delay_ms));
    if let Some(p) = previous {
        #[cfg(target_os = "linux")] let _ = with_owned_clipboard(|clip| restore_text_if_current(clip, text, p));
        #[cfg(not(target_os = "linux"))] let _ = restore_text_if_current(&mut cb, text, p);
    }
    result
}

fn restore_text_if_current(cb: &mut arboard::Clipboard, pasted: &str, previous: String) -> Result<(), String> {
    if cb.get_text().ok().as_deref() == Some(pasted) { cb.set_text(previous).map_err(|e| format!("clipboard restore failed: {e}"))?; }
    Ok(())
}

pub fn grab_selection(restore_clipboard: bool) -> Option<String> {
    let (mut cb, sentinel) = (arboard::Clipboard::new().ok()?, "__HUMMING_SEL_SENTINEL__");
    let previous = cb.get_text().ok();
    let _ = cb.set_text(sentinel.to_string());
    let mut e = enigo().ok()?;
    if chord(&mut e, 'c', 0x43).is_err() {
        restore_or_clear(&mut cb, previous);
        return None;
    }
    sleep(Duration::from_millis(90));
    let copied = cb.get_text().ok().filter(|t| t != sentinel && !t.trim().is_empty());
    if restore_clipboard { restore_or_clear(&mut cb, previous); }
    copied
}

fn restore_or_clear(cb: &mut arboard::Clipboard, previous: Option<String>) {
    match previous {
        Some(p) => {
            #[cfg(target_os = "linux")]
            let _ = with_owned_clipboard(|clip| clip.set_text(p.clone()).map_err(|e| e.to_string()));
            #[cfg(not(target_os = "linux"))]
            let _ = cb.set_text(p);
        }
        None => { let _ = cb.clear(); }
    }
}

#[cfg(target_os = "linux")]
fn with_owned_clipboard<T>(operation: impl FnOnce(&mut arboard::Clipboard) -> Result<T, String>) -> Result<T, String> {
    use std::sync::Mutex;
    static CLIPBOARD: Mutex<Option<arboard::Clipboard>> = Mutex::new(None);
    let mut owned = CLIPBOARD.lock().map_err(|_| "clipboard unavailable".to_string())?;
    let cb = match owned.as_mut() {
        Some(cb) => cb,
        None => owned.insert(arboard::Clipboard::new().map_err(|e| format!("clipboard unavailable: {e}"))?),
    };
    operation(cb)
}

#[cfg(target_os = "linux")]
pub fn copy(text: &str) -> Result<(), String> { with_owned_clipboard(|cb| cb.set_text(text.to_string()).map_err(|e| format!("clipboard write failed: {e}"))) }

#[cfg(not(target_os = "linux"))]
pub fn copy(text: &str) -> Result<(), String> { arboard::Clipboard::new().map_err(|e| format!("clipboard unavailable: {e}"))?.set_text(text.to_string()).map_err(|e| format!("clipboard write failed: {e}")) }
