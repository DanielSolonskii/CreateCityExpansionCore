//! Native Windows tray balloon. Text is fixed, never credentials/server content.
#[cfg(windows)]
fn launcher_icon(path: &std::path::Path) -> windows_sys::Win32::UI::WindowsAndMessaging::HICON {
    use std::{os::windows::ffi::OsStrExt, ptr::null_mut};
    use windows_sys::Win32::UI::Shell::ExtractIconExW;
    let wide: Vec<_> = path.as_os_str().encode_wide().chain([0]).collect();
    let mut icon = null_mut();
    unsafe { ExtractIconExW(wide.as_ptr(), 0, &mut icon, null_mut(), 1) };
    icon
}

#[cfg(windows)]
pub fn show(app: &tauri::AppHandle, title: &'static str, body: &'static str, error: bool) {
    static GENERATION: std::sync::Mutex<u64> = std::sync::Mutex::new(0);
    use tauri::Manager;
    use windows_sys::Win32::UI::{Shell::*, WindowsAndMessaging::*};
    let Some(window) = app.get_webview_window("main") else {
        return;
    };
    let Ok(hwnd) = window.hwnd() else {
        return;
    };
    let mut data: NOTIFYICONDATAW = unsafe { std::mem::zeroed() };
    data.cbSize = std::mem::size_of::<NOTIFYICONDATAW>() as u32;
    data.hWnd = hwnd.0 as _;
    data.uID = 0x5243;
    data.uFlags = NIF_INFO | NIF_ICON;
    let icon = std::env::current_exe()
        .map(|path| launcher_icon(&path))
        .unwrap_or(std::ptr::null_mut());
    data.dwInfoFlags = NIIF_RESPECT_QUIET_TIME;
    if !error {
        data.dwInfoFlags |= NIIF_NOSOUND;
    }
    if icon.is_null() {
        data.hIcon = unsafe { LoadIconW(std::ptr::null_mut(), IDI_APPLICATION) };
        data.dwInfoFlags |= if error { NIIF_ERROR } else { NIIF_INFO };
    } else {
        data.hIcon = icon;
        data.hBalloonIcon = icon;
        data.dwInfoFlags |= NIIF_USER | NIIF_LARGE_ICON;
    }
    let title = title.encode_utf16().collect::<Vec<_>>();
    data.szInfoTitle[..title.len()].copy_from_slice(&title);
    let body = body.encode_utf16().collect::<Vec<_>>();
    data.szInfo[..body.len()].copy_from_slice(&body);
    let mut generation = GENERATION.lock().unwrap();
    let shown = unsafe {
        let ok = Shell_NotifyIconW(NIM_MODIFY, &data) != 0 || Shell_NotifyIconW(NIM_ADD, &data) != 0;
        if !icon.is_null() {
            DestroyIcon(icon);
        }
        ok
    };
    if !shown {
        return;
    }
    *generation += 1;
    let current = *generation;
    let handle = hwnd.0 as usize;
    std::thread::spawn(move || {
        std::thread::sleep(std::time::Duration::from_secs(12));
        let latest = GENERATION.lock().unwrap();
        if *latest != current {
            return;
        }
        let mut d: NOTIFYICONDATAW = unsafe { std::mem::zeroed() };
        d.cbSize = std::mem::size_of::<NOTIFYICONDATAW>() as u32;
        d.hWnd = handle as _;
        d.uID = 0x5243;
        unsafe {
            Shell_NotifyIconW(NIM_DELETE, &d);
        }
    });
}
#[cfg(not(windows))]
pub fn show(_: &tauri::AppHandle, _: &'static str, _: &'static str, _: bool) {}

#[cfg(all(test, windows))]
#[test]
fn launcher_icon_loads_in_windows() {
    // Rust's unit test harness does not carry the Tauri executable resources.
    let source = std::env::var_os("CCEC_TEST_LAUNCHER_EXE")
        .map(std::path::PathBuf::from)
        .unwrap_or_else(|| std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("icons/icon.ico"));
    let icon = launcher_icon(&source);
    assert!(!icon.is_null());
    unsafe { windows_sys::Win32::UI::WindowsAndMessaging::DestroyIcon(icon) };
}
