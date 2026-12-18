//! Puts text into whatever app has keyboard focus: clipboard + Ctrl/Cmd+V (default), or synthetic typing.

use enigo::{Direction, Enigo, Key, Keyboard, Settings};
use std::thread::sleep;
use std::time::Duration;

fn enigo() -> Result<Enigo, String> {
    Enigo::new(&Settings::default()).map_err(|e| {
        if cfg!(target_os = "macos") {
            format!("cannot send keystrokes ({e}). Allow Humming in System Settings > Privacy & Security > Accessibility")
        } else {
            format!("cannot send keystrokes ({e})")
        }
    })
}

fn paste_chord(e: &mut Enigo) -> Result<(), String> {
    #[cfg(target_os = "macos")]
    let (modifier, v) = (Key::Meta, Key::Unicode('v'));
    #[cfg(target_os = "windows")]
    let (modifier, v) = (Key::Control, Key::Other(0x56)); // VK_V: layout independent
    #[cfg(not(any(target_os = "macos", target_os = "windows")))]
    let (modifier, v) = (Key::Control, Key::Unicode('v'));
    e.key(modifier, Direction::Press).map_err(|x| x.to_string())?;
    let r = e.key(v, Direction::Click).map_err(|x| x.to_string());
    e.key(modifier, Direction::Release).map_err(|x| x.to_string())?;
    r
}

/// Edit by voice (1.8): delete the last `n` characters Humming itself typed, with Backspace presses.
pub fn erase(n: usize) -> Result<(), String> {
    if n == 0 {
        return Ok(());
    }
    let mut e = enigo()?;
    for _ in 0..n {
        e.key(Key::Backspace, Direction::Click).map_err(|x| x.to_string())?;
    }
    Ok(())
}

pub fn insert(text: &str, method: &str, restore_clipboard: bool, paste_delay_ms: u64) -> Result<(), String> {
    if text.is_empty() {
        return Ok(());
    }
    if method == "type" {
        let mut e = enigo()?;
        return e.text(text).map_err(|x| x.to_string());
    }
    // Establish keyboard access before temporarily replacing the user's clipboard.
    let mut e = enigo()?;
    let mut cb = arboard::Clipboard::new().map_err(|e| format!("clipboard unavailable: {e}"))?;
    let previous = if restore_clipboard { cb.get_text().ok() } else { None };
    cb.set_text(text.to_string()).map_err(|e| format!("clipboard write failed: {e}"))?;
    sleep(Duration::from_millis(40));
    let result = paste_chord(&mut e);
    // Even an ambiguous chord failure can leave the target reading the clipboard.
    sleep(Duration::from_millis(paste_delay_ms));
    if let Some(p) = previous {
        #[cfg(target_os = "linux")]
        let _ = with_owned_clipboard(|clip| restore_text_if_current(clip, text, p));
        #[cfg(not(target_os = "linux"))]
        let _ = restore_text_if_current(&mut cb, text, p);
    }
    result
}

fn restore_text_if_current(cb: &mut arboard::Clipboard, pasted: &str, previous: String) -> Result<(), String> {
    // Don't overwrite a newer clipboard item set while the paste was in progress.
    if cb.get_text().ok().as_deref() == Some(pasted) {
        cb.set_text(previous).map_err(|e| format!("clipboard restore failed: {e}"))?;
    }
    Ok(())
}

fn copy_chord(e: &mut Enigo) -> Result<(), String> {
    #[cfg(target_os = "macos")]
    let (modifier, c) = (Key::Meta, Key::Unicode('c'));
    #[cfg(target_os = "windows")]
    let (modifier, c) = (Key::Control, Key::Other(0x43)); // VK_C: layout independent
    #[cfg(not(any(target_os = "macos", target_os = "windows")))]
    let (modifier, c) = (Key::Control, Key::Unicode('c'));
    e.key(modifier, Direction::Press).map_err(|x| x.to_string())?;
    let r = e.key(c, Direction::Click).map_err(|x| x.to_string());
    e.key(modifier, Direction::Release).map_err(|x| x.to_string())?;
    r
}

/// Command Mode: reads currently selected text in the focused app via Cmd/Ctrl+C, restoring the user's clipboard.
pub fn grab_selection(restore_clipboard: bool) -> Option<String> {
    let mut cb = arboard::Clipboard::new().ok()?;
    let previous = cb.get_text().ok();
    let sentinel = "__HUMMING_SEL_SENTINEL__";
    let _ = cb.set_text(sentinel.to_string());
    let mut e = enigo().ok()?;
    if copy_chord(&mut e).is_err() {
        if let Some(p) = previous {
            let _ = cb.set_text(p);
        }
        return None;
    }
    sleep(Duration::from_millis(90));
    let copied = cb.get_text().ok().filter(|t| t != sentinel && !t.trim().is_empty());
    if restore_clipboard {
        if let Some(p) = previous {
            let _ = cb.set_text(p);
        }
    }
    copied
}

#[cfg(target_os = "linux")]
fn with_owned_clipboard<T>(operation: impl FnOnce(&mut arboard::Clipboard) -> Result<T, String>) -> Result<T, String> {
    // On Linux, releasing the last clipboard handle can erase the selection. A
    // plain-text restore, like explicit copy, must survive transport return.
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
pub fn copy(text: &str) -> Result<(), String> {
    with_owned_clipboard(|cb| cb.set_text(text.to_string()).map_err(|e| format!("clipboard write failed: {e}")))
}

#[cfg(not(target_os = "linux"))]
pub fn copy(text: &str) -> Result<(), String> {
    let mut cb = arboard::Clipboard::new().map_err(|e| format!("clipboard unavailable: {e}"))?;
    cb.set_text(text.to_string()).map_err(|e| format!("clipboard write failed: {e}"))
}
