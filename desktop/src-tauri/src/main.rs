// No console window on Windows release builds.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    if let Some(code) = humming_desktop_lib::cli::try_run_cli() {
        std::process::exit(code);
    }
    humming_desktop_lib::run()
}
