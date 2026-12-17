//! Contract test at the native text-control boundary. The app identities are synthetic.
//! This does not exercise global focus discovery, Humming's paste chord, ASR, or microphone.
use crate::{copy_recovery::CopyRecovery, focus};
use std::{path::Path, process::Command};

#[test]
#[ignore = "explicit hosted CI only; does not run in the default developer test suite"]
fn isolated_editor_controls() {
    const TEXT: &str = "Humming café";
    let start = Some("QA editor A".to_owned());
    let mut actions = Vec::<String>::new();
    focus::ordinary_delivery(Some(&start), Some("QA editor A"), || {
        actions.push(format!("paste:{TEXT}"));
        Ok(())
    }).expect("same application");
    actions.push("assert-original".into());
    let denied = focus::ordinary_delivery(Some(&start), Some("QA editor B"), || {
        panic!("a confirmed application switch invoked the transport")
    });
    assert!(matches!(denied, Err(focus::DeliveryFailure::Withheld(_))));
    actions.push("assert-withheld".into());
    let store = CopyRecovery::default();
    assert!(store.offer(TEXT.into()));
    let (id, _) = store.available().unwrap();
    store.copy_with(id, |text| { actions.push(format!("copy:{text}")); Ok(()) }).unwrap();
    assert!(store.copy_with(id, |_| panic!("replayed copy")).is_err());
    actions.push("assert-copied".into());

    let ci = Path::new(env!("CARGO_MANIFEST_DIR")).join("../ci");
    #[cfg(target_os = "windows")]
    let mut native = {
        let mut cmd = Command::new("python");
        cmd.arg("-I").arg(ci.join("private_editors_windows.py"));
        cmd
    };
    #[cfg(target_os = "macos")]
    let mut native = {
        let mut cmd = Command::new("xcrun");
        cmd.arg("swift").arg(ci.join("private_editors_macos.swift"));
        cmd
    };
    assert!(native.args(&actions).status().expect("native fixture failed to launch").success());
    println!("HUMMING_NATIVE_PRIVATE_EDITORS_PASS");
}
