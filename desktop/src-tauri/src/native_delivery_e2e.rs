//! Test-only native Linux transport probe, driven by two synthetic editors.
use crate::{copy_recovery::CopyRecovery, focus, insert};
use std::{fs, path::{Path, PathBuf}, time::{Duration, Instant}};

const TEXT: &str = "Humming offline test";

fn wait_for(dir: &Path, signal: &str) {
    let expires = Instant::now() + Duration::from_secs(15);
    while !dir.join(signal).is_file() {
        assert!(Instant::now() < expires, "driver did not send {signal}");
        std::thread::sleep(Duration::from_millis(20));
    }
}

#[test]
#[ignore = "use desktop/ci/native_delivery.py; starts an authenticated disposable X11 server"]
fn native_editor_delivery() {
    let dir = std::env::var_os("HUMMING_PRIVATE_X11_DELIVERY_DIR").expect("use the private display driver");
    let dir = Path::new(&dir);
    let auth = std::env::var_os("XAUTHORITY").map(PathBuf::from).expect("private display authority");
    assert_eq!(Some(auth.as_path()), dir.parent().map(|p| p.join("Xauthority")).as_deref());

    let start = focus::focused_app();
    assert!(start.as_deref().is_some_and(|x| x.eq_ignore_ascii_case("HummingQAA")), "unverified starting app: {start:?}");
    fs::write(dir.join("captured"), "").unwrap();
    wait_for(dir, "deliver");
    let switched = dir.join("switched").exists();
    let now = focus::focused_app();
    let expected = if switched { "HummingQAB" } else { "HummingQAA" };
    assert!(now.as_deref().is_some_and(|x| x.eq_ignore_ascii_case(expected)), "unverified current app: {now:?}");

    let result = focus::ordinary_delivery(Some(&start), now.as_deref(), || insert::insert(TEXT, "paste", true, 350));
    if switched {
        assert!(matches!(result, Err(focus::DeliveryFailure::Withheld(_))));
    } else {
        result.expect("native paste transport");
    }
    fs::write(dir.join("delivered"), "").unwrap();
    if switched {
        wait_for(dir, "copy");
        let recovery = CopyRecovery::default();
        assert!(recovery.offer(TEXT.into()));
        let id = recovery.available().expect("native copy offer").0;
        recovery.copy_with(id, insert::copy).expect("explicit copy");
        assert!(recovery.available().is_none());
        fs::write(dir.join("copied"), "").unwrap();
    }
    // The other process reads the clipboard independently while Humming is alive.
    wait_for(dir, "checked");
}
