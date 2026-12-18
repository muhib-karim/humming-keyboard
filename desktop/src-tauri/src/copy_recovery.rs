//! A short-lived, single-use copy offer for an ordinary dictation whose delivery failed.

use std::sync::mpsc::{self, RecvTimeoutError, SyncSender};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, SystemTime};

const LIFETIME: Duration = Duration::from_secs(120);

struct Pending { id: u32, text: String, expires: Instant, wall_expires: SystemTime }
impl Pending {
    fn remaining(&self, now: Instant) -> Duration {
        self.expires.saturating_duration_since(now).min(self.wall_expires.duration_since(SystemTime::now()).unwrap_or_default())
    }
}

#[derive(Default)]
struct Slot { next_id: u32, pending: Option<Pending> }
impl Slot {
    fn offer(&mut self, text: String, now: Instant, lifetime: Duration) -> bool {
        if text.trim().is_empty() { return false; }
        self.next_id = self.next_id.wrapping_add(1);
        self.pending = Some(Pending { id: self.next_id, text, expires: now + lifetime, wall_expires: SystemTime::now() + lifetime });
        true
    }
    pub fn available(&mut self, now: Instant) -> Option<(u32, u64)> {
        if self.pending.as_ref().is_some_and(|p| p.remaining(now).is_zero()) { self.clear(); }
        self.pending.as_ref().map(|p| (p.id, p.remaining(now).as_millis().max(1) as u64))
    }
    pub fn copy_with(&mut self, id: u32, now: Instant, copy: impl FnOnce(&str) -> Result<(), String>) -> Result<(), String> {
        if self.available(now).map(|(a, _)| a) != Some(id) { return Err("This copy offer is no longer available.".into()); }
        if let Some(p) = &self.pending { copy(&p.text)?; self.clear(); }
        Ok(())
    }
    pub fn dismiss(&mut self, id: u32) { if self.pending.as_ref().is_some_and(|p| p.id == id) { self.clear(); } }
    pub fn clear(&mut self) -> bool { self.pending.take().is_some() }
}

pub struct CopyRecovery { slot: Arc<Mutex<Slot>>, changed: Option<SyncSender<()>>, lifetime: Duration }
impl Default for CopyRecovery { fn default() -> Self { Self::with_lifetime(LIFETIME) } }

impl CopyRecovery {
    fn with_lifetime(lifetime: Duration) -> Self {
        let (slot, (changed, wake)) = (Arc::new(Mutex::new(Slot::default())), mpsc::sync_channel(1));
        let shared = slot.clone();
        let started = std::thread::Builder::new().name("humming-copy-expiry".into()).spawn(move || loop {
            match shared.lock().ok().and_then(|mut st| st.available(Instant::now())) {
                Some((_, ms)) => match wake.recv_timeout(Duration::from_millis(ms.min(1000))) {
                    Ok(()) | Err(RecvTimeoutError::Timeout) => {}
                    Err(RecvTimeoutError::Disconnected) => return,
                },
                None => if wake.recv().is_err() { return; },
            }
        }).is_ok();
        Self { slot, changed: started.then_some(changed), lifetime }
    }
    pub fn offer(&self, text: String) -> bool {
        let Some(changed) = &self.changed else { return false };
        let Ok(mut slot) = self.slot.lock() else { return false };
        if !slot.offer(text, Instant::now(), self.lifetime) { return false; }
        match changed.try_send(()) {
            Ok(()) | Err(mpsc::TrySendError::Full(())) => true,
            Err(mpsc::TrySendError::Disconnected(())) => { slot.clear(); false }
        }
    }
    pub fn available(&self) -> Option<(u32, u64)> { self.slot.lock().ok().and_then(|mut s| s.available(Instant::now())) }
    pub fn copy_with(&self, id: u32, copy: impl FnOnce(&str) -> Result<(), String>) -> Result<(), String> {
        self.slot.lock().map_err(|_| "Copy is unavailable.".to_string())?.copy_with(id, Instant::now(), copy)
    }
    pub fn dismiss(&self, id: u32) { if let Ok(mut s) = self.slot.lock() { s.dismiss(id); } }
    pub fn clear(&self) -> bool { self.slot.lock().map(|mut s| s.clear()).unwrap_or(false) }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test] fn only_a_successful_explicit_copy_consumes_exact_text() {
        let (now, mut r, phrase) = (Instant::now(), Slot::default(), "ড্রাফট\n  second line ");
        assert!(r.available(now).is_none() && !r.offer(" ".into(), now, LIFETIME) && r.offer(phrase.into(), now, LIFETIME));
        let (id, rem) = r.available(now).unwrap();
        assert!((119_000..=120_000).contains(&rem) && r.copy_with(id, now, |_| Err("clipboard unavailable".into())).is_err() && r.available(now).unwrap().0 == id);
        assert!(r.copy_with(id, now, |t| { assert_eq!(t, phrase); Ok(()) }).is_ok() && r.copy_with(id, now, |_| panic!("cannot copy twice")).is_err());
    }
    #[test] fn replaced_expired_and_cleared_offers_can_never_copy() {
        let (now, mut r) = (Instant::now(), Slot::default());
        let never = |_: &str| panic!("invalid offer touched clipboard");
        r.offer("old".into(), now, LIFETIME); let old = r.available(now).unwrap().0;
        r.offer("new".into(), now, LIFETIME); let current = r.available(now).unwrap().0;
        r.dismiss(old);
        assert!(r.copy_with(old, now, never).is_err() && r.copy_with(current, now + LIFETIME, never).is_err() && r.available(now + LIFETIME).is_none());
        r.offer("dismissed".into(), now, LIFETIME); let dismissed = r.available(now).unwrap().0;
        r.dismiss(dismissed); assert!(r.copy_with(dismissed, now, never).is_err());
        r.offer("previous session".into(), now, LIFETIME); let previous = r.available(now).unwrap().0;
        r.clear(); assert!(r.copy_with(previous, now, never).is_err());
    }
    #[test] fn native_worker_releases_without_any_ui_or_getter() {
        let recovery = CopyRecovery::with_lifetime(Duration::from_millis(35));
        assert!(recovery.offer("test transcript".into()));
        let until = Instant::now() + Duration::from_secs(2);
        while recovery.slot.lock().unwrap().pending.is_some() && Instant::now() < until { std::thread::sleep(Duration::from_millis(10)); }
        assert!(recovery.slot.lock().unwrap().pending.is_none());
    }
    #[test] fn wall_expiry_also_refuses_an_offer() {
        let (mut slot, now) = (Slot::default(), Instant::now());
        assert!(slot.offer("test transcript".into(), now, LIFETIME));
        slot.pending.as_mut().unwrap().wall_expires = SystemTime::UNIX_EPOCH;
        assert!(slot.available(now).is_none());
    }
}
