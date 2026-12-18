//! A short-lived, single-use copy offer for an ordinary dictation whose delivery failed.
//! Recovery IPC exposes only the offer id and time remaining, never a transcript.
use std::sync::mpsc::{self, RecvTimeoutError, SyncSender};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, SystemTime};

const LIFETIME: Duration = Duration::from_secs(120);

struct Pending {
    id: u32,
    text: String,
    expires: Instant,
    wall_expires: SystemTime,
}

impl Pending {
    fn remaining(&self, now: Instant) -> Duration {
        self.expires.saturating_duration_since(now)
            .min(self.wall_expires.duration_since(SystemTime::now()).unwrap_or_default())
    }
}

#[derive(Default)]
struct Slot {
    next_id: u32,
    pending: Option<Pending>,
}

impl Slot {
    fn offer(&mut self, text: String, now: Instant, lifetime: Duration) -> bool {
        if text.trim().is_empty() {
            return false;
        }
        self.next_id = self.next_id.wrapping_add(1);
        self.pending = Some(Pending { id: self.next_id, text, expires: now + lifetime, wall_expires: SystemTime::now() + lifetime });
        true
    }

    pub fn available(&mut self, now: Instant) -> Option<(u32, u64)> {
        if self.pending.as_ref().is_some_and(|p| p.remaining(now).is_zero()) {
            self.clear();
        }
        self.pending.as_ref().map(|p| (p.id, p.remaining(now).as_millis().max(1) as u64))
    }

    pub fn copy_with(&mut self, id: u32, now: Instant, copy: impl FnOnce(&str) -> Result<(), String>) -> Result<(), String> {
        if self.available(now).map(|(active, _)| active) != Some(id) {
            return Err("This copy offer is no longer available.".into());
        }
        if let Some(p) = &self.pending {
            copy(&p.text)?;
            self.clear();
        }
        Ok(())
    }

    pub fn dismiss(&mut self, id: u32) {
        if self.pending.as_ref().is_some_and(|p| p.id == id) {
            self.clear();
        }
    }

    pub fn clear(&mut self) -> bool {
        self.pending.take().is_some()
    }
}

/// One native expiry worker for this store. A hidden webview is not responsible for retention.
pub struct CopyRecovery {
    slot: Arc<Mutex<Slot>>,
    changed: Option<SyncSender<()>>,
    lifetime: Duration,
}

impl Default for CopyRecovery {
    fn default() -> Self {
        Self::with_lifetime(LIFETIME)
    }
}

impl CopyRecovery {
    fn with_lifetime(lifetime: Duration) -> Self {
        let slot = Arc::new(Mutex::new(Slot::default()));
        let shared = slot.clone();
        let (changed, wake) = mpsc::sync_channel(1);
        let started = std::thread::Builder::new().name("humming-copy-expiry".into()).spawn(move || {
            loop {
                let wait = shared.lock().ok().and_then(|mut state| state.available(Instant::now()));
                match wait {
                    Some((_, remaining_ms)) => match wake.recv_timeout(Duration::from_millis(remaining_ms.min(1000))) {
                        Ok(()) | Err(RecvTimeoutError::Timeout) => {},
                        Err(RecvTimeoutError::Disconnected) => return,
                    },
                    None => if wake.recv().is_err() { return; },
                }
            }
        }).is_ok();
        Self { slot, changed: started.then_some(changed), lifetime }
    }

    pub fn offer(&self, text: String) -> bool {
        let Some(changed) = &self.changed else { return false; };
        let Ok(mut slot) = self.slot.lock() else { return false; };
        if !slot.offer(text, Instant::now(), self.lifetime) {
            return false;
        }
        match changed.try_send(()) {
            Ok(()) | Err(mpsc::TrySendError::Full(())) => true,
            Err(mpsc::TrySendError::Disconnected(())) => {
                slot.clear();
                false
            }
        }
    }

    pub fn available(&self) -> Option<(u32, u64)> {
        self.slot.lock().ok().and_then(|mut slot| slot.available(Instant::now()))
    }

    pub fn copy_with(&self, id: u32, copy: impl FnOnce(&str) -> Result<(), String>) -> Result<(), String> {
        self.slot.lock().map_err(|_| "Copy is unavailable.".to_string())?.copy_with(id, Instant::now(), copy)
    }

    pub fn dismiss(&self, id: u32) {
        if let Ok(mut slot) = self.slot.lock() {
            slot.dismiss(id);
        }
    }

    pub fn clear(&self) -> bool {
        self.slot.lock().map(|mut slot| slot.clear()).unwrap_or(false)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_a_successful_explicit_copy_consumes_exact_text() {
        let now = Instant::now();
        let mut recovery = Slot::default();
        assert!(recovery.available(now).is_none());
        assert!(!recovery.offer(" ".into(), now, LIFETIME));
        let phrase = "ড্রাফট\n  second line ";
        assert!(recovery.offer(phrase.into(), now, LIFETIME));
        let (id, remaining) = recovery.available(now).unwrap();
        assert!((119_000..=120_000).contains(&remaining));
        assert!(recovery.copy_with(id, now, |_| Err("clipboard unavailable".into())).is_err());
        assert_eq!(recovery.available(now).unwrap().0, id);
        assert!(recovery.copy_with(id, now, |text| {
            assert_eq!(text, phrase);
            Ok(())
        }).is_ok());
        assert!(recovery.copy_with(id, now, |_| panic!("cannot copy twice")).is_err());
    }

    #[test]
    fn replaced_expired_and_cleared_offers_can_never_copy() {
        let now = Instant::now();
        let mut recovery = Slot::default();
        recovery.offer("old".into(), now, LIFETIME);
        let old = recovery.available(now).unwrap().0;
        recovery.offer("new".into(), now, LIFETIME);
        let current = recovery.available(now).unwrap().0;
        recovery.dismiss(old);
        let never = |_: &str| panic!("invalid offer touched clipboard");
        assert!(recovery.copy_with(old, now, never).is_err());
        assert!(recovery.copy_with(current, now + LIFETIME, never).is_err());
        assert!(recovery.available(now + LIFETIME).is_none());
        recovery.offer("dismissed".into(), now, LIFETIME);
        let dismissed = recovery.available(now).unwrap().0;
        recovery.dismiss(dismissed);
        assert!(recovery.copy_with(dismissed, now, never).is_err());
        recovery.offer("previous session".into(), now, LIFETIME);
        let previous = recovery.available(now).unwrap().0;
        recovery.clear();
        assert!(recovery.copy_with(previous, now, never).is_err());
    }
    #[test]
    fn native_worker_releases_without_any_ui_or_getter() {
        let recovery = CopyRecovery::with_lifetime(Duration::from_millis(35));
        assert!(recovery.offer("test transcript".into()));
        let until = Instant::now() + Duration::from_secs(2);
        // Inspect the underlying slot rather than calling an expiry-aware getter.
        while recovery.slot.lock().unwrap().pending.is_some() && Instant::now() < until {
            std::thread::sleep(Duration::from_millis(10));
        }
        assert!(recovery.slot.lock().unwrap().pending.is_none());
    }

    #[test]
    fn wall_expiry_also_refuses_an_offer() {
        let mut slot = Slot::default();
        let now = Instant::now();
        assert!(slot.offer("test transcript".into(), now, LIFETIME));
        slot.pending.as_mut().unwrap().wall_expires = SystemTime::UNIX_EPOCH;
        assert!(slot.available(now).is_none());
    }

}
